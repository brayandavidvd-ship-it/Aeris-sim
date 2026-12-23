package com.example.render

import android.opengl.GLES30
import com.example.world.WorldMacroLayout
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Mundo vivo 3D instanciado a escala real EXCLUSIVO del modo Ultra ("Muy denso").
 * Consume [WorldMacroLayout.getOrBuild] (semilla fija determinista) y dibuja cada
 * categoría con geometría indexada mediante glDrawElementsInstanced (VBO + EBO + divisor=1):
 *  - 20 núcleos urbanos: casas (6–12 m), medianos/malls (35–80 m), rascacielos A/B (80–280 m + baliza roja).
 *  - Red vial MST + extra con polygonOffset y autos animados en GPU (< 3.5 km).
 *  - Plantas solares (200–500 m) y parques eólicos (torres 75–110 m, aspas 40–50 m en GPU).
 *  - Plantas nucleares: torres hiperbólicas r(y)=a*sqrt(1+(y/b)^2) de 110–150 m + domos + vapor GPU.
 *  - 3 puertos con grúas y 16 buques a escala real (cargueros, petroleros/ferries) con estela translúcida.
 */
class UltraWorldSystem {

    private class InstancedBatch(
        val vbo: Int,
        val ebo: Int,
        val instPosVbo: Int,
        val instRotVbo: Int,
        val vao: Int,
        val indexCount: Int,
        val instanceCount: Int
    )

    private class IndexedMesh(val vertices: FloatArray, val indices: IntArray)

    private class IndexedBuilder {
        private val verts = ArrayList<Float>(1024)
        private val inds = ArrayList<Int>(512)

        private fun pushVertex(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float): Int {
            val idx = verts.size / 6
            verts.add(x); verts.add(y); verts.add(z)
            verts.add(nx); verts.add(ny); verts.add(nz)
            return idx
        }

        fun addTri(
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float
        ) {
            val ux = x2 - x1; val uy = y2 - y1; val uz = z2 - z1
            val vx = x3 - x1; val vy = y3 - y1; val vz = z3 - z1
            var nx = uy * vz - uz * vy
            var ny = uz * vx - ux * vz
            var nz = ux * vy - uy * vx
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f) { nx /= len; ny /= len; nz /= len } else { ny = 1f }
            val i0 = pushVertex(x1, y1, z1, nx, ny, nz)
            val i1 = pushVertex(x2, y2, z2, nx, ny, nz)
            val i2 = pushVertex(x3, y3, z3, nx, ny, nz)
            inds.add(i0); inds.add(i1); inds.add(i2)
        }

        fun addQuad(
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float,
            x4: Float, y4: Float, z4: Float
        ) {
            val ux = x2 - x1; val uy = y2 - y1; val uz = z2 - z1
            val vx = x3 - x1; val vy = y3 - y1; val vz = z3 - z1
            var nx = uy * vz - uz * vy
            var ny = uz * vx - ux * vz
            var nz = ux * vy - uy * vx
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f) { nx /= len; ny /= len; nz /= len } else { ny = 1f }
            val i0 = pushVertex(x1, y1, z1, nx, ny, nz)
            val i1 = pushVertex(x2, y2, z2, nx, ny, nz)
            val i2 = pushVertex(x3, y3, z3, nx, ny, nz)
            val i3 = pushVertex(x4, y4, z4, nx, ny, nz)
            inds.add(i0); inds.add(i1); inds.add(i2)
            inds.add(i0); inds.add(i2); inds.add(i3)
        }

        fun addBox(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float) {
            val hx = sx * 0.5f; val hy = sy * 0.5f; val hz = sz * 0.5f
            val x0 = cx - hx; val x1 = cx + hx
            val y0 = cy - hy; val y1 = cy + hy
            val z0 = cz - hz; val z1 = cz + hz
            addQuad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1)
            addQuad(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0)
            addQuad(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1)
            addQuad(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0)
            addQuad(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0)
            addQuad(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1)
        }

        /** Cilindro/torre de revolución indexada (CCW exterior). */
        fun addLatheY(radii: FloatArray, heights: FloatArray, segments: Int, closeBottom: Boolean = false, closeTop: Boolean = false) {
            val rings = radii.size
            val baseIdx = verts.size / 6
            for (r in 0 until rings) {
                val rad = radii[r]
                val y = heights[r]
                val dr = when (r) {
                    0 -> radii[1] - radii[0]
                    rings - 1 -> radii[rings - 1] - radii[rings - 2]
                    else -> radii[r + 1] - radii[r - 1]
                }
                val dy = when (r) {
                    0 -> heights[1] - heights[0]
                    rings - 1 -> heights[rings - 1] - heights[rings - 2]
                    else -> heights[r + 1] - heights[r - 1]
                }
                val nLen = sqrt(dy * dy + dr * dr).coerceAtLeast(1e-4f)
                val ny = -dr / nLen
                val nr = dy / nLen
                for (s in 0..segments) {
                    val ang = (s.toFloat() / segments) * (PI.toFloat() * 2f)
                    val ca = cos(ang); val sa = sin(ang)
                    pushVertex(ca * rad, y, sa * rad, ca * nr, ny, sa * nr)
                }
            }
            val stride = segments + 1
            for (r in 0 until rings - 1) {
                for (s in 0 until segments) {
                    val a = baseIdx + r * stride + s
                    val b = a + 1
                    val c = a + stride
                    val d = c + 1
                    inds.add(a); inds.add(c); inds.add(b)
                    inds.add(b); inds.add(c); inds.add(d)
                }
            }
            if (closeBottom && radii[0] > 0.01f) {
                val center = pushVertex(0f, heights[0], 0f, 0f, -1f, 0f)
                for (s in 0 until segments) {
                    val ang0 = (s.toFloat() / segments) * (PI.toFloat() * 2f)
                    val ang1 = ((s + 1).toFloat() / segments) * (PI.toFloat() * 2f)
                    val i0 = pushVertex(cos(ang0) * radii[0], heights[0], sin(ang0) * radii[0], 0f, -1f, 0f)
                    val i1 = pushVertex(cos(ang1) * radii[0], heights[0], sin(ang1) * radii[0], 0f, -1f, 0f)
                    inds.add(center); inds.add(i0); inds.add(i1)
                }
            }
            if (closeTop && radii[rings - 1] > 0.01f) {
                val topY = heights[rings - 1]
                val topR = radii[rings - 1]
                val center = pushVertex(0f, topY, 0f, 0f, 1f, 0f)
                for (s in 0 until segments) {
                    val ang0 = (s.toFloat() / segments) * (PI.toFloat() * 2f)
                    val ang1 = ((s + 1).toFloat() / segments) * (PI.toFloat() * 2f)
                    val i0 = pushVertex(cos(ang0) * topR, topY, sin(ang0) * topR, 0f, 1f, 0f)
                    val i1 = pushVertex(cos(ang1) * topR, topY, sin(ang1) * topR, 0f, 1f, 0f)
                    inds.add(center); inds.add(i1); inds.add(i0)
                }
            }
        }

        fun addSphere(cx: Float, cy: Float, cz: Float, rx: Float, ry: Float, rz: Float, latSeg: Int = 8, lonSeg: Int = 12) {
            val baseIdx = verts.size / 6
            for (i in 0..latSeg) {
                val theta = (i.toFloat() / latSeg) * PI.toFloat()
                val sinT = sin(theta); val cosT = cos(theta)
                for (j in 0..lonSeg) {
                    val phi = (j.toFloat() / lonSeg) * PI.toFloat() * 2f
                    val nx = sinT * cos(phi); val ny = cosT; val nz = sinT * sin(phi)
                    pushVertex(cx + nx * rx, cy + ny * ry, cz + nz * rz, nx, ny, nz)
                }
            }
            val stride = lonSeg + 1
            for (i in 0 until latSeg) {
                for (j in 0 until lonSeg) {
                    val a = baseIdx + i * stride + j
                    val b = a + 1
                    val c = a + stride
                    val d = c + 1
                    inds.add(a); inds.add(b); inds.add(c)
                    inds.add(b); inds.add(d); inds.add(c)
                }
            }
        }

        fun build(): IndexedMesh = IndexedMesh(verts.toFloatArray(), inds.toIntArray())
    }

    @Volatile var isPrepared: Boolean = false
        private set
    @Volatile var isUploaded: Boolean = false
        private set
    @Volatile var totalInstanceCount: Int = 0
        private set
    @Volatile var lastDrawCalls: Int = 0
        private set

    @Volatile private var layout: WorldMacroLayout? = null

    private var houseBatch: InstancedBatch? = null
    private var midRiseBatch: InstancedBatch? = null
    private var skyscraperABatch: InstancedBatch? = null
    private var skyscraperBBatch: InstancedBatch? = null
    private var roadBatch: InstancedBatch? = null
    private var carBatch: InstancedBatch? = null
    private var solarBatch: InstancedBatch? = null
    private var windTowerBatch: InstancedBatch? = null
    private var windBladeBatch: InstancedBatch? = null
    private var coolingTowerBatch: InstancedBatch? = null
    private var reactorDomeBatch: InstancedBatch? = null
    private var steamPlumeBatch: InstancedBatch? = null
    private var dockBatch: InstancedBatch? = null
    private var cargoShipBatch: InstancedBatch? = null
    private var tankerShipBatch: InstancedBatch? = null
    private var wakeBatch: InstancedBatch? = null

    fun getLayout(): WorldMacroLayout? = layout

    /** Construye el diseño determinista macro en segundo plano (sin OpenGL). */
    fun prepareCpuData() {
        if (isPrepared) return
        val built = WorldMacroLayout.getOrBuild()
        layout = built
        totalInstanceCount = built.totalInstances
        isPrepared = true
    }

    /** Sube las mallas indexadas y buffers instanciados a GLES 3.0. */
    fun uploadToGlIfReady() {
        if (isUploaded) return
        val l = layout ?: run {
            prepareCpuData()
            layout ?: return
        }

        houseBatch = uploadBatchIfAny(createHouseMesh(), l.housePos, l.houseRot)
        midRiseBatch = uploadBatchIfAny(createMidRiseMesh(), l.midRisePos, l.midRiseRot)
        skyscraperABatch = uploadBatchIfAny(createSkyscraperAMesh(), l.skyscraperAPos, l.skyscraperARot)
        skyscraperBBatch = uploadBatchIfAny(createSkyscraperBMesh(), l.skyscraperBPos, l.skyscraperBRot)
        val roadMesh = if (l.roadRibbonIndices.isNotEmpty()) {
            IndexedMesh(l.roadRibbonVertices, l.roadRibbonIndices)
        } else {
            createRoadStripMesh()
        }
        roadBatch = if (l.roadRibbonIndices.isNotEmpty()) {
            uploadBatchIfAny(
                roadMesh,
                floatArrayOf(0f, 0f, 0f, 1f),
                floatArrayOf(0f, 0f, 1f, 0.5f)
            )
        } else {
            uploadBatchIfAny(roadMesh, l.roadPos, l.roadRot)
        }
        carBatch = uploadBatchIfAny(createCarMesh(), l.carPos, l.carRot)
        solarBatch = uploadBatchIfAny(createSolarBankMesh(), l.solarPos, l.solarRot)
        windTowerBatch = uploadBatchIfAny(createWindTowerMesh(), l.windTowerPos, l.windTowerRot)
        windBladeBatch = uploadBatchIfAny(createWindBladesMesh(), l.windBladePos, l.windBladeRot)
        coolingTowerBatch = uploadBatchIfAny(createHyperbolicTowerMesh(), l.coolingTowerPos, l.coolingTowerRot)
        reactorDomeBatch = uploadBatchIfAny(createReactorDomeMesh(), l.reactorDomePos, l.reactorDomeRot)
        steamPlumeBatch = uploadBatchIfAny(createSteamPuffMesh(), l.steamPlumePos, l.steamPlumeRot)
        dockBatch = uploadBatchIfAny(createPortDockMesh(), l.dockPos, l.dockRot)
        cargoShipBatch = uploadBatchIfAny(createCargoShipMesh(), l.cargoShipPos, l.cargoShipRot)
        tankerShipBatch = uploadBatchIfAny(createTankerShipMesh(), l.tankerShipPos, l.tankerShipRot)
        wakeBatch = uploadBatchIfAny(createShipWakeMesh(), l.wakePos, l.wakeRot)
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

        var draws = 0

        // 1. Carreteras MST adaptativas con faldones 1.8 m y polygonOffset encapsulado (evita z-fighting)
        roadBatch?.let {
            GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
            GLES30.glPolygonOffset(-2.0f, -2.0f)
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 120000f)
            GLES30.glUniform1f(shader.uniform("uSpinMode"), 0f)
            GLES30.glUniform1f(shader.uniform("uKind"), 7f)
            GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.17f, 0.18f, 0.20f, 1f)
            GLES30.glUniform4f(shader.uniform("uAltColor"), 0.22f, 0.23f, 0.26f, 1f)
            drawBatch(it); draws++
            GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        }

        // 2. Casas residenciales (6–12 m, culling 6.0 km LOD cercano)
        GLES30.glUniform1f(shader.uniform("uSpinMode"), 0f)
        GLES30.glUniform1f(shader.uniform("uKind"), 0f)
        houseBatch?.let {
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 6000f)
            GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.78f, 0.73f, 0.65f, 1f)
            GLES30.glUniform4f(shader.uniform("uAltColor"), 0.60f, 0.56f, 0.50f, 1f)
            drawBatch(it); draws++
        }

        // 3. Edificios medianos / centros comerciales (35–80 m, visible hasta 10.5 km)
        midRiseBatch?.let {
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 10500f)
            GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.72f, 0.74f, 0.76f, 1f)
            GLES30.glUniform4f(shader.uniform("uAltColor"), 0.50f, 0.54f, 0.60f, 1f)
            drawBatch(it); draws++
        }

        // 4. Rascacielos A & B (80–280 m, siluetas visibles hasta 16.5 km + baliza roja nocturna)
        GLES30.glUniform1f(shader.uniform("uMaxDist"), 16500f)
        GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.42f, 0.49f, 0.58f, 1f)
        GLES30.glUniform4f(shader.uniform("uAltColor"), 0.28f, 0.34f, 0.43f, 1f)
        skyscraperABatch?.let { drawBatch(it); draws++ }
        skyscraperBBatch?.let { drawBatch(it); draws++ }

        // 5. Autos animados en GPU (< 3.5 km)
        carBatch?.let {
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 3500f)
            GLES30.glUniform1f(shader.uniform("uSpinMode"), 2f)
            GLES30.glUniform1f(shader.uniform("uKind"), 1f)
            GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.72f, 0.24f, 0.20f, 1f)
            GLES30.glUniform4f(shader.uniform("uAltColor"), 0.84f, 0.86f, 0.90f, 1f)
            drawBatch(it); draws++
        }

        // 6. Granjas solares (200–500 m, reflejo azul oscuro)
        solarBatch?.let {
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 12000f)
            GLES30.glUniform1f(shader.uniform("uSpinMode"), 0f)
            GLES30.glUniform1f(shader.uniform("uKind"), 2f)
            GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.06f, 0.14f, 0.28f, 1f)
            GLES30.glUniform4f(shader.uniform("uAltColor"), 0.09f, 0.19f, 0.34f, 1f)
            drawBatch(it); draws++
        }

        // 7. Parques eólicos (torres 75–110 m + aspas 40–50 m girando en GPU)
        windTowerBatch?.let {
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 14500f)
            GLES30.glUniform1f(shader.uniform("uSpinMode"), 0f)
            GLES30.glUniform1f(shader.uniform("uKind"), 3f)
            GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.86f, 0.88f, 0.90f, 1f)
            GLES30.glUniform4f(shader.uniform("uAltColor"), 0.78f, 0.81f, 0.84f, 1f)
            drawBatch(it); draws++
        }
        windBladeBatch?.let {
            GLES30.glUniform1f(shader.uniform("uSpinMode"), 1f)
            drawBatch(it); draws++
        }

        // 8. Plantas nucleares (torres hiperbólicas 110–150 m + domos de reactor)
        GLES30.glUniform1f(shader.uniform("uMaxDist"), 16000f)
        GLES30.glUniform1f(shader.uniform("uSpinMode"), 0f)
        GLES30.glUniform1f(shader.uniform("uKind"), 3f)
        GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.74f, 0.75f, 0.73f, 1f)
        GLES30.glUniform4f(shader.uniform("uAltColor"), 0.64f, 0.65f, 0.62f, 1f)
        coolingTowerBatch?.let { drawBatch(it); draws++ }
        reactorDomeBatch?.let {
            GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.80f, 0.81f, 0.82f, 1f)
            drawBatch(it); draws++
        }

        // 9. Puertos y buques a escala real (cargueros y petroleros/ferries)
        dockBatch?.let {
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 14000f)
            GLES30.glUniform1f(shader.uniform("uSpinMode"), 0f)
            GLES30.glUniform1f(shader.uniform("uKind"), 4f)
            GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.42f, 0.40f, 0.37f, 1f)
            GLES30.glUniform4f(shader.uniform("uAltColor"), 0.56f, 0.30f, 0.20f, 1f)
            drawBatch(it); draws++
        }
        cargoShipBatch?.let {
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 15000f)
            GLES30.glUniform1f(shader.uniform("uSpinMode"), 3f)
            GLES30.glUniform1f(shader.uniform("uKind"), 4f)
            GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.24f, 0.30f, 0.38f, 1f)
            GLES30.glUniform4f(shader.uniform("uAltColor"), 0.68f, 0.34f, 0.22f, 1f)
            drawBatch(it); draws++
        }
        tankerShipBatch?.let {
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 15000f)
            GLES30.glUniform1f(shader.uniform("uSpinMode"), 3f)
            GLES30.glUniform1f(shader.uniform("uKind"), 4f)
            GLES30.glUniform4f(shader.uniform("uBaseColor"), 0.58f, 0.22f, 0.18f, 1f)
            GLES30.glUniform4f(shader.uniform("uAltColor"), 0.84f, 0.86f, 0.90f, 1f)
            drawBatch(it); draws++
        }

        // 10. Capas translúcidas: estelas de buques + vapor nuclear ascendente (GPU)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        wakeBatch?.let {
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 13000f)
            GLES30.glUniform1f(shader.uniform("uSpinMode"), 3f)
            GLES30.glUniform1f(shader.uniform("uKind"), 5f)
            drawBatch(it); draws++
        }
        steamPlumeBatch?.let {
            GLES30.glUniform1f(shader.uniform("uMaxDist"), 16000f)
            GLES30.glUniform1f(shader.uniform("uSpinMode"), 4f)
            GLES30.glUniform1f(shader.uniform("uKind"), 6f)
            drawBatch(it); draws++
        }
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)

        lastDrawCalls = draws
    }

    private fun drawBatch(b: InstancedBatch) {
        GLES30.glBindVertexArray(b.vao)
        GLES30.glDrawElementsInstanced(
            GLES30.GL_TRIANGLES,
            b.indexCount,
            GLES30.GL_UNSIGNED_INT,
            0,
            b.instanceCount
        )
        GLES30.glBindVertexArray(0)
    }

    private fun uploadBatchIfAny(mesh: IndexedMesh, posScale: FloatArray, rotTint: FloatArray): InstancedBatch? {
        val count = posScale.size / 4
        if (count <= 0 || mesh.indices.isEmpty()) return null

        val bufs = IntArray(4)
        GLES30.glGenBuffers(4, bufs, 0)
        val vaoArr = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoArr, 0)
        val vao = vaoArr[0]
        GLES30.glBindVertexArray(vao)

        // Vértices pos + normal
        val vBuf: FloatBuffer = ByteBuffer.allocateDirect(mesh.vertices.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(mesh.vertices); position(0) }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bufs[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, mesh.vertices.size * 4, vBuf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 24, 12)

        // Índices EBO
        val iBuf: IntBuffer = ByteBuffer.allocateDirect(mesh.indices.size * 4)
            .order(ByteOrder.nativeOrder()).asIntBuffer().apply { put(mesh.indices); position(0) }
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, bufs[1])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.indices.size * 4, iBuf, GLES30.GL_STATIC_DRAW)

        // Instancia vec4 posScale (divisor = 1)
        val pBuf: FloatBuffer = ByteBuffer.allocateDirect(posScale.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(posScale); position(0) }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bufs[2])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, posScale.size * 4, pBuf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glVertexAttribDivisor(2, 1)

        // Instancia vec4 rotTint (divisor = 1)
        val rBuf: FloatBuffer = ByteBuffer.allocateDirect(rotTint.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(rotTint); position(0) }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bufs[3])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, rotTint.size * 4, rBuf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glVertexAttribDivisor(3, 1)

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return InstancedBatch(bufs[0], bufs[1], bufs[2], bufs[3], vao, mesh.indices.size, count)
    }

    fun clearGl() {
        val all = listOfNotNull(
            houseBatch, midRiseBatch, skyscraperABatch, skyscraperBBatch,
            roadBatch, carBatch, solarBatch, windTowerBatch, windBladeBatch,
            coolingTowerBatch, reactorDomeBatch, steamPlumeBatch,
            dockBatch, cargoShipBatch, tankerShipBatch, wakeBatch
        )
        for (b in all) {
            GLES30.glDeleteBuffers(4, intArrayOf(b.vbo, b.ebo, b.instPosVbo, b.instRotVbo), 0)
            GLES30.glDeleteVertexArrays(1, intArrayOf(b.vao), 0)
        }
        houseBatch = null; midRiseBatch = null; skyscraperABatch = null; skyscraperBBatch = null
        roadBatch = null; carBatch = null; solarBatch = null; windTowerBatch = null; windBladeBatch = null
        coolingTowerBatch = null; reactorDomeBatch = null; steamPlumeBatch = null
        dockBatch = null; cargoShipBatch = null; tankerShipBatch = null; wakeBatch = null
        isUploaded = false
    }

    // ---------- Mallas procedurales indexadas a escala real (metros) ----------

    /** Casa residencial real: 9.5 m × 6.2 m × 8.5 m con techo a dos aguas. */
    private fun createHouseMesh(): IndexedMesh = IndexedBuilder().apply {
        addBox(0f, 2.2f, 0f, 9.5f, 4.4f, 8.5f)
        // Techo a dos aguas
        addQuad(-5.0f, 4.4f, 4.5f, 5.0f, 4.4f, 4.5f, 5.0f, 6.2f, 0f, -5.0f, 6.2f, 0f)
        addQuad(5.0f, 4.4f, -4.5f, -5.0f, 4.4f, -4.5f, -5.0f, 6.2f, 0f, 5.0f, 6.2f, 0f)
        addTri(-5.0f, 4.4f, -4.5f, -5.0f, 4.4f, 4.5f, -5.0f, 6.2f, 0f)
        addTri(5.0f, 4.4f, 4.5f, 5.0f, 4.4f, -4.5f, 5.0f, 6.2f, 0f)
    }.build()

    /** Edificio mediano / centro comercial: 48 m × 22 m × 38 m con parapeto y casetas de azotea. */
    private fun createMidRiseMesh(): IndexedMesh = IndexedBuilder().apply {
        addBox(0f, 10.5f, 0f, 48f, 21f, 38f)
        addBox(0f, 21.8f, 0f, 49.2f, 1.6f, 39.2f)
        addBox(-10f, 24.0f, 4f, 10f, 3.0f, 8f)
        addBox(12f, 23.6f, -6f, 8f, 2.4f, 7f)
    }.build()

    /** Rascacielos A: base 36 × 36 m, altura ~167 m con retranqueos, antena y baliza puntual en punta. */
    private fun createSkyscraperAMesh(): IndexedMesh = IndexedBuilder().apply {
        addBox(0f, 52f, 0f, 36f, 104f, 36f)
        addBox(0f, 120f, 0f, 28f, 34f, 28f)
        addBox(0f, 146f, 0f, 18f, 18f, 18f)
        addBox(0f, 160f, 0f, 2.0f, 14f, 2.0f)
        addBox(0f, 167.8f, 0f, 1.8f, 1.6f, 1.8f)
    }.build()

    /** Rascacielos B: base 44 × 40 m, altura ~225 m escalonado con aguja y baliza puntual en punta. */
    private fun createSkyscraperBMesh(): IndexedMesh = IndexedBuilder().apply {
        addBox(0f, 65f, 0f, 44f, 130f, 40f)
        addBox(0f, 152f, 0f, 32f, 48f, 30f)
        addBox(0f, 190f, 0f, 20f, 28f, 20f)
        addBox(0f, 214f, 0f, 2.2f, 22f, 2.2f)
        addBox(0f, 225.9f, 0f, 2.0f, 1.8f, 2.0f)
    }.build()

    /** Carretera base: 11 m ancho × 200 m largo (escalada en shader por length/200). */
    private fun createRoadStripMesh(): IndexedMesh = IndexedBuilder().apply {
        addQuad(-5.5f, 0.0f, 100f, 5.5f, 0.0f, 100f, 5.5f, 0.0f, -100f, -5.5f, 0.0f, -100f)
    }.build()

    /** Automóvil realista (2.1 × 4.6 m). */
    private fun createCarMesh(): IndexedMesh = IndexedBuilder().apply {
        addBox(0f, 0.55f, 0f, 2.1f, 0.9f, 4.6f)
        addBox(0f, 1.25f, -0.2f, 1.7f, 0.65f, 2.3f)
    }.build()

    /** Banco de paneles solares a escala real (26 × 12 m inclinados al sol). */
    private fun createSolarBankMesh(): IndexedMesh = IndexedBuilder().apply {
        addBox(-9f, 1.4f, 0f, 0.5f, 2.8f, 0.5f)
        addBox(9f, 1.4f, 0f, 0.5f, 2.8f, 0.5f)
        addQuad(-13f, 2.2f, 6.0f, 13f, 2.2f, 6.0f, 13f, 5.4f, -6.0f, -13f, 5.4f, -6.0f)
    }.build()

    /** Torre de aerogenerador (altura base 88 m) + góndola. */
    private fun createWindTowerMesh(): IndexedMesh = IndexedBuilder().apply {
        val radii = floatArrayOf(2.8f, 2.2f, 1.6f, 1.2f)
        val heights = floatArrayOf(0f, 28f, 60f, 86f)
        addLatheY(radii, heights, 10, closeBottom = false, closeTop = true)
        addBox(0f, 87.5f, 1.2f, 3.2f, 3.0f, 7.6f)
    }.build()

    /** Rotor de 3 aspas (radio real 44 m) con pivote en el origen para girar en GPU. */
    private fun createWindBladesMesh(): IndexedMesh = IndexedBuilder().apply {
        addSphere(0f, 0f, 4.6f, 1.9f, 1.9f, 2.2f, 6, 8)
        for (i in 0 until 3) {
            val ang = (i * 120f) * (PI.toFloat() / 180f)
            val dx = sin(ang); val dy = cos(ang)
            val px = cos(ang) * 1.4f; val py = -sin(ang) * 1.4f
            val tx = dx * 44f; val ty = dy * 44f
            val mx = dx * 10f; val my = dy * 10f
            addQuad(
                px * 0.5f, py * 0.5f, 4.2f,
                -px * 0.5f, -py * 0.5f, 4.2f,
                mx - px, my - py, 4.4f,
                mx + px, my + py, 4.4f
            )
            addTri(mx + px, my + py, 4.4f, mx - px, my - py, 4.4f, tx, ty, 4.6f)
            addTri(mx - px, my - py, 4.4f, mx + px, my + py, 4.4f, tx, ty, 4.6f)
        }
    }.build()

    /** Torre de enfriamiento nuclear hiperbólica: r(y) = a * sqrt(1 + (y/b)^2), 132 m alto. */
    private fun createHyperbolicTowerMesh(): IndexedMesh = IndexedBuilder().apply {
        val totalH = 132f
        val waistY = 92f
        val a = 24f
        val b = 52f
        val rings = 10
        val radii = FloatArray(rings)
        val heights = FloatArray(rings)
        for (i in 0 until rings) {
            val y = (i.toFloat() / (rings - 1)) * totalH
            val dy = (y - waistY) / b
            radii[i] = a * sqrt(1f + dy * dy)
            heights[i] = y
        }
        addLatheY(radii, heights, 18, closeBottom = false, closeTop = false)
        // Anillo superior de refuerzo
        addLatheY(floatArrayOf(radii.last(), radii.last() + 1.8f, radii.last()), floatArrayOf(totalH - 2f, totalH, totalH + 1f), 18)
    }.build()

    /** Edificio de contención / domo del reactor nuclear (44 m diámetro, 56 m alto). */
    private fun createReactorDomeMesh(): IndexedMesh = IndexedBuilder().apply {
        addLatheY(floatArrayOf(22f, 22f), floatArrayOf(0f, 34f), 16, closeBottom = false, closeTop = false)
        addSphere(0f, 34f, 0f, 22f, 22f, 22f, 8, 16)
        addBox(34f, 12f, 0f, 32f, 24f, 28f) // Casa de turbinas anexa
    }.build()

    /** Nube base de vapor nuclear (se escala y asciende en GPU con uSpinMode = 4). */
    private fun createSteamPuffMesh(): IndexedMesh = IndexedBuilder().apply {
        addSphere(0f, 0f, 0f, 16f, 11f, 16f, 5, 8)
    }.build()

    /** Muelle portuario grande (~220 m) con almacenes y grúas pórtico de contenedores. */
    private fun createPortDockMesh(): IndexedMesh = IndexedBuilder().apply {
        addBox(0f, 1.5f, 0f, 220f, 3.0f, 34f)
        addBox(-65f, 7.5f, -5f, 52f, 10f, 18f)
        // Grúas pórtico
        for (gx in floatArrayOf(25f, 75f)) {
            addBox(gx, 19f, -6f, 3.5f, 34f, 14f)
            addBox(gx, 36f, 10f, 4.0f, 3.2f, 42f)
        }
    }.build()

    /** Carguero de contenedores a escala real (base 180 × 26 m). */
    private fun createCargoShipMesh(): IndexedMesh = IndexedBuilder().apply {
        addBox(0f, 4.5f, 0f, 26f, 9f, 152f) // Casco
        addBox(0f, 4.5f, -84f, 18f, 8.8f, 24f) // Proa afilada
        // Pilas de contenedores
        addBox(-6f, 12.5f, -32f, 10f, 7f, 42f)
        addBox(6f, 14.0f, -18f, 10f, 10f, 56f)
        addBox(-6f, 12.5f, 20f, 10f, 7f, 38f)
        // Puente de mando trasero
        addBox(0f, 18.5f, 58f, 22f, 20f, 16f)
        addBox(0f, 30.5f, 59f, 8f, 5f, 6f)
    }.build()

    /** Petrolero / ferry costero a escala real (base 180 × 28 m). */
    private fun createTankerShipMesh(): IndexedMesh = IndexedBuilder().apply {
        addBox(0f, 4.2f, 0f, 28f, 8.4f, 156f)
        addBox(0f, 4.2f, -88f, 19f, 8.2f, 26f)
        // Tubería de cubierta y puente
        addBox(0f, 9.6f, -12f, 3.5f, 2.2f, 108f)
        addBox(0f, 17.5f, 60f, 24f, 19f, 18f)
        addBox(0f, 28.5f, 62f, 5f, 6f, 5f)
    }.build()

    /** Estela translúcida trasera de los buques. */
    private fun createShipWakeMesh(): IndexedMesh = IndexedBuilder().apply {
        addQuad(-10f, 0.1f, 88f, 10f, 0.1f, 88f, 28f, 0.1f, 245f, -28f, 0.1f, 245f)
    }.build()
}
