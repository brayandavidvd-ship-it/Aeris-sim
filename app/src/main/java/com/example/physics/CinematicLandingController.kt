package com.example.physics

import com.example.world.Airfield
import com.example.world.WorldAirfields
import com.example.world.WorldTerrainSampler
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Controlador determinista de aterrizaje cinemático de 2 fases (100% confiable):
 * - Fase A: Aproximación asistida con evasión de terreno hasta la Puerta de Entrada
 *   (~2.2 km detrás de la cabecera, alt = max(elevPista + 160 m, maxTerrenoRuta + 150 m)).
 * - Fase B: Spline cúbica de Hermite sobre rieles (~12.5 s) desde el punto de captura
 *   (<= 600 m de la puerta o ya dentro del corredor final) hasta parada completa en pista (0 km/h),
 *   con 3 planos cinematográficos automáticos:
 *     Plano 1 (0–40%): Cabecera baja (FOV ~38°).
 *     Plano 2 (40–75%): Lateral a ras de ruedas (dispara humo + háptica al tocar pista).
 *     Plano 3 (75–100%): Grúa panorámica 3/4 trasera en frenado hasta 0 km/h.
 */
class CinematicLandingController {

    companion object {
        const val ENTRY_GATE_BACK_M = 2200f
        const val CAPTURE_RADIUS_M = 600f
        const val SPLINE_DURATION_SEC = 12.5f
        const val TOUCHDOWN_T = 0.62f

        fun entryGatePosition(af: Airfield): FloatArray {
            val gateX = af.centerX - af.forwardX * (af.lengthM * 0.5f + ENTRY_GATE_BACK_M)
            val gateZ = af.centerZ - af.forwardZ * (af.lengthM * 0.5f + ENTRY_GATE_BACK_M)
            var maxTerrain = WorldTerrainSampler.getSafeSurfaceHeight(gateX, gateZ)
            for (i in 0..6) {
                val frac = i / 6f
                val sx = gateX + af.forwardX * (ENTRY_GATE_BACK_M * frac)
                val sz = gateZ + af.forwardZ * (ENTRY_GATE_BACK_M * frac)
                val h = WorldTerrainSampler.getSafeSurfaceHeight(sx, sz)
                if (h > maxTerrain) maxTerrain = h
            }
            val safeY = max(af.elevationM + 160f, maxTerrain + 150f)
            return floatArrayOf(gateX, safeY, gateZ)
        }

        fun hermite(p0: Float, m0: Float, p1: Float, m1: Float, t: Float): Float {
            val t2 = t * t
            val t3 = t2 * t
            return (2f * t3 - 3f * t2 + 1f) * p0 +
                (t3 - 2f * t2 + t) * m0 +
                (-2f * t3 + 3f * t2) * p1 +
                (t3 - t2) * m1
        }
    }

    var active: Boolean = false
        private set
    var progress: Float = 0f
        private set
    var phaseLabel: String = ""
        private set
    var cameraShotIndex: Int = 0
        private set
    var cameraFovDeg: Float = 38f
        private set
    var touchdownHapticPending: Boolean = false
    var touchdownSmokeActive: Boolean = false
        private set
    var smokeTimerSec: Float = 0f
        private set
    var smokeX: Float = 0f
        private set
    var smokeY: Float = 0f
        private set
    var smokeZ: Float = 0f
        private set

    private var targetAirfield: Airfield? = null
    private var startX = 0f
    private var startY = 0f
    private var startZ = 0f
    private var tdX = 0f
    private var tdY = 0f
    private var tdZ = 0f
    private var stopX = 0f
    private var stopY = 0f
    private var stopZ = 0f
    private var startSpeedMs = 55f
    private var gearHeightM = 1.5f
    private var touchdownEmitted = false

    fun shouldCapture(state: FlightState, af: Airfield): Boolean {
        val gate = entryGatePosition(af)
        val dx = state.position.x - gate[0]
        val dz = state.position.z - gate[2]
        val distToGate = sqrt(dx * dx + dz * dz)
        if (distToGate <= CAPTURE_RADIUS_M) return true

        // También capturar si ya se encuentra dentro del corredor final alineado
        val tdRefX = af.centerX - af.forwardX * (af.lengthM * 0.5f - 180f)
        val tdRefZ = af.centerZ - af.forwardZ * (af.lengthM * 0.5f - 180f)
        val rx = state.position.x - tdRefX
        val rz = state.position.z - tdRefZ
        val along = rx * af.forwardX + rz * af.forwardZ
        val cross = rx * af.rightX + rz * af.rightZ
        val hdgErr = abs(wrapAngleDeg(af.headingDeg - state.headingDeg))
        return along in -2600f..-450f && abs(cross) <= 180f && hdgErr <= 22f
    }

    fun start(state: FlightState, af: Airfield, gearH: Float) {
        active = true
        progress = 0f
        targetAirfield = af
        gearHeightM = gearH
        startX = state.position.x
        startY = max(state.position.y, af.elevationM + 45f)
        startZ = state.position.z
        startSpeedMs = max(35f, state.airspeedMs)

        tdX = af.centerX - af.forwardX * (af.lengthM * 0.5f - 180f)
        tdY = af.elevationM + gearH
        tdZ = af.centerZ - af.forwardZ * (af.lengthM * 0.5f - 180f)

        stopX = af.centerX + af.forwardX * (af.lengthM * 0.22f)
        stopY = af.elevationM + gearH
        stopZ = af.centerZ + af.forwardZ * (af.lengthM * 0.22f)

        touchdownEmitted = false
        touchdownHapticPending = false
        touchdownSmokeActive = false
        smokeTimerSec = 0f
        cameraShotIndex = 0
        cameraFovDeg = 38f
        phaseLabel = "Aterrizaje final · Pista ${af.code}"
    }

    fun cancel() {
        active = false
        progress = 0f
        touchdownSmokeActive = false
        smokeTimerSec = 0f
        phaseLabel = ""
        targetAirfield = null
    }

    /** Completa inmediatamente la secuencia colocando la aeronave detenida en eje de pista. */
    fun skipToComplete(state: FlightState): Airfield? {
        val af = targetAirfield ?: return null
        state.setAbsolutePosition(stopX.toDouble(), stopY.toDouble(), stopZ.toDouble())
        state.velocity.set(0f, 0f, 0f)
        state.angularVelocity.set(0f, 0f, 0f)
        state.orientation.setFromEulerYXZ(-af.headingRad, 0f, 0f)
        state.airspeedMs = 0f
        state.groundSpeedMs = 0f
        state.verticalSpeedMs = 0f
        state.throttle = 0f
        state.rpmNorm = 0.20f
        state.brakes = 1f
        state.flaps = 1f
        state.gearPosition = 1f
        state.gearTarget = 1f
        state.onGround = true
        state.onWater = false
        state.pitchDeg = 0f
        state.rollDeg = 0f
        state.headingDeg = af.headingDeg
        state.altitudeAglM = 0f
        state.assistPhase = AssistPhase.NONE
        state.autoLandPhase = AutoLandPhase.NONE
        state.cinematicLandingActive = false
        state.cinematicLandingCompleted = true
        state.cinematicPhaseLabel = ""
        active = false
        progress = 1f
        targetAirfield = null
        return af
    }

    /** Avanza la spline de Hermite y actualiza pose, controles y plano de cámara. Devuelve true al finalizar. */
    fun step(state: FlightState, dt: Float): Boolean {
        val af = targetAirfield ?: return false
        progress = (progress + dt / SPLINE_DURATION_SEC).coerceIn(0f, 1f)
        val t = progress

        val x: Float
        val y: Float
        val z: Float
        val pitchDeg: Float
        val speed: Float

        if (t <= TOUCHDOWN_T) {
            val u = t / TOUCHDOWN_T
            // Hermite suave desde punto de captura hasta zona de toque (~180 m dentro de pista)
            val spanX = tdX - startX
            val spanZ = tdZ - startZ
            val tangLen = sqrt(spanX * spanX + spanZ * spanZ)
            x = hermite(startX, af.forwardX * tangLen * 0.5f, tdX, af.forwardX * tangLen * 0.85f, u)
            z = hermite(startZ, af.forwardZ * tangLen * 0.5f, tdZ, af.forwardZ * tangLen * 0.85f, u)
            val rawY = hermite(startY, -45f, tdY, -6f, u)
            val groundUnder = WorldTerrainSampler.getSafeSurfaceHeight(x, z) + gearHeightM
            y = max(rawY, groundUnder)
            // Recogida (flare) en el último 20% del tramo aéreo
            pitchDeg = if (u < 0.78f) -3.2f else (-3.2f + ((u - 0.78f) / 0.22f) * 7.4f)
            speed = startSpeedMs * (1f - u * 0.35f)
            state.onGround = false
            state.onWater = false
            state.throttle = (0.35f * (1f - u)).coerceAtLeast(0f)
            state.brakes = 0f
            cameraShotIndex = if (t < 0.40f) 0 else 1
            cameraFovDeg = if (t < 0.40f) 38f else 48f
            phaseLabel = if (t < 0.40f) "Aproximación final · ${af.code}" else "Toque en pista · ${af.code}"
        } else {
            val u = (t - TOUCHDOWN_T) / (1f - TOUCHDOWN_T)
            val ease = 1f - (1f - u) * (1f - u) // Desaceleración firme hacia 0 km/h
            x = tdX + (stopX - tdX) * ease
            z = tdZ + (stopZ - tdZ) * ease
            y = af.elevationM + gearHeightM
            pitchDeg = 4.2f * (1f - min(1f, u * 3.2f))
            speed = startSpeedMs * 0.65f * (1f - ease)
            state.onGround = true
            state.onWater = false
            state.throttle = 0f
            state.brakes = 1f
            cameraShotIndex = if (t < 0.75f) 1 else 2
            cameraFovDeg = if (t < 0.75f) 48f else 54f
            phaseLabel = "Frenado en pista · ${af.code}"

            if (!touchdownEmitted) {
                touchdownEmitted = true
                touchdownHapticPending = true
                touchdownSmokeActive = true
                smokeTimerSec = 1.8f
                smokeX = tdX
                smokeY = af.elevationM + 0.55f
                smokeZ = tdZ
            }
        }

        if (smokeTimerSec > 0f) {
            smokeTimerSec = max(0f, smokeTimerSec - dt)
            if (smokeTimerSec <= 0f) touchdownSmokeActive = false
        }

        val yawRad = -af.headingRad
        val pitchRad = Math.toRadians(pitchDeg.toDouble()).toFloat()
        state.setAbsolutePosition(x.toDouble(), y.toDouble(), z.toDouble())
        state.orientation.setFromEulerYXZ(yawRad, pitchRad, 0f)
        state.velocity.set(af.forwardX * speed, if (t <= TOUCHDOWN_T) -speed * 0.06f else 0f, af.forwardZ * speed)
        state.angularVelocity.set(0f, 0f, 0f)
        state.airspeedMs = speed
        state.groundSpeedMs = speed
        state.verticalSpeedMs = state.velocity.y
        state.headingDeg = af.headingDeg
        state.pitchDeg = pitchDeg
        state.rollDeg = 0f
        state.gearPosition = 1f
        state.gearTarget = 1f
        state.flaps = 1f
        state.rpmNorm = (0.20f + state.throttle * 0.55f).coerceIn(0.20f, 0.75f)
        state.altitudeAglM = max(0f, y - WorldTerrainSampler.getSafeSurfaceHeight(x, z))
        state.cinematicLandingActive = true
        state.cinematicPhaseLabel = phaseLabel

        if (progress >= 1f) {
            skipToComplete(state)
            return true
        }
        return false
    }

    /** Calcula posición y objetivo de cámara para los 3 planos cinematográficos sin saltos. */
    fun computeCameraPose(
        state: FlightState,
        outCamPos: Vec3,
        outCamTarget: Vec3
    ) {
        val af = targetAirfield ?: WorldAirfields.nearestAirfield(state.absPosX, state.absPosZ)
        val px = state.position.x
        val py = state.position.y
        val pz = state.position.z

        when (cameraShotIndex) {
            0 -> {
                // Plano 1 (0–40%): Cabecera baja mirando hacia la aeronave en aproximación (FOV ~38°)
                val cx = tdX - af.forwardX * 140f + af.rightX * 26f
                val cy = af.elevationM + 4.8f
                val cz = tdZ - af.forwardZ * 140f + af.rightZ * 26f
                outCamPos.set(cx, cy, cz)
                outCamTarget.set(px, py + 0.8f, pz)
            }
            1 -> {
                // Plano 2 (40–75%): Lateral a ras de ruedas siguiendo el toque y la columna de humo
                val cx = px + af.rightX * 22f - af.forwardX * 4f
                val cy = max(af.elevationM + 2.6f, py + 0.4f)
                val cz = pz + af.rightZ * 22f - af.forwardZ * 4f
                outCamPos.set(cx, cy, cz)
                outCamTarget.set(px, py - 0.1f, pz)
            }
            else -> {
                // Plano 3 (75–100%): Grúa panorámica 3/4 trasera en frenado hasta parada total
                val u = ((progress - 0.75f) / 0.25f).coerceIn(0f, 1f)
                val back = 26f + u * 16f
                val side = 16f + u * 10f
                val lift = 6.5f + u * 11f
                outCamPos.set(
                    px - af.forwardX * back + af.rightX * side,
                    py + lift,
                    pz - af.forwardZ * back + af.rightZ * side
                )
                outCamTarget.set(px + af.forwardX * 4f, py + 1.2f, pz + af.forwardZ * 4f)
            }
        }
    }

    private fun wrapAngleDeg(deg: Float): Float {
        var a = deg % 360f
        if (a > 180f) a -= 360f
        if (a < -180f) a += 360f
        return a
    }
}
