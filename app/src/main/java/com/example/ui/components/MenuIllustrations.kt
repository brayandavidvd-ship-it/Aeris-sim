package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.example.modes.GameMode
import com.example.physics.AircraftType
import com.example.ui.theme.AvionicsBlue
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.WarningAmber
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Botón primario sólido mate Material 3 (sin degradado, sin sheen, sin glow de color). */
@Composable
fun SolidPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val shape = RoundedCornerShape(50)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bgColor = when {
        !enabled -> AvionicsBlue.copy(alpha = 0.38f)
        pressed -> Color(0xFF4F7CA3) // ~12% más oscuro al pulsar
        else -> AvionicsBlue
    }
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .graphicsLayer {
                val s = if (pressed && enabled) 0.97f else 1f
                scaleX = s; scaleY = s
            }
            .shadow(
                elevation = if (!enabled) 0.dp else if (pressed) 1.dp else 2.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.32f),
                spotColor = Color.Black.copy(alpha = 0.32f)
            )
            .clip(shape)
            .background(bgColor)
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            content = content
        )
    }
}

/** Botón primario azul legado (se reemplaza por SolidPrimaryButton en Ronda 2). */
@Composable
fun PrimaryGradientButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    SolidPrimaryButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        content = content
    )
}

/**
 * Silueta procedural en Canvas según el tipo real de aeronave (sin recursos externos).
 */
@Composable
fun AircraftSilhouetteCanvas(
    type: AircraftType,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)

        when (type) {
            AircraftType.CESSNA -> {
                // Avioneta monomotor ala alta con tren triciclo
                val body = Path().apply {
                    moveTo(w * 0.14f, h * 0.44f)
                    lineTo(w * 0.62f, h * 0.42f)
                    lineTo(w * 0.78f, h * 0.36f)
                    lineTo(w * 0.88f, h * 0.48f)
                    lineTo(w * 0.86f, h * 0.60f)
                    lineTo(w * 0.56f, h * 0.60f)
                    lineTo(w * 0.22f, h * 0.54f)
                    lineTo(w * 0.14f, h * 0.48f)
                    close()
                }
                drawPath(body, tint.copy(alpha = 0.9f))
                // Deriva y cola
                val tail = Path().apply {
                    moveTo(w * 0.14f, h * 0.45f)
                    lineTo(w * 0.10f, h * 0.18f)
                    lineTo(w * 0.20f, h * 0.18f)
                    lineTo(w * 0.27f, h * 0.45f)
                    close()
                }
                drawPath(tail, tint)
                // Ala alta y puntal
                drawLine(tint, Offset(w * 0.45f, h * 0.34f), Offset(w * 0.76f, h * 0.34f), strokeWidth = 2.6.dp.toPx(), cap = StrokeCap.Round)
                drawLine(tint.copy(alpha = 0.75f), Offset(w * 0.56f, h * 0.58f), Offset(w * 0.62f, h * 0.35f), strokeWidth = 1.2.dp.toPx())
                // Hélice y ruedas
                drawLine(tint, Offset(w * 0.90f, h * 0.30f), Offset(w * 0.90f, h * 0.70f), strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(tint, radius = 2.2.dp.toPx(), center = Offset(w * 0.79f, h * 0.74f))
                drawCircle(tint, radius = 2.2.dp.toPx(), center = Offset(w * 0.58f, h * 0.74f))
                drawLine(tint.copy(alpha = 0.75f), Offset(w * 0.77f, h * 0.58f), Offset(w * 0.79f, h * 0.72f), strokeWidth = 1.2.dp.toPx())
                drawLine(tint.copy(alpha = 0.75f), Offset(w * 0.60f, h * 0.58f), Offset(w * 0.58f, h * 0.72f), strokeWidth = 1.2.dp.toPx())
            }
            AircraftType.SEAPLANE -> {
                // Hidroavión anfibio con flotadores y puntales
                val body = Path().apply {
                    moveTo(w * 0.14f, h * 0.38f)
                    lineTo(w * 0.60f, h * 0.36f)
                    lineTo(w * 0.76f, h * 0.28f)
                    lineTo(w * 0.87f, h * 0.42f)
                    lineTo(w * 0.84f, h * 0.52f)
                    lineTo(w * 0.55f, h * 0.52f)
                    lineTo(w * 0.20f, h * 0.46f)
                    close()
                }
                drawPath(body, tint.copy(alpha = 0.9f))
                val tail = Path().apply {
                    moveTo(w * 0.14f, h * 0.39f)
                    lineTo(w * 0.10f, h * 0.14f)
                    lineTo(w * 0.20f, h * 0.14f)
                    lineTo(w * 0.26f, h * 0.39f)
                    close()
                }
                drawPath(tail, tint)
                drawLine(tint, Offset(w * 0.42f, h * 0.27f), Offset(w * 0.76f, h * 0.27f), strokeWidth = 2.6.dp.toPx(), cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.90f, h * 0.24f), Offset(w * 0.90f, h * 0.58f), strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
                // Flotador con quilla y puntales
                val pontoon = Path().apply {
                    moveTo(w * 0.34f, h * 0.76f)
                    lineTo(w * 0.86f, h * 0.74f)
                    lineTo(w * 0.91f, h * 0.68f)
                    lineTo(w * 0.84f, h * 0.81f)
                    lineTo(w * 0.58f, h * 0.82f)
                    lineTo(w * 0.32f, h * 0.79f)
                    close()
                }
                drawPath(pontoon, tint.copy(alpha = 0.92f))
                drawLine(tint.copy(alpha = 0.7f), Offset(w * 0.49f, h * 0.50f), Offset(w * 0.47f, h * 0.76f), strokeWidth = 1.2.dp.toPx())
                drawLine(tint.copy(alpha = 0.7f), Offset(w * 0.70f, h * 0.50f), Offset(w * 0.74f, h * 0.74f), strokeWidth = 1.2.dp.toPx())
            }
            AircraftType.TURBOPROP -> {
                // Turbohélice bimotor cola en T
                val body = Path().apply {
                    moveTo(w * 0.10f, h * 0.52f)
                    lineTo(w * 0.78f, h * 0.47f)
                    lineTo(w * 0.92f, h * 0.56f)
                    lineTo(w * 0.80f, h * 0.64f)
                    lineTo(w * 0.20f, h * 0.64f)
                    close()
                }
                drawPath(body, tint)
                val tTail = Path().apply {
                    moveTo(w * 0.14f, h * 0.54f)
                    lineTo(w * 0.08f, h * 0.18f)
                    lineTo(w * 0.18f, h * 0.18f)
                    lineTo(w * 0.28f, h * 0.50f)
                    close()
                }
                drawPath(tTail, tint)
                drawLine(tint, Offset(w * 0.03f, h * 0.18f), Offset(w * 0.24f, h * 0.18f), strokeWidth = 2.6.dp.toPx(), cap = StrokeCap.Round)
                // Góndola y hélice
                drawRoundRect(tint, topLeft = Offset(w * 0.50f, h * 0.36f), size = Size(w * 0.18f, h * 0.12f), cornerRadius = CornerRadius(4f, 4f))
                drawLine(tint, Offset(w * 0.69f, h * 0.24f), Offset(w * 0.69f, h * 0.60f), strokeWidth = 2.0.dp.toPx(), cap = StrokeCap.Round)
                // Ventanillas
                for (i in 0..4) {
                    drawCircle(Color(0xFF0E141A).copy(alpha = 0.65f), radius = 1.4.dp.toPx(), center = Offset(w * (0.34f + i * 0.07f), h * 0.55f))
                }
            }
            AircraftType.JET -> {
                // Jet ejecutivo estilizado cola en T y motor trasero
                val body = Path().apply {
                    moveTo(w * 0.10f, h * 0.54f)
                    lineTo(w * 0.72f, h * 0.48f)
                    lineTo(w * 0.94f, h * 0.57f)
                    lineTo(w * 0.76f, h * 0.64f)
                    lineTo(w * 0.20f, h * 0.64f)
                    close()
                }
                drawPath(body, tint)
                val tTail = Path().apply {
                    moveTo(w * 0.16f, h * 0.54f)
                    lineTo(w * 0.07f, h * 0.18f)
                    lineTo(w * 0.16f, h * 0.18f)
                    lineTo(w * 0.30f, h * 0.50f)
                    close()
                }
                drawPath(tTail, tint)
                drawLine(tint, Offset(w * 0.03f, h * 0.18f), Offset(w * 0.22f, h * 0.18f), strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round)
                // Motor trasero + ala barrida
                drawRoundRect(tint.copy(alpha = 0.85f), topLeft = Offset(w * 0.24f, h * 0.44f), size = Size(w * 0.17f, h * 0.10f), cornerRadius = CornerRadius(4f, 4f))
                drawLine(tint, Offset(w * 0.46f, h * 0.62f), Offset(w * 0.60f, h * 0.68f), strokeWidth = 2.8.dp.toPx(), cap = StrokeCap.Round)
            }
            AircraftType.FIGHTER -> {
                // Caza interceptor perfil bajo, cúpula burbuja y doble deriva
                val body = Path().apply {
                    moveTo(w * 0.08f, h * 0.56f)
                    lineTo(w * 0.60f, h * 0.48f)
                    lineTo(w * 0.72f, h * 0.38f) // cúpula
                    lineTo(w * 0.82f, h * 0.48f)
                    lineTo(w * 0.96f, h * 0.56f)
                    lineTo(w * 0.78f, h * 0.62f)
                    lineTo(w * 0.14f, h * 0.62f)
                    close()
                }
                drawPath(body, tint)
                val fin = Path().apply {
                    moveTo(w * 0.14f, h * 0.54f)
                    lineTo(w * 0.08f, h * 0.24f)
                    lineTo(w * 0.20f, h * 0.24f)
                    lineTo(w * 0.32f, h * 0.52f)
                    close()
                }
                drawPath(fin, tint)
                // Tobera y canard
                drawRect(tint.copy(alpha = 0.7f), topLeft = Offset(w * 0.06f, h * 0.53f), size = Size(w * 0.08f, h * 0.09f))
                drawLine(tint.copy(alpha = 0.85f), Offset(w * 0.68f, h * 0.58f), Offset(w * 0.78f, h * 0.58f), strokeWidth = 2.2.dp.toPx(), cap = StrokeCap.Round)
            }
            AircraftType.STEALTH -> {
                // Caza furtivo facetado con colas inclinadas
                val body = Path().apply {
                    moveTo(w * 0.07f, h * 0.58f)
                    lineTo(w * 0.34f, h * 0.49f)
                    lineTo(w * 0.58f, h * 0.46f)
                    lineTo(w * 0.68f, h * 0.39f)
                    lineTo(w * 0.82f, h * 0.49f)
                    lineTo(w * 0.96f, h * 0.57f)
                    lineTo(w * 0.74f, h * 0.63f)
                    lineTo(w * 0.12f, h * 0.63f)
                    close()
                }
                drawPath(body, tint)
                val fin = Path().apply {
                    moveTo(w * 0.14f, h * 0.54f)
                    lineTo(w * 0.06f, h * 0.28f)
                    lineTo(w * 0.19f, h * 0.28f)
                    lineTo(w * 0.34f, h * 0.51f)
                    close()
                }
                drawPath(fin, tint)
                drawPath(body, Color.White.copy(alpha = 0.25f), style = stroke)
            }
        }
    }
}

/**
 * Ilustración procedural ligera en Canvas para cada una de las 6 tarjetas de modo (Paso 3).
 * Soporta desplazamiento parallax multi-capa exclusivo de la tarjeta centrada.
 */
@Composable
fun ModeIllustrationCanvas(
    mode: GameMode,
    selected: Boolean,
    modifier: Modifier = Modifier,
    parallaxOffset: Float = 0f
) {
    val boost = if (selected) 1.0f else 0.78f
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val pxSlow = parallaxOffset * 0.25f
        val pxMid = parallaxOffset * 0.55f
        val pxFast = parallaxOffset

        when (mode) {
            GameMode.FREE_FLIGHT -> {
                // Horizonte con silueta de cordillera, nubes suaves y rosa de rumbos
                drawRect(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF15334F).copy(alpha = 0.94f),
                            Color(0xFF28597D).copy(alpha = 0.78f),
                            Color(0xFF132622).copy(alpha = 0.92f)
                        )
                    )
                )
                val hy = h * 0.58f + pxSlow * 0.35f
                val ridge = Path().apply {
                    moveTo(0f, hy + h * 0.08f)
                    lineTo(w * 0.28f, hy - h * 0.04f)
                    lineTo(w * 0.52f, hy + h * 0.03f)
                    lineTo(w * 0.76f, hy - h * 0.09f)
                    lineTo(w, hy + h * 0.02f)
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                }
                drawPath(ridge, Color(0xFF0E2126).copy(alpha = 0.65f))
                drawLine(AvionicsBlue.copy(alpha = 0.45f * boost), Offset(0f, hy), Offset(w, hy), strokeWidth = 1.2.dp.toPx())
                val cx = w * 0.78f
                val cy = h * 0.44f + pxMid
                val r = h * 0.33f
                drawCircle(AvionicsBlue.copy(alpha = 0.28f * boost), radius = r, center = Offset(cx, cy), style = Stroke(1.3.dp.toPx()))
                drawCircle(AvionicsBlue.copy(alpha = 0.14f * boost), radius = r * 0.72f, center = Offset(cx, cy), style = Stroke(1.dp.toPx()))
                for (i in 0 until 8) {
                    val a = i * (PI / 4.0)
                    val inner = if (i % 2 == 0) r * 0.58f else r * 0.78f
                    drawLine(
                        AvionicsBlue.copy(alpha = 0.45f * boost),
                        Offset(cx + cos(a).toFloat() * inner, cy + sin(a).toFloat() * inner),
                        Offset(cx + cos(a).toFloat() * r, cy + sin(a).toFloat() * r),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                val arrow = Path().apply {
                    moveTo(cx, cy - r * 0.55f + pxFast * 0.3f)
                    lineTo(cx + r * 0.16f, cy + r * 0.12f + pxFast * 0.3f)
                    lineTo(cx, cy + pxFast * 0.3f)
                    lineTo(cx - r * 0.16f, cy + r * 0.12f + pxFast * 0.3f)
                    close()
                }
                drawPath(arrow, AvionicsGreen.copy(alpha = 0.72f * boost))
            }
            GameMode.LANDING_CHALLENGE -> {
                // Pista en perspectiva con luces PAPI y de aproximación
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color(0xFF172B3D), Color(0xFF0D1720))
                    )
                )
                drawLine(
                    AvionicsBlue.copy(alpha = 0.28f * boost),
                    Offset(0f, h * 0.24f + pxSlow),
                    Offset(w, h * 0.24f + pxSlow),
                    strokeWidth = 1.dp.toPx()
                )
                val rwy = Path().apply {
                    moveTo(w * 0.72f, h * 0.22f + pxMid * 0.4f)
                    lineTo(w * 0.84f, h * 0.22f + pxMid * 0.4f)
                    lineTo(w * 0.98f, h)
                    lineTo(w * 0.52f, h)
                    close()
                }
                drawPath(rwy, Color(0xFF202A34))
                drawLine(
                    Color.White.copy(alpha = 0.42f),
                    Offset(w * 0.78f, h * 0.24f + pxMid * 0.4f),
                    Offset(w * 0.75f, h),
                    strokeWidth = 1.3.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
                )
                for (i in 0..4) {
                    val t = i / 4f
                    val y = h * (0.28f + t * 0.66f) + pxFast * (0.18f + t * 0.35f)
                    val xl = w * (0.71f - t * 0.20f)
                    val xr = w * (0.85f + t * 0.12f)
                    val rad = (1.5f + t * 2.3f).dp.toPx()
                    drawCircle(AvionicsGreen.copy(alpha = 0.74f * boost), radius = rad, center = Offset(xl, y))
                    drawCircle(AvionicsGreen.copy(alpha = 0.74f * boost), radius = rad, center = Offset(xr, y))
                }
            }
            GameMode.RING_RACE -> {
                // Aros luminosos en perspectiva sobre paisaje con profundidad
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color(0xFF122C42), Color(0xFF1C4355), Color(0xFF122224))
                    )
                )
                val rings = listOf(
                    Triple(w * 0.62f, h * 0.52f + pxSlow, h * 0.14f),
                    Triple(w * 0.73f, h * 0.48f + pxMid, h * 0.23f),
                    Triple(w * 0.86f, h * 0.44f + pxFast, h * 0.34f)
                )
                rings.forEachIndexed { idx, (cx, cy, r) ->
                    val col = if (idx == 2) AvionicsGreen else AvionicsBlue
                    drawOval(
                        color = col.copy(alpha = (0.35f + idx * 0.22f) * boost),
                        topLeft = Offset(cx - r * 0.6f, cy - r),
                        size = Size(r * 1.2f, r * 2f),
                        style = Stroke(width = (2.0f + idx * 0.8f).dp.toPx())
                    )
                }
            }
            GameMode.EMERGENCY -> {
                // Silueta de avioneta con estela de humo y resplandor ámbar/rojo
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(WarningAmber.copy(alpha = 0.32f * boost), DangerCrimson.copy(alpha = 0.18f), Color(0xFF181920)),
                        center = Offset(w * 0.80f, h * 0.44f + pxSlow),
                        radius = w * 0.55f
                    )
                )
                val smoke = Path().apply {
                    moveTo(w * 0.45f, h * 0.78f + pxMid)
                    cubicTo(w * 0.58f, h * 0.66f + pxMid, w * 0.68f, h * 0.56f + pxFast * 0.7f, w * 0.79f, h * 0.44f + pxFast)
                }
                drawPath(smoke, Color.LightGray.copy(alpha = 0.28f * boost), style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round))
                drawPath(smoke, WarningAmber.copy(alpha = 0.40f * boost), style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
                drawLine(Color.White.copy(alpha = 0.78f * boost), Offset(w * 0.72f, h * 0.49f + pxFast), Offset(w * 0.88f, h * 0.38f + pxFast), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                drawLine(Color.White.copy(alpha = 0.68f * boost), Offset(w * 0.74f, h * 0.34f + pxFast), Offset(w * 0.85f, h * 0.54f + pxFast), strokeWidth = 2.2.dp.toPx(), cap = StrokeCap.Round)
            }
            GameMode.TUTORIAL -> {
                // Ruta de puntos guía con trayectoria punteada
                drawRect(Brush.verticalGradient(listOf(Color(0xFF142A3E), Color(0xFF10202C))))
                val path = Path().apply {
                    moveTo(w * 0.50f, h * 0.82f + pxMid)
                    cubicTo(w * 0.62f, h * 0.62f + pxMid, w * 0.70f, h * 0.32f + pxFast, w * 0.89f, h * 0.26f + pxFast)
                }
                drawPath(
                    path,
                    AvionicsBlue.copy(alpha = 0.58f * boost),
                    style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
                )
                listOf(
                    Offset(w * 0.52f, h * 0.80f + pxMid),
                    Offset(w * 0.69f, h * 0.48f + pxFast * 0.8f),
                    Offset(w * 0.89f, h * 0.26f + pxFast)
                ).forEachIndexed { idx, p ->
                    drawCircle(if (idx == 2) AvionicsGreen else AvionicsBlue, radius = 4.dp.toPx(), center = p)
                    drawCircle(Color.White.copy(alpha = 0.45f), radius = 7.dp.toPx(), center = p, style = Stroke(1.dp.toPx()))
                }
            }
            GameMode.COMBAT -> {
                // Silueta de dron y globo con retícula táctica
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(WarningAmber.copy(alpha = 0.16f * boost), Color(0xFF1B1C22), Color(0xFF0E141A)),
                        center = Offset(w * 0.80f, h * 0.48f + pxSlow),
                        radius = w * 0.45f
                    )
                )
                val cx = w * 0.80f
                val cy = h * 0.48f + pxFast
                val r = h * 0.30f
                drawCircle(WarningAmber.copy(alpha = 0.55f * boost), radius = r, center = Offset(cx, cy), style = Stroke(1.3.dp.toPx()))
                drawLine(WarningAmber.copy(alpha = 0.55f * boost), Offset(cx - r * 1.25f, cy), Offset(cx - r * 0.55f, cy), 1.2.dp.toPx())
                drawLine(WarningAmber.copy(alpha = 0.55f * boost), Offset(cx + r * 0.55f, cy), Offset(cx + r * 1.25f, cy), 1.2.dp.toPx())
                drawLine(WarningAmber.copy(alpha = 0.55f * boost), Offset(cx, cy - r * 1.25f), Offset(cx, cy - r * 0.55f), 1.2.dp.toPx())
                drawLine(WarningAmber.copy(alpha = 0.55f * boost), Offset(cx, cy + r * 0.55f), Offset(cx, cy + r * 1.25f), 1.2.dp.toPx())
                drawLine(Color.White.copy(alpha = 0.65f), Offset(cx - 10.dp.toPx(), cy), Offset(cx + 10.dp.toPx(), cy), 2.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(Color.White.copy(alpha = 0.72f), radius = 3.dp.toPx(), center = Offset(cx, cy))
                // Globo en segundo plano
                val by = h * 0.34f + pxSlow
                drawCircle(WarningAmber.copy(alpha = 0.35f), radius = 6.dp.toPx(), center = Offset(w * 0.60f, by))
                drawLine(WarningAmber.copy(alpha = 0.25f), Offset(w * 0.60f, by + 6.dp.toPx()), Offset(w * 0.60f, by + h * 0.22f), 1.dp.toPx())
            }
        }

        // Degradado horizontal suave para asegurar contraste >= 4.5:1 bajo el texto a la izquierda
        drawRect(
            Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xFF0A1118).copy(alpha = 0.92f),
                    0.56f to Color(0xFF0A1118).copy(alpha = 0.74f),
                    1.0f to Color(0xFF0A1118).copy(alpha = 0.14f)
                )
            )
        )
    }
}
