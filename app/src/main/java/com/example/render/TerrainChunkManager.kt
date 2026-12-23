package com.example.render

import android.opengl.GLES30
import com.example.physics.Frustum
import com.example.physics.Vec3
import com.example.world.SimplexNoise
import com.example.world.WorldTerrainSampler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/**
 * Niveles gráficos claramente diferenciados (Auto inicia en Alto con bajada dinámica).
 */
enum class QualityLevel(
    val displayName: String,
    val chunkRadius: Int,
    val resolutionScale: Float,
    val shadowMode: Int,        // 0=off, 1=sombra proyectada simple, 2=1 shadow map PCF4, 3=2 cascadas
    val treeTiers: Int,         // 1, 2 o 3 conos por pino
    val treeMaxDist: Float,
    val cloudQuality: Int,      // 0=básico, 1=medio, 2=alto parallax, 3=ultra silver-lining
    val waterQuality: Int,      // 0=básico Fresnel, 1=oleaje, 2=especular, 3=reflejos ricos
    val postMode: Int,          // 0=off, 1=ACES+lluvia+flare, 2=ACES+bloom contenido
    val contrailsEnabled: Boolean
) {
    AUTO("Auto", 6, 1.0f, 2, 3, 4200f, 2, 2, 1, true),
    LOW("Bajo", 4, 0.75f, 0, 1, 2200f, 0, 0, 0, false),
    MEDIUM("Medio", 5, 0.90f, 1, 2, 3000f, 1, 1, 1, false),
    HIGH("Alto", 6, 1.0f, 2, 3, 4200f, 2, 2, 1, true),
    ULTRA("Ultra", 7, 1.0f, 3, 3, 5200f, 3, 3, 2, true)
}

/**
 * Gestor infinito de terreno por chunks con generación en CPU (corrutinas),
 * 4 niveles LOD, faldones anti-grietas, frustum culling y árboles deterministas
 * fijos por chunk (sin reordenamiento ni línea de barrido al mover la cámara).
 */
class TerrainChunkManager {
    companion object {
        const val CHUNK_SIZE = 1024f
        private val LOD_RES = intArrayOf(32, 16, 8, 4)
        const val SKIRT_DROP = 110f
        private const val MAX_UPLOADS_PER_FRAME = 4
        const val AABB_MIN_Y_FLOOR = WorldTerrainSampler.SEA_LEVEL - 20f
        const val AABB_TOP_MARGIN = 150f

        fun cellId(cx: Int, cz: Int): Long =
            (cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL)

        fun desiredLodFor(dx: Int, dz: Int): Int {
            val distChunks = max(abs(dx), abs(dz))
            return when {
                distChunks <= 1 -> 0
                distChunks <= 3 -> 1
                distChunks <= 5 -> 2
                else -> 3
            }
        }
    }

    data class ChunkKey(val cx: Int, val cz: Int, val lod: Int)

    class ChunkCpuData(
        val key: ChunkKey,
        val vertices: FloatArray,
        val indices: ShortArray,
        val centerX: Float,
        val centerY: Float,
        val centerZ: Float,
        val radius: Float,
        val minX: Float,
        val minY: Float,
        val minZ: Float,
        val maxX: Float,
        val maxY: Float,
        val maxZ: Float,
        val treeInstances: FloatArray // vec4: x, y, z, scale
    )

    class ChunkGpu(
        val key: ChunkKey,
        var vbo: Int,
        var ibo: Int,
        var vao: Int,
        val indexCount: Int,
        val centerX: Float,
        val centerY: Float,
        val centerZ: Float,
        val radius: Float,
        val minX: Float,
        val minY: Float,
        val minZ: Float,
        val maxX: Float,
        val maxY: Float,
        val maxZ: Float,
        var treeVbo: Int,
        var treeVaos: IntArray, // VAOs para 1, 2 y 3 conos compartiendo el mismo VBO de instancias
        val treeCount: Int
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    // Indexado por coordenada de celda (cx, cz): el chunk anterior permanece visible hasta subir el reemplazo a GPU
    private val activeChunks = ConcurrentHashMap<Long, ChunkGpu>()
    private val pendingKeys = ConcurrentHashMap.newKeySet<ChunkKey>()
    private val readyQueue = ConcurrentLinkedQueue<ChunkCpuData>()
    private val pendingUploads = ArrayList<ChunkCpuData>(32)
    private var lastGridX = Int.MIN_VALUE
    private var lastGridZ = Int.MIN_VALUE
    private var lastRadius = -1

    // 3 mallas compartidas de pinos (1, 2 y 3 niveles) para diferenciación real por preset
    private val treeMeshes = arrayOf(
        ProceduralMeshFactory.createTreeMesh(1),
        ProceduralMeshFactory.createTreeMesh(2),
        ProceduralMeshFactory.createTreeMesh(3)
    )
    private val sharedTreeVbos = IntArray(3)

    fun initGl() {
        // Al perder/recrear el contexto EGL los handles previos dejan de ser válidos;
        // invalidar cachés sin llamar glDelete* sobre handles muertos y regenerar VBOs.
        activeChunks.clear()
        pendingKeys.clear()
        readyQueue.clear()
        pendingUploads.clear()
        lastGridX = Int.MIN_VALUE
        lastGridZ = Int.MIN_VALUE
        lastRadius = -1
        for (i in 0 until 3) {
            sharedTreeVbos[i] = 0
            val id = IntArray(1)
            GLES30.glGenBuffers(1, id, 0)
            sharedTreeVbos[i] = id[0]
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, sharedTreeVbos[i])
            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER,
                treeMeshes[i].vertexData.size * 4,
                treeMeshes[i].buffer,
                GLES30.GL_STATIC_DRAW
            )
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    fun update(
        camX: Float,
        camZ: Float,
        chunkRadius: Int,
        camFwdX: Float = 0f,
        camFwdZ: Float = -1f
    ) {
        val gridX = floor(camX / CHUNK_SIZE).toInt()
        val gridZ = floor(camZ / CHUNK_SIZE).toInt()
        val fwdLen = kotlin.math.sqrt(camFwdX * camFwdX + camFwdZ * camFwdZ).coerceAtLeast(1e-4f)
        val fx = camFwdX / fwdLen
        val fz = camFwdZ / fwdLen

        if (gridX != lastGridX || gridZ != lastGridZ || chunkRadius != lastRadius) {
            lastGridX = gridX
            lastGridZ = gridZ
            lastRadius = chunkRadius

            // Eliminar únicamente celdas completamente fuera del radio de visión
            val it = activeChunks.entries.iterator()
            while (it.hasNext()) {
                val entry = it.next()
                val k = entry.value.key
                if (max(abs(k.cx - gridX), abs(k.cz - gridZ)) > chunkRadius) {
                    deleteChunkGpu(entry.value)
                    it.remove()
                }
            }

            // Reunir faltantes / cambios de LOD y ordenarlos por cercanía + alineación frontal
            val toGenerate = ArrayList<Pair<ChunkKey, Float>>()
            for (dz in -chunkRadius..chunkRadius) {
                for (dx in -chunkRadius..chunkRadius) {
                    val cx = gridX + dx
                    val cz = gridZ + dz
                    val lod = desiredLodFor(dx, dz)
                    val key = ChunkKey(cx, cz, lod)
                    val cid = cellId(cx, cz)
                    val existing = activeChunks[cid]
                    if (existing != null && existing.key == key) continue
                    if (!pendingKeys.add(key)) continue

                    val wdx = cx * CHUNK_SIZE + CHUNK_SIZE * 0.5f - camX
                    val wdz = cz * CHUNK_SIZE + CHUNK_SIZE * 0.5f - camZ
                    val dist = kotlin.math.sqrt(wdx * wdx + wdz * wdz).coerceAtLeast(1f)
                    val forwardDot = (wdx * fx + wdz * fz) / dist // [-1..1]
                    val priorityScore = dist * (1.15f - 0.35f * forwardDot)
                    toGenerate.add(key to priorityScore)
                }
            }
            toGenerate.sortBy { it.second }
            for ((key, _) in toGenerate) {
                scope.launch {
                    val data = buildChunkCpu(key)
                    readyQueue.add(data)
                }
            }
        }

        // Vaciar cola lista y priorizar subidas GPU por distancia y campo frontal
        while (true) {
            val item = readyQueue.poll() ?: break
            pendingKeys.remove(item.key)
            val ddx = abs(item.key.cx - gridX)
            val ddz = abs(item.key.cz - gridZ)
            if (max(ddx, ddz) > chunkRadius + 1) continue
            pendingUploads.add(item)
        }

        if (pendingUploads.isNotEmpty()) {
            pendingUploads.sortBy { data ->
                val wdx = data.centerX - camX
                val wdz = data.centerZ - camZ
                val dist = kotlin.math.sqrt(wdx * wdx + wdz * wdz).coerceAtLeast(1f)
                val forwardDot = (wdx * fx + wdz * fz) / dist
                dist * (1.15f - 0.35f * forwardDot)
            }

            var uploaded = 0
            while (pendingUploads.isNotEmpty() && uploaded < MAX_UPLOADS_PER_FRAME) {
                val data = pendingUploads.removeAt(0)
                val ddx = data.key.cx - gridX
                val ddz = data.key.cz - gridZ
                if (max(abs(ddx), abs(ddz)) > chunkRadius) continue

                val cid = cellId(data.key.cx, data.key.cz)
                val desiredLod = desiredLodFor(ddx, ddz)
                val existing = activeChunks[cid]
                // Si ya existe el LOD deseado exacto, descartar trabajo obsoleto
                if (existing != null && existing.key.lod == desiredLod && data.key.lod != desiredLod) {
                    continue
                }
                val newGpu = uploadChunkToGl(data)
                val prev = activeChunks.put(cid, newGpu)
                if (prev != null) deleteChunkGpu(prev)
                uploaded++
            }

            // Descartar pendientes muy lejanos para evitar crecimiento sin control
            if (pendingUploads.size > 64) {
                pendingUploads.removeAll { max(abs(it.key.cx - gridX), abs(it.key.cz - gridZ)) > chunkRadius }
            }
        }
    }

    fun drawTerrain(frustum: Frustum) {
        for (chunk in activeChunks.values) {
            if (!frustum.isAabbVisible(chunk.minX, chunk.minY, chunk.minZ, chunk.maxX, chunk.maxY, chunk.maxZ)) continue
            GLES30.glBindVertexArray(chunk.vao)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, chunk.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        }
        GLES30.glBindVertexArray(0)
    }

    /**
     * Dibuja bosques fijos por chunk sin reordenar instancias por cámara.
     * Se añade margen extra (+CHUNK_SIZE) al filtro por distancia porque el shader
     * escala suavemente a 0 cada árbol individual antes de salir del radio.
     */
    fun drawForests(frustum: Frustum, maxDist: Float, camX: Float, camZ: Float, treeTiers: Int) {
        val tierIdx = (treeTiers - 1).coerceIn(0, 2)
        val vertCount = treeMeshes[tierIdx].vertexCount
        val cullDist = maxDist + CHUNK_SIZE * 0.9f
        val cullDistSq = cullDist * cullDist
        for (chunk in activeChunks.values) {
            if (chunk.treeCount == 0) continue
            val vao = chunk.treeVaos[tierIdx]
            if (vao == 0) continue
            val dx = chunk.centerX - camX
            val dz = chunk.centerZ - camZ
            if (dx * dx + dz * dz > cullDistSq) continue
            if (!frustum.isAabbVisible(chunk.minX, chunk.minY, chunk.minZ, chunk.maxX, chunk.maxY, chunk.maxZ)) continue
            GLES30.glBindVertexArray(vao)
            GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLES, 0, vertCount, chunk.treeCount)
        }
        GLES30.glBindVertexArray(0)
    }

    /** Progreso real [0..1] de chunks subidos a GPU alrededor de la pista inicial. */
    fun initialAreaProgress(centerX: Float, centerZ: Float, radiusChunks: Int = 2): Float {
        val gx = floor(centerX / CHUNK_SIZE).toInt()
        val gz = floor(centerZ / CHUNK_SIZE).toInt()
        var total = 0
        var ready = 0
        for (dz in -radiusChunks..radiusChunks) {
            for (dx in -radiusChunks..radiusChunks) {
                total++
                if (activeChunks.containsKey(cellId(gx + dx, gz + dz))) ready++
            }
        }
        return if (total == 0) 1f else ready.toFloat() / total.toFloat()
    }

    fun isInitialAreaReady(centerX: Float, centerZ: Float, radiusChunks: Int = 2): Boolean =
        initialAreaProgress(centerX, centerZ, radiusChunks) >= 0.99f

    fun clearGl() {
        for (chunk in activeChunks.values) deleteChunkGpu(chunk)
        activeChunks.clear()
        pendingKeys.clear()
        readyQueue.clear()
        pendingUploads.clear()
        for (i in 0 until 3) {
            if (sharedTreeVbos[i] != 0) {
                GLES30.glDeleteBuffers(1, intArrayOf(sharedTreeVbos[i]), 0)
                sharedTreeVbos[i] = 0
            }
        }
        lastGridX = Int.MIN_VALUE
        lastGridZ = Int.MIN_VALUE
    }

    fun dispose() {
        scope.cancel()
        activeChunks.clear()
        pendingKeys.clear()
        readyQueue.clear()
        pendingUploads.clear()
    }

    private fun hashInt(n: Int): Float {
        var x = n
        x = (x xor 61) xor (x ushr 16)
        x += x shl 3
        x = x xor (x ushr 4)
        x *= 0x27d4eb2d
        x = x xor (x ushr 15)
        return ((x and 0x7FFFFFFF).toFloat() / 0x7FFFFFFF.toFloat())
    }

    private fun buildChunkCpu(key: ChunkKey): ChunkCpuData {
        val res = LOD_RES[key.lod]
        val stride = res + 1
        val startX = key.cx * CHUNK_SIZE
        val startZ = key.cz * CHUNK_SIZE
        val step = CHUNK_SIZE / res
        val normalStep = max(4f, step * 0.65f)

        val mainVertCount = stride * stride
        val skirtVertCount = stride * 4
        val totalVerts = mainVertCount + skirtVertCount
        val verts = FloatArray(totalVerts * 6)
        val tmpNorm = Vec3()

        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE

        for (iz in 0..res) {
            for (ix in 0..res) {
                val wx = startX + ix * step
                val wz = startZ + iz * step
                val wy = WorldTerrainSampler.getHeight(wx, wz)
                if (wy < minY) minY = wy
                if (wy > maxY) maxY = wy
                WorldTerrainSampler.computeNormal(wx, wz, normalStep, tmpNorm)
                val o = (iz * stride + ix) * 6
                verts[o] = wx; verts[o + 1] = wy; verts[o + 2] = wz
                verts[o + 3] = tmpNorm.x; verts[o + 4] = tmpNorm.y; verts[o + 5] = tmpNorm.z
            }
        }

        val indices = ShortArray(res * res * 6 + res * 4 * 6)
        var ii = 0
        for (iz in 0 until res) {
            for (ix in 0 until res) {
                val a = (iz * stride + ix).toShort()
                val b = (a + 1).toShort()
                val c = (a + stride).toShort()
                val d = (c + 1).toShort()
                indices[ii++] = a; indices[ii++] = c; indices[ii++] = b
                indices[ii++] = b; indices[ii++] = c; indices[ii++] = d
            }
        }

        var sv = mainVertCount
        val northBase = sv
        for (ix in 0..res) copySkirtVertex(verts, ix, sv++, SKIRT_DROP)
        ii = stitchSkirt(indices, ii, 0, 1, northBase, res, false)
        val southBase = sv
        for (ix in 0..res) copySkirtVertex(verts, res * stride + ix, sv++, SKIRT_DROP)
        ii = stitchSkirt(indices, ii, res * stride, 1, southBase, res, true)
        val westBase = sv
        for (iz in 0..res) copySkirtVertex(verts, iz * stride, sv++, SKIRT_DROP)
        ii = stitchSkirt(indices, ii, 0, stride, westBase, res, true)
        val eastBase = sv
        for (iz in 0..res) copySkirtVertex(verts, iz * stride + res, sv++, SKIRT_DROP)
        stitchSkirt(indices, ii, res, stride, eastBase, res, false)

        // Árboles con seed determinista por chunk (dispersión orgánica, sin patrón de rejilla)
        val treesList = if (key.lod <= 2) {
            val attempts = when (key.lod) {
                0 -> 210
                1 -> 130
                else -> 65
            }
            val tmp = FloatArray(attempts * 4)
            var tCount = 0
            val chunkSeed = (key.cx * 73856093) xor (key.cz * 19349663)
            for (i in 0 until attempts) {
                val rx = hashInt(chunkSeed + i * 31 + 1)
                val rz = hashInt(chunkSeed + i * 57 + 7)
                val rs = hashInt(chunkSeed + i * 97 + 13)
                val wx = startX + rx * CHUNK_SIZE
                val wz = startZ + rz * CHUNK_SIZE
                val wy = WorldTerrainSampler.getHeight(wx, wz)
                WorldTerrainSampler.computeNormal(wx, wz, 8f, tmpNorm)
                if (WorldTerrainSampler.isForestCandidate(wx, wz, wy, tmpNorm.y)) {
                    val scale = 0.78f + rs * 1.28f
                    val o = tCount * 4
                    tmp[o] = wx; tmp[o + 1] = wy - 0.55f; tmp[o + 2] = wz; tmp[o + 3] = scale
                    tCount++
                }
            }
            tmp.copyOf(tCount * 4)
        } else {
            FloatArray(0)
        }

        val cx = startX + CHUNK_SIZE * 0.5f
        val cz = startZ + CHUNK_SIZE * 0.5f
        val boundMinY = kotlin.math.min(minY - SKIRT_DROP, AABB_MIN_Y_FLOOR)
        val boundMaxY = max(maxY + AABB_TOP_MARGIN, WorldTerrainSampler.SEA_LEVEL + AABB_TOP_MARGIN)
        val cy = (boundMinY + boundMaxY) * 0.5f
        val dy = (boundMaxY - boundMinY) * 0.5f
        val radius = kotlin.math.sqrt(CHUNK_SIZE * CHUNK_SIZE * 0.5f + dy * dy)

        return ChunkCpuData(
            key = key,
            vertices = verts,
            indices = indices,
            centerX = cx,
            centerY = cy,
            centerZ = cz,
            radius = radius,
            minX = startX,
            minY = boundMinY,
            minZ = startZ,
            maxX = startX + CHUNK_SIZE,
            maxY = boundMaxY,
            maxZ = startZ + CHUNK_SIZE,
            treeInstances = treesList
        )
    }

    private fun copySkirtVertex(verts: FloatArray, srcIdx: Int, dstIdx: Int, drop: Float) {
        val s = srcIdx * 6
        val d = dstIdx * 6
        verts[d] = verts[s]
        verts[d + 1] = verts[s + 1] - drop
        verts[d + 2] = verts[s + 2]
        verts[d + 3] = verts[s + 3]
        verts[d + 4] = verts[s + 4]
        verts[d + 5] = verts[s + 5]
    }

    private fun stitchSkirt(
        indices: ShortArray,
        startPos: Int,
        edgeStart: Int,
        edgeStep: Int,
        skirtStart: Int,
        res: Int,
        flip: Boolean
    ): Int {
        var ii = startPos
        for (i in 0 until res) {
            val e0 = (edgeStart + i * edgeStep).toShort()
            val e1 = (edgeStart + (i + 1) * edgeStep).toShort()
            val s0 = (skirtStart + i).toShort()
            val s1 = (skirtStart + i + 1).toShort()
            if (flip) {
                indices[ii++] = e0; indices[ii++] = s0; indices[ii++] = e1
                indices[ii++] = e1; indices[ii++] = s0; indices[ii++] = s1
            } else {
                indices[ii++] = e0; indices[ii++] = e1; indices[ii++] = s0
                indices[ii++] = e1; indices[ii++] = s1; indices[ii++] = s0
            }
        }
        return ii
    }

    private fun uploadChunkToGl(data: ChunkCpuData): ChunkGpu {
        val vaoArr = IntArray(1)
        val bufArr = IntArray(2)
        GLES30.glGenVertexArrays(1, vaoArr, 0)
        GLES30.glGenBuffers(2, bufArr, 0)

        val fb: FloatBuffer = ByteBuffer.allocateDirect(data.vertices.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
            .apply { put(data.vertices); position(0) }
        val sb: ShortBuffer = ByteBuffer.allocateDirect(data.indices.size * 2)
            .order(ByteOrder.nativeOrder()).asShortBuffer()
            .apply { put(data.indices); position(0) }

        GLES30.glBindVertexArray(vaoArr[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bufArr[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.vertices.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, bufArr[1])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, data.indices.size * 2, sb, GLES30.GL_STATIC_DRAW)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 24, 12)
        GLES30.glBindVertexArray(0)

        val treeVaos = IntArray(3)
        var treeVbo = 0
        val treeCount = data.treeInstances.size / 4
        if (treeCount > 0 && sharedTreeVbos[0] != 0) {
            val tVboArr = IntArray(1)
            GLES30.glGenBuffers(1, tVboArr, 0)
            treeVbo = tVboArr[0]
            val tFb = ByteBuffer.allocateDirect(data.treeInstances.size * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer()
                .apply { put(data.treeInstances); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, treeVbo)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.treeInstances.size * 4, tFb, GLES30.GL_STATIC_DRAW)

            for (t in 0 until 3) {
                val tVaoArr = IntArray(1)
                GLES30.glGenVertexArrays(1, tVaoArr, 0)
                treeVaos[t] = tVaoArr[0]
                GLES30.glBindVertexArray(treeVaos[t])
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, sharedTreeVbos[t])
                GLES30.glEnableVertexAttribArray(0)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)
                GLES30.glEnableVertexAttribArray(1)
                GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 24, 12)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, treeVbo)
                GLES30.glEnableVertexAttribArray(2)
                GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, 16, 0)
                GLES30.glVertexAttribDivisor(2, 1)
            }
            GLES30.glBindVertexArray(0)
        }

        return ChunkGpu(
            key = data.key,
            vbo = bufArr[0],
            ibo = bufArr[1],
            vao = vaoArr[0],
            indexCount = data.indices.size,
            centerX = data.centerX,
            centerY = data.centerY,
            centerZ = data.centerZ,
            radius = data.radius,
            minX = data.minX,
            minY = data.minY,
            minZ = data.minZ,
            maxX = data.maxX,
            maxY = data.maxY,
            maxZ = data.maxZ,
            treeVbo = treeVbo,
            treeVaos = treeVaos,
            treeCount = treeCount
        )
    }

    private fun deleteChunkGpu(chunk: ChunkGpu) {
        GLES30.glDeleteVertexArrays(1, intArrayOf(chunk.vao), 0)
        GLES30.glDeleteBuffers(2, intArrayOf(chunk.vbo, chunk.ibo), 0)
        for (vao in chunk.treeVaos) {
            if (vao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
        }
        if (chunk.treeVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(chunk.treeVbo), 0)
    }
}
