package com.example.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.physics.TelemetryUiState
import com.example.ui.theme.AvionicsBlue
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.CockpitDeep
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import com.example.world.WaypointKind
import com.example.world.WorldAirfields
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal const val MAP_MIN_X = -17000f
internal const val MAP_MAX_X = 26500f
internal const val MAP_MIN_Z = -22000f
internal const val MAP_MAX_Z = 6200f

/** Dibuja un icono claro de avión orientado al rumbo real (0° = arriba / Norte). */
internal fun DrawScope.drawAirplaneIcon(
    cx: Float,
    cy: Float,
    radiusPx: Float,
    headingDeg: Float,
    fillColor: Color,
    outlineColor: Color? = null
) {
    rotate(headingDeg, pivot = Offset(cx, cy)) {
        val plane = Path().apply {
            moveTo(cx, cy - radiusPx)
            lineTo(cx + radiusPx * 0.22f, cy - radiusPx * 0.25f)
            lineTo(cx + radiusPx * 0.98f, cy + radiusPx * 0.16f)
            lineTo(cx + radiusPx * 0.98f, cy + radiusPx * 0.34f)
            lineTo(cx + radiusPx * 0.22f, cy + radiusPx * 0.18f)
            lineTo(cx + radiusPx * 0.17f, cy + radiusPx * 0.62f)
            lineTo(cx + radiusPx * 0.46f, cy + radiusPx * 0.85f)
            lineTo(cx + radiusPx * 0.46f, cy + radiusPx * 0.98f)
            lineTo(cx, cy + radiusPx * 0.84f)
            lineTo(cx - radiusPx * 0.46f, cy + radiusPx * 0.98f)
            lineTo(cx - radiusPx * 0.46f, cy + radiusPx * 0.85f)
            lineTo(cx - radiusPx * 0.17f, cy + radiusPx * 0.62f)
            lineTo(cx - radiusPx * 0.22f, cy + radiusPx * 0.18f)
            lineTo(cx - radiusPx * 0.98f, cy + radiusPx * 0.34f)
            lineTo(cx - radiusPx * 0.98f, cy + radiusPx * 0.16f)
            lineTo(cx - radiusPx * 0.22f, cy - radiusPx * 0.25f)
            close()
        }
        if (outlineColor != null) {
            drawPath(plane, color = outlineColor, style = Stroke(width = 1.6.dp.toPx()))
        }
        drawPath(plane, color = fillColor)
    }
}

private fun activeWaypointInfo(
    telemetry: TelemetryUiState,
    ringRaceActive: Boolean,
    currentRingIndex: Int
): Pair<String, Float> {
    if (ringRaceActive && currentRingIndex < WorldAirfields.raceRings.size) {
        val ring = WorldAirfields.raceRings[currentRingIndex]
        val dx = ring.x - telemetry.posX
        val dz = ring.z - telemetry.posZ
        return "ARO ${currentRingIndex + 1}" to (sqrt(dx * dx + dz * dz) / 1000f)
    }
    return telemetry.nextAirfieldCode to telemetry.nextAirfieldDistKm
}

/**
 * Minimapa táctico circular HUD (variante glass sin blur):
 * - Recorta con filtro bilineal una ventana del bitmap topográfico cacheado (0 regeneraciones).
 * - Bisel circular de doble aro con marcas cardinales N/E/S/O y anillos de rango.
 * - Silueta blanca del avión propio con sombra suave y tráficos IA orientados.
 */
@Composable
fun MinimapCorner(
    telemetry: TelemetryUiState,
    currentRingIndex: Int,
    ringRaceActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val relief = rememberMapReliefBitmap()
    val (wpName, wpDistKm) = activeWaypointInfo(telemetry, ringRaceActive, currentRingIndex)
    val haloPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            style = Paint.Style.STROKE
            strokeWidth = 3.2f
            strokeJoin = Paint.Join.ROUND
            color = 0xDD060C12.toInt()
        }
    }
    val fillPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }
    val trafficColor = AvionicsBlue.copy(alpha = 0.94f)
    val clipCircle = remember { Path() }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        Surface(
            modifier = Modifier
                .size(116.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick)
                .testTag("minimap_button"),
            shape = CircleShape,
            color = CockpitDeep.copy(alpha = 0.44f),
            border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.24f))
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val radius = size.width * 0.47f
                val rangeM = 11000f
                val scale = (size.width * 0.44f) / rangeM
                val maxR = size.width * 0.44f

                clipCircle.reset()
                clipCircle.addOval(androidx.compose.ui.geometry.Rect(cx - radius, cy - radius, cx + radius, cy + radius))

                clipPath(clipCircle) {
                    // Fondo nítido desde el bitmap cacheado con recorte bilineal alrededor del avión
                    if (relief != null) {
                        val worldSpanX = MAP_MAX_X - MAP_MIN_X
                        val worldSpanZ = MAP_MAX_Z - MAP_MIN_Z
                        val srcMinX = (((telemetry.posX - rangeM - MAP_MIN_X) / worldSpanX) * relief.width)
                        val srcMaxX = (((telemetry.posX + rangeM - MAP_MIN_X) / worldSpanX) * relief.width)
                        val srcMinY = (((telemetry.posZ - rangeM - MAP_MIN_Z) / worldSpanZ) * relief.height)
                        val srcMaxY = (((telemetry.posZ + rangeM - MAP_MIN_Z) / worldSpanZ) * relief.height)

                        val clampedL = srcMinX.coerceIn(0f, (relief.width - 1).toFloat())
                        val clampedR = srcMaxX.coerceIn(clampedL + 1f, relief.width.toFloat())
                        val clampedT = srcMinY.coerceIn(0f, (relief.height - 1).toFloat())
                        val clampedB = srcMaxY.coerceIn(clampedT + 1f, relief.height.toFloat())

                        val dstL = ((clampedL - srcMinX) / (srcMaxX - srcMinX)) * size.width
                        val dstT = ((clampedT - srcMinY) / (srcMaxY - srcMinY)) * size.height
                        val dstR = ((clampedR - srcMinX) / (srcMaxX - srcMinX)) * size.width
                        val dstB = ((clampedB - srcMinY) / (srcMaxY - srcMinY)) * size.height

                        drawImage(
                            image = relief,
                            srcOffset = IntOffset(clampedL.roundToInt(), clampedT.roundToInt()),
                            srcSize = IntSize((clampedR - clampedL).roundToInt().coerceAtLeast(1), (clampedB - clampedT).roundToInt().coerceAtLeast(1)),
                            dstOffset = IntOffset(dstL.roundToInt(), dstT.roundToInt()),
                            dstSize = IntSize((dstR - dstL).roundToInt().coerceAtLeast(1), (dstB - dstT).roundToInt().coerceAtLeast(1)),
                            alpha = 0.88f,
                            filterQuality = FilterQuality.Low
                        )
                    } else {
                        drawCircle(CockpitDeep.copy(alpha = 0.65f), radius = radius, center = Offset(cx, cy))
                    }

                    // Velo azul translúcido ligero + viñeta circular
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.Transparent, Color(0x66060D15)),
                            center = Offset(cx, cy),
                            radius = radius
                        ),
                        radius = radius,
                        center = Offset(cx, cy)
                    )

                    // Anillos de rango concéntricos
                    drawCircle(Color.White.copy(alpha = 0.16f), radius = size.width * 0.25f, center = Offset(cx, cy), style = Stroke(0.8.dp.toPx()))
                    drawCircle(Color.White.copy(alpha = 0.20f), radius = size.width * 0.39f, center = Offset(cx, cy), style = Stroke(0.8.dp.toPx()))

                    // Siluetas orientadas de los 6 aeródromos
                    for (af in WorldAirfields.all) {
                        val half = af.lengthM * 0.5f
                        val dxC = (af.centerX - telemetry.posX) * scale
                        val dzC = (af.centerZ - telemetry.posZ) * scale
                        val dC = sqrt(dxC * dxC + dzC * dzC)
                        if (dC > maxR + 12f) continue
                        val x0 = cx + (af.centerX - af.forwardX * half - telemetry.posX) * scale
                        val y0 = cy + (af.centerZ - af.forwardZ * half - telemetry.posZ) * scale
                        val x1 = cx + (af.centerX + af.forwardX * half - telemetry.posX) * scale
                        val y1 = cy + (af.centerZ + af.forwardZ * half - telemetry.posZ) * scale
                        drawLine(Color.Black.copy(alpha = 0.65f), Offset(x0, y0), Offset(x1, y1), 4.dp.toPx(), StrokeCap.Round)
                        drawLine(AvionicsGreen, Offset(x0, y0), Offset(x1, y1), 2.4.dp.toPx(), StrokeCap.Round)
                        if (dC < maxR - 10f) {
                            drawContext.canvas.nativeCanvas.drawHaloText(
                                af.code, cx + dxC, cy + dzC - 6.dp.toPx(), 8.5.dp.toPx(), AvionicsGreen.toArgb(), haloPaint, fillPaint
                            )
                        }
                    }

                    // Waypoints naturales cercanos
                    for (wp in WorldAirfields.waypoints) {
                        if (wp.kind == WaypointKind.AIRFIELD) continue
                        val rx = (wp.x - telemetry.posX) * scale
                        val rz = (wp.z - telemetry.posZ) * scale
                        val distPx = sqrt(rx * rx + rz * rz)
                        if (distPx > maxR - 4f) continue
                        val col = when (wp.kind) {
                            WaypointKind.PEAK, WaypointKind.CANYON -> WarningAmber
                            WaypointKind.LIGHTHOUSE -> Color(0xFFE0C878)
                            else -> AvionicsBlue
                        }
                        drawPoiIcon(wp.kind, cx + rx, cy + rz, 3.6.dp.toPx(), col)
                    }

                    // Aviones de tráfico aéreo IA
                    for (t in telemetry.trafficMarkers) {
                        val tx = (t.x - telemetry.posX) * scale
                        val tz = (t.z - telemetry.posZ) * scale
                        if (tx * tx + tz * tz > maxR * maxR) continue
                        drawAirplaneIcon(
                            cx = cx + tx,
                            cy = cy + tz,
                            radiusPx = 4.8.dp.toPx(),
                            headingDeg = t.headingDeg,
                            fillColor = trafficColor
                        )
                    }

                    // Próximo aro de carrera
                    if (ringRaceActive && currentRingIndex < WorldAirfields.raceRings.size) {
                        val r = WorldAirfields.raceRings[currentRingIndex]
                        val rx = cx + (r.x - telemetry.posX) * scale
                        val ry = cy + (r.z - telemetry.posZ) * scale
                        drawCircle(WarningAmber, radius = 5.dp.toPx(), center = Offset(rx, ry), style = Stroke(1.8.dp.toPx()))
                    }

                    // Cono suave de rumbo + silueta blanca del avión propio con sombra
                    rotate(telemetry.headingDeg, pivot = Offset(cx, cy)) {
                        val cone = Path().apply {
                            moveTo(cx, cy)
                            lineTo(cx - 12.dp.toPx(), cy - 34.dp.toPx())
                            lineTo(cx + 12.dp.toPx(), cy - 34.dp.toPx())
                            close()
                        }
                        drawPath(cone, color = AvionicsBlue.copy(alpha = 0.22f))
                    }
                    drawAirplaneIcon(
                        cx = cx,
                        cy = cy + 1.2.dp.toPx(),
                        radiusPx = 8.6.dp.toPx(),
                        headingDeg = telemetry.headingDeg,
                        fillColor = Color.Black.copy(alpha = 0.45f)
                    )
                    drawAirplaneIcon(
                        cx = cx,
                        cy = cy,
                        radiusPx = 8.6.dp.toPx(),
                        headingDeg = telemetry.headingDeg,
                        fillColor = Color.White,
                        outlineColor = Color.Black.copy(alpha = 0.55f)
                    )
                }

                // Doble aro del bisel + marcas cardinales N / E / S / O
                drawCircle(Color.White.copy(alpha = 0.28f), radius = radius, center = Offset(cx, cy), style = Stroke(1.1.dp.toPx()))
                drawCircle(Color.White.copy(alpha = 0.12f), radius = radius - 3.dp.toPx(), center = Offset(cx, cy), style = Stroke(0.7.dp.toPx()))
                val nc = drawContext.canvas.nativeCanvas
                val cardSz = 7.5.dp.toPx()
                nc.drawHaloText("N", cx, cy - radius + 10.dp.toPx(), cardSz, AvionicsBlue.toArgb(), haloPaint, fillPaint)
                nc.drawHaloText("S", cx, cy + radius - 4.dp.toPx(), cardSz, TextSecondary.toArgb(), haloPaint, fillPaint)
                nc.drawHaloText("E", cx + radius - 7.dp.toPx(), cy + 3.dp.toPx(), cardSz, TextSecondary.toArgb(), haloPaint, fillPaint)
                nc.drawHaloText("O", cx - radius + 7.dp.toPx(), cy + 3.dp.toPx(), cardSz, TextSecondary.toArgb(), haloPaint, fillPaint)
            }
        }

        // Etiqueta compacta HUD glass (sin blur) con distancia al siguiente aeródromo / aro
        HudGlassSurface(
            tintAlpha = 0.46f,
            borderColor = Color.White.copy(alpha = 0.18f),
            modifier = Modifier.padding(top = 4.dp)
        ) {
            Text(
                text = "$wpName ${String.format("%.1f", wpDistKm)} km",
                style = MaterialTheme.typography.labelSmall,
                color = TextPrimary,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
            )
        }
    }
}

/** Mapa completo táctico en panel glass con relieve hillshade 1024×640, etiquetas sin colisión y tráfico IA. */
@Composable
fun FullNavigationMapOverlay(
    telemetry: TelemetryUiState,
    currentRingIndex: Int,
    ringRaceActive: Boolean,
    onClose: () -> Unit
) {
    val reliefBitmap = rememberMapReliefBitmap()
    val (wpName, wpDistKm) = activeWaypointInfo(telemetry, ringRaceActive, currentRingIndex)
    val density = LocalDensity.current.density
    val haloPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            style = Paint.Style.STROKE
            strokeWidth = 4.2f
            strokeJoin = Paint.Join.ROUND
            color = 0xE6060C12.toInt()
        }
    }
    val fillPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }
    val dashedEffect = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.40f))
            .safeDrawingPadding()
            .padding(18.dp),
        contentAlignment = Alignment.Center
    ) {
        GlassPanel(
            shape = RoundedCornerShape(20.dp),
            tintAlpha = 0.64f,
            shadowElevation = 14.dp,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            "Mapa táctico · 6 aeródromos · ${telemetry.trafficMarkers.size} tráficos",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            "Destino: $wpName (${String.format("%.1f", wpDistKm)} km) · Referencia ATC: ${telemetry.nearestLandmarkName} (${String.format("%.1f", telemetry.nearestLandmarkDistKm)} km)",
                            style = MaterialTheme.typography.labelMedium,
                            color = AvionicsBlue
                        )
                    }
                    IconButton(onClick = onClose, modifier = Modifier.testTag("close_map_button")) {
                        Icon(Icons.Outlined.Close, contentDescription = "Cerrar mapa", tint = TextPrimary)
                    }
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CockpitDeep)
                ) {
                    val vw = with(LocalDensity.current) { maxWidth.toPx() }.coerceAtLeast(1f)
                    val vh = with(LocalDensity.current) { maxHeight.toPx() }.coerceAtLeast(1f)
                    val flatProj = remember(vw, vh) { Map25DProjection(vw, vh, tiltDeg = 0f, cameraDistMultiplier = 100f) }
                    val placedLabels = remember(vw, vh, wpName) {
                        GreedyLabelPlacer.place(wpName, flatProj, vw, vh, density)
                    }

                    Canvas(modifier = Modifier.fillMaxSize()) {
                        if (reliefBitmap != null) {
                            drawImage(
                                image = reliefBitmap,
                                dstOffset = IntOffset.Zero,
                                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                                filterQuality = FilterQuality.Low
                            )
                        }

                        fun mapX(wx: Float) = ((wx - MAP_MIN_X) / (MAP_MAX_X - MAP_MIN_X)) * size.width
                        fun mapZ(wz: Float) = ((wz - MAP_MIN_Z) / (MAP_MAX_Z - MAP_MIN_Z)) * size.height

                        // Cuadrícula sutil
                        for (i in 1..4) {
                            val gx = size.width * i / 5f
                            val gy = size.height * i / 5f
                            drawLine(Color.White.copy(alpha = 0.08f), Offset(gx, 0f), Offset(gx, size.height))
                            drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, gy), Offset(size.width, gy))
                        }

                        // Rutas punteadas sutiles (alpha 0.30)
                        for (af in WorldAirfields.all) {
                            if (af.code == WorldAirfields.costaSur.code) continue
                            drawLine(
                                color = AvionicsGreen.copy(alpha = 0.30f),
                                start = Offset(mapX(WorldAirfields.costaSur.centerX), mapZ(WorldAirfields.costaSur.centerZ)),
                                end = Offset(mapX(af.centerX), mapZ(af.centerZ)),
                                strokeWidth = 1.4.dp.toPx(),
                                pathEffect = dashedEffect
                            )
                        }

                        // Iconos por tipo de POI
                        for (wp in WorldAirfields.waypoints) {
                            if (wp.kind == WaypointKind.AIRFIELD) continue
                            val col = when (wp.kind) {
                                WaypointKind.PEAK, WaypointKind.CANYON -> WarningAmber
                                WaypointKind.LIGHTHOUSE -> Color(0xFFE0C878)
                                else -> AvionicsBlue
                            }
                            drawPoiIcon(wp.kind, mapX(wp.x), mapZ(wp.z), 5.6.dp.toPx(), col)
                        }

                        // Siluetas orientadas de los 6 aeródromos
                        for (af in WorldAirfields.all) {
                            val half = maxOf(af.lengthM * 0.5f, 820f)
                            val sx = mapX(af.centerX - af.forwardX * half)
                            val sz = mapZ(af.centerZ - af.forwardZ * half)
                            val ex = mapX(af.centerX + af.forwardX * half)
                            val ez = mapZ(af.centerZ + af.forwardZ * half)
                            drawLine(Color.Black.copy(alpha = 0.65f), Offset(sx, sz), Offset(ex, ez), 8.dp.toPx(), StrokeCap.Round)
                            drawLine(if (af.code == wpName) WarningAmber else AvionicsGreen, Offset(sx, sz), Offset(ex, ez), 4.dp.toPx(), StrokeCap.Round)
                        }

                        // Aros de carrera
                        if (ringRaceActive) {
                            for (ring in WorldAirfields.raceRings) {
                                val col = if (ring.index < currentRingIndex) Color.Gray else if (ring.index == currentRingIndex) WarningAmber else AvionicsBlue
                                drawCircle(col, radius = 4.dp.toPx(), center = Offset(mapX(ring.x), mapZ(ring.z)))
                            }
                        }

                        // Etiquetas colocadas sin colisiones con halo oscuro
                        val nc = drawContext.canvas.nativeCanvas
                        for (lbl in placedLabels) {
                            val szPx = when {
                                lbl.isSelected -> 12.5.dp.toPx()
                                lbl.priority == 2 -> 11.dp.toPx()
                                else -> 10.dp.toPx()
                            }
                            val colArgb = when {
                                lbl.isSelected -> WarningAmber.toArgb()
                                lbl.priority == 2 -> TextPrimary.toArgb()
                                else -> TextSecondary.toArgb()
                            }
                            nc.drawHaloText(lbl.text, lbl.drawX, lbl.drawY + 4.dp.toPx(), szPx, colArgb, haloPaint, fillPaint)
                        }

                        // Tráfico aéreo IA en vivo (iconos más visibles)
                        for (t in telemetry.trafficMarkers) {
                            val tx = mapX(t.x)
                            val tz = mapZ(t.z)
                            drawAirplaneIcon(
                                cx = tx,
                                cy = tz,
                                radiusPx = 7.2.dp.toPx(),
                                headingDeg = t.headingDeg,
                                fillColor = AvionicsBlue,
                                outlineColor = Color.Black.copy(alpha = 0.45f)
                            )
                        }

                        // Aeronave del jugador con cono de rumbo
                        val ax = mapX(telemetry.posX)
                        val az = mapZ(telemetry.posZ)
                        rotate(telemetry.headingDeg, pivot = Offset(ax, az)) {
                            val cone = Path().apply {
                                moveTo(ax, az)
                                lineTo(ax - 22.dp.toPx(), az - 68.dp.toPx())
                                lineTo(ax + 22.dp.toPx(), az - 68.dp.toPx())
                                close()
                            }
                            drawPath(cone, color = AvionicsBlue.copy(alpha = 0.22f))
                        }
                        drawAirplaneIcon(
                            cx = ax,
                            cy = az,
                            radiusPx = 11.dp.toPx(),
                            headingDeg = telemetry.headingDeg,
                            fillColor = Color.White,
                            outlineColor = Color.Black.copy(alpha = 0.65f)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LegendDot(AvionicsGreen, "6 Pistas")
                        LegendDot(AvionicsBlue, "Tráfico IA / Islas")
                        LegendDot(Color(0xFFE0C878), "Faro")
                        LegendDot(WarningAmber, "Pico / Cañón")
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    HudGlassSurface(tintAlpha = 0.56f, borderColor = Color.White.copy(alpha = 0.14f)) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Canvas(modifier = Modifier.size(8.dp)) { drawCircle(color) }
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
        }
    }
}
