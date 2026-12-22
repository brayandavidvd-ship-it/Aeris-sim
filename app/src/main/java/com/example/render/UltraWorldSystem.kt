package com.example.render

import android.opengl.GLES30
import com.example.world.WorldAirfields
import com.example.world.WorldTerrainSampler
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Mundo vivo 3D instanciado EXCLUSIVO del modo Ultra ("Muy denso").
 * Todos los elementos se dibujan mediante glDrawArraysInstanced con 1 sola llamada
 * por categoría y rotación/traslación en GPU (sin costo por objeto en CPU):
 *  - Edificios de 5 siluetas variadas con ventanas iluminadas de noche (cull 11.5 km).
 *  - Autos animados sobre carreteras de acceso y zonas urbanas (cull 2.5 km).
 *  - Granjas solares reflectantes orientadas al sol (cull 10 km).
 *  - Aerogeneradores con aspas giratorias en vertex shader (cull 11 km).
 *  - Muelles/puertos y embarcaciones navegando con estela en Costa Sur y Lago Esmeralda.
 */
class UltraWorldSystem {

    private class InstancedBatch(
        val meshVbo: Int,
        val instPosVbo: Int,
        val instRotVbo: Int,
        val vao: Int,
        val vertCount: Int,
        val instanceCount: Int
    )

    @Volatile var isPrepared: Boolean = false
        private set
    @Volatile var isUploaded: Boolean = false
        private set
    @Volatile var totalInstanceCount: Int = 0
        private set

    // Datos preparados en CPU (Dispatchers.Default) antes de subir a GPU
    private class BatchCpuData(
        val posScale: FloatArray,
        val rotTint: FloatArray,
        val count: Int
    )

    private var buildingData: Array<BatchCpuData>? = null
    private var roadData: BatchCpuData? = null
    private var carData: BatchCpuData? = null
    private var solarData: BatchCpuData? = null
    private var windTowerData: BatchCpuData? = null
    private var windBladeData: BatchCpuData? = null
    private var dockData: BatchCpuData? = null
    private var boatData: BatchCpuData? = null

    private val buildingBatches = ArrayList<InstancedBatch>(5)
    private var roadBatch: InstancedBatch? = null
    private var carBatch: InstancedBatch? = null
    private var solarBatch: InstancedBatch? = null
    private var windTowerBatch: InstancedBatch? = null
    private var windBladeBatch: InstancedBatch? = null
    private var dockBatch: InstancedBatch? = null
    private var boatBatch: InstancedBatch? = null
    private var wakeBatch: InstancedBatch? = null

    private fun hash(seed: Int): Float {
        var x = seed
        x = (x xor 61) xor (x ushr 16)
        x += x shl 3
        x = x xor (x ushr 4)
        x *= 0x27d4eb2d
        x = x xor (x ushr 15)
        return ((x and 0x7FFFFFFF).toFloat() / 0x7FFFFFFF.toFloat())
    }

    /** Genera todos los datos deterministas en un hilo de fondo (sin tocar OpenGL). */
    fun prepareCpuData() {
        if (isPrepared) return

        val bLists = Array(5) { ArrayList<Float>(1024) }
        val bRots = Array(5) { ArrayList<Float>(1024) }

        val roadsPos = ArrayList<Float>(1024)
        val roadsRot = ArrayList<Float>(1024)
        val carsPos = ArrayList<Float>(1024)
        val carsRot = ArrayList<Float>(1024)
        val solarPos = ArrayList<Float>(1024)
        val solarRot = ArrayList<Float>(1024)
        val windTowerPos = ArrayList<Float>(512)
        val windTowerRot = ArrayList<Float>(512)
        val windBladePos = ArrayList<Float>(512)
        val windBladeRot = ArrayList<Float>(512)
        val dockPos = ArrayList<Float>(128)
        val dockRot = ArrayList<Float>(128)
        val boatPos = ArrayList<Float>(128)
        val boatRot = ArrayList<Float>(128)

        fun push(p: ArrayList<Float>, r: ArrayList<Float>, x: Float, y: Float, z: Float, s: Float, yaw: Float, phase: Float, hScale: Float, tint: Float) {
            p.add(x); p.add(y); p.add(z); p.add(s)
            r.add(yaw); r.add(phase); r.add(hScale); r.add(tint)
        }

        // 1. Ciudades y pueblos MUY DENSOS alrededor de los 6 aeródromos y valles centrales
        var seed = 104729
        for (af in WorldAirfields.all) {
            val isMainHub = af.code == "SCSC" || af.code == "SSSN" || af.code == "SSPV"
            val cityRings = if (isMainHub) 11 else 7
            val centerX = af.centerX + af.rightX * (if (af.code == "SCSC") 580f else 420f)
            val centerZ = af.centerZ + af.rightZ * (if (af.code == "SCSC") 580f else 420f)
            val gridStep = 44f
            for (gx in -cityRings..cityRings) {
                for (gz in -cityRings..cityRings) {
                    seed += 17
                    val distGrid = sqrt((gx * gx + gz * gz).toFloat())
                    if (distGrid > cityRings + 0.5f) continue
                    if (hash(seed) < 0.22f) continue

                    val wx = centerX + gx * gridStep + (hash(seed + 1) - 0.5f) * 14f
                    val wz = centerZ + gz * gridStep + (hash(seed + 2) - 0.5f) * 14f
                    // No invadir ninguna pista ni zona de seguridad inmediata
                    if (WorldAirfields.findRunwayUnder(wx, wz) != null) continue
                    val dAf = sqrt((wx - af.centerX) * (wx - af.centerX) + (wz - af.centerZ) * (wz - af.centerZ))
                    if (dAf < 240f) continue
                    val along = (wx - af.centerX) * af.forwardX + (wz - af.centerZ) * af.forwardZ
                    val cross = (wx - af.centerX) * af.rightX + (wz - af.centerZ) * af.rightZ
                    if (kotlin.math.abs(cross) < 130f && kotlin.math.abs(along) < af.lengthM * 0.72f) continue

                    val wy = WorldTerrainSampler.getHeight(wx, wz)
                    if (wy < WorldTerrainSampler.SEA_LEVEL + 2.5f || wy > 230f) continue

                    val downtown = (1f - (distGrid / (cityRings + 1f))).coerceIn(0f, 1f)
                    val variant = when {
                        downtown > 0.68f && hash(seed + 3) > 0.38f -> (if (hash(seed + 4) > 0.5f) 4 else 3)
                        downtown > 0.40f -> (if (hash(seed + 5) > 0.5f) 2 else 1)
                        else -> (seed and 1)
                    }
                    val scale = 0.85f + hash(seed + 6) * 0.65f
                    val hScale = (0.75f + downtown * 1.45f) * (0.8f + hash(seed + 7) * 0.75f)
                    val yaw = (hash(seed + 8) * 4f).toInt() * (PI.toFloat() * 0.5f) + af.headingRad
                    push(bLists[variant], bRots[variant], wx, wy - 1.2f, wz, scale, yaw, 0f, hScale, hash(seed + 9))
                }
            }

            // 2. Carreteras y tráfico vehicular animado junto a cada ciudad
            val roadCount = if (isMainHub) 10 else 6
            for (r in 0 until roadCount) {
                seed += 31
                val offset = (r - roadCount * 0.5f) * 85f
                val isCross = r % 2 == 0
                val yaw = if (isCross) af.headingRad else (af.headingRad + PI.toFloat() * 0.5f)
                val rx = centerX + (if (isCross) af.rightX else af.forwardX) * offset
                val rz = centerZ + (if (isCross) af.rightZ else af.forwardZ) * offset
                val ry = WorldTerrainSampler.getHeight(rx, rz)
                if (ry > WorldTerrainSampler.SEA_LEVEL + 2.0f && ry < 240f) {
                    push(roadsPos, roadsRot, rx, ry + 0.14f, rz, 1.0f, yaw, 0f, 1.0f, 0.5f)
                    // 4 autos animados por tramo
                    for (c in 0 until 4) {
                        seed += 7
                        val lane = (if (c % 2 == 0) -2.2f else 2.2f)
                        val dirX = if (isCross) af.rightX else af.forwardX
                        val dirZ = if (isCross) af.rightZ else af.forwardZ
                        val cx = rx + dirX * lane
                        val cz = rz + dirZ * lane
                        val speed = 0.08f + hash(seed + 1) * 0.14f
                        push(carsPos, carsRot, cx, ry + 0.45f, cz, 1.0f, yaw, speed, 1.0f, hash(seed + 2))
                    }
                }
            }

            // 3. Granjas solares reflectantes en áreas soleadas llanas
            val sBaseX = af.centerX - af.rightX * 680f
            val sBaseZ = af.centerZ - af.rightZ * 680f
            for (sx in -3..3) {
                for (sz in -2..2) {
                    seed += 13
                    val px = sBaseX + sx * 24f
                    val pz = sBaseZ + sz * 18f
                    val py = WorldTerrainSampler.getHeight(px, pz)
                    if (py > WorldTerrainSampler.SEA_LEVEL + 3f && py < 220f && WorldAirfields.findRunwayUnder(px, pz) == null) {
                        push(solarPos, solarRot, px, py + 0.25f, pz, 1.0f, 0.18f, 0f, 1.0f, hash(seed))
                    }
                }
            }
        }

        // 4. Parques eólicos con aspas giratorias en GPU (Sierra Norte, Costa Sur, Valle Alto y Meseta Este)
        val windFarms = arrayOf(
            floatArrayOf(-2600f, -2400f, 6f),
            floatArrayOf(2100f, -4500f, 7f),
            floatArrayOf(7800f, -7200f, 7f),
            floatArrayOf(12800f, -1500f, 8f)
        )
        for (wf in windFarms) {
            val count = wf[2].toInt()
            for (i in 0 until count) {
                for (j in 0 until 2) {
                    seed += 29
                    val wx = wf[0] + i * 195f + (hash(seed) - 0.5f) * 35f
                    val wz = wf[1] + j * 210f + (hash(seed + 1) - 0.5f) * 35f
                    val wy = WorldTerrainSampler.getHeight(wx, wz)
                    if (wy < WorldTerrainSampler.SEA_LEVEL + 4f) continue
                    val yaw = 0.5f + hash(seed + 2) * 0.35f
                    val speed = 0.7f + hash(seed + 3) * 0.9f
                    val phase = hash(seed + 4)
                    push(windTowerPos, windTowerRot, wx, wy - 0.8f, wz, 1.0f, yaw, speed, 1.0f, phase)
                    push(windBladePos, windBladeRot, wx, wy + 45.7f, wz, 1.0f, yaw, speed, 1.0f, phase)
                }
            }
        }

        // 5. Muelles y embarcaciones con estela en Costa Sur (mar oeste) y Lago Esmeralda
        val dockCoords = arrayOf(
            floatArrayOf(-1150f, -180f, 0f),
            floatArrayOf(-1150f, 220f, 0f),
            floatArrayOf(-1180f, 620f, 0f),
            floatArrayOf(-13100f, -16200f, 0.45f),
            floatArrayOf(-13350f, -16550f, 0.45f)
        )
        for (dc in dockCoords) {
            push(dockPos, dockRot, dc[0], WorldTerrainSampler.SEA_LEVEL + 0.6f, dc[1], 1.0f, dc[2], 0f, 1.0f, 0.4f)
        }
        for (i in 0 until 26) {
            seed += 23
            val inLake = i >= 16
            val bx: Float
            val bz: Float
            if (inLake) {
                bx = -13450f + (hash(seed) - 0.5f) * 2600f
                bz = -16350f + (hash(seed + 1) - 0.5f) * 2200f
            } else {
                bx = -2200f - hash(seed) * 4200f
                bz = (hash(seed + 1) - 0.5f) * 8400f
            }
            if (WorldTerrainSampler.getHeight(bx, bz) < WorldTerrainSampler.SEA_LEVEL - 0.5f) {
                val yaw = hash(seed + 2) * PI.toFloat() * 2f
                val spd = 0.6f + hash(seed + 3) * 1.1f
                push(boatPos, boatRot, bx, WorldTerrainSampler.SEA_LEVEL + 0.35f, bz, 0.85f + hash(seed + 4) * 1.25f, yaw, spd, 1.0f, hash(seed + 5))
            }
        }

        buildingData = Array(5) { idx ->
            BatchCpuData(bLists[idx].toFloatArray(), bRots[idx].toFloatArray(), bLists[idx].size / 4)
        }
        roadData = BatchCpuData(roadsPos.toFloatArray(), roadsRot.toFloatArray(), roadsPos.size / 4)
        carData = BatchCpuData(carsPos.toFloatArray(), carsRot.toFloatArray(), carsPos.size / 4)
        solarData = BatchCpuData(solarPos.toFloatArray(), solarRot.toFloatArray(), solarPos.size / 4)
        windTowerData = BatchCpuData(windTowerPos.toFloatArray(), windTowerRot.toFloatArray(), windTowerPos.size / 4)
        windBladeData = BatchCpuData(windBladePos.toFloatArray(), windBladeRot.toFloatArray(), windBladePos.size / 4)
        dockData = BatchCpuData(dockPos.toFloatArray(), dockRot.toFloatArray(), dockPos.size / 4)
        boatData = BatchCpuData(boatPos.toFloatArray(), boatRot.toFloatArray(), boatPos.size / 4)

        totalInstanceCount = buildingData!!.sumOf { it.count } +
            roadData!!.count + carData!!.count + solarData!!.count +
            windTowerData!!.count + dockData!!.count + boatData!!.count
        isPrepared = true
    }

    /** Sube los buffers a GPU cuando hay contexto GLES 3.0 activo. */
    fun uploadToGlIfReady() {
        if (isUploaded || !isPrepared) return
        val bData = buildingData ?: return

        buildingBatches.clear()
        val silhouettes = arrayOf(
            createHouseVariant(0),
            createHouseVariant(1),
            createHouseVariant(2),
            createHouseVariant(3),
            createHouseVariant(4)
        )
        for (i in 0 until 5) {
            if (bData[i].count > 0) {
                buildingBatches.add(uploadBatch(silhouettes[i], bData[i]))
            }
        }
        roadData?.takeIf { it.count > 0 }?.let {
            roadBatch = uploadBatch(MeshBuilder().apply { addBox(0f, 0f, 0f, 9.5f, 0.2f, 380f) }.build(), it)
        }
        carData?.takeIf { it.count > 0 }?.let {
            carBatch = uploadBatch(createCarMesh(), it)
        }
        solarData?.takeIf { it.count > 0 }?.let {
            solarBatch = uploadBatch(createSolarPanelMesh(), it)
        }
        windTowerData?.takeIf { it.count > 0 }?.let {
            windTowerBatch = uploadBatch(ProceduralMeshFactory.createWindmillTowerMesh(), it)
        }
        windBladeData?.takeIf { it.count > 0 }?.let {
            windBladeBatch = uploadBatch(ProceduralMeshFactory.createWindmillBladesMesh(), it)
        }
        dockData?.takeIf { it.count > 0 }?.let {
            dockBatch = uploadBatch(createDockMesh(), it)
        }
        boatData?.takeIf { it.count > 0 }?.let {
            boatBatch = uploadBatch(createBoatMesh(), it)
            wakeBatch = uploadBatch(createWakeMesh(), it)
        }
        isUploaded = true
    }

    fun draw(
        shader: ShaderProgram,
        vpMat: FloatArray,
        camX: Float, camY: Float, camZ: Float,
        sunDirX: Float, sunDirY: Float, sunDirZ: Float,
        fogR: Float, fogG: Float, fogB: Float, fogDensity: Float,
        dayFactor: Float, timeSec: Float
    ) {
        if (!isUploaded) return
        shader.use()
        GLES30.glUniformMatrix4fv(shader.uniform("uViewProj"), 1, false, vpMat, 0)
        GLES30.glUniform3f(shader.uniform("uCamPos"), camX, camY, camZ)
        GLES30.glUniform3f(shader.uniform("uSunDir"), sunDirX, sunDirY, sunDirZ)
        GLES30.glUniform3f(shader.uniform("uFogColor"), fogR, fogG, fogB)
        GLES30.glUniform1f(shader.uniform("uFogDensity"), fogDensity)
        GLES30.glUniform1f(shader.uniform("uDayFactor"), dayFactor)
        GLES30.glUniform1f(shader.uniform("uTime"), timeSec)

        // 1. Ciudades (cull 11.5 km, ventanas nocturnas cálidas)
        GLES30.glUniform1f(shader.uniform("uMaxDist"), 11500f)
        GLES30.glUniform1f(shader.uniform("uSpinMode"), 0f)
        GLES30.glUniform1f(shader.uniform("uKind"), 0f)
        GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.72f, 0.71f, 0.68f, 1f)
        GLES30.glUniform4f(shader.uniform("uAltColor"), 0.42f, 0.46f, 0.52f, 1f)
        for (b in buildingBatches) drawBatch(b)

        // 2. Carreteras con polygonOffset para evitar z-fighting sobre terreno
        roadBatch?.let {
            GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
            GLES30.glPolygonOffset(-1.5f, -1.5f)
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 9000f)
            GLES30.glUniform1f(shader.uniform("uKind"), 3f)
            GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.16f, 0.17f, 0.19f, 1f)
            GLES30.glUniform4f(shader.uniform("uAltColor"), 0.20f, 0.21f, 0.23f, 1f)
            drawBatch(it)
            GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        }

        // 3. Autos animados (< 2.5 km)
        carBatch?.let {
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 2500f)
            GLES30.glUniform1f(shader.uniform("uSpinMode"), 2f)
            GLES30.glUniform1f(shader.uniform("uKind"), 1f)
            GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.76f, 0.24f, 0.20f, 1f)
            GLES30.glUniform4f(shader.uniform("uAltColor"), 0.85f, 0.88f, 0.92f, 1f)
            drawBatch(it)
        }

        // 4. Granjas solares reflectantes
        solarBatch?.let {
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 10000f)
            GLES30.glUniform1f(shader.uniform("uSpinMode"), 0f)
            GLES30.glUniform1f(shader.uniform("uKind"), 2f)
            GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.08f, 0.18f, 0.34f, 1f)
            GLES30.glUniform4f(shader.uniform("uAltColor"), 0.10f, 0.22f, 0.38f, 1f)
            drawBatch(it)
        }

        // 5. Aerogeneradores (torres estáticas + aspas giratorias en GPU)
        windTowerBatch?.let {
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 11000f)
            GLES30.glUniform1f(shader.uniform("uSpinMode"), 0f)
            GLES30.glUniform1f(shader.uniform("uKind"), 3f)
            GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.86f, 0.88f, 0.90f, 1f)
            GLES30.glUniform4f(shader.uniform("uAltColor"), 0.78f, 0.81f, 0.84f, 1f)
            drawBatch(it)
        }
        windBladeBatch?.let {
            GLES30.glUniform1f(shader.uniform("uSpinMode"), 1f)
            drawBatch(it)
        }

        // 6. Muelles y embarcaciones con estela
        dockBatch?.let {
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 9500f)
            GLES30.glUniform1f(shader.uniform("uSpinMode"), 0f)
            GLES30.glUniform1f(shader.uniform("uKind"), 4f)
            GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.38f, 0.32f, 0.25f, 1f)
            GLES30.glUniform4f(shader.uniform("uAltColor"), 0.44f, 0.38f, 0.30f, 1f)
            drawBatch(it)
        }
        boatBatch?.let {
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 9500f)
            GLES30.glUniform1f(shader.uniform("uSpinMode"), 3f)
            GLES30.glUniform1f(shader.uniform("uKind"), 4f)
            GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.86f, 0.88f, 0.92f, 1f)
            GLES30.glUniform4f(shader.uniform("uAltColor"), 0.22f, 0.36f, 0.56f, 1f)
            drawBatch(it)
        }
        wakeBatch?.let {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDepthMask(false)
            GLES30.glUniform1f(shader.uniform("uKind"), 5f)
            drawBatch(it)
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
        }
    }

    private fun drawBatch(b: InstancedBatch) {
        GLES30.glBindVertexArray(b.vao)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLES, 0, b.vertCount, b.instanceCount)
        GLES30.glBindVertexArray(0)
    }

    private fun uploadBatch(mesh: SimpleMesh, data: BatchCpuData): InstancedBatch {
        val ids = IntArray(3)
        GLES30.glGenBuffers(3, ids, 0)
        val vaoArr = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoArr, 0)
        val vao = vaoArr[0]
        GLES30.glBindVertexArray(vao)

        // Vertex pos + normal
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, mesh.vertexData.size * 4, mesh.buffer, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 24, 12)

        // Instance pos + scale
        val posBuf: FloatBuffer = ByteBuffer.allocateDirect(data.posScale.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(data.posScale); position(0) }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[1])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.posScale.size * 4, posBuf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glVertexAttribDivisor(2, 1)

        // Instance yaw + phase + heightScale + tint
        val rotBuf: FloatBuffer = ByteBuffer.allocateDirect(data.rotTint.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(data.rotTint); position(0) }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[2])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.rotTint.size * 4, rotBuf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glVertexAttribDivisor(3, 1)

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return InstancedBatch(ids[0], ids[1], ids[2], vao, mesh.vertexCount, data.count)
    }

    fun clearGl() {
        val all = ArrayList<InstancedBatch>(buildingBatches)
        listOfNotNull(roadBatch, carBatch, solarBatch, windTowerBatch, windBladeBatch, dockBatch, boatBatch, wakeBatch)
            .forEach { all.add(it) }
        for (b in all) {
            GLES30.glDeleteBuffers(3, intArrayOf(b.meshVbo, b.instPosVbo, b.instRotVbo), 0)
            GLES30.glDeleteVertexArrays(1, intArrayOf(b.vao), 0)
        }
        buildingBatches.clear()
        roadBatch = null; carBatch = null; solarBatch = null
        windTowerBatch = null; windBladeBatch = null
        dockBatch = null; boatBatch = null; wakeBatch = null
        isUploaded = false
    }

    private fun createHouseVariant(variant: Int): SimpleMesh = MeshBuilder().apply {
        when (variant) {
            0 -> {
                addBox(0f, 3.8f, 0f, 11f, 7.6f, 9f)
                addConeY(7.6f, 11.4f, 7.2f, 4)
            }
            1 -> {
                addBox(0f, 5.5f, 0f, 14f, 11f, 11f)
                addBox(0f, 11.5f, 0f, 15f, 1.0f, 12f)
            }
            2 -> {
                addBox(0f, 9.5f, 0f, 14f, 19f, 14f)
                addBox(0f, 20.5f, 0f, 9f, 3.5f, 9f)
            }
            3 -> {
                addBox(0f, 15f, 0f, 15f, 30f, 13f)
                addBox(0f, 31.2f, 0f, 12f, 2.5f, 10f)
            }
            else -> {
                addBox(0f, 22f, 0f, 16f, 44f, 16f)
                addBox(0f, 46f, 0f, 10f, 5f, 10f)
                addBox(0f, 52f, 0f, 1.1f, 8f, 1.1f)
            }
        }
    }.build()

    private fun createCarMesh(): SimpleMesh = MeshBuilder().apply {
        addBox(0f, 0.55f, 0f, 2.1f, 0.9f, 4.6f)
        addBox(0f, 1.20f, -0.2f, 1.7f, 0.65f, 2.2f)
    }.build()

    private fun createSolarPanelMesh(): SimpleMesh = MeshBuilder().apply {
        addBox(0f, 1.4f, 0f, 0.4f, 2.8f, 0.4f)
        addQuad(-6.5f, 2.0f, 4.0f, 6.5f, 2.0f, 4.0f, 6.5f, 4.2f, -4.0f, -6.5f, 4.2f, -4.0f)
    }.build()

    private fun createDockMesh(): SimpleMesh = MeshBuilder().apply {
        addBox(0f, 0.6f, 0f, 140f, 1.2f, 16f)
        addBox(-52f, 4.2f, -2f, 18f, 6.8f, 10f)
        addBox(55f, 6.5f, 0f, 4.5f, 12f, 4.5f)
    }.build()

    private fun createBoatMesh(): SimpleMesh = MeshBuilder().apply {
        addTaperedCylinderZ(-9f, 0.4f, 0.8f, 0.2f, 6f, 2.6f, 1.4f, 0.2f, 8)
        addBox(0f, 2.4f, 1.5f, 3.2f, 2.4f, 4.2f)
    }.build()

    private fun createWakeMesh(): SimpleMesh = MeshBuilder().apply {
        addQuad(-0.8f, 0.08f, 6f, 0.8f, 0.08f, 6f, 5.2f, 0.08f, 28f, -5.2f, 0.08f, 28f)
    }.build()
}
