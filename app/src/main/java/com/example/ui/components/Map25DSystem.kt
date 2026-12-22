package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.RectF
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.world.SimplexNoise
import com.example.world.Waypoint
import com.example.world.WaypointKind
import com.example.world.WorldAirfields
import com.example.world.WorldTerrainSampler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Caché global en memoria del bitmap topográfico de alta resolución (1024×640).
 * SOLO lectura sobre WorldTerrainSampler; compartido entre Mapa de Salida, Mapa táctico y Minimapa.
 */
object MapReliefCache {
    const val DEFAULT_WIDTH = 1024
    const val DEFAULT_HEIGHT = 640
    private const val VERTICAL_EXAGGERATION = 4.2f

    @Volatile private var cachedAndroidBitmap: Bitmap? = null
    @Volatile private var cachedImageBitmap: ImageBitmap? = null
    @Volatile var lastBuildTimeMs: Long = 0L
        private set
    @Volatile var actualWidth: Int = 0
        private set
    @Volatile var actualHeight: Int = 0
        private set

    fun peek(): ImageBitmap? = cachedImageBitmap
    fun peekAndroid(): Bitmap? = cachedAndroidBitmap

    suspend fun getOrBuild(targetW: Int = DEFAULT_WIDTH, targetH: Int = DEFAULT_HEIGHT): ImageBitmap {
        cachedImageBitmap?.let { return it }
        return withContext(Dispatchers.Default) {
            cachedImageBitmap?.let { return@withContext it }
            val start = SystemClock.elapsedRealtime()
            val built = buildHillshadeBitmap(targetW, targetH)
            val elapsed = SystemClock.elapsedRealtime() - start
            lastBuildTimeMs = elapsed
            actualWidth = built.width
            actualHeight = built.height
            val img = built.asImageBitmap()
            cachedAndroidBitmap = built
            cachedImageBitmap = img
            img
        }
    }

    fun recycle() {
        val old = cachedAndroidBitmap
        cachedAndroidBitmap = null
        cachedImageBitmap = null
        if (old != null && !old.isRecycled) old.recycle()
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun mixRgb(c0: Int, c1: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        val r = lerp(((c0 ushr 16) and 0xFF).toFloat(), ((c1 ushr 16) and 0xFF).toFloat(), k).toInt()
        val g = lerp(((c0 ushr 8) and 0xFF).toFloat(), ((c1 ushr 8) and 0xFF).toFloat(), k).toInt()
        val b = lerp((c0 and 0xFF).toFloat(), (c1 and 0xFF).toFloat(), k).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun buildHillshadeBitmap(w: Int, h: Int): Bitmap {
        val heights = FloatArray(w * h)
        val dxWorld = (MAP_MAX_X - MAP_MIN_X) / (w - 1).coerceAtLeast(1)
        val dzWorld = (MAP_MAX_Z - MAP_MIN_Z) / (h - 1).coerceAtLeast(1)

        // 1. Muestreo de alturas (solo lectura)
        for (py in 0 until h) {
            val wz = MAP_MIN_Z + py * dzWorld
            val row = py * w
            for (px in 0 until w) {
                val wx = MAP_MIN_X + px * dxWorld
                heights[row + px] = WorldTerrainSampler.getHeight(wx, wz)
            }
        }

        // Vector de luz desde noroeste (azimut 315°, elevación 45°)
        val az = Math.toRadians(315.0)
        val el = Math.toRadians(45.0)
        val lx = (cos(el) * sin(az)).toFloat()
        val ly = sin(el).toFloat()
        val lz = (-cos(el) * cos(az)).toFloat()

        // Paleta base coherente con la gama azul-gris / bosque / cañón de Aeris Sim
        val deepSea = 0xFF0E1B2A.toInt()
        val midSea = 0xFF162C42.toInt()
        val shallowSea = 0xFF21465E.toInt()
        val foamCol = 0xFF698B9E.toInt()
        val beachSand = 0xFF6E624A.toInt()
        val lowValley = 0xFF264034.toInt()
        val forestMid = 0xFF2F4B3C.toInt()
        val highland = 0xFF42524C.toInt()
        val rockSlate = 0xFF4C555E.toInt()
        val snowPeak = 0xFF94A4B2.toInt()
        val mesaSand = 0xFF6C4F3B.toInt()
        val canyonRed = 0xFF7B4A35.toInt()

        val pixels = IntArray(w * h)
        for (py in 0 until h) {
            val wz = MAP_MIN_Z + py * dzWorld
            val row = py * w
            val yUp = max(0, py - 1) * w
            val yDn = min(h - 1, py + 1) * w
            for (px in 0 until w) {
                val wx = MAP_MIN_X + px * dxWorld
                val elev = heights[row + px]

                // Transición suave de bioma (sin banda vertical dura)
                val biomeWarp = SimplexNoise.noise2D(wx * 0.00014f + 2.1f, wz * 0.00014f - 1.3f) * 2400f
                val mesaMask = smoothstep(9200f, 16200f, wx + biomeWarp)

                val col = if (elev < 0.0f) {
                    val depth = (-elev / 38f).coerceIn(0f, 1f)
                    val baseWater = if (depth < 0.35f) {
                        mixRgb(shallowSea, midSea, depth / 0.35f)
                    } else {
                        mixRgb(midSea, deepSea, (depth - 0.35f) / 0.65f)
                    }
                    // Borde de costa claro (espuma)
                    val foam = smoothstep(-2.4f, -0.1f, elev)
                    mixRgb(baseWater, foamCol, foam * 0.55f)
                } else {
                    // Cálculo de pendiente + hillshade
                    val xL = max(0, px - 1)
                    val xR = min(w - 1, px + 1)
                    val dhdx = ((heights[row + xR] - heights[row + xL]) / (2f * dxWorld)) * VERTICAL_EXAGGERATION
                    val dhdz = ((heights[yDn + px] - heights[yUp + px]) / (2f * dzWorld)) * VERTICAL_EXAGGERATION
                    val invLen = 1f / sqrt(dhdx * dhdx + 1f + dhdz * dhdz)
                    val nx = -dhdx * invLen
                    val ny = invLen
                    val nz = -dhdz * invLen
                    val slope = 1f - ny
                    val ndl = (nx * lx + ny * ly + nz * lz).coerceIn(0f, 1f)
                    // Hillshade mezclado en multiply suave
                    val shade = (0.56f + ndl * 0.66f).coerceIn(0.42f, 1.18f)

                    // Color base continuo por altura y pendiente
                    var base = mixRgb(beachSand, lowValley, smoothstep(1.2f, 14f, elev))
                    base = mixRgb(base, forestMid, smoothstep(42f, 125f, elev))
                    base = mixRgb(base, highland, smoothstep(130f, 225f, elev))
                    val rockMask = max(smoothstep(0.18f, 0.48f, slope), smoothstep(235f, 330f, elev))
                    base = mixRgb(base, rockSlate, rockMask)
                    val snowMask = smoothstep(320f, 445f, elev - slope * 110f)
                    base = mixRgb(base, snowPeak, snowMask)

                    if (mesaMask > 0.005f) {
                        val mesaBase = mixRgb(mesaSand, canyonRed, smoothstep(0.14f, 0.44f, slope + (elev - 150f) * 0.002f))
                        base = mixRgb(base, mesaBase, mesaMask * (1f - snowMask * 0.6f))
                    }

                    // Curvas de nivel finas (cada 50 m; cada 5ª = 250 m más marcada, sin números)
                    val contourStep = 50f
                    val distToLine = abs((elev / contourStep) - floor(elev / contourStep + 0.5f))
                    val majorStep = 250f
                    val distToMajor = abs((elev / majorStep) - floor(elev / majorStep + 0.5f))
                    val isMinor = elev > 6f && distToLine < 0.048f
                    val isMajor = elev > 12f && distToMajor < 0.016f

                    var r = (((base ushr 16) and 0xFF) * shade).toInt().coerceIn(0, 255)
                    var g = (((base ushr 8) and 0xFF) * shade).toInt().coerceIn(0, 255)
                    var b = ((base and 0xFF) * shade).toInt().coerceIn(0, 255)

                    if (isMajor) {
                        r = lerp(r.toFloat(), 196f, 0.34f).toInt()
                        g = lerp(g.toFloat(), 214f, 0.34f).toInt()
                        b = lerp(b.toFloat(), 228f, 0.34f).toInt()
                    } else if (isMinor) {
                        r = lerp(r.toFloat(), 170f, 0.16f).toInt()
                        g = lerp(g.toFloat(), 190f, 0.16f).toInt()
                        b = lerp(b.toFloat(), 208f, 0.16f).toInt()
                    }
                    (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
                pixels[row + px] = col
            }
        }

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        return bmp
    }
}

@Composable
fun rememberMapReliefBitmap(): ImageBitmap? {
    var bmp by remember { mutableStateOf(MapReliefCache.peek()) }
    LaunchedEffect(Unit) {
        if (bmp == null) {
            bmp = MapReliefCache.getOrBuild()
        }
    }
    return bmp
}

/**
 * Proyección perspectiva 2.5D exacta para el mapa inclinado (coherente con rotationX).
 * Permite dibujar pines/etiquetas verticales (billboard) y desproyectar toques con precisión.
 */
class Map25DProjection(
    private val width: Float,
    private val height: Float,
    val tiltDeg: Float = 40f,
    private val cameraDistMultiplier: Float = 1.95f
) {
    private val tiltRad = Math.toRadians(tiltDeg.toDouble()).toFloat()
    private val cosT = cos(tiltRad)
    private val sinT = sin(tiltRad)
    private val camDist = max(width, height) * cameraDistMultiplier
    private val cx = width * 0.5f
    private val cy = height * 0.5f

    /** Proyecta una coordenada de mapa sin inclinar (0..width, 0..height) a pantalla 2.5D. */
    fun project(unTiltedX: Float, unTiltedY: Float): Offset {
        val lx = unTiltedX - cx
        val ly = unTiltedY - cy
        // rotationX positivo inclina la parte superior lejos de la cámara (z negativo)
        val yRot = ly * cosT
        val zRot = ly * sinT
        val denom = (camDist - zRot).coerceAtLeast(camDist * 0.25f)
        val scale = camDist / denom
        return Offset(cx + lx * scale, cy + yRot * scale * 0.96f)
    }

    /** Proyecta directamente coordenadas de mundo (wx, wz). */
    fun projectWorld(wx: Float, wz: Float): Offset {
        val ux = ((wx - MAP_MIN_X) / (MAP_MAX_X - MAP_MIN_X)) * width
        val uy = ((wz - MAP_MIN_Z) / (MAP_MAX_Z - MAP_MIN_Z)) * height
        return project(ux, uy)
    }

    /** Transformación inversa exacta para detección precisa de toques sobre la capa inclinada. */
    fun unproject(screenX: Float, screenY: Float): Offset {
        val sx = screenX - cx
        val sy = (screenY - cy) / 0.96f
        // De: sy = ly * cosT * camDist / (camDist - ly * sinT)
        val denom = (cosT * camDist + sy * sinT).takeIf { abs(it) > 1e-4f } ?: 1f
        val ly = (sy * camDist) / denom
        val zRot = ly * sinT
        val scale = camDist / (camDist - zRot).coerceAtLeast(camDist * 0.25f)
        val lx = sx / scale
        return Offset(cx + lx, cy + ly)
    }
}

data class PlacedMapLabel(
    val id: String,
    val text: String,
    val anchor: Offset,
    val drawX: Float,
    val drawY: Float,
    val rect: RectF,
    val priority: Int, // 3 = selected airfield, 2 = airfield, 1 = POI
    val isSelected: Boolean
)

/**
 * Colocador glotón de etiquetas sin colisiones (billboard):
 * Prioridad: Aeródromo seleccionado > Otros aeródromos > POIs.
 * Prueba 8 posiciones (arriba, derecha, izquierda, abajo y 4 diagonales).
 * Oculta los POIs que no quepan sin encimarse.
 */
object GreedyLabelPlacer {
    fun place(
        selectedCode: String?,
        proj: Map25DProjection,
        viewWidth: Float,
        viewHeight: Float,
        density: Float
    ): List<PlacedMapLabel> {
        val occupied = ArrayList<RectF>(24)
        val result = ArrayList<PlacedMapLabel>(24)

        // Reservar pequeños círculos de anclaje de todos los aeródromos para que ninguna etiqueta tape pistas
        for (af in WorldAirfields.all) {
            val pt = proj.projectWorld(af.centerX, af.centerZ)
            occupied.add(RectF(pt.x - 10f * density, pt.y - 10f * density, pt.x + 10f * density, pt.y + 10f * density))
        }

        // Ordenar por prioridad
        val afSorted = WorldAirfields.all.sortedByDescending { if (it.code == selectedCode) 1 else 0 }
        for (af in afSorted) {
            val isSel = af.code == selectedCode
            val pt = proj.projectWorld(af.centerX, af.centerZ)
            val labelText = "${af.name} (${af.code})"
            val estW = (labelText.length * (if (isSel) 7.4f else 6.6f) + 12f) * density
            val estH = (if (isSel) 18f else 16f) * density
            val pad = 3f * density
            val placed = findFreeCandidate(
                pt, estW, estH, 16f * density, 14f * density, viewWidth, viewHeight, occupied, pad, allowOverlapFallback = true
            )
            occupied.add(placed.second)
            result.add(
                PlacedMapLabel(
                    id = af.code,
                    text = labelText,
                    anchor = pt,
                    drawX = placed.first.x,
                    drawY = placed.first.y,
                    rect = placed.second,
                    priority = if (isSel) 3 else 2,
                    isSelected = isSel
                )
            )
        }

        // POIs (solo los que quepan sin chocar)
        for (wp in WorldAirfields.waypoints) {
            if (wp.kind == WaypointKind.AIRFIELD) continue
            val pt = proj.projectWorld(wp.x, wp.z)
            val estW = (wp.shortLabel.length * 6.0f + 10f) * density
            val estH = 14f * density
            val pad = 3f * density
            val placed = findFreeCandidateOrNull(
                pt, estW, estH, 12f * density, 10f * density, viewWidth, viewHeight, occupied, pad
            ) ?: continue
            occupied.add(placed.second)
            result.add(
                PlacedMapLabel(
                    id = wp.id,
                    text = wp.shortLabel,
                    anchor = pt,
                    drawX = placed.first.x,
                    drawY = placed.first.y,
                    rect = placed.second,
                    priority = 1,
                    isSelected = false
                )
            )
        }
        return result
    }

    private fun candidates(
        pt: Offset,
        estW: Float,
        estH: Float,
        ox: Float,
        oy: Float
    ): List<Pair<Offset, RectF>> {
        val list = ArrayList<Pair<Offset, RectF>>(8)
        fun add(cx: Float, cy: Float) {
            list.add(
                Offset(cx, cy) to RectF(cx - estW * 0.5f, cy - estH * 0.5f, cx + estW * 0.5f, cy + estH * 0.5f)
            )
        }
        // Arriba, Derecha, Izquierda, Abajo, 4 Diagonales
        add(pt.x, pt.y - oy - estH * 0.5f)
        add(pt.x + ox + estW * 0.5f, pt.y)
        add(pt.x - ox - estW * 0.5f, pt.y)
        add(pt.x, pt.y + oy + estH * 0.5f)
        add(pt.x + ox + estW * 0.42f, pt.y - oy - estH * 0.35f)
        add(pt.x - ox - estW * 0.42f, pt.y - oy - estH * 0.35f)
        add(pt.x + ox + estW * 0.42f, pt.y + oy + estH * 0.35f)
        add(pt.x - ox - estW * 0.42f, pt.y + oy + estH * 0.35f)
        return list
    }

    private fun collides(r: RectF, occupied: List<RectF>, pad: Float): Boolean {
        for (i in occupied.indices) {
            val o = occupied[i]
            if (r.left - pad < o.right && r.right + pad > o.left && r.top - pad < o.bottom && r.bottom + pad > o.top) {
                return true
            }
        }
        return false
    }

    private fun findFreeCandidateOrNull(
        pt: Offset, estW: Float, estH: Float, ox: Float, oy: Float,
        vw: Float, vh: Float, occupied: List<RectF>, pad: Float
    ): Pair<Offset, RectF>? {
        val margin = 6f
        for (cand in candidates(pt, estW, estH, ox, oy)) {
            val r = cand.second
            if (r.left < margin || r.right > vw - margin || r.top < margin || r.bottom > vh - margin) continue
            if (!collides(r, occupied, pad)) return cand
        }
        return null
    }

    private fun findFreeCandidate(
        pt: Offset, estW: Float, estH: Float, ox: Float, oy: Float,
        vw: Float, vh: Float, occupied: List<RectF>, pad: Float, allowOverlapFallback: Boolean
    ): Pair<Offset, RectF> {
        findFreeCandidateOrNull(pt, estW, estH, ox, oy, vw, vh, occupied, pad)?.let { return it }
        if (allowOverlapFallback) {
            val c = candidates(pt, estW, estH, ox, oy)[0]
            val clampedX = c.first.x.coerceIn(estW * 0.5f + 6f, (vw - estW * 0.5f - 6f).coerceAtLeast(estW * 0.5f + 6f))
            val clampedY = c.first.y.coerceIn(estH * 0.5f + 6f, (vh - estH * 0.5f - 6f).coerceAtLeast(estH * 0.5f + 6f))
            return Offset(clampedX, clampedY) to RectF(
                clampedX - estW * 0.5f, clampedY - estH * 0.5f,
                clampedX + estW * 0.5f, clampedY + estH * 0.5f
            )
        }
        return candidates(pt, estW, estH, ox, oy)[0]
    }
}

/** Iconos claros por tipo de punto de interés (Puente, Islas, Faro, Pico, Cañón). */
internal fun DrawScope.drawPoiIcon(
    kind: WaypointKind,
    cx: Float,
    cy: Float,
    sizePx: Float,
    color: Color
) {
    val bg = Color(0xCC0D1620)
    drawCircle(bg, radius = sizePx * 1.15f, center = Offset(cx, cy))
    drawCircle(color.copy(alpha = 0.85f), radius = sizePx * 1.15f, center = Offset(cx, cy), style = Stroke(1.dp.toPx()))
    when (kind) {
        WaypointKind.PEAK -> {
            val p = Path().apply {
                moveTo(cx, cy - sizePx * 0.65f)
                lineTo(cx + sizePx * 0.68f, cy + sizePx * 0.52f)
                lineTo(cx - sizePx * 0.68f, cy + sizePx * 0.52f)
                close()
            }
            drawPath(p, color)
        }
        WaypointKind.CANYON -> {
            val p = Path().apply {
                moveTo(cx - sizePx * 0.65f, cy - sizePx * 0.45f)
                lineTo(cx - sizePx * 0.25f, cy + sizePx * 0.45f)
                lineTo(cx + sizePx * 0.25f, cy + sizePx * 0.45f)
                lineTo(cx + sizePx * 0.65f, cy - sizePx * 0.45f)
            }
            drawPath(p, color, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round))
        }
        WaypointKind.LIGHTHOUSE -> {
            val tower = Path().apply {
                moveTo(cx - sizePx * 0.30f, cy + sizePx * 0.60f)
                lineTo(cx - sizePx * 0.16f, cy - sizePx * 0.32f)
                lineTo(cx + sizePx * 0.16f, cy - sizePx * 0.32f)
                lineTo(cx + sizePx * 0.30f, cy + sizePx * 0.60f)
                close()
            }
            drawPath(tower, color)
            drawCircle(Color.White, radius = sizePx * 0.22f, center = Offset(cx, cy - sizePx * 0.50f))
        }
        WaypointKind.BRIDGE -> {
            drawLine(color, Offset(cx - sizePx * 0.72f, cy + sizePx * 0.1f), Offset(cx + sizePx * 0.72f, cy + sizePx * 0.1f), 2.dp.toPx(), StrokeCap.Round)
            drawLine(color, Offset(cx - sizePx * 0.35f, cy - sizePx * 0.45f), Offset(cx - sizePx * 0.35f, cy + sizePx * 0.55f), 1.4.dp.toPx())
            drawLine(color, Offset(cx + sizePx * 0.35f, cy - sizePx * 0.45f), Offset(cx + sizePx * 0.35f, cy + sizePx * 0.55f), 1.4.dp.toPx())
        }
        WaypointKind.BAY -> {
            // Islas / Bahía: dos ondas + islote
            drawCircle(color, radius = sizePx * 0.35f, center = Offset(cx - sizePx * 0.15f, cy - sizePx * 0.2f))
            drawLine(color.copy(alpha = 0.9f), Offset(cx - sizePx * 0.62f, cy + sizePx * 0.38f), Offset(cx + sizePx * 0.62f, cy + sizePx * 0.38f), 1.6.dp.toPx(), StrokeCap.Round)
        }
        WaypointKind.AIRFIELD -> Unit
    }
}

/** Dibuja un texto vertical con halo oscuro nítido para lectura perfecta sobre relieve. */
internal fun android.graphics.Canvas.drawHaloText(
    text: String,
    x: Float,
    y: Float,
    textSizePx: Float,
    fillArgb: Int,
    haloPaint: android.graphics.Paint,
    fillPaint: android.graphics.Paint
) {
    haloPaint.textSize = textSizePx
    fillPaint.textSize = textSizePx
    fillPaint.color = fillArgb
    drawText(text, x, y, haloPaint)
    drawText(text, x, y, fillPaint)
}
