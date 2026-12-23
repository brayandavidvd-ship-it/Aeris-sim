package com.example.render

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.example.modes.CombatSystem
import com.example.modes.TargetKind
import com.example.physics.AircraftCatalog
import com.example.physics.AircraftType
import com.example.physics.CinematicLandingController
import com.example.physics.CinematicTakeoffController
import com.example.physics.CombatTargetMarker
import com.example.physics.FlightState
import com.example.physics.Frustum
import com.example.physics.ReplayBuffer
import com.example.physics.Vec3
import com.example.world.AirTrafficSystem
import com.example.world.Airfield
import com.example.world.LandmarkKind
import com.example.world.WeatherPreset
import com.example.world.WeatherState
import com.example.world.WorldAirfields
import com.example.world.WorldMacroLayout
import com.example.world.WorldTerrainSampler
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class CameraMode(val displayName: String) {
    ORBIT("Libre"),
    COCKPIT("Cabina 3D"),
    CHASE("Persecución"),
    CINEMATIC("Cinemática"),
    TOWER("Torre de control")
}

/** Zonas interactivas de acercamiento animado (300 ms) dentro de la cabina 3D. */
enum class CockpitFocusZone(val displayName: String) {
    PILOT("Piloto"),
    INSTRUMENTS("Instrumentos"),
    ENGINE("Motor"),
    RADIO("Radio"),
    OVERHEAD("Techo")
}

/**
 * Renderizador principal OpenGL ES 3.0 para Aeris Sim.
 * Integra cielo Rayleigh/Mie, nubes, terreno LOD por chunks, bosques instanciados,
 * agua Fresnel, sombras direccionales, aeródromos con PAPI/torre, 3 aeronaves con
 * superficies móviles, cabina 3D con textura Canvas, estelas, trayectoria 3D
 * y postproceso (bloom, ACES tonemap, viñeta, lluvia, lens flare).
 */
class FlightRenderer(
    context: Context,
    private val weather: WeatherState,
    private val replayBuffer: ReplayBuffer,
    private val onFrameUpdate: (dtSec: Float, outState: FlightState) -> Unit,
    private val onFpsMeasured: (fps: Int, renderScale: Float) -> Unit
) : GLSurfaceView.Renderer {

    @Volatile var cameraMode: CameraMode = CameraMode.ORBIT
    @Volatile var activeAircraftType: AircraftType = AircraftType.CESSNA
    @Volatile var qualityLevel: QualityLevel = QualityLevel.AUTO
    @Volatile var thermalThrottleFactor: Float = 1.0f // [0.65..1.0] de la API térmica
    @Volatile var isMenuBackground: Boolean = true
    @Volatile var isHangarView: Boolean = false
    @Volatile var isWeatherPreviewStep: Boolean = false
    @Volatile var isRingRaceActive: Boolean = false
    @Volatile var currentRingIndex: Int = 0
    @Volatile var showReplayPath: Boolean = false
    @Volatile var combatModeActive: Boolean = false
    @Volatile var combatSystem: CombatSystem? = null
    @Volatile var airTraffic: AirTrafficSystem? = null
    @Volatile var cinematicLanding: CinematicLandingController? = null
    @Volatile var cinematicTakeoff: CinematicTakeoffController? = null
    @Volatile var latestCombatMarkers: List<CombatTargetMarker> = emptyList()

    fun setUseMetricUnits(metric: Boolean) {
        instrumentsTexture.useMetricUnits = metric
    }

    fun isInitialTerrainReady(centerX: Float, centerZ: Float, radiusChunks: Int = 2): Boolean =
        terrainManager.isInitialAreaReady(centerX, centerZ, radiusChunks)

    fun initialTerrainProgress(centerX: Float, centerZ: Float, radiusChunks: Int = 2): Float =
        terrainManager.initialAreaProgress(centerX, centerZ, radiusChunks)

    fun prepareUltraWorldCpu() = ultraWorld.prepareCpuData()
    fun isUltraWorldUploaded(): Boolean = ultraWorld.isUploaded
    fun isUltraWorldPrepared(): Boolean = ultraWorld.isPrepared
    val ultraDrawCalls: Int get() = ultraWorld.lastDrawCalls
    fun getWorldLayoutSummary(): WorldMacroLayout? = ultraWorld.getLayout()

    // Rotación orbital táctil y pausa en Hangar
    @Volatile var orbitYawRad: Float = 0.55f
    @Volatile var orbitPitchRad: Float = 0.24f
    @Volatile var orbitDistM: Float = 22f
    @Volatile var isUserDraggingHangar: Boolean = false
    @Volatile var hangarLastDragMs: Long = 0L
    private var hangarAutoYawRad: Float = 0f

    // Acercamiento animado de 300 ms en cabina 3D
    @Volatile var cockpitFocusZone: CockpitFocusZone = CockpitFocusZone.PILOT
        private set
    private var focusFromZone: CockpitFocusZone = CockpitFocusZone.PILOT
    private var focusToZone: CockpitFocusZone = CockpitFocusZone.PILOT
    private var focusAnimStartNs: Long = 0L
    @Volatile private var focusAnimProgress: Float = 1f

    fun isCockpitFocusAnimating(): Boolean = focusAnimProgress < 1f

    fun setCockpitFocusZone(zone: CockpitFocusZone) {
        if (focusAnimProgress < 1f || zone == focusToZone) return
        focusFromZone = focusToZone
        focusToZone = zone
        cockpitFocusZone = zone
        focusAnimStartNs = System.nanoTime()
        focusAnimProgress = 0f
    }

    fun resetCockpitFocusImmediate() {
        focusFromZone = CockpitFocusZone.PILOT
        focusToZone = CockpitFocusZone.PILOT
        cockpitFocusZone = CockpitFocusZone.PILOT
        focusAnimProgress = 1f
    }

    private val renderState = FlightState()
    private val terrainManager = TerrainChunkManager()
    private val instrumentsTexture = CockpitInstrumentsTexture()
    private val textureLibrary = TextureLibrary(context)
    private val frustum = Frustum()

    // Shaders
    private lateinit var skyShader: ShaderProgram
    private lateinit var terrainShader: ShaderProgram
    private lateinit var waterShader: ShaderProgram
    private lateinit var treeShader: ShaderProgram
    private lateinit var litShader: ShaderProgram
    private lateinit var shadowShader: ShaderProgram
    private lateinit var texShader: ShaderProgram
    private lateinit var lineShader: ShaderProgram
    private lateinit var postShader: ShaderProgram
    private lateinit var instLitShader: ShaderProgram
    private val ultraWorld = UltraWorldSystem()

    // Modelos GPU en caché
    private class GpuMesh(val vao: Int, val vbo: Int, val vertexCount: Int)
    private class GpuAircraft(
        val fuselage: GpuMesh,
        val canopy: GpuMesh,
        val livery: GpuMesh?,
        val trafficLod: GpuMesh,
        val leftAileron: GpuMesh,
        val rightAileron: GpuMesh,
        val leftFlap: GpuMesh,
        val rightFlap: GpuMesh,
        val elevator: GpuMesh,
        val rudder: GpuMesh,
        val gear: GpuMesh,
        val prop: GpuMesh?,
        val afterburner: GpuMesh?,
        val meta: ProceduralAircraftModel
    )
    private class GpuCockpitInterior(
        val darkPlastic: GpuMesh,
        val hullPaint: GpuMesh,
        val metal: GpuMesh,
        val fabric: GpuMesh,
        val glassTint: GpuMesh,
        val headset: GpuMesh,
        val overheadSwitches: GpuMesh,
        val yokeWheel: GpuMesh,
        val throttleLever: GpuMesh,
        val flapsLever: GpuMesh,
        val trimWheel: GpuMesh,
        val gearLever: GpuMesh,
        val rudderPedal: GpuMesh,
        val waterRudderStatic: GpuMesh,
        val totalTriangles: Int
    )

    private class GpuHangarShowroom(
        val concreteFloor: GpuMesh,
        val floorMarkings: GpuMesh,
        val pitBlackStripes: GpuMesh,
        val wallsAndDoor: GpuMesh,
        val steelTrusses: GpuMesh,
        val lampFixtures: GpuMesh,
        val lampBulbs: GpuMesh,
        val lampCones: GpuMesh,
        val propsBody: GpuMesh,
        val propsAccent: GpuMesh,
        val propsRed: GpuMesh,
        val extraPropsTriangles: Int,
        val totalTriangles: Int
    )

    private lateinit var skyMesh: GpuMesh
    private lateinit var unitCube: GpuMesh
    private lateinit var sphereMesh: GpuMesh
    private lateinit var towerMesh: GpuMesh
    private lateinit var towerGlassMesh: GpuMesh
    private lateinit var raceRingMesh: GpuMesh
    private lateinit var hangarMesh: GpuMesh
    private lateinit var terminalMesh: GpuMesh
    private lateinit var houseMesh: GpuMesh
    private lateinit var lighthouseMesh: GpuMesh
    private lateinit var windmillTowerMesh: GpuMesh
    private lateinit var windmillBladesMesh: GpuMesh
    private lateinit var windsockMesh: GpuMesh
    private lateinit var bridgeMesh: GpuMesh
    private lateinit var droneMesh: GpuMesh
    private lateinit var balloonMesh: GpuMesh
    private lateinit var groundTargetMesh: GpuMesh
    private lateinit var missileMesh: GpuMesh
    private lateinit var propBlurDiscMesh: GpuMesh
    private lateinit var landingLightConeMesh: GpuMesh
    private lateinit var hangarPlatformMesh: GpuMesh
    private lateinit var hangarGlowRingMesh: GpuMesh
    private lateinit var hangarShowroom: GpuHangarShowroom
    private lateinit var cockpitInterior: GpuCockpitInterior
    private val aircraftModels = HashMap<AircraftType, GpuAircraft>()
    private val aircraftModelsUltra = HashMap<AircraftType, GpuAircraft>()

    private fun activeAircraftModel(tier: QualityLevel): GpuAircraft? =
        if (tier == QualityLevel.ULTRA) {
            aircraftModelsUltra[activeAircraftType] ?: aircraftModels[activeAircraftType]
        } else {
            aircraftModels[activeAircraftType]
        }

    val cockpitInteriorTriangles: Int
        get() = if (::cockpitInterior.isInitialized) cockpitInterior.totalTriangles else 0

    val hangarShowroomTriangles: Int
        get() = if (::hangarShowroom.isInitialized) hangarShowroom.totalTriangles else 0

    // Agua, quad postproceso y panel de cabina
    private var waterVao = 0
    private var waterVbo = 0
    private var waterVertCount = 0
    private var postVao = 0
    private var postVbo = 0
    private var panelVao = 0
    private var panelVbo = 0

    // Framebuffer de escena para resolución dinámica y postproceso
    private var sceneFbo = 0
    private var sceneColorTex = 0
    private var sceneDepthRb = 0
    private var fboWidth = 0
    private var fboHeight = 0

    // Shadow maps direccionales (cascada cercana + cascada lejana para Ultra)
    private val shadowSize = 1024
    private var shadowFbo = 0
    private var shadowDepthTex = 0
    private var shadowFboFar = 0
    private var shadowDepthTexFar = 0
    private lateinit var shadowBlobMesh: GpuMesh

    // Estelas en puntas de ala (buffer circular simple en GPU)
    private val trailCap = 90
    private val leftTrailData = FloatArray(trailCap * 3)
    private val rightTrailData = FloatArray(trailCap * 3)
    private var trailHead = 0
    private var trailFilled = 0
    private var trailVao = 0
    private var trailVbo = 0
    private var trailFloatBuffer: FloatBuffer =
        ByteBuffer.allocateDirect(max(trailCap, 1200) * 3 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()

    // Matrices preasignadas (cero asignaciones en onDrawFrame)
    private val viewMat = FloatArray(16)
    private val projMat = FloatArray(16)
    private val vpMat = FloatArray(16)
    private val vpNoTransMat = FloatArray(16)
    private val modelMat = FloatArray(16)
    private val partMat = FloatArray(16)
    private val rotMat = FloatArray(16)
    private val lightViewMat = FloatArray(16)
    private val lightProjMat = FloatArray(16)
    private val lightSpaceMat = FloatArray(16)
    private val lightSpaceMatFar = FloatArray(16)
    private val lightMvpMat = FloatArray(16)
    private val sunClipVec = FloatArray(4)

    private val camPos = Vec3()
    private val camTarget = Vec3()
    private val camUp = Vec3(0f, 1f, 0f)
    private val tmpVec = Vec3()
    private val tmpRight = Vec3()
    private val tmpFwd = Vec3()
    private val tmpUp = Vec3()

    private var screenW = 1280
    private var screenH = 720
    private var dynamicResScale = 1.0f
    private var dynamicAutoTier: QualityLevel = QualityLevel.HIGH
    private var autoLowFpsWindows = 0
    private var autoHighFpsWindows = 0
    @Volatile private var forceSyncCamera = false
    private val pendingSyncState = FlightState()
    @Volatile private var hasPendingSyncState = false
    private var lastFrameNs = 0L
    private var frameTimeMsEma = 16.6f
    private var fpsAccumSec = 0f
    private var fpsCount = 0
    private val projTmpVec = FloatArray(4)
    private var markerFrameCounter = 0

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glClearColor(0.2f, 0.45f, 0.72f, 1f)

        skyShader = ShaderProgram("sky", GlShaders.SKY_VERT, GlShaders.SKY_FRAG)
        terrainShader = ShaderProgram("terrain", GlShaders.TERRAIN_VERT, GlShaders.TERRAIN_FRAG)
        waterShader = ShaderProgram("water", GlShaders.WATER_VERT, GlShaders.WATER_FRAG)
        treeShader = ShaderProgram("tree", GlShaders.TREE_VERT, GlShaders.TREE_FRAG)
        litShader = ShaderProgram("lit", GlShaders.LIT_VERT, GlShaders.LIT_FRAG)
        shadowShader = ShaderProgram("shadow", GlShaders.SHADOW_VERT, GlShaders.SHADOW_FRAG)
        texShader = ShaderProgram("tex", GlShaders.TEX_VERT, GlShaders.TEX_FRAG)
        lineShader = ShaderProgram("line", GlShaders.LINE_VERT, GlShaders.LINE_FRAG)
        postShader = ShaderProgram("post", GlShaders.POST_VERT, GlShaders.POST_FRAG)
        instLitShader = ShaderProgram("inst_lit", GlShaders.INST_LIT_VERT, GlShaders.INST_LIT_FRAG)

        skyMesh = uploadMesh(ProceduralMeshFactory.createSkyDomeCube())
        unitCube = uploadMesh(ProceduralMeshFactory.createUnitCube())
        sphereMesh = uploadMesh(ProceduralMeshFactory.createSphereMesh(10, 14))
        towerMesh = uploadMesh(ProceduralMeshFactory.createControlTowerMesh())
        towerGlassMesh = uploadMesh(ProceduralMeshFactory.createTowerGlassMesh())
        raceRingMesh = uploadMesh(ProceduralMeshFactory.createRaceRingMesh())
        hangarMesh = uploadMesh(ProceduralMeshFactory.createHangarMesh())
        terminalMesh = uploadMesh(ProceduralMeshFactory.createTerminalMesh())
        houseMesh = uploadMesh(ProceduralMeshFactory.createHouseMesh())
        lighthouseMesh = uploadMesh(ProceduralMeshFactory.createLighthouseMesh())
        windmillTowerMesh = uploadMesh(ProceduralMeshFactory.createWindmillTowerMesh())
        windmillBladesMesh = uploadMesh(ProceduralMeshFactory.createWindmillBladesMesh())
        windsockMesh = uploadMesh(ProceduralMeshFactory.createWindsockMesh())
        bridgeMesh = uploadMesh(ProceduralMeshFactory.createBridgeMesh())
        droneMesh = uploadMesh(ProceduralMeshFactory.createDroneMesh())
        balloonMesh = uploadMesh(ProceduralMeshFactory.createBalloonMesh())
        groundTargetMesh = uploadMesh(ProceduralMeshFactory.createGroundTargetMesh())
        missileMesh = uploadMesh(ProceduralMeshFactory.createMissileMesh())

        for (t in AircraftType.entries) {
            aircraftModels[t] = uploadAircraft(AircraftSmoothBuilder.createAircraft(t, ultra = false))
            aircraftModelsUltra[t] = uploadAircraft(AircraftSmoothBuilder.createAircraft(t, ultra = true))
        }

        propBlurDiscMesh = uploadMesh(ProceduralMeshFactory.createPropBlurDisc(20))
        landingLightConeMesh = uploadMesh(ProceduralMeshFactory.createLandingLightCone(12))
        hangarPlatformMesh = uploadMesh(ProceduralMeshFactory.createHangarPlatformMesh(13.5f, 72))
        hangarGlowRingMesh = uploadMesh(ProceduralMeshFactory.createHangarGlowRingMesh(12.6f, 12.95f, 72))

        val showroom = HangarShowroomFactory.createHangarShowroom()
        hangarShowroom = GpuHangarShowroom(
            concreteFloor = uploadMesh(showroom.concreteFloor),
            floorMarkings = uploadMesh(showroom.floorMarkings),
            pitBlackStripes = uploadMesh(showroom.pitBlackStripes),
            wallsAndDoor = uploadMesh(showroom.wallsAndDoor),
            steelTrusses = uploadMesh(showroom.steelTrusses),
            lampFixtures = uploadMesh(showroom.lampFixtures),
            lampBulbs = uploadMesh(showroom.lampBulbs),
            lampCones = uploadMesh(showroom.lampCones),
            propsBody = uploadMesh(showroom.propsBody),
            propsAccent = uploadMesh(showroom.propsAccent),
            propsRed = uploadMesh(showroom.propsRed),
            extraPropsTriangles = showroom.extraPropsTriangles,
            totalTriangles = showroom.totalTriangles
        )

        val interior = CockpitInteriorFactory.createCockpitInterior()
        cockpitInterior = GpuCockpitInterior(
            darkPlastic = uploadMesh(interior.darkPlastic),
            hullPaint = uploadMesh(interior.hullPaint),
            metal = uploadMesh(interior.metal),
            fabric = uploadMesh(interior.fabric),
            glassTint = uploadMesh(interior.glassTint),
            headset = uploadMesh(interior.headset),
            overheadSwitches = uploadMesh(interior.overheadSwitches),
            yokeWheel = uploadMesh(interior.yokeWheel),
            throttleLever = uploadMesh(interior.throttleLever),
            flapsLever = uploadMesh(interior.flapsLever),
            trimWheel = uploadMesh(interior.trimWheel),
            gearLever = uploadMesh(interior.gearLever),
            rudderPedal = uploadMesh(interior.rudderPedal),
            waterRudderStatic = uploadMesh(interior.waterRudderStatic),
            totalTriangles = interior.totalTriangles
        )

        terrainManager.initGl()
        instrumentsTexture.initGl()
        val initialTier = effectiveTier()
        textureLibrary.loadAllAfterContextCreated(
            useLowRes = initialTier == QualityLevel.LOW,
            requestedAniso = targetAnisotropyFor(initialTier)
        )
        initWaterPlane()
        initPostQuad()
        initCockpitPanelQuad()
        initTrailBuffers()
        initShadowMap()
        initShadowBlobMesh()

        lastFrameNs = System.nanoTime()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        screenW = max(1, width)
        screenH = max(1, height)
        recreateSceneFbo()
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowNs = System.nanoTime()
        val dt = ((nowNs - lastFrameNs) * 1e-9f).coerceIn(0.001f, 0.05f)
        lastFrameNs = nowNs

        // Escala dinámica guiada por frame time (Auto arranca en Alto buscando 45–60 FPS)
        val dtMs = dt * 1000f
        frameTimeMsEma = frameTimeMsEma * 0.90f + dtMs * 0.10f
        fpsAccumSec += dt
        fpsCount++
        if (fpsAccumSec >= 0.65f) {
            val fps = (fpsCount / fpsAccumSec).toInt()
            if (qualityLevel == QualityLevel.AUTO) {
                if (frameTimeMsEma > 23.0f || thermalThrottleFactor < 0.80f) {
                    autoHighFpsWindows = 0
                    autoLowFpsWindows++
                    dynamicResScale = max(0.68f, dynamicResScale - 0.06f)
                    if (autoLowFpsWindows >= 3 && dynamicResScale <= 0.74f) {
                        autoLowFpsWindows = 0
                        dynamicAutoTier = when (dynamicAutoTier) {
                            QualityLevel.HIGH, QualityLevel.ULTRA -> QualityLevel.MEDIUM
                            QualityLevel.MEDIUM -> QualityLevel.LOW
                            else -> QualityLevel.LOW
                        }
                    }
                } else if (frameTimeMsEma < 17.5f && thermalThrottleFactor >= 0.95f) {
                    autoLowFpsWindows = 0
                    autoHighFpsWindows++
                    dynamicResScale = min(1.0f, dynamicResScale + 0.04f)
                    if (autoHighFpsWindows >= 4) {
                        autoHighFpsWindows = 0
                        dynamicAutoTier = when (dynamicAutoTier) {
                            QualityLevel.LOW -> QualityLevel.MEDIUM
                            QualityLevel.MEDIUM -> QualityLevel.HIGH
                            else -> QualityLevel.HIGH
                        }
                    }
                } else {
                    autoLowFpsWindows = 0
                    autoHighFpsWindows = 0
                }
            } else {
                dynamicAutoTier = qualityLevel
                dynamicResScale = qualityLevel.resolutionScale
            }
            val effectiveScale = (dynamicResScale * thermalThrottleFactor).coerceIn(0.55f, 1.0f)
            val targetW = max(320, (screenW * effectiveScale).toInt())
            val targetH = max(180, (screenH * effectiveScale).toInt())
            if (kotlin.math.abs(targetW - fboWidth) > 24 || kotlin.math.abs(targetH - fboHeight) > 24) {
                recreateSceneFbo()
            }
            onFpsMeasured(fps, effectiveScale)
            fpsAccumSec = 0f
            fpsCount = 0
        }

        val tier = effectiveTier()
        textureLibrary.syncQualityIfNeeded(
            useLowRes = tier == QualityLevel.LOW,
            requestedAniso = targetAnisotropyFor(tier)
        )

        // Aplicar sincronización inmediata solicitada al cambiar avión o reiniciar
        if (hasPendingSyncState) {
            synchronized(pendingSyncState) {
                renderState.copyFrom(pendingSyncState)
                hasPendingSyncState = false
            }
            forceSyncCamera = true
        }

        // Paso de simulación y recuperación del estado interpolado
        onFrameUpdate(dt, renderState)

        // En Paso 4 (Clima y Hora) la vista 2D procedural cubre la pantalla: omitir pase 3D pesado
        if (isMenuBackground && isWeatherPreviewStep) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, screenW, screenH)
            GLES30.glClearColor(0.05f, 0.09f, 0.14f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
            return
        }

        // Actualizar textura de instrumentos de cabina (~20 Hz)
        val nightFactor = (1f - ((weather.sunElevation + 0.18f) / 0.43f).coerceIn(0f, 1f))
        if (cameraMode == CameraMode.COCKPIT) {
            instrumentsTexture.updateIfNeeded(renderState, nightFactor)
        }

        // Actualizar estelas de punta de ala
        updateContrails(tier)

        // Actualizar cámara según modo activo o fondo de menú orbital
        updateCamera(dt)

        val aspect = screenW.toFloat() / screenH.toFloat()
        val cine = cinematicLanding
        val cineTk = cinematicTakeoff
        val fov = when {
            cineTk != null && cineTk.active && !isMenuBackground -> cineTk.cameraFovDeg
            cine != null && cine.active && !isMenuBackground -> cine.cameraFovDeg
            cameraMode == CameraMode.COCKPIT -> 62f
            cameraMode == CameraMode.CINEMATIC -> 48f
            else -> 58f
        }
        val nearPlane: Float
        val farPlane: Float
        if (isHangarView && isMenuBackground) {
            // Mayor precisión de Z-buffer en showroom para eliminar z-fighting por completo
            nearPlane = 0.4f
            farPlane = 400.0f
        } else if (cameraMode == CameraMode.COCKPIT && !isMenuBackground) {
            nearPlane = 0.10f
            farPlane = 32000f
        } else {
            nearPlane = 0.65f
            farPlane = 32000f
        }
        Matrix.perspectiveM(projMat, 0, fov, aspect, nearPlane, farPlane)
        Matrix.setLookAtM(viewMat, 0, camPos.x, camPos.y, camPos.z, camTarget.x, camTarget.y, camTarget.z, camUp.x, camUp.y, camUp.z)
        Matrix.multiplyMM(vpMat, 0, projMat, 0, viewMat, 0)
        frustum.extractFromViewProj(vpMat)

        // Matriz view-proj sin traslación para cielo infinito
        System.arraycopy(viewMat, 0, vpNoTransMat, 0, 16)
        vpNoTransMat[12] = 0f; vpNoTransMat[13] = 0f; vpNoTransMat[14] = 0f
        Matrix.multiplyMM(vpNoTransMat, 0, projMat, 0, vpNoTransMat, 0)

        // Cargar chunks de terreno cercanos de forma asíncrona con prioridad de distancia y dirección frontal
        val activeChunkRadius = when {
            thermalThrottleFactor < 0.75f -> min(4, tier.chunkRadius)
            else -> tier.chunkRadius
        }
        terrainManager.update(camPos.x, camPos.z, activeChunkRadius, tmpFwd.x, tmpFwd.z)

        val stormFactor = when (weather.preset) {
            WeatherPreset.STORM -> 1.0f
            WeatherPreset.CLOUDY -> 0.25f
            WeatherPreset.CLEAR -> 0.0f
        }
        val dayFactor = ((weather.sunElevation + 0.18f) / 0.43f).coerceIn(0f, 1f)
        // Color de niebla emparejado al horizonte de SKY_FRAG (azul-gris en tormenta, sin lavado blanco)
        val dayFogR = lerp(0.54f, 0.24f, stormFactor)
        val dayFogG = lerp(0.72f, 0.30f, stormFactor)
        val dayFogB = lerp(0.90f, 0.37f, stormFactor)
        val fogR = lerp(0.035f, dayFogR, dayFactor) + weather.lightningFlash * 0.28f
        val fogG = lerp(0.055f, dayFogG, dayFactor) + weather.lightningFlash * 0.34f
        val fogB = lerp(0.10f, dayFogB, dayFactor) + weather.lightningFlash * 0.44f

        val activeShadowMode = when {
            thermalThrottleFactor <= 0.74f || dayFactor <= 0.12f -> 0
            else -> tier.shadowMode
        }
        if (activeShadowMode >= 2) {
            renderShadowPass(activeShadowMode)
        }

        // Pasar escena a FBO de resolución dinámica
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, sceneFbo)
        GLES30.glViewport(0, 0, fboWidth, fboHeight)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        // 1. Cielo atmosférico Rayleigh/Mie + sol/luna/estrellas/nubes escalonadas
        drawSky(stormFactor, tier.cloudQuality)

        // 2. Terreno con biomas por altura+pendiente, texturas CC0 y sombras (0 / blob / PCF4 / 2 cascadas)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTexFar)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureLibrary.terrainGrassTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureLibrary.terrainRockTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureLibrary.terrainSnowTex)
        terrainShader.use()
        GLES30.glUniformMatrix4fv(terrainShader.uniform("uViewProj"), 1, false, vpMat, 0)
        GLES30.glUniformMatrix4fv(terrainShader.uniform("uLightSpaceMatrix"), 1, false, lightSpaceMat, 0)
        GLES30.glUniformMatrix4fv(terrainShader.uniform("uLightSpaceMatrixFar"), 1, false, lightSpaceMatFar, 0)
        GLES30.glUniform3f(terrainShader.uniform("uSunDir"), weather.sunDirX, weather.sunDirY, weather.sunDirZ)
        GLES30.glUniform3f(terrainShader.uniform("uCamPos"), camPos.x, camPos.y, camPos.z)
        GLES30.glUniform3f(terrainShader.uniform("uFogColor"), fogR, fogG, fogB)
        GLES30.glUniform1f(terrainShader.uniform("uFogDensity"), weather.preset.fogDensity)
        GLES30.glUniform1f(terrainShader.uniform("uDayFactor"), dayFactor)
        GLES30.glUniform1f(terrainShader.uniform("uStormFactor"), stormFactor)
        GLES30.glUniform1f(terrainShader.uniform("uLightning"), weather.lightningFlash)
        GLES30.glUniform1f(terrainShader.uniform("uShadowMode"), activeShadowMode.toFloat())
        GLES30.glUniform1f(terrainShader.uniform("uUltraDetail"), if (tier == QualityLevel.ULTRA) 1f else 0f)
        GLES30.glUniform1f(terrainShader.uniform("uDualScaleTex"), if (tier == QualityLevel.LOW) 0f else 1f)
        GLES30.glUniform1i(terrainShader.uniform("uShadowMap"), 0)
        GLES30.glUniform1i(terrainShader.uniform("uShadowMapFar"), 1)
        GLES30.glUniform1i(terrainShader.uniform("uTexGrass"), 2)
        GLES30.glUniform1i(terrainShader.uniform("uTexRock"), 3)
        GLES30.glUniform1i(terrainShader.uniform("uTexSnow"), 4)
        terrainManager.drawTerrain(frustum)

        // 2b. Mundo vivo 3D instanciado EXCLUSIVO del modo Ultra (ciudades, autos, granjas solares, molinos, barcos)
        if (tier == QualityLevel.ULTRA && !isHangarView) {
            if (ultraWorld.isPrepared && !ultraWorld.isUploaded) {
                ultraWorld.uploadToGlIfReady()
            }
            ultraWorld.draw(
                shader = instLitShader,
                vpMat = vpMat,
                camX = camPos.x, camY = camPos.y, camZ = camPos.z,
                sunDirX = weather.sunDirX, sunDirY = weather.sunDirY, sunDirZ = weather.sunDirZ,
                fogR = fogR, fogG = fogG, fogB = fogB, fogDensity = weather.preset.fogDensity,
                dayFactor = dayFactor, timeSec = weather.simTimeSec
            )
        }

        // 3. Bosques instanciados fijos por chunk con fade suave por distancia
        if (thermalThrottleFactor > 0.70f) {
            treeShader.use()
            GLES30.glUniformMatrix4fv(treeShader.uniform("uViewProj"), 1, false, vpMat, 0)
            GLES30.glUniform1f(treeShader.uniform("uTime"), weather.simTimeSec)
            GLES30.glUniform3f(treeShader.uniform("uSunDir"), weather.sunDirX, weather.sunDirY, weather.sunDirZ)
            GLES30.glUniform3f(treeShader.uniform("uCamPos"), camPos.x, camPos.y, camPos.z)
            GLES30.glUniform1f(treeShader.uniform("uTreeMaxDist"), tier.treeMaxDist)
            GLES30.glUniform3f(treeShader.uniform("uFogColor"), fogR, fogG, fogB)
            GLES30.glUniform1f(treeShader.uniform("uFogDensity"), weather.preset.fogDensity)
            GLES30.glUniform1f(treeShader.uniform("uDayFactor"), dayFactor)
            GLES30.glUniform1f(treeShader.uniform("uStormFactor"), stormFactor)
            terrainManager.drawForests(frustum, tier.treeMaxDist, camPos.x, camPos.z, tier.treeTiers)
        }

        // 4. Aeródromos (pistas, taxiway, terminal c/jetways, base militar, PAPI, luces y landmarks)
        prepareLitShader(dayFactor, stormFactor, fogR, fogG, fogB, activeShadowMode)
        if (!isHangarView) {
            drawAirfields(dayFactor, tier.postMode >= 1, tier)
        }
        drawLandmarks(dayFactor, tier)

        // Sombra proyectada simple bajo la aeronave en nivel Medio
        if (activeShadowMode == 1 && !isHangarView) {
            drawSimpleProjectedShadow(renderState)
        }

        // 5. Aros luminosos en modo Carrera por Aros
        if (isRingRaceActive) {
            drawRaceRings()
        }

        // 5b. Blancos, trazadoras y misiles (SOLO en modo Combate independiente)
        if (combatModeActive) {
            drawCombatEntities()
            updateCombatMarkersSnapshot()
        } else if (latestCombatMarkers.isNotEmpty()) {
            latestCombatMarkers = emptyList()
        }

        // 5c. Tráfico aéreo IA en vivo (render 3D SOLO dentro de 9 km de la cámara)
        if (!isHangarView) {
            drawTrafficPlanes(dayFactor)
        }

        // 6. Aeronave y superficies móviles / Showroom de Hangar / Cabina 3D completa
        if (isHangarView && isMenuBackground) {
            drawHangarApron(renderState, dayFactor)
        }
        drawAircraft(renderState, if (isHangarView) max(dayFactor, 0.85f) else dayFactor, tier)
        // Humo suave de toque en aterrizaje cinemático (Plano 2)
        val cl = cinematicLanding
        if (cl != null && cl.touchdownSmokeActive && !isMenuBackground) {
            val puffProgress = (1f - (cl.smokeTimerSec / 1.8f)).coerceIn(0f, 1f)
            val puffAlpha = (1f - puffProgress) * 0.48f
            val puffScale = 1.1f + puffProgress * 5.2f
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDepthMask(false)
            Matrix.setIdentityM(modelMat, 0)
            Matrix.translateM(modelMat, 0, cl.smokeX, cl.smokeY + puffProgress * 1.4f, cl.smokeZ)
            Matrix.scaleM(modelMat, 0, puffScale, puffScale * 0.45f, puffScale)
            GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)
            GLES30.glUniform4f(litShader.uniform("uColor"), 0.88f, 0.89f, 0.91f, puffAlpha)
            GLES30.glUniform3f(litShader.uniform("uEmissive"), 0f, 0f, 0f)
            drawGpuMesh(sphereMesh)
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
        }
        val tkActive = cinematicTakeoff?.active == true
        if (cameraMode == CameraMode.COCKPIT && !isMenuBackground && (cl == null || !cl.active) && !tkActive) {
            drawCockpitInstruments(renderState, dayFactor)
        }

        // 7. Agua con Fresnel, olas y reflejo del cielo
        drawWater(dayFactor, stormFactor, fogR, fogG, fogB, tier.waterQuality)

        // 8. Estelas de puntas de ala y trayectoria 3D de repetición
        drawTrailsAndReplayPath(tier)

        // 9. Postproceso a pantalla completa (ACES, bloom contenido en Ultra, viñeta, lluvia, lens flare)
        drawPostProcess(dayFactor, tier.postMode)
    }

    private fun updateCamera(dt: Float) {
        val pos = renderState.position
        val q = renderState.orientation
        q.rotateToWorld(0f, 0f, -1f, tmpFwd)
        q.rotateToWorld(1f, 0f, 0f, tmpRight)
        q.rotateToWorld(0f, 1f, 0f, tmpUp)

        if (isMenuBackground) {
            if (isHangarView) {
                val baseDist = when (activeAircraftType) {
                    AircraftType.CESSNA -> 15.5f
                    AircraftType.SEAPLANE -> 17.5f
                    AircraftType.TURBOPROP -> 23.5f
                    AircraftType.JET -> 21.5f
                    AircraftType.FIGHTER -> 18.5f
                    AircraftType.STEALTH -> 20.5f
                }
                val sinceDragMs = System.currentTimeMillis() - hangarLastDragMs
                if (!isUserDraggingHangar && sinceDragMs > 2600L) {
                    hangarAutoYawRad += dt * 0.14f
                }
                val angle = orbitYawRad + hangarAutoYawRad
                val pitch = orbitPitchRad.coerceIn(0.10f, 0.55f)
                val cx = cos(pitch)
                // Desplazar ligeramente el objetivo para encuadrar el avión en el área despejada derecha
                val rightX = cos(angle)
                val rightZ = -sin(angle)
                val shift = baseDist * 0.24f
                val elevY = HangarShowroomFactory.HANGAR_ELEVATION_OFFSET_M + HangarShowroomFactory.PLATFORM_TOP_Y
                camPos.set(
                    pos.x + sin(angle) * cx * baseDist - rightX * shift,
                    pos.y + elevY + sin(pitch) * baseDist + 1.8f,
                    pos.z + cos(angle) * cx * baseDist - rightZ * shift
                )
                camTarget.set(pos.x - rightX * shift, pos.y + elevY + 0.85f, pos.z - rightZ * shift)
                camUp.set(0f, 1f, 0f)
                return
            }
            val angle = weather.simTimeSec * 0.22f
            val dist = 26f
            camPos.set(pos.x + sin(angle) * dist, pos.y + 8.5f, pos.z + cos(angle) * dist)
            camTarget.set(pos.x, pos.y + 1.2f, pos.z)
            camUp.set(0f, 1f, 0f)
            return
        }

        val activeTakeoff = cinematicTakeoff
        if (!isMenuBackground && activeTakeoff != null && activeTakeoff.active) {
            activeTakeoff.computeCameraPose(renderState, camPos, camTarget)
            camUp.set(0f, 1f, 0f)
            return
        }
        val activeCine = cinematicLanding
        if (!isMenuBackground && activeCine != null && activeCine.active) {
            activeCine.computeCameraPose(renderState, camPos, camTarget)
            camUp.set(0f, 1f, 0f)
            return
        }

        when (cameraMode) {
            CameraMode.CHASE -> {
                val dist = when (activeAircraftType) {
                    AircraftType.CESSNA -> 18f
                    AircraftType.SEAPLANE -> 20f
                    AircraftType.TURBOPROP -> 28f
                    AircraftType.JET -> 26f
                    AircraftType.FIGHTER -> 24f
                    AircraftType.STEALTH -> 25f
                }
                val height = when (activeAircraftType) {
                    AircraftType.CESSNA -> 5.2f
                    AircraftType.SEAPLANE -> 5.8f
                    AircraftType.TURBOPROP -> 7.6f
                    AircraftType.JET -> 7.2f
                    AircraftType.FIGHTER -> 6.4f
                    AircraftType.STEALTH -> 6.4f
                }
                val desiredX = pos.x - tmpFwd.x * dist + tmpUp.x * height
                val desiredY = max(2.5f, pos.y - tmpFwd.y * dist + tmpUp.y * height)
                val desiredZ = pos.z - tmpFwd.z * dist + tmpUp.z * height
                val smooth = if (forceSyncCamera) 1f else min(1f, dt * 8.5f)
                forceSyncCamera = false
                camPos.set(
                    camPos.x + (desiredX - camPos.x) * smooth,
                    camPos.y + (desiredY - camPos.y) * smooth,
                    camPos.z + (desiredZ - camPos.z) * smooth
                )
                if (camPos.lengthSq() < 1f) camPos.set(desiredX, desiredY, desiredZ)
                camTarget.set(pos.x + tmpFwd.x * 16f, pos.y + tmpFwd.y * 8f + 1.2f, pos.z + tmpFwd.z * 16f)
                camUp.set(0f, 1f, 0f)
            }
            CameraMode.COCKPIT -> {
                val spec = AircraftCatalog.byType(activeAircraftType)
                if (focusAnimProgress < 1f) {
                    val elapsedMs = (System.nanoTime() - focusAnimStartNs) * 1e-6f
                    focusAnimProgress = (elapsedMs / 300f).coerceIn(0f, 1f)
                }
                val t = focusAnimProgress
                val ease = if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f) * (-2f * t + 2f) * (-2f * t + 2f) / 2f

                val fromPose = cockpitZonePose(focusFromZone)
                val toPose = cockpitZonePose(focusToZone)

                val lx = lerp(fromPose[0], toPose[0], ease).coerceIn(-0.48f, 0.88f)
                val ly = lerp(fromPose[1], toPose[1], ease).coerceIn(-0.48f, 0.44f)
                val lz = lerp(fromPose[2], toPose[2], ease).coerceIn(-0.34f, 0.24f)
                val lookX = lerp(fromPose[3], toPose[3], ease)
                val lookY = lerp(fromPose[4], toPose[4], ease)
                val lookZ = lerp(fromPose[5], toPose[5], ease)

                q.rotateToWorld(spec.cockpitOffsetX + lx, spec.cockpitOffsetY + ly, spec.cockpitOffsetZ + lz, tmpVec)
                camPos.set(pos.x + tmpVec.x, pos.y + tmpVec.y, pos.z + tmpVec.z)
                q.rotateToWorld(spec.cockpitOffsetX + lookX, spec.cockpitOffsetY + lookY, spec.cockpitOffsetZ + lookZ, tmpVec)
                camTarget.set(pos.x + tmpVec.x, pos.y + tmpVec.y, pos.z + tmpVec.z)
                camUp.set(tmpUp)
            }
            CameraMode.ORBIT -> {
                val cx = cos(orbitPitchRad)
                val ox = sin(orbitYawRad) * cx * orbitDistM
                val oy = sin(orbitPitchRad) * orbitDistM
                val oz = cos(orbitYawRad) * cx * orbitDistM
                camPos.set(pos.x + ox, max(2f, pos.y + oy), pos.z + oz)
                camTarget.set(pos.x, pos.y + 0.6f, pos.z)
                camUp.set(0f, 1f, 0f)
            }
            CameraMode.TOWER -> {
                val af = WorldAirfields.nearestAirfield(pos.x, pos.z)
                camPos.set(af.towerX, af.elevationM + 27f, af.towerZ)
                camTarget.set(pos.x, pos.y, pos.z)
                camUp.set(0f, 1f, 0f)
            }
            CameraMode.CINEMATIC -> {
                val t = weather.simTimeSec * 0.35f
                val dist = 34f + sin(t * 0.7f) * 12f
                camPos.set(
                    pos.x + cos(t) * dist,
                    max(4f, pos.y + 9f + sin(t * 1.1f) * 6f),
                    pos.z + sin(t) * dist
                )
                camTarget.set(pos.x, pos.y + 0.5f, pos.z)
                camUp.set(0f, 1f, 0f)
            }
        }
    }

    private fun effectiveTier(): QualityLevel =
        if (qualityLevel == QualityLevel.AUTO) dynamicAutoTier else qualityLevel

    private fun targetAnisotropyFor(tier: QualityLevel): Float = when (tier) {
        QualityLevel.ULTRA -> 8f
        QualityLevel.HIGH, QualityLevel.AUTO -> 4f
        QualityLevel.MEDIUM -> 2f
        QualityLevel.LOW -> 1f
    }

    private fun bindSurfaceTexture(texId: Int, sx: Float = 1f, sz: Float = 1f) {
        if (texId != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            GLES30.glUniform1i(litShader.uniform("uSurfaceTex"), 2)
            GLES30.glUniform1f(litShader.uniform("uUseSurfaceTex"), 1f)
            GLES30.glUniform3f(litShader.uniform("uTexScale"), sx, 1f, sz)
        } else {
            GLES30.glUniform1f(litShader.uniform("uUseSurfaceTex"), 0f)
        }
    }

    private fun clearSurfaceTexture() {
        GLES30.glUniform1f(litShader.uniform("uUseSurfaceTex"), 0f)
        GLES30.glUniform3f(litShader.uniform("uTexScale"), 1f, 1f, 1f)
    }

    private fun renderShadowPass(shadowMode: Int) {
        val sx = renderState.position.x
        val sy = renderState.position.y
        val sz = renderState.position.z
        val model = aircraftModels[activeAircraftType] ?: return

        shadowShader.use()
        // Cascada cercana (aeronave + torre si está cerca)
        renderCascade(shadowFbo, sx, sy, sz, 90f, 140f, 360f, lightSpaceMat, model, sx, sy, sz)
        // Cascada lejana solo en Ultra (cobertura amplia de pista y torres)
        if (shadowMode >= 3) {
            renderCascade(shadowFboFar, sx, sy, sz, 280f, 260f, 700f, lightSpaceMatFar, model, sx, sy, sz)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun renderCascade(
        fbo: Int,
        cx: Float, cy: Float, cz: Float,
        orthoHalf: Float, lightDist: Float, farPlane: Float,
        outLightSpace: FloatArray,
        aircraftModel: GpuAircraft,
        ax: Float, ay: Float, az: Float
    ) {
        Matrix.orthoM(lightProjMat, 0, -orthoHalf, orthoHalf, -orthoHalf, orthoHalf, 10f, farPlane)
        Matrix.setLookAtM(
            lightViewMat, 0,
            cx + weather.sunDirX * lightDist,
            cy + weather.sunDirY * lightDist,
            cz + weather.sunDirZ * lightDist,
            cx, cy, cz,
            0f, 1f, 0f
        )
        Matrix.multiplyMM(outLightSpace, 0, lightProjMat, 0, lightViewMat, 0)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glViewport(0, 0, shadowSize, shadowSize)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)

        // Aeronave
        Matrix.setIdentityM(modelMat, 0)
        Matrix.translateM(modelMat, 0, ax, ay, az)
        renderState.orientation.toMatrix4(rotMat)
        Matrix.multiplyMM(modelMat, 0, modelMat, 0, rotMat, 0)
        Matrix.multiplyMM(lightMvpMat, 0, outLightSpace, 0, modelMat, 0)
        GLES30.glUniformMatrix4fv(shadowShader.uniform("uLightMVP"), 1, false, lightMvpMat, 0)
        drawGpuMesh(aircraftModel.fuselage)

        // Torres de control cercanas dentro del radio de la cascada
        val maxTowerDistSq = (orthoHalf + 60f) * (orthoHalf + 60f)
        for (af in WorldAirfields.all) {
            val dx = af.towerX - cx
            val dz = af.towerZ - cz
            if (dx * dx + dz * dz <= maxTowerDistSq) {
                Matrix.setIdentityM(modelMat, 0)
                Matrix.translateM(modelMat, 0, af.towerX, af.elevationM, af.towerZ)
                Matrix.rotateM(modelMat, 0, -af.headingDeg, 0f, 1f, 0f)
                Matrix.multiplyMM(lightMvpMat, 0, outLightSpace, 0, modelMat, 0)
                GLES30.glUniformMatrix4fv(shadowShader.uniform("uLightMVP"), 1, false, lightMvpMat, 0)
                drawGpuMesh(towerMesh)
            }
        }
    }

    private fun drawSimpleProjectedShadow(state: FlightState) {
        val groundY = WorldTerrainSampler.getHeight(state.position.x, state.position.z)
        val agl = max(0f, state.position.y - groundY)
        if (agl > 160f) return
        val fade = (1f - agl / 160f).coerceIn(0f, 1f)
        val radiusX = when (activeAircraftType) {
            AircraftType.CESSNA -> 5.8f
            AircraftType.SEAPLANE -> 6.4f
            AircraftType.TURBOPROP -> 9.2f
            AircraftType.JET -> 8.2f
            AircraftType.FIGHTER -> 6.8f
            AircraftType.STEALTH -> 7.2f
        } * (1f + agl * 0.008f)
        val radiusZ = radiusX * 1.15f

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        Matrix.setIdentityM(modelMat, 0)
        Matrix.translateM(modelMat, 0, state.position.x, groundY + 0.30f, state.position.z)
        Matrix.rotateM(modelMat, 0, -state.headingDeg, 0f, 1f, 0f)
        Matrix.scaleM(modelMat, 0, radiusX, 1f, radiusZ)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.02f, 0.03f, 0.04f, 0.36f * fade)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 1f)
        GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 0f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), 0f, 0f, 0f)
        drawGpuMesh(shadowBlobMesh)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawSky(stormFactor: Float, cloudQuality: Int) {
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glCullFace(GLES30.GL_FRONT)
        skyShader.use()
        GLES30.glUniformMatrix4fv(skyShader.uniform("uViewProjNoTrans"), 1, false, vpNoTransMat, 0)
        GLES30.glUniform3f(skyShader.uniform("uSunDir"), weather.sunDirX, weather.sunDirY, weather.sunDirZ)
        GLES30.glUniform1f(skyShader.uniform("uTime"), weather.simTimeSec)
        GLES30.glUniform1f(skyShader.uniform("uCloudCoverage"), weather.preset.cloudCoverage)
        GLES30.glUniform1f(skyShader.uniform("uStormFactor"), stormFactor)
        GLES30.glUniform1f(skyShader.uniform("uLightning"), weather.lightningFlash)
        GLES30.glUniform1f(skyShader.uniform("uCloudQuality"), cloudQuality.toFloat())
        drawGpuMesh(skyMesh)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glDepthFunc(GLES30.GL_LESS)
    }

    private fun prepareLitShader(
        dayFactor: Float,
        stormFactor: Float,
        fogR: Float,
        fogG: Float,
        fogB: Float,
        shadowMode: Int
    ) {
        litShader.use()
        GLES30.glUniformMatrix4fv(litShader.uniform("uViewProj"), 1, false, vpMat, 0)
        GLES30.glUniformMatrix4fv(litShader.uniform("uLightSpaceMatrix"), 1, false, lightSpaceMat, 0)
        GLES30.glUniformMatrix4fv(litShader.uniform("uLightSpaceMatrixFar"), 1, false, lightSpaceMatFar, 0)
        GLES30.glUniform3f(litShader.uniform("uSunDir"), weather.sunDirX, weather.sunDirY, weather.sunDirZ)
        GLES30.glUniform3f(litShader.uniform("uCamPos"), camPos.x, camPos.y, camPos.z)
        GLES30.glUniform3f(litShader.uniform("uFogColor"), fogR, fogG, fogB)
        GLES30.glUniform1f(litShader.uniform("uFogDensity"), weather.preset.fogDensity)
        GLES30.glUniform1f(litShader.uniform("uDayFactor"), dayFactor)
        GLES30.glUniform1f(litShader.uniform("uStormFactor"), stormFactor)
        GLES30.glUniform1f(litShader.uniform("uShadowMode"), shadowMode.toFloat())
        GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 0f)
        GLES30.glUniform1f(litShader.uniform("uHangarLightBoost"), 0f)
        GLES30.glUniform1f(litShader.uniform("uUseSurfaceTex"), 0f)
        GLES30.glUniform3f(litShader.uniform("uTexScale"), 1f, 1f, 1f)
        GLES30.glUniform1i(litShader.uniform("uShadowMap"), 0)
        GLES30.glUniform1i(litShader.uniform("uShadowMapFar"), 1)
        GLES30.glUniform1i(litShader.uniform("uSurfaceTex"), 2)
    }

    private fun drawAirfields(dayFactor: Float, halosEnabled: Boolean, tier: QualityLevel) {
        val lightsBoost = if (dayFactor < 0.55f || weather.preset.rainIntensity > 0.3f) 1.55f else 0.85f
        val fullAirport = tier != QualityLevel.LOW
        val isUltra = tier == QualityLevel.ULTRA
        val glassGlow = if (dayFactor < 0.55f) 0.42f else 0.06f

        for (af in WorldAirfields.all) {
            val y = af.elevationM + 0.14f
            // Asfalto principal con textura real (~14 m por repetición a lo largo de la pista)
            GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 6f)
            bindSurfaceTexture(textureLibrary.runwayAsphaltTex, af.widthM, af.lengthM)
            drawBox(af.centerX, y, af.centerZ, af.headingDeg, af.widthM, 0.25f, af.lengthM, 0.24f, 0.25f, 0.27f, 0.04f, 0.84f)

            // Aeropuerto completo a escala real en Medio, Alto y Ultra
            if (fullAirport) {
                val txOffset = af.widthM * 0.5f + 58f
                val twX = af.centerX + af.rightX * txOffset
                val twZ = af.centerZ + af.rightZ * txOffset
                // Calle de rodaje paralela (taxiway)
                bindSurfaceTexture(textureLibrary.runwayAsphaltTex, 18f, af.lengthM * 0.88f)
                drawBox(twX, y - 0.02f, twZ, af.headingDeg, 18f, 0.22f, af.lengthM * 0.88f, 0.26f, 0.27f, 0.29f, 0.04f, 0.86f)
                // 3 calles de conexión entre pista y taxiway
                bindSurfaceTexture(textureLibrary.runwayAsphaltTex, txOffset + 8f, 22f)
                for (frac in floatArrayOf(-0.36f, 0f, 0.36f)) {
                    val cx = af.centerX + af.forwardX * (af.lengthM * frac) + af.rightX * (txOffset * 0.5f)
                    val cz = af.centerZ + af.forwardZ * (af.lengthM * frac) + af.rightZ * (txOffset * 0.5f)
                    drawBox(cx, y - 0.03f, cz, af.headingDeg, txOffset + 8f, 0.21f, 22f, 0.26f, 0.27f, 0.29f, 0.04f, 0.86f)
                }

                // Plataforma civil (apron) frente a la terminal con concreto desgastado suave
                val apronX = af.terminalX - af.rightX * 48f
                val apronZ = af.terminalZ - af.rightZ * 48f
                GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 4f)
                bindSurfaceTexture(textureLibrary.hangarConcreteTex, 96f, 260f)
                drawBox(apronX, y - 0.04f, apronZ, af.headingDeg, 96f, 0.20f, 260f, 0.44f, 0.46f, 0.48f, 0.03f, 0.90f)
                clearSurfaceTexture()
                GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 0f)

                // Terminal principal a escala real (160 × 22 × 40 m) con fachada acristalada
                drawBox(af.terminalX, af.elevationM + 10.5f, af.terminalZ, af.headingDeg, 40f, 21f, 160f, 0.78f, 0.80f, 0.82f, 0.12f, 0.58f)
                drawBoxEmissive(
                    af.terminalX - af.rightX * 20.4f, af.elevationM + 10.5f, af.terminalZ - af.rightZ * 20.4f,
                    af.headingDeg, 1.2f, 13f, 146f,
                    0.20f, 0.34f, 0.46f,
                    0.55f * glassGlow, 0.48f * glassGlow, 0.30f * glassGlow
                )
                // Voladizo de techo de terminal
                drawBox(af.terminalX - af.rightX * 6f, af.elevationM + 21.8f, af.terminalZ - af.rightZ * 6f, af.headingDeg, 54f, 2.2f, 174f, 0.44f, 0.47f, 0.51f, 0.32f, 0.48f)

                // 3 puentes de abordaje (jetways) apuntando a la zona de estacionamiento civil
                for (jwOff in floatArrayOf(-46f, 0f, 46f)) {
                    val jx = af.terminalX - af.rightX * 32f + af.forwardX * jwOff
                    val jz = af.terminalZ - af.rightZ * 32f + af.forwardZ * jwOff
                    drawBox(jx, af.elevationM + 5.6f, jz, af.headingDeg, 26f, 3.8f, 4.4f, 0.84f, 0.85f, 0.87f, 0.25f, 0.55f)
                }

                // Estacionamiento exterior y centro comercial anexo pequeño
                val lotX = af.terminalX + af.rightX * 56f
                val lotZ = af.terminalZ + af.rightZ * 56f
                drawBox(lotX, y - 0.05f, lotZ, af.headingDeg, 64f, 0.16f, 180f, 0.15f, 0.16f, 0.18f, 0.02f, 0.92f)
                if (isUltra) {
                    for (ci in -3..3) {
                        val px = lotX + af.forwardX * (ci * 22f)
                        val pz = lotZ + af.forwardZ * (ci * 22f)
                        drawBox(px - af.rightX * 12f, af.elevationM + 1.0f, pz - af.rightZ * 12f, af.headingDeg, 4.2f, 1.8f, 2.2f, 0.72f, 0.26f, 0.22f, 0.3f, 0.4f)
                        drawBox(px + af.rightX * 12f, af.elevationM + 1.0f, pz + af.rightZ * 12f, af.headingDeg, 4.2f, 1.8f, 2.2f, 0.80f, 0.82f, 0.86f, 0.3f, 0.4f)
                    }
                }
                val mallX = af.terminalX + af.rightX * 116f
                val mallZ = af.terminalZ + af.rightZ * 116f
                drawBox(mallX, af.elevationM + 7.5f, mallZ, af.headingDeg, 36f, 15f, 84f, 0.74f, 0.71f, 0.66f, 0.10f, 0.72f)
                // Calle de acceso
                drawBox(mallX - af.rightX * 32f, y - 0.05f, mallZ - af.rightZ * 32f, af.headingDeg, 60f, 0.15f, 12f, 0.16f, 0.17f, 0.19f, 0.02f, 0.90f)

                // Plataforma y refugios militares separados (lado izquierdo opuesto a la terminal)
                val milX = af.militaryBayX()
                val milZ = af.militaryBayZ()
                drawBox(milX, y - 0.04f, milZ, af.headingDeg, 90f, 0.20f, 150f, 0.22f, 0.24f, 0.23f, 0.04f, 0.90f)
                drawBox(milX + af.rightX * 52f, y - 0.04f, milZ + af.rightZ * 52f, af.headingDeg, 56f, 0.19f, 18f, 0.20f, 0.21f, 0.21f, 0.04f, 0.90f)
                for (sh in floatArrayOf(-38f, 38f)) {
                    val sx = milX - af.rightX * 26f + af.forwardX * sh
                    val sz = milZ - af.rightZ * 26f + af.forwardZ * sh
                    drawBox(sx, af.elevationM + 5.0f, sz, af.headingDeg, 26f, 10f, 22f, 0.34f, 0.36f, 0.33f, 0.22f, 0.78f)
                }
            }

            clearSurfaceTexture()
            GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 0f)

            // Marcas blancas nítidas con GL_POLYGON_OFFSET_FILL para evitar parpadeo sobre el asfalto
            GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
            GLES30.glPolygonOffset(-2.0f, -2.0f)

            // Eje central discontinuo blanco
            val dashCount = 14
            val spacing = af.lengthM / (dashCount + 2)
            for (i in -dashCount / 2..dashCount / 2) {
                val dist = i * spacing
                val dx = af.centerX + af.forwardX * dist
                val dz = af.centerZ + af.forwardZ * dist
                drawBox(dx, y + 0.15f, dz, af.headingDeg, 1.3f, 0.06f, 34f, 0.92f, 0.94f, 0.96f, 0f, 0.7f)
            }

            // Marcas de umbral en ambos extremos
            for (dir in floatArrayOf(-1f, 1f)) {
                val ex = af.centerX + af.forwardX * (af.lengthM * 0.45f * dir)
                val ez = af.centerZ + af.forwardZ * (af.lengthM * 0.45f * dir)
                for (stripe in -2..2) {
                    val sx = ex + af.rightX * (stripe * 6.5f)
                    val sz = ez + af.rightZ * (stripe * 6.5f)
                    drawBox(sx, y + 0.15f, sz, af.headingDeg, 2.8f, 0.06f, 28f, 0.94f, 0.95f, 0.97f, 0f, 0.7f)
                }

                // Luces de aproximación (ALS)
                for (k in 1..4) {
                    val lx = ex + af.forwardX * (k * 90f * dir)
                    val lz = ez + af.forwardZ * (k * 90f * dir)
                    val size = if (halosEnabled) 1.9f else 1.5f
                    drawBoxEmissive(lx, y + 0.6f, lz, af.headingDeg, size, 1.0f, size, 1.0f, 0.96f, 0.85f, 1.3f * lightsBoost, 0.95f * lightsBoost, 0.55f * lightsBoost)
                }
            }
            GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)

            // Luces de borde de pista
            for (i in -6..6) {
                val d = i * (af.lengthM / 13f)
                for (side in floatArrayOf(-1f, 1f)) {
                    val lx = af.centerX + af.forwardX * d + af.rightX * (af.widthM * 0.54f * side)
                    val lz = af.centerZ + af.forwardZ * d + af.rightZ * (af.widthM * 0.54f * side)
                    drawBoxEmissive(lx, y + 0.5f, lz, af.headingDeg, 1.15f, 0.9f, 1.15f, 0.95f, 0.95f, 0.95f, 0.9f * lightsBoost, 0.95f * lightsBoost, 1.0f * lightsBoost)
                }
            }

            // Luces PAPI (4 unidades en lateral izquierdo de la cabecera Sur)
            val papiBaseX = af.centerX - af.forwardX * (af.lengthM * 0.34f) - af.rightX * (af.widthM * 0.72f)
            val papiBaseZ = af.centerZ - af.forwardZ * (af.lengthM * 0.34f) - af.rightZ * (af.widthM * 0.72f)
            val glideSlopeDeg = computeGlideSlopeDeg(af)
            for (i in 0 until 4) {
                val threshold = 2.5f + i * 0.35f
                val isWhite = glideSlopeDeg > threshold
                val px = papiBaseX - af.rightX * (i * 6.5f)
                val pz = papiBaseZ - af.rightZ * (i * 6.5f)
                if (isWhite) {
                    drawBoxEmissive(px, y + 0.8f, pz, af.headingDeg, 2.2f, 1.2f, 2.2f, 1f, 1f, 1f, 1.5f, 1.5f, 1.4f)
                } else {
                    drawBoxEmissive(px, y + 0.8f, pz, af.headingDeg, 2.2f, 1.2f, 2.2f, 1f, 0.2f, 0.2f, 1.6f, 0.18f, 0.14f)
                }
            }

            // Torre de control
            Matrix.setIdentityM(modelMat, 0)
            Matrix.translateM(modelMat, 0, af.towerX, af.elevationM, af.towerZ)
            Matrix.rotateM(modelMat, 0, -af.headingDeg, 0f, 1f, 0f)
            GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)
            GLES30.glUniform4f(litShader.uniform("uColor"), 0.82f, 0.84f, 0.86f, 1f)
            GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.15f)
            GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.65f)
            GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 0f)
            GLES30.glUniform3f(litShader.uniform("uEmissive"), 0f, 0f, 0f)
            drawGpuMesh(towerMesh)

            // Cristales iluminados de la torre
            val glow = if (dayFactor < 0.5f) 0.85f else 0.12f
            GLES30.glUniform4f(litShader.uniform("uColor"), 0.18f, 0.36f, 0.52f, 1f)
            GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.85f)
            GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.14f)
            GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 2f)
            GLES30.glUniform3f(litShader.uniform("uEmissive"), 0.35f * glow, 0.65f * glow, 0.85f * glow)
            drawGpuMesh(towerGlassMesh)

            // Baliza giratoria verde/blanca en la cima de la torre
            val pulse = if (sin(weather.simTimeSec * 4.0f) > 0.2f) 1.55f else 0.1f
            drawSphereEmissive(af.towerX, af.elevationM + 36.8f, af.towerZ, 0.72f, 0.2f, 1f, 0.65f, 0.2f * pulse, 1.05f * pulse, 0.55f * pulse)

            // Manga de viento animada junto a la pista
            val sockX = af.centerX - af.rightX * (af.widthM * 0.78f + 16f)
            val sockZ = af.centerZ - af.rightZ * (af.widthM * 0.78f + 16f)
            val sockY = af.elevationM
            drawBox(sockX, sockY + 4.2f, sockZ, 0f, 0.28f, 8.4f, 0.28f, 0.78f, 0.80f, 0.83f, 0.3f, 0.5f)
            val windYaw = Math.toDegrees(atan2(weather.currentWindX.toDouble(), weather.currentWindZ.toDouble())).toFloat()
            val windFlutter = sin(weather.simTimeSec * 5.2f) * 6f
            Matrix.setIdentityM(modelMat, 0)
            Matrix.translateM(modelMat, 0, sockX, sockY + 8.1f, sockZ)
            Matrix.rotateM(modelMat, 0, windYaw + windFlutter, 0f, 1f, 0f)
            GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)
            GLES30.glUniform4f(litShader.uniform("uColor"), 0.86f, 0.42f, 0.18f, 1f)
            GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.0f)
            GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.85f)
            GLES30.glUniform3f(litShader.uniform("uEmissive"), 0f, 0f, 0f)
            drawGpuMesh(windsockMesh)
        }
    }

    private fun drawLandmarks(dayFactor: Float, tier: QualityLevel) {
        val maxDistSq = 9500f * 9500f
        val beaconPulse = if (sin(weather.simTimeSec * 2.2f) > 0.35f) 1.55f else 0.15f
        val bladeAngle = (weather.simTimeSec * 38f) % 360f
        for (lm in WorldAirfields.landmarks) {
            // La terminal real-scale se dibuja en drawAirfields para Medio, Alto y Ultra
            if (lm.kind == LandmarkKind.TERMINAL && tier != QualityLevel.LOW) continue
            val dx = lm.x - camPos.x
            val dz = lm.z - camPos.z
            if (dx * dx + dz * dz > maxDistSq) continue
            val y = if (lm.kind == LandmarkKind.BRIDGE) {
                WorldTerrainSampler.SEA_LEVEL
            } else {
                WorldTerrainSampler.getSafeSurfaceHeight(lm.x, lm.z)
            }
            Matrix.setIdentityM(modelMat, 0)
            Matrix.translateM(modelMat, 0, lm.x, y, lm.z)
            Matrix.rotateM(modelMat, 0, -lm.yawDeg, 0f, 1f, 0f)
            if (lm.scale != 1f) {
                Matrix.scaleM(modelMat, 0, lm.scale, lm.scale, lm.scale)
            }
            GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)
            GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 0f)
            GLES30.glUniform3f(litShader.uniform("uEmissive"), 0f, 0f, 0f)

            when (lm.kind) {
                LandmarkKind.HANGAR -> {
                    GLES30.glUniform4f(litShader.uniform("uColor"), 0.52f, 0.56f, 0.62f, 1f)
                    GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.35f)
                    GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.58f)
                    GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 5f)
                    bindSurfaceTexture(textureLibrary.hangarWallsTex, 1f, 1f)
                    drawGpuMesh(hangarMesh)
                    clearSurfaceTexture()
                    GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 0f)
                }
                LandmarkKind.TERMINAL -> {
                    GLES30.glUniform4f(litShader.uniform("uColor"), 0.78f, 0.80f, 0.83f, 1f)
                    GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.2f)
                    GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.6f)
                    val g = if (dayFactor < 0.55f) 0.28f else 0f
                    GLES30.glUniform3f(litShader.uniform("uEmissive"), 0.45f * g, 0.38f * g, 0.24f * g)
                    drawGpuMesh(terminalMesh)
                }
                LandmarkKind.HOUSE -> {
                    GLES30.glUniform4f(litShader.uniform("uColor"), 0.72f, 0.67f, 0.60f, 1f)
                    GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.05f)
                    GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.82f)
                    drawGpuMesh(houseMesh)
                }
                LandmarkKind.LIGHTHOUSE -> {
                    GLES30.glUniform4f(litShader.uniform("uColor"), 0.88f, 0.86f, 0.84f, 1f)
                    GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.1f)
                    GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.68f)
                    drawGpuMesh(lighthouseMesh)
                    drawSphereEmissive(lm.x, y + 30.2f * lm.scale, lm.z, 1.5f * lm.scale, 1f, 0.88f, 0.60f, 1.35f * beaconPulse, 1.05f * beaconPulse, 0.45f * beaconPulse)
                }
                LandmarkKind.WINDMILL -> {
                    GLES30.glUniform4f(litShader.uniform("uColor"), 0.86f, 0.88f, 0.90f, 1f)
                    GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.25f)
                    GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.45f)
                    drawGpuMesh(windmillTowerMesh)
                    Matrix.translateM(partMat, 0, modelMat, 0, 0f, 46.5f, 3.2f)
                    Matrix.rotateM(partMat, 0, bladeAngle + (lm.x * 0.1f), 0f, 0f, 1f)
                    GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
                    drawGpuMesh(windmillBladesMesh)
                }
                LandmarkKind.BRIDGE -> {
                    GLES30.glUniform4f(litShader.uniform("uColor"), 0.62f, 0.64f, 0.66f, 1f)
                    GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.22f)
                    GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.72f)
                    drawGpuMesh(bridgeMesh)
                }
            }
        }
    }

    private fun drawCombatEntities() {
        val cs = combatSystem ?: return
        GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 0f)
        // Blancos
        for (i in cs.targets.indices) {
            val t = cs.targets[i]
            if (!t.active) continue
            val isLocked = t.id == cs.lockedTargetId
            Matrix.setIdentityM(modelMat, 0)
            Matrix.translateM(modelMat, 0, t.x, t.y, t.z)
            if (t.kind == TargetKind.DRONE) {
                val yawDeg = Math.toDegrees((-t.phaseRad).toDouble()).toFloat()
                Matrix.rotateM(modelMat, 0, yawDeg, 0f, 1f, 0f)
            }
            GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)
            when (t.kind) {
                TargetKind.DRONE -> {
                    GLES30.glUniform4f(litShader.uniform("uColor"), 0.34f, 0.39f, 0.45f, 1f)
                    GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.68f)
                    GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.32f)
                    GLES30.glUniform3f(litShader.uniform("uEmissive"), if (isLocked) 0.55f else 0.15f, if (isLocked) 0.18f else 0.05f, 0.05f)
                    drawGpuMesh(droneMesh)
                }
                TargetKind.BALLOON -> {
                    GLES30.glUniform4f(litShader.uniform("uColor"), 0.78f, 0.46f, 0.24f, 1f)
                    GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.05f)
                    GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.78f)
                    GLES30.glUniform3f(litShader.uniform("uEmissive"), if (isLocked) 0.45f else 0.08f, if (isLocked) 0.22f else 0.04f, 0.02f)
                    drawGpuMesh(balloonMesh)
                }
                TargetKind.GROUND -> {
                    GLES30.glUniform4f(litShader.uniform("uColor"), 0.52f, 0.54f, 0.56f, 1f)
                    GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.3f)
                    GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.6f)
                    GLES30.glUniform3f(litShader.uniform("uEmissive"), 0.55f, 0.32f, 0.10f)
                    drawGpuMesh(groundTargetMesh)
                }
            }
        }
        // Trazadoras sutiles de cañón
        for (i in cs.tracers.indices) {
            val b = cs.tracers[i]
            if (!b.active) continue
            val yaw = Math.toDegrees(atan2(-b.vx.toDouble(), -b.vz.toDouble())).toFloat()
            drawBoxEmissive(b.x, b.y, b.z, yaw, 0.28f, 0.28f, 6.5f, 1f, 0.88f, 0.65f, 1.35f, 0.95f, 0.45f)
        }
        // Misiles guiados ligeros
        for (i in cs.missiles.indices) {
            val m = cs.missiles[i]
            if (!m.active) continue
            val speed = max(1f, sqrt(m.vx * m.vx + m.vy * m.vy + m.vz * m.vz))
            val yaw = Math.toDegrees(atan2(-m.vx.toDouble(), -m.vz.toDouble())).toFloat()
            val pitch = Math.toDegrees(kotlin.math.asin((m.vy / speed).coerceIn(-1f, 1f).toDouble())).toFloat()
            Matrix.setIdentityM(modelMat, 0)
            Matrix.translateM(modelMat, 0, m.x, m.y, m.z)
            Matrix.rotateM(modelMat, 0, yaw, 0f, 1f, 0f)
            Matrix.rotateM(modelMat, 0, pitch, 1f, 0f, 0f)
            GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)
            GLES30.glUniform4f(litShader.uniform("uColor"), 0.85f, 0.87f, 0.90f, 1f)
            GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.55f)
            GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.35f)
            GLES30.glUniform3f(litShader.uniform("uEmissive"), 0.65f, 0.38f, 0.14f)
            drawGpuMesh(missileMesh)
        }
    }

    /** Pose local relativa a cockpitOffset para cada zona de acercamiento (300 ms). */
    private fun cockpitZonePose(zone: CockpitFocusZone): FloatArray = when (zone) {
        CockpitFocusZone.PILOT -> floatArrayOf(0.02f, 0.06f, 0.14f, 0.16f, -0.20f, -1.55f)
        CockpitFocusZone.INSTRUMENTS -> floatArrayOf(-0.04f, -0.14f, -0.24f, -0.02f, -0.26f, -0.78f)
        CockpitFocusZone.ENGINE -> floatArrayOf(0.48f, -0.18f, -0.26f, 0.56f, -0.30f, -0.78f)
        CockpitFocusZone.RADIO -> floatArrayOf(0.48f, -0.36f, -0.26f, 0.56f, -0.46f, -0.78f)
        CockpitFocusZone.OVERHEAD -> floatArrayOf(0.16f, 0.08f, 0.08f, 0.18f, 0.50f, -0.26f)
    }

    /** Showroom 3D completo de Hangar (piso concreto, plataforma 72 seg, cerchas, luces, utilería). */
    private fun drawHangarApron(state: FlightState, dayFactor: Float) {
        val groundY = WorldTerrainSampler.getSafeSurfaceHeight(state.position.x, state.position.z) +
            HangarShowroomFactory.HANGAR_ELEVATION_OFFSET_M
        val glow = if (dayFactor < 0.55f) 0.72f else 0.36f
        val platScale = when (activeAircraftType) {
            AircraftType.TURBOPROP, AircraftType.JET -> 1.18f
            AircraftType.STEALTH, AircraftType.FIGHTER -> 1.02f
            else -> 0.90f
        }

        // Activar iluminación cenital cálida de showroom SOLO para el Hangar + aeronave en exhibición
        GLES30.glUniform1f(litShader.uniform("uHangarLightBoost"), 1.0f)

        // Base mundial elevada (+1.20 m sobre terreno) alineada con el eje de la aeronave en exhibición
        Matrix.setIdentityM(modelMat, 0)
        Matrix.translateM(modelMat, 0, state.position.x, groundY + HangarShowroomFactory.FLOOR_Y, state.position.z)
        Matrix.rotateM(modelMat, 0, -state.headingDeg, 0f, 1f, 0f)

        // 1. Losa de concreto en y = 0.000f (hangar_concrete.jpg como mapa de desgaste sobre base clara)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.56f, 0.59f, 0.62f, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.05f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.80f)
        GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 4f)
        bindSurfaceTexture(textureLibrary.hangarConcreteTex, 1f, 1f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), 0f, 0f, 0f)
        drawGpuMesh(hangarShowroom.concreteFloor)

        // 2. Paredes acanaladas cerradas, hastiales y techo (hangar_walls.jpg con tinte gris azulado suave)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.44f, 0.48f, 0.54f, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.22f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.64f)
        GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 5f)
        bindSurfaceTexture(textureLibrary.hangarWallsTex, 1f, 1f)
        drawGpuMesh(hangarShowroom.wallsAndDoor)

        // 3. Cerchas metálicas del techo y riel superior
        clearSurfaceTexture()
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.36f, 0.40f, 0.45f, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.65f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.44f)
        GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 0f)
        drawGpuMesh(hangarShowroom.steelTrusses)

        // 4. Campanas de lámparas colgantes + tubos emisivos cálidos
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.20f, 0.22f, 0.26f, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.55f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.40f)
        drawGpuMesh(hangarShowroom.lampFixtures)

        GLES30.glUniform4f(litShader.uniform("uColor"), 1.0f, 0.95f, 0.85f, 1f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), 1.35f, 1.24f, 1.02f)
        drawGpuMesh(hangarShowroom.lampBulbs)

        // 5. Utilería de taller lateral agrupada (bancos, tambores, carrito GPU, escalera)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.25f, 0.29f, 0.34f, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.35f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.55f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), 0f, 0f, 0f)
        drawGpuMesh(hangarShowroom.propsBody)

        // Acentos amarillos mate (8 conos + tapa carrito)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.84f, 0.52f, 0.16f, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.18f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.52f)
        drawGpuMesh(hangarShowroom.propsAccent)

        // Rojo mate industrial (caja de herramientas, extintores y tambores de aceite)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.66f, 0.19f, 0.18f, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.22f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.50f)
        drawGpuMesh(hangarShowroom.propsRed)

        // 6. Plataforma circular giratoria mate (base concreta clara-pizarra + mapa de desgaste)
        Matrix.setIdentityM(partMat, 0)
        Matrix.translateM(partMat, 0, state.position.x, groundY, state.position.z)
        Matrix.scaleM(partMat, 0, platScale, 1f, platScale)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.46f, 0.49f, 0.54f, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.14f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.60f)
        GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 4f)
        bindSurfaceTexture(textureLibrary.hangarConcreteTex, platScale, platScale)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), 0f, 0f, 0f)
        drawGpuMesh(hangarPlatformMesh)
        clearSurfaceTexture()
        GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 0f)

        // 7. Marcas de fosa amarillas/negras y anillo de plataforma (localY = 0.065f, polygonOffset -2,-2, depthMask=false)
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(-2.0f, -2.0f)
        GLES30.glDepthMask(false)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.82f, 0.64f, 0.20f, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.05f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.72f)
        drawGpuMesh(hangarShowroom.floorMarkings)

        GLES30.glUniform4f(litShader.uniform("uColor"), 0.09f, 0.10f, 0.12f, 1f)
        drawGpuMesh(hangarShowroom.pitBlackStripes)

        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.36f, 0.60f, 0.85f, 1f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), 0.24f * glow, 0.45f * glow, 0.72f * glow)
        drawGpuMesh(hangarGlowRingMesh)

        // 8. Sombra suave bajo la aeronave (y = 0.050f, mezcla alfa multiplicativa, depthMask=false)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        Matrix.setIdentityM(partMat, 0)
        Matrix.translateM(partMat, 0, state.position.x, groundY + HangarShowroomFactory.SHADOW_BLOB_Y, state.position.z)
        Matrix.rotateM(partMat, 0, -state.headingDeg, 0f, 1f, 0f)
        Matrix.scaleM(partMat, 0, 5.8f * platScale, 1f, 6.4f * platScale)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.02f, 0.03f, 0.05f, 0.44f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), 0f, 0f, 0f)
        drawGpuMesh(shadowBlobMesh)
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)

        // 9. Conos volumétricos translúcidos suaves bajo las 6 lámparas colgantes
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
        GLES30.glUniform4f(litShader.uniform("uColor"), 1.0f, 0.94f, 0.82f, 0.042f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), 0.055f, 0.050f, 0.040f)
        for (lp in HangarShowroomFactory.lampPositions) {
            Matrix.translateM(partMat, 0, modelMat, 0, lp[0], lp[1] - 0.16f, lp[2])
            GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
            drawGpuMesh(hangarShowroom.lampCones)
        }
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    /** Renderiza aviones IA en vivo con malla LOD simple (<= 1,500 tris) SOLO dentro de 9 km. */
    private fun drawTrafficPlanes(dayFactor: Float) {
        val traffic = airTraffic ?: return
        traffic.updateVisibility(camPos.x, camPos.z)
        val lightBoost = if (dayFactor < 0.55f) 1.5f else 0.8f
        GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 1f)
        for (i in traffic.planes.indices) {
            val p = traffic.planes[i]
            if (!p.visible3D) continue
            val model = aircraftModels[p.aircraftType] ?: continue
            Matrix.setIdentityM(modelMat, 0)
            Matrix.translateM(modelMat, 0, p.x, p.y, p.z)
            Matrix.rotateM(modelMat, 0, -p.headingDeg, 0f, 1f, 0f)
            GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)
            GLES30.glUniform4f(litShader.uniform("uColor"), 0.82f, 0.86f, 0.90f, 1f)
            GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.42f)
            GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.36f)
            GLES30.glUniform3f(litShader.uniform("uEmissive"), 0f, 0f, 0f)
            drawGpuMesh(model.trafficLod)

            val span = AircraftCatalog.byType(p.aircraftType).wingtipSpanHalfM
            drawNavLightWithHalo(-span, 0.22f, 0.2f, 1.3f * lightBoost, 0.1f, 0.1f, false)
            drawNavLightWithHalo(span, 0.22f, 0.2f, 0.12f, 1.25f * lightBoost, 0.35f, false)
        }
        GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 0f)
    }

    private fun updateCombatMarkersSnapshot() {
        val cs = combatSystem ?: return
        markerFrameCounter++
        if (markerFrameCounter % 2 != 0) return
        val list = ArrayList<CombatTargetMarker>(cs.targets.size)
        for (i in cs.targets.indices) {
            val t = cs.targets[i]
            if (!t.active) continue
            projTmpVec[0] = t.x; projTmpVec[1] = t.y; projTmpVec[2] = t.z; projTmpVec[3] = 1f
            Matrix.multiplyMV(projTmpVec, 0, vpMat, 0, projTmpVec, 0)
            val w = projTmpVec[3]
            val inFront = w > 0.5f
            val sx = if (inFront) (projTmpVec[0] / w) * 0.5f + 0.5f else 0.5f
            val sy = if (inFront) 1f - ((projTmpVec[1] / w) * 0.5f + 0.5f) else 0.5f
            val dx = t.x - renderState.position.x
            val dy = t.y - renderState.position.y
            val dz = t.z - renderState.position.z
            val dist = sqrt(dx * dx + dy * dy + dz * dz)
            if (inFront && sx in -0.05f..1.05f && sy in -0.05f..1.05f) {
                list.add(
                    CombatTargetMarker(
                        id = t.id,
                        label = t.kind.label,
                        kindName = t.kind.name,
                        screenX = sx,
                        screenY = sy,
                        distanceM = dist,
                        isLocked = t.id == cs.lockedTargetId,
                        inFront = true
                    )
                )
            }
        }
        latestCombatMarkers = list
    }

    private fun computeGlideSlopeDeg(af: Airfield): Float {
        val tdX = af.centerX - af.forwardX * (af.lengthM * 0.34f)
        val tdZ = af.centerZ - af.forwardZ * (af.lengthM * 0.34f)
        val dx = renderState.position.x - tdX
        val dz = renderState.position.z - tdZ
        val horiz = max(10f, kotlin.math.sqrt(dx * dx + dz * dz))
        val alt = max(0f, renderState.position.y - af.elevationM)
        return Math.toDegrees(kotlin.math.atan2(alt.toDouble(), horiz.toDouble())).toFloat()
    }

    private fun drawRaceRings() {
        for (ring in WorldAirfields.raceRings) {
            if (ring.index < currentRingIndex) continue
            val isNext = ring.index == currentRingIndex
            Matrix.setIdentityM(modelMat, 0)
            Matrix.translateM(modelMat, 0, ring.x, ring.y, ring.z)
            Matrix.rotateM(modelMat, 0, Math.toDegrees(ring.yawRad.toDouble()).toFloat(), 0f, 1f, 0f)
            Matrix.scaleM(modelMat, 0, ring.radiusM, ring.radiusM, ring.radiusM * 0.55f)
            GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)
            if (isNext) {
                GLES30.glUniform4f(litShader.uniform("uColor"), 0.22f, 0.85f, 0.62f, 1f)
                GLES30.glUniform3f(litShader.uniform("uEmissive"), 0.18f, 0.95f, 0.58f)
            } else {
                GLES30.glUniform4f(litShader.uniform("uColor"), 0.22f, 0.74f, 0.97f, 1f)
                GLES30.glUniform3f(litShader.uniform("uEmissive"), 0.08f, 0.35f, 0.55f)
            }
            GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.3f)
            GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.25f)
            drawGpuMesh(raceRingMesh)
        }
    }

    private fun drawAircraft(state: FlightState, dayFactor: Float, tier: QualityLevel) {
        val cineActive = (cinematicTakeoff?.active == true) || (cinematicLanding?.active == true)
        if (cameraMode == CameraMode.COCKPIT && !isMenuBackground && !cineActive) return
        val model = activeAircraftModel(tier) ?: return
        Matrix.setIdentityM(modelMat, 0)
        val hangarLiftY = if (isHangarView && isMenuBackground) {
            HangarShowroomFactory.HANGAR_ELEVATION_OFFSET_M + HangarShowroomFactory.PLATFORM_TOP_Y
        } else 0f
        Matrix.translateM(modelMat, 0, state.position.x, state.position.y + hangarLiftY, state.position.z)
        state.orientation.toMatrix4(rotMat)
        Matrix.multiplyMM(modelMat, 0, modelMat, 0, rotMat, 0)

        // Color y material PBR GGX por aeronave (aluminio satinado con líneas de panel)
        val (r, g, b, metal, rough) = when (activeAircraftType) {
            AircraftType.CESSNA -> floatArrayOf(0.91f, 0.93f, 0.95f, 0.28f, 0.34f)
            AircraftType.SEAPLANE -> floatArrayOf(0.86f, 0.89f, 0.91f, 0.32f, 0.36f)
            AircraftType.TURBOPROP -> floatArrayOf(0.88f, 0.90f, 0.93f, 0.45f, 0.28f)
            AircraftType.JET -> floatArrayOf(0.84f, 0.88f, 0.93f, 0.62f, 0.22f)
            AircraftType.FIGHTER -> floatArrayOf(0.30f, 0.36f, 0.43f, 0.74f, 0.30f)
            AircraftType.STEALTH -> floatArrayOf(0.20f, 0.23f, 0.27f, 0.52f, 0.42f)
        }

        // Fuselaje (uMaterialKind = 1 -> líneas de panel + micro-grano metálico en Medio/Alto/Ultra)
        val useMetalDetail = tier != QualityLevel.LOW
        if (useMetalDetail) {
            bindSurfaceTexture(textureLibrary.aircraftMetalTex, 1f, 1f)
        } else {
            clearSurfaceTexture()
        }
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), r, g, b, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), metal)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), rough)
        GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 1f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), 0f, 0f, 0f)
        if (cameraMode != CameraMode.COCKPIT || isMenuBackground || cineActive) {
            drawGpuMesh(model.fuselage)
            // Franjas de pintura (livery) Material You azul aviación
            if (model.livery != null) {
                val (lr, lg, lb) = when (activeAircraftType) {
                    AircraftType.FIGHTER -> floatArrayOf(0.55f, 0.22f, 0.18f)
                    AircraftType.SEAPLANE -> floatArrayOf(0.16f, 0.44f, 0.66f)
                    AircraftType.TURBOPROP -> floatArrayOf(0.19f, 0.40f, 0.68f)
                    else -> floatArrayOf(0.20f, 0.46f, 0.76f)
                }
                GLES30.glUniform4f(litShader.uniform("uColor"), lr, lg, lb, 1f)
                GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.25f)
                GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.30f)
                drawGpuMesh(model.livery)
            }
            // Cabina de cristal reflectante (uMaterialKind = 2)
            clearSurfaceTexture()
            GLES30.glUniform4f(litShader.uniform("uColor"), 0.08f, 0.16f, 0.26f, 0.92f)
            GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.92f)
            GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.08f)
            GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 2f)
            drawGpuMesh(model.canopy)
        }

        // Tren de aterrizaje con compresión sutil de amortiguador en tierra
        clearSurfaceTexture()
        if (state.gearPosition > 0.08f && !state.gearCollapsed) {
            val shock = if (state.onGround) (0.04f + (-state.verticalSpeedMs * 0.015f).coerceIn(0f, 0.08f)) else 0f
            Matrix.translateM(partMat, 0, modelMat, 0, 0f, (1f - state.gearPosition) * 0.9f + shock, 0f)
            GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
            GLES30.glUniform4f(litShader.uniform("uColor"), 0.14f, 0.15f, 0.17f, 1f)
            GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.05f)
            GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.85f)
            GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 3f)
            drawGpuMesh(model.gear)
        }

        // Superficies móviles (líneas de panel + micro-grano metálico sutil uMaterialKind = 1)
        val meta = model.meta
        if (useMetalDetail) {
            bindSurfaceTexture(textureLibrary.aircraftMetalTex, 1f, 1f)
        }
        GLES30.glUniform1f(litShader.uniform("uMetallic"), metal)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), rough)
        GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 1f)
        drawControlSurface(model.leftAileron, 0f, meta.aileronPivotY, meta.aileronPivotZ, state.aileron * 24f, 1f, 0f, 0f, r, g, b)
        drawControlSurface(model.rightAileron, 0f, meta.aileronPivotY, meta.aileronPivotZ, -state.aileron * 24f, 1f, 0f, 0f, r, g, b)
        drawControlSurface(model.leftFlap, 0f, meta.flapPivotY, meta.flapPivotZ, state.flaps * 36f, 1f, 0f, 0f, 0.80f, 0.44f, 0.20f)
        drawControlSurface(model.rightFlap, 0f, meta.flapPivotY, meta.flapPivotZ, state.flaps * 36f, 1f, 0f, 0f, 0.80f, 0.44f, 0.20f)
        drawControlSurface(model.elevator, 0f, meta.elevatorPivotY, meta.elevatorPivotZ, state.elevator * 24f, 1f, 0f, 0f, r, g, b)
        drawControlSurface(model.rudder, 0f, meta.rudderPivotY, meta.rudderPivotZ, -state.rudder * 26f, 0f, 1f, 0f, 0.24f, 0.48f, 0.74f)

        // Hélice simple (Cessna/Hidroavión) o doble (Turbohélice AT-42) + disco blur translúcido a altas RPM
        clearSurfaceTexture()
        GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 0f)
        if (model.prop != null) {
            val deg = Math.toDegrees(state.propAngleRad.toDouble()).toFloat()
            val blurAlpha = ((state.rpmNorm - 0.38f) / 0.55f).coerceIn(0f, 0.42f)
            val offsetsX = if (meta.propOffsetX > 0.01f) floatArrayOf(-meta.propOffsetX, meta.propOffsetX) else floatArrayOf(0f)

            GLES30.glUniform4f(litShader.uniform("uColor"), 0.14f, 0.15f, 0.17f, 1f)
            GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.65f)
            GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.24f)
            for (side in offsetsX) {
                Matrix.translateM(partMat, 0, modelMat, 0, side, meta.propOffsetY, meta.propOffsetZ)
                Matrix.rotateM(partMat, 0, if (side < 0f) deg else -deg, 0f, 0f, 1f)
                GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
                drawGpuMesh(model.prop)
            }

            if (blurAlpha > 0.02f) {
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                GLES30.glDepthMask(false)
                GLES30.glUniform4f(litShader.uniform("uColor"), 0.22f, 0.26f, 0.30f, blurAlpha)
                GLES30.glUniform3f(litShader.uniform("uEmissive"), 0.05f, 0.06f, 0.08f)
                for (side in offsetsX) {
                    Matrix.translateM(partMat, 0, modelMat, 0, side, meta.propOffsetY, meta.propOffsetZ)
                    Matrix.scaleM(partMat, 0, meta.propRadius, meta.propRadius, 1f)
                    GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
                    drawGpuMesh(propBlurDiscMesh)
                }
                GLES30.glDepthMask(true)
                GLES30.glDisable(GLES30.GL_BLEND)
            }
        }

        // Llama de postcombustión simple (VX-29) o doble (SF-57 furtivo)
        if (model.afterburner != null && state.afterburner > 0.08f) {
            val abScale = 0.5f + state.afterburner * 1.15f + sin(weather.simTimeSec * 45f) * 0.09f
            val boost = if (tier.postMode >= 1) 1.55f else 1.0f
            val offsets = if (meta.afterburnerOffsetX > 0.01f) {
                floatArrayOf(-meta.afterburnerOffsetX, meta.afterburnerOffsetX)
            } else floatArrayOf(0f)

            for (ox in offsets) {
                Matrix.translateM(partMat, 0, modelMat, 0, ox, 0f, meta.afterburnerOffsetZ)
                Matrix.scaleM(partMat, 0, 0.9f, 0.9f, abScale)
                GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
                GLES30.glUniform4f(litShader.uniform("uColor"), 0.98f, 0.74f, 0.28f, 0.92f)
                GLES30.glUniform3f(
                    litShader.uniform("uEmissive"),
                    1.35f * state.afterburner * boost,
                    0.70f * state.afterburner * boost,
                    0.22f * state.afterburner * boost
                )
                drawGpuMesh(model.afterburner)

                if (tier.postMode >= 1) {
                    GLES30.glEnable(GLES30.GL_BLEND)
                    GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
                    GLES30.glDepthMask(false)
                    Matrix.translateM(partMat, 0, modelMat, 0, ox, 0f, meta.afterburnerOffsetZ)
                    Matrix.scaleM(partMat, 0, 1.32f, 1.32f, abScale * 1.16f)
                    GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
                    GLES30.glUniform4f(litShader.uniform("uColor"), 0.95f, 0.55f, 0.20f, 0.20f * state.afterburner)
                    GLES30.glUniform3f(litShader.uniform("uEmissive"), 0.8f * state.afterburner, 0.4f * state.afterburner, 0.12f * state.afterburner)
                    drawGpuMesh(model.afterburner)
                    GLES30.glDepthMask(true)
                    GLES30.glDisable(GLES30.GL_BLEND)
                }
            }
        }

        // Luces exteriores: navegación roja/verde, estrobo doble destello, baliza dorsal y cono de aterrizaje
        if (state.lightsOn && (cameraMode != CameraMode.COCKPIT || isMenuBackground)) {
            val span = AircraftCatalog.byType(activeAircraftType).wingtipSpanHalfM
            val lightBoost = if (dayFactor < 0.6f) 1.75f else 1.0f
            val cycle = weather.simTimeSec % 1.4f
            val doubleStrobe = (cycle in 0.0f..0.07f) || (cycle in 0.16f..0.23f)
            val beaconOn = (weather.simTimeSec % 1.1f) < 0.22f

            // Navegación izquierda roja / derecha verde
            drawNavLightWithHalo(-span, 0.25f, 0.2f, 1.55f * lightBoost, 0.12f, 0.10f, tier.postMode >= 1)
            drawNavLightWithHalo(span, 0.25f, 0.2f, 0.16f, 1.45f * lightBoost, 0.42f, tier.postMode >= 1)
            // Estrobo blanco de doble destello en puntas y cola
            if (doubleStrobe) {
                drawNavLightWithHalo(-span, 0.25f, 0.45f, 1.8f * lightBoost, 1.8f * lightBoost, 1.9f * lightBoost, tier.postMode >= 1)
                drawNavLightWithHalo(span, 0.25f, 0.45f, 1.8f * lightBoost, 1.8f * lightBoost, 1.9f * lightBoost, tier.postMode >= 1)
                drawNavLightWithHalo(0f, meta.rudderPivotY + 1.0f, meta.rudderPivotZ + 0.5f, 1.7f * lightBoost, 1.7f * lightBoost, 1.75f * lightBoost, tier.postMode >= 1)
            }
            // Baliza roja anticolisión dorsal
            if (beaconOn) {
                drawNavLightWithHalo(0f, meta.beaconY, meta.beaconZ, 1.85f * lightBoost, 0.14f, 0.10f, tier.postMode >= 1)
            }
            // Cono de luz de aterrizaje hacia delante cuando está encendido
            val coneAlpha = if (dayFactor < 0.55f) 0.18f else 0.07f
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
            GLES30.glDepthMask(false)
            Matrix.translateM(partMat, 0, modelMat, 0, 0f, meta.landingLightY, meta.landingLightZ)
            GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
            GLES30.glUniform4f(litShader.uniform("uColor"), 1.0f, 0.96f, 0.86f, coneAlpha)
            GLES30.glUniform3f(litShader.uniform("uEmissive"), 0.85f * coneAlpha, 0.80f * coneAlpha, 0.65f * coneAlpha)
            drawGpuMesh(landingLightConeMesh)
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
        }
        GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 0f)
        GLES30.glUniform1f(litShader.uniform("uHangarLightBoost"), 0f)
    }

    private fun drawNavLightWithHalo(
        lx: Float, ly: Float, lz: Float,
        er: Float, eg: Float, eb: Float,
        withHalo: Boolean
    ) {
        // Esfera muy pequeña (reemplaza el antiguo cubo grande en puntas de ala)
        Matrix.translateM(partMat, 0, modelMat, 0, lx, ly, lz)
        Matrix.scaleM(partMat, 0, 0.10f, 0.10f, 0.10f)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), 1f, 1f, 1f, 1f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), er, eg, eb)
        drawGpuMesh(sphereMesh)

        if (withHalo) {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
            GLES30.glDepthMask(false)
            Matrix.translateM(partMat, 0, modelMat, 0, lx, ly, lz)
            Matrix.scaleM(partMat, 0, 0.30f, 0.30f, 0.30f)
            GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
            GLES30.glUniform4f(litShader.uniform("uColor"), 1f, 1f, 1f, 0.11f)
            GLES30.glUniform3f(litShader.uniform("uEmissive"), er * 0.42f, eg * 0.42f, eb * 0.42f)
            drawGpuMesh(sphereMesh)
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
        }
    }

    private fun drawSphereEmissive(
        x: Float, y: Float, z: Float, radius: Float,
        r: Float, g: Float, b: Float,
        er: Float, eg: Float, eb: Float
    ) {
        Matrix.setIdentityM(modelMat, 0)
        Matrix.translateM(modelMat, 0, x, y, z)
        Matrix.scaleM(modelMat, 0, radius, radius, radius)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), r, g, b, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.1f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.2f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), er, eg, eb)
        drawGpuMesh(sphereMesh)
    }

    private fun drawControlSurface(
        mesh: GpuMesh, ox: Float, oy: Float, oz: Float,
        angleDeg: Float, ax: Float, ay: Float, az: Float,
        r: Float, g: Float, b: Float
    ) {
        if (cameraMode == CameraMode.COCKPIT && !isMenuBackground) return
        Matrix.translateM(partMat, 0, modelMat, 0, ox, oy, oz)
        Matrix.rotateM(partMat, 0, angleDeg, ax, ay, az)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), r, g, b, 1f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), 0f, 0f, 0f)
        drawGpuMesh(mesh)
    }

    /** Renderiza la cabina 3D completa de 360°, controles animados e instrumentos con iluminación nocturna. */
    private fun drawCockpitInstruments(state: FlightState, dayFactor: Float) {
        val spec = AircraftCatalog.byType(activeAircraftType)
        val nightGlow = if (dayFactor < 0.45f) 0.18f else 0.02f
        val domeR = if (dayFactor < 0.45f) 0.10f else 0f
        val domeG = if (dayFactor < 0.45f) 0.08f else 0f
        val domeB = if (dayFactor < 0.45f) 0.06f else 0f

        Matrix.setIdentityM(modelMat, 0)
        Matrix.translateM(modelMat, 0, state.position.x, state.position.y, state.position.z)
        state.orientation.toMatrix4(rotMat)
        Matrix.multiplyMM(modelMat, 0, modelMat, 0, rotMat, 0)
        Matrix.translateM(modelMat, 0, spec.cockpitOffsetX, spec.cockpitOffsetY, spec.cockpitOffsetZ)

        // 1. Estructura interior 360° agrupada por material (sin caras traseras ocultas)
        GLES30.glUniform1f(litShader.uniform("uMaterialKind"), 0f)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)

        // Plástico oscuro (visera/glareshield, tablero, consola central)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.11f, 0.13f, 0.16f, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.08f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.78f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), domeR, domeG, domeB)
        drawGpuMesh(cockpitInterior.darkPlastic)

        // Revestimiento interior / pilares A y B / techo / piso
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.28f, 0.31f, 0.35f, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.12f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.72f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), domeR * 0.8f, domeG * 0.8f, domeB * 0.8f)
        drawGpuMesh(cockpitInterior.hullPaint)

        // Metal cepillado (overhead, rieles, manillas)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.52f, 0.56f, 0.61f, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.72f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.34f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), 0f, 0f, 0f)
        drawGpuMesh(cockpitInterior.metal)

        // Interruptores del techo (con tenue brillo si las luces están encendidas)
        val swEm = if (state.lightsOn) 0.35f else 0.05f
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.82f, 0.85f, 0.88f, 1f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), swEm * 0.45f, swEm * 0.85f, swEm * 0.55f)
        drawGpuMesh(cockpitInterior.overheadSwitches)

        // Tela/cuero mate de asientos copiloto y traseros
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.18f, 0.21f, 0.26f, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.0f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.90f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), 0f, 0f, 0f)
        drawGpuMesh(cockpitInterior.fabric)

        // Auricular colgado en el pilar derecho
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.15f, 0.18f, 0.22f, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.25f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.45f)
        drawGpuMesh(cockpitInterior.headset)

        // 2. Controles animados en tiempo real (desde FlightState)
        // Volante / Yoke (cabeceo y alabeo)
        Matrix.translateM(partMat, 0, modelMat, 0, 0f, -0.34f, -0.50f + state.elevator * 0.07f)
        Matrix.rotateM(partMat, 0, -state.aileron * 48f, 0f, 0f, 1f)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.13f, 0.15f, 0.18f, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.10f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.65f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), 0f, 0f, 0f)
        drawGpuMesh(cockpitInterior.yokeWheel)

        // Palanca de gases en consola central
        Matrix.translateM(partMat, 0, modelMat, 0, 0.18f, -0.44f, -0.56f)
        Matrix.rotateM(partMat, 0, 26f - state.throttle * 52f, 1f, 0f, 0f)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.72f, 0.18f, 0.18f, 1f)
        drawGpuMesh(cockpitInterior.throttleLever)

        // Palanca de flaps
        Matrix.translateM(partMat, 0, modelMat, 0, 0.28f, -0.44f, -0.56f)
        Matrix.rotateM(partMat, 0, 12f - state.flaps * 38f, 1f, 0f, 0f)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.84f, 0.86f, 0.90f, 1f)
        drawGpuMesh(cockpitInterior.flapsLever)

        // Palanca de tren
        Matrix.translateM(partMat, 0, modelMat, 0, 0.36f, -0.44f, -0.56f)
        Matrix.rotateM(partMat, 0, -16f + state.gearPosition * 32f, 1f, 0f, 0f)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.22f, 0.62f, 0.42f, 1f)
        drawGpuMesh(cockpitInterior.gearLever)

        // Rueda de compensador (trim) en consola
        Matrix.translateM(partMat, 0, modelMat, 0, 0.24f, -0.48f, -0.26f)
        Matrix.rotateM(partMat, 0, 90f, 0f, 1f, 0f)
        Matrix.rotateM(partMat, 0, state.trimPitch * 220f, 0f, 0f, 1f)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.16f, 0.18f, 0.21f, 1f)
        drawGpuMesh(cockpitInterior.trimWheel)

        // Pedales de timón (izq/der) acoplados al eje yaw del piloto
        val pedalTravel = state.rudder * 0.055f
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.30f, 0.34f, 0.38f, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.55f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.42f)
        Matrix.translateM(partMat, 0, modelMat, 0, -0.22f, -0.78f, -0.72f - pedalTravel)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
        drawGpuMesh(cockpitInterior.rudderPedal)
        Matrix.translateM(partMat, 0, modelMat, 0, 0.02f, -0.78f, -0.72f + pedalTravel)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
        drawGpuMesh(cockpitInterior.rudderPedal)

        // Manija estática visual de timón de agua exclusiva del hidroavión C-206
        if (activeAircraftType == AircraftType.SEAPLANE) {
            Matrix.translateM(partMat, 0, modelMat, 0, 0.24f, -0.54f, -0.10f)
            GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, partMat, 0)
            GLES30.glUniform4f(litShader.uniform("uColor"), 0.65f, 0.68f, 0.72f, 1f)
            GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.65f)
            GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.30f)
            drawGpuMesh(cockpitInterior.waterRudderStatic)
        }

        // Ventanas laterales tintadas con suave reflejo celeste
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), 0.32f, 0.56f, 0.80f, 0.12f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.4f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.10f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), nightGlow * 0.12f, nightGlow * 0.18f, nightGlow * 0.26f)
        drawGpuMesh(cockpitInterior.glassTint)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)

        // 3. Panel frontal de instrumentos (textura 1024x384 con biseles y cristal)
        Matrix.translateM(partMat, 0, modelMat, 0, 0.18f, -0.31f, -0.78f)
        Matrix.rotateM(partMat, 0, -14f, 1f, 0f, 0f)
        texShader.use()
        GLES30.glUniformMatrix4fv(texShader.uniform("uModel"), 1, false, partMat, 0)
        GLES30.glUniformMatrix4fv(texShader.uniform("uViewProj"), 1, false, vpMat, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, instrumentsTexture.getTextureId())
        GLES30.glUniform1i(texShader.uniform("uTexture"), 0)
        GLES30.glBindVertexArray(panelVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        GLES30.glBindVertexArray(0)
    }

    private fun drawWater(dayFactor: Float, stormFactor: Float, fogR: Float, fogG: Float, fogB: Float, waterQuality: Int) {
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        waterShader.use()
        GLES30.glUniformMatrix4fv(waterShader.uniform("uViewProj"), 1, false, vpMat, 0)
        val snapX = kotlin.math.floor(camPos.x / 500f) * 500f
        val snapZ = kotlin.math.floor(camPos.z / 500f) * 500f
        GLES30.glUniform2f(waterShader.uniform("uOffsetXZ"), snapX, snapZ)
        GLES30.glUniform1f(waterShader.uniform("uTime"), weather.simTimeSec)
        GLES30.glUniform3f(waterShader.uniform("uCamPos"), camPos.x, camPos.y, camPos.z)
        GLES30.glUniform3f(waterShader.uniform("uSunDir"), weather.sunDirX, weather.sunDirY, weather.sunDirZ)
        GLES30.glUniform3f(waterShader.uniform("uFogColor"), fogR, fogG, fogB)
        GLES30.glUniform1f(waterShader.uniform("uFogDensity"), weather.preset.fogDensity)
        GLES30.glUniform1f(waterShader.uniform("uDayFactor"), dayFactor)
        GLES30.glUniform1f(waterShader.uniform("uStormFactor"), stormFactor)
        GLES30.glUniform1f(waterShader.uniform("uLightning"), weather.lightningFlash)
        GLES30.glUniform1f(waterShader.uniform("uWaterQuality"), waterQuality.toFloat())
        GLES30.glBindVertexArray(waterVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, waterVertCount)
        GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun updateContrails(tier: QualityLevel) {
        if (!tier.contrailsEnabled) return
        val gThreshold = if (tier == QualityLevel.ULTRA) 1.75f else 2.2f
        val speedThreshold = if (tier == QualityLevel.ULTRA) 60f else 74f
        val show = !renderState.onGround && (renderState.airspeedMs > speedThreshold || renderState.gLoad > gThreshold)
        if (!show) return
        val span = AircraftCatalog.byType(activeAircraftType).wingtipSpanHalfM
        renderState.orientation.rotateToWorld(-span, 0.25f, 1.2f, tmpVec)
        val o = trailHead * 3
        leftTrailData[o] = renderState.position.x + tmpVec.x
        leftTrailData[o + 1] = renderState.position.y + tmpVec.y
        leftTrailData[o + 2] = renderState.position.z + tmpVec.z

        renderState.orientation.rotateToWorld(span, 0.25f, 1.2f, tmpVec)
        rightTrailData[o] = renderState.position.x + tmpVec.x
        rightTrailData[o + 1] = renderState.position.y + tmpVec.y
        rightTrailData[o + 2] = renderState.position.z + tmpVec.z

        trailHead = (trailHead + 1) % trailCap
        if (trailFilled < trailCap) trailFilled++
    }

    private fun drawTrailsAndReplayPath(tier: QualityLevel) {
        lineShader.use()
        GLES30.glUniformMatrix4fv(lineShader.uniform("uViewProj"), 1, false, vpMat, 0)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        if (tier.contrailsEnabled && trailFilled > 2) {
            val alpha = if (tier == QualityLevel.ULTRA) 0.46f else 0.34f
            GLES30.glUniform4f(lineShader.uniform("uColor"), 0.90f, 0.94f, 0.98f, alpha)
            drawCircularLine(leftTrailData, trailFilled, trailHead, trailCap)
            drawCircularLine(rightTrailData, trailFilled, trailHead, trailCap)
        }

        if (showReplayPath && replayBuffer.pathVertexCount > 2) {
            GLES30.glUniform4f(lineShader.uniform("uColor"), 0.36f, 0.55f, 0.72f, 0.85f)
            trailFloatBuffer.clear()
            trailFloatBuffer.put(replayBuffer.pathVertices, 0, replayBuffer.pathVertexCount * 3)
            trailFloatBuffer.position(0)
            GLES30.glBindVertexArray(trailVao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, trailVbo)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, replayBuffer.pathVertexCount * 3 * 4, trailFloatBuffer)
            GLES30.glLineWidth(4f)
            GLES30.glDrawArrays(GLES30.GL_LINE_STRIP, 0, replayBuffer.pathVertexCount)
            GLES30.glBindVertexArray(0)
        }
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawCircularLine(src: FloatArray, filled: Int, head: Int, cap: Int) {
        trailFloatBuffer.clear()
        val start = if (filled < cap) 0 else head
        for (i in 0 until filled) {
            val idx = ((start + i) % cap) * 3
            trailFloatBuffer.put(src[idx])
            trailFloatBuffer.put(src[idx + 1])
            trailFloatBuffer.put(src[idx + 2])
        }
        trailFloatBuffer.position(0)
        GLES30.glBindVertexArray(trailVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, trailVbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, filled * 3 * 4, trailFloatBuffer)
        GLES30.glLineWidth(2.5f)
        GLES30.glDrawArrays(GLES30.GL_LINE_STRIP, 0, filled)
        GLES30.glBindVertexArray(0)
    }

    private fun drawPostProcess(dayFactor: Float, postMode: Int) {
        // Proyección aproximada del sol en pantalla para lens flare
        val sunWorldX = camPos.x + weather.sunDirX * 10000f
        val sunWorldY = camPos.y + weather.sunDirY * 10000f
        val sunWorldZ = camPos.z + weather.sunDirZ * 10000f
        sunClipVec[0] = sunWorldX; sunClipVec[1] = sunWorldY; sunClipVec[2] = sunWorldZ; sunClipVec[3] = 1f
        Matrix.multiplyMV(sunClipVec, 0, vpMat, 0, sunClipVec, 0)
        var sunVis = 0f
        var sunSx = 0.5f
        var sunSy = 0.5f
        if (sunClipVec[3] > 0f && weather.sunElevation > 0f) {
            sunSx = (sunClipVec[0] / sunClipVec[3]) * 0.5f + 0.5f
            sunSy = (sunClipVec[1] / sunClipVec[3]) * 0.5f + 0.5f
            if (sunSx in -0.2f..1.2f && sunSy in -0.2f..1.2f) {
                sunVis = dayFactor * (1f - weather.preset.cloudCoverage * 0.75f)
            }
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, screenW, screenH)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        postShader.use()
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
        GLES30.glUniform1i(postShader.uniform("uSceneTex"), 0)
        GLES30.glUniform2f(postShader.uniform("uSunScreenPos"), sunSx, sunSy)
        GLES30.glUniform1f(postShader.uniform("uSunVisibility"), sunVis)
        GLES30.glUniform1f(postShader.uniform("uRainIntensity"), weather.preset.rainIntensity)
        GLES30.glUniform1f(postShader.uniform("uTime"), weather.simTimeSec)
        GLES30.glUniform1f(postShader.uniform("uPostMode"), postMode.toFloat())
        GLES30.glBindVertexArray(postVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        GLES30.glBindVertexArray(0)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    private fun drawBox(
        x: Float, y: Float, z: Float, yawDeg: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float, metal: Float, rough: Float
    ) {
        Matrix.setIdentityM(modelMat, 0)
        Matrix.translateM(modelMat, 0, x, y, z)
        Matrix.rotateM(modelMat, 0, -yawDeg, 0f, 1f, 0f)
        Matrix.scaleM(modelMat, 0, sx, sy, sz)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), r, g, b, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), metal)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), rough)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), 0f, 0f, 0f)
        drawGpuMesh(unitCube)
    }

    private fun drawBoxEmissive(
        x: Float, y: Float, z: Float, yawDeg: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float,
        er: Float, eg: Float, eb: Float
    ) {
        Matrix.setIdentityM(modelMat, 0)
        Matrix.translateM(modelMat, 0, x, y, z)
        Matrix.rotateM(modelMat, 0, -yawDeg, 0f, 1f, 0f)
        Matrix.scaleM(modelMat, 0, sx, sy, sz)
        GLES30.glUniformMatrix4fv(litShader.uniform("uModel"), 1, false, modelMat, 0)
        GLES30.glUniform4f(litShader.uniform("uColor"), r, g, b, 1f)
        GLES30.glUniform1f(litShader.uniform("uMetallic"), 0.1f)
        GLES30.glUniform1f(litShader.uniform("uRoughness"), 0.2f)
        GLES30.glUniform3f(litShader.uniform("uEmissive"), er, eg, eb)
        drawGpuMesh(unitCube)
    }

    private fun drawGpuMesh(mesh: GpuMesh) {
        GLES30.glBindVertexArray(mesh.vao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, mesh.vertexCount)
        GLES30.glBindVertexArray(0)
    }

    private fun uploadMesh(mesh: SimpleMesh): GpuMesh {
        val vao = IntArray(1)
        val vbo = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0)
        GLES30.glGenBuffers(1, vbo, 0)
        GLES30.glBindVertexArray(vao[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, mesh.vertexData.size * 4, mesh.buffer, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 24, 12)
        GLES30.glBindVertexArray(0)
        return GpuMesh(vao[0], vbo[0], mesh.vertexCount)
    }

    private fun uploadAircraft(m: ProceduralAircraftModel): GpuAircraft = GpuAircraft(
        fuselage = uploadMesh(m.fuselage),
        canopy = uploadMesh(m.canopy),
        livery = m.livery?.let { uploadMesh(it) },
        trafficLod = uploadMesh(m.trafficLod),
        leftAileron = uploadMesh(m.leftAileron),
        rightAileron = uploadMesh(m.rightAileron),
        leftFlap = uploadMesh(m.leftFlap),
        rightFlap = uploadMesh(m.rightFlap),
        elevator = uploadMesh(m.elevator),
        rudder = uploadMesh(m.rudder),
        gear = uploadMesh(m.gear),
        prop = m.propOrSpinner?.let { uploadMesh(it) },
        afterburner = m.afterburnerCone?.let { uploadMesh(it) },
        meta = m
    )

    private fun initWaterPlane() {
        val extent = 12000f
        val res = 32
        val step = (extent * 2f) / res
        val data = FloatArray(res * res * 6 * 3)
        var i = 0
        for (z in 0 until res) {
            for (x in 0 until res) {
                val x0 = -extent + x * step
                val z0 = -extent + z * step
                val x1 = x0 + step
                val z1 = z0 + step
                data[i++] = x0; data[i++] = 0f; data[i++] = z0
                data[i++] = x0; data[i++] = 0f; data[i++] = z1
                data[i++] = x1; data[i++] = 0f; data[i++] = z0
                data[i++] = x1; data[i++] = 0f; data[i++] = z0
                data[i++] = x0; data[i++] = 0f; data[i++] = z1
                data[i++] = x1; data[i++] = 0f; data[i++] = z1
            }
        }
        waterVertCount = res * res * 6
        val fb = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(data); position(0)
        }
        val vao = IntArray(1); val vbo = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0); GLES30.glGenBuffers(1, vbo, 0)
        waterVao = vao[0]; waterVbo = vbo[0]
        GLES30.glBindVertexArray(waterVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, waterVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, 0)
        GLES30.glBindVertexArray(0)
    }

    private fun initPostQuad() {
        val quad = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
            -1f,  1f, 0f, 1f,
             1f, -1f, 1f, 0f,
             1f,  1f, 1f, 1f
        )
        val fb = ByteBuffer.allocateDirect(quad.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(quad); position(0)
        }
        val vao = IntArray(1); val vbo = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0); GLES30.glGenBuffers(1, vbo, 0)
        postVao = vao[0]; postVbo = vbo[0]
        GLES30.glBindVertexArray(postVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, postVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)
        GLES30.glBindVertexArray(0)
    }

    private fun initCockpitPanelQuad() {
        val w = 0.72f; val h = 0.27f
        val quad = floatArrayOf(
            -w, -h, 0f, 0f, 1f,
             w, -h, 0f, 1f, 1f,
            -w,  h, 0f, 0f, 0f,
            -w,  h, 0f, 0f, 0f,
             w, -h, 0f, 1f, 1f,
             w,  h, 0f, 1f, 0f
        )
        val fb = ByteBuffer.allocateDirect(quad.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(quad); position(0)
        }
        val vao = IntArray(1); val vbo = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0); GLES30.glGenBuffers(1, vbo, 0)
        panelVao = vao[0]; panelVbo = vbo[0]
        GLES30.glBindVertexArray(panelVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, panelVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 20, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 20, 12)
        GLES30.glBindVertexArray(0)
    }

    private fun initTrailBuffers() {
        val vao = IntArray(1); val vbo = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0); GLES30.glGenBuffers(1, vbo, 0)
        trailVao = vao[0]; trailVbo = vbo[0]
        GLES30.glBindVertexArray(trailVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, trailVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, max(trailCap, 1200) * 3 * 4, null, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, 0)
        GLES30.glBindVertexArray(0)
    }

    private fun initShadowMap() {
        val pairNear = createShadowTarget()
        shadowFbo = pairNear.first
        shadowDepthTex = pairNear.second
        val pairFar = createShadowTarget()
        shadowFboFar = pairFar.first
        shadowDepthTexFar = pairFar.second
    }

    private fun createShadowTarget(): Pair<Int, Int> {
        val fbos = IntArray(1); val tex = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24, shadowSize, shadowSize, 0, GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbos[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, tex[0], 0)
        GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
        GLES30.glReadBuffer(GLES30.GL_NONE)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        return fbos[0] to tex[0]
    }

    private fun initShadowBlobMesh() {
        val segs = 16
        val verts = FloatArray(segs * 3 * 6)
        var idx = 0
        for (i in 0 until segs) {
            val a0 = (i * 2.0 * Math.PI / segs).toFloat()
            val a1 = ((i + 1) * 2.0 * Math.PI / segs).toFloat()
            // pos + normal (0,1,0)
            verts[idx++] = 0f; verts[idx++] = 0f; verts[idx++] = 0f; verts[idx++] = 0f; verts[idx++] = 1f; verts[idx++] = 0f
            verts[idx++] = cos(a0); verts[idx++] = 0f; verts[idx++] = -sin(a0); verts[idx++] = 0f; verts[idx++] = 1f; verts[idx++] = 0f
            verts[idx++] = cos(a1); verts[idx++] = 0f; verts[idx++] = -sin(a1); verts[idx++] = 0f; verts[idx++] = 1f; verts[idx++] = 0f
        }
        val fb = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(verts); position(0)
        }
        val vao = IntArray(1); val vbo = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0); GLES30.glGenBuffers(1, vbo, 0)
        GLES30.glBindVertexArray(vao[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, verts.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 24, 12)
        GLES30.glBindVertexArray(0)
        shadowBlobMesh = GpuMesh(vao[0], vbo[0], segs * 3)
    }

    private fun recreateSceneFbo() {
        if (sceneFbo != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(sceneFbo), 0)
            GLES30.glDeleteTextures(1, intArrayOf(sceneColorTex), 0)
            GLES30.glDeleteRenderbuffers(1, intArrayOf(sceneDepthRb), 0)
        }
        val effScale = ((if (qualityLevel == QualityLevel.AUTO) dynamicResScale else qualityLevel.resolutionScale) * thermalThrottleFactor)
            .coerceIn(0.55f, 1.0f)
        fboWidth = max(320, (screenW * effScale).toInt())
        fboHeight = max(180, (screenH * effScale).toInt())

        val fboArr = IntArray(1); val texArr = IntArray(1); val rbArr = IntArray(1)
        GLES30.glGenFramebuffers(1, fboArr, 0)
        GLES30.glGenTextures(1, texArr, 0)
        GLES30.glGenRenderbuffers(1, rbArr, 0)
        sceneFbo = fboArr[0]; sceneColorTex = texArr[0]; sceneDepthRb = rbArr[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, fboWidth, fboHeight, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, sceneDepthRb)
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, fboWidth, fboHeight)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, sceneFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, sceneColorTex, 0)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, sceneDepthRb)

        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, fboWidth, fboHeight, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    fun syncStateImmediately(state: FlightState) {
        synchronized(pendingSyncState) {
            pendingSyncState.copyFrom(state)
            hasPendingSyncState = true
        }
        clearTrails()
    }

    fun clearTrails() {
        trailHead = 0
        trailFilled = 0
    }

    fun release() {
        terrainManager.dispose()
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
