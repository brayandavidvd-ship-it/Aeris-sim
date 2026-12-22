package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AvionicsBlue
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Palanca de gases 3D realista (solo modo Fácil):
 * - Riel metálico oscuro cepillado con ranura central y topes de extremo.
 * - Marcas graduadas 0 / 25 / 50 / 75 / 100 %.
 * - Empuñadura cilíndrica biselada con brillo especular y sombra dinámica.
 */
@Composable
fun ThrottleLever3D(
    throttle: Float,
    enabled: Boolean = true,
    onThrottleChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnChange by rememberUpdatedState(onThrottleChange)
    val clamped = throttle.coerceIn(0f, 1f)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        HudGlassSurface(
            shape = RoundedCornerShape(50),
            tintAlpha = 0.62f,
            modifier = Modifier.padding(bottom = 6.dp)
        ) {
            Text(
                text = "GAS ${(clamped * 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (clamped > 0.88f) WarningAmber else TextPrimary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
            )
        }

        Box(
            modifier = Modifier
                .width(74.dp)
                .height(148.dp)
                .testTag("throttle_lever")
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val pad = 16.dp.toPx()
                        val trackH = (size.height - pad * 2f).coerceAtLeast(1f)
                        currentOnChange((1f - ((down.position.y - pad) / trackH)).coerceIn(0f, 1f))
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            val t = (1f - ((change.position.y - pad) / trackH)).coerceIn(0f, 1f)
                            currentOnChange(t)
                        }
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        val pad = 16.dp.toPx()
                        val trackH = (size.height - pad * 2f).coerceAtLeast(1f)
                        currentOnChange((1f - ((offset.y - pad) / trackH)).coerceIn(0f, 1f))
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val padY = 16.dp.toPx()
                val trackH = h - padY * 2f
                val cx = w * 0.5f

                // Carcasa metálica oscura cepillada (base 3D)
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xFF1A1E24),
                            Color(0xFF2E343E),
                            Color(0xFF22272F),
                            Color(0xFF14171C)
                        )
                    ),
                    topLeft = Offset(0f, 0f),
                    size = size,
                    cornerRadius = CornerRadius(14.dp.toPx())
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.14f),
                    topLeft = Offset(0.8.dp.toPx(), 0.8.dp.toPx()),
                    size = Size(w - 1.6.dp.toPx(), h - 1.6.dp.toPx()),
                    cornerRadius = CornerRadius(13.5.dp.toPx()),
                    style = Stroke(1.dp.toPx())
                )

                // Ranura central profunda
                val slotW = 10.dp.toPx()
                val slotLeft = cx - slotW * 0.5f
                drawRoundRect(
                    color = Color(0xFF0A0C0F),
                    topLeft = Offset(slotLeft, padY - 3.dp.toPx()),
                    size = Size(slotW, trackH + 6.dp.toPx()),
                    cornerRadius = CornerRadius(5.dp.toPx())
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.10f),
                    topLeft = Offset(slotLeft, padY - 3.dp.toPx()),
                    size = Size(slotW, trackH + 6.dp.toPx()),
                    cornerRadius = CornerRadius(5.dp.toPx()),
                    style = Stroke(0.75.dp.toPx())
                )

                // Marcas graduadas 0 / 25 / 50 / 75 / 100 %
                for (i in 0..4) {
                    val y = padY + trackH * (i / 4f)
                    val major = (i == 0 || i == 2 || i == 4)
                    val tickW = if (major) 10.dp.toPx() else 6.dp.toPx()
                    val tickColor = when {
                        i == 0 -> WarningAmber.copy(alpha = 0.72f)
                        major -> Color.White.copy(alpha = 0.48f)
                        else -> Color.White.copy(alpha = 0.24f)
                    }
                    drawLine(
                        color = tickColor,
                        start = Offset(slotLeft - tickW - 4.dp.toPx(), y),
                        end = Offset(slotLeft - 4.dp.toPx(), y),
                        strokeWidth = if (major) 1.4.dp.toPx() else 0.9.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = tickColor,
                        start = Offset(slotLeft + slotW + 4.dp.toPx(), y),
                        end = Offset(slotLeft + slotW + 4.dp.toPx() + tickW, y),
                        strokeWidth = if (major) 1.4.dp.toPx() else 0.9.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Topes metálicos superior e inferior
                drawRoundRect(
                    color = Color(0xFF454C58),
                    topLeft = Offset(slotLeft - 10.dp.toPx(), padY - 7.dp.toPx()),
                    size = Size(slotW + 20.dp.toPx(), 4.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx())
                )
                drawRoundRect(
                    color = Color(0xFF454C58),
                    topLeft = Offset(slotLeft - 10.dp.toPx(), padY + trackH + 3.dp.toPx()),
                    size = Size(slotW + 20.dp.toPx(), 4.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx())
                )

                // Indicador de potencia activo dentro de la ranura
                val fillH = trackH * clamped
                if (fillH > 1f) {
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = if (clamped > 0.88f) {
                                listOf(WarningAmber, AvionicsBlue.copy(alpha = 0.8f))
                            } else {
                                listOf(AvionicsGreen.copy(alpha = 0.85f), AvionicsBlue.copy(alpha = 0.65f))
                            },
                            startY = padY + trackH - fillH,
                            endY = padY + trackH
                        ),
                        topLeft = Offset(slotLeft + 2.dp.toPx(), padY + trackH - fillH),
                        size = Size(slotW - 4.dp.toPx(), fillH),
                        cornerRadius = CornerRadius(3.dp.toPx())
                    )
                }

                // Empuñadura cilíndrica biselada con sombra dinámica
                val gripY = padY + trackH * (1f - clamped)
                val gripW = w - 12.dp.toPx()
                val gripH = 24.dp.toPx()
                val gripLeft = (w - gripW) * 0.5f

                // Sombra proyectada dinámica según posición de la palanca
                val shadowOffsetY = 4.dp.toPx() + (1f - clamped) * 2.5.dp.toPx()
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.56f),
                    topLeft = Offset(gripLeft + 1.5.dp.toPx(), gripY - gripH * 0.5f + shadowOffsetY),
                    size = Size(gripW, gripH),
                    cornerRadius = CornerRadius(8.dp.toPx())
                )

                // Cuerpo cilíndrico mate biselado
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF6B7380),
                            Color(0xFF3E4550),
                            Color(0xFF23272F),
                            Color(0xFF171A20)
                        ),
                        startY = gripY - gripH * 0.5f,
                        endY = gripY + gripH * 0.5f
                    ),
                    topLeft = Offset(gripLeft, gripY - gripH * 0.5f),
                    size = Size(gripW, gripH),
                    cornerRadius = CornerRadius(8.dp.toPx())
                )
                // Borde biselado
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.24f),
                    topLeft = Offset(gripLeft, gripY - gripH * 0.5f),
                    size = Size(gripW, gripH),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                    style = Stroke(1.dp.toPx())
                )
                // Brillo especular superior y acento central
                drawLine(
                    color = Color.White.copy(alpha = 0.38f),
                    start = Offset(gripLeft + 6.dp.toPx(), gripY - gripH * 0.32f),
                    end = Offset(gripLeft + gripW - 6.dp.toPx(), gripY - gripH * 0.32f),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
                val barColor = if (clamped > 0.88f) WarningAmber else AvionicsGreen
                drawLine(
                    color = barColor.copy(alpha = 0.90f),
                    start = Offset(gripLeft + 10.dp.toPx(), gripY + 2.dp.toPx()),
                    end = Offset(gripLeft + gripW - 10.dp.toPx(), gripY + 2.dp.toPx()),
                    strokeWidth = 2.4.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Etiquetas discretas 100 / 50 / 0 en borde izquierdo interior
            Text(
                text = "100",
                fontSize = 8.sp,
                color = TextSecondary.copy(alpha = 0.8f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 5.dp, top = 6.dp)
            )
            Text(
                text = "50",
                fontSize = 8.sp,
                color = TextSecondary.copy(alpha = 0.65f),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 5.dp)
            )
            Text(
                text = "0",
                fontSize = 8.sp,
                color = TextSecondary.copy(alpha = 0.8f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 6.dp, bottom = 6.dp)
            )
        }
    }
}

/**
 * Dos botones circulares verticales (>= 52.dp, 10.dp de separación) junto a la palanca GAS:
 * - ▲: subir morro (~+10° objetivo) mientras se mantiene presionado.
 * - ▼: bajar morro (~-9° objetivo, seguro cerca del suelo) mientras se mantiene presionado.
 * - Al soltar, envía pitch = 0f para auto-nivelado suave.
 */
@Composable
fun VerticalPitchButtons(
    enabled: Boolean = true,
    onPitchChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PitchCircleButton(
            symbol = "▲",
            tag = "pitch_up_button",
            enabled = enabled,
            activeAccent = AvionicsGreen,
            onHoldChange = { held -> onPitchChange(if (held) 1.0f else 0f) }
        )
        PitchCircleButton(
            symbol = "▼",
            tag = "pitch_down_button",
            enabled = enabled,
            activeAccent = AvionicsBlue,
            onHoldChange = { held -> onPitchChange(if (held) -1.0f else 0f) }
        )
    }
}

@Composable
private fun PitchCircleButton(
    symbol: String,
    tag: String,
    enabled: Boolean,
    activeAccent: Color,
    onHoldChange: (Boolean) -> Unit
) {
    val currentOnHold by rememberUpdatedState(onHoldChange)
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.92f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessHigh),
        label = "pitch_circle_scale"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(54.dp)
            .scale(scale)
            .clip(CircleShape)
            .background(
                when {
                    !enabled -> Color(0xFF1B1F25).copy(alpha = 0.45f)
                    pressed -> activeAccent.copy(alpha = 0.30f)
                    else -> Color(0xFF1E242C).copy(alpha = 0.78f)
                }
            )
            .border(
                width = if (pressed && enabled) 1.6.dp else 1.0.dp,
                color = when {
                    !enabled -> Color.White.copy(alpha = 0.12f)
                    pressed -> activeAccent.copy(alpha = 0.85f)
                    else -> Color.White.copy(alpha = 0.22f)
                },
                shape = CircleShape
            )
            .testTag(tag)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    pressed = true
                    currentOnHold(true)
                    waitForUpOrCancellation()
                    pressed = false
                    currentOnHold(false)
                }
            }
    ) {
        Text(
            text = symbol,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = when {
                !enabled -> TextSecondary.copy(alpha = 0.45f)
                pressed -> activeAccent
                else -> TextPrimary
            }
        )
    }
}

/**
 * Yugo giratorio realista (solo modo Fácil, MD3 mate oscuro):
 * - Empuñaduras anatómicas, radios metálicos sombreados y cubo central.
 * - Arrastrar horizontalmente rota el yugo (-45°..+45°) y comanda giro coordinado (±28° alabeo).
 * - Retorna con resorte a 0° al soltar, nivelando alas automáticamente.
 */
@Composable
fun FlightYokeControl(
    enabled: Boolean = true,
    onRollChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnRoll by rememberUpdatedState(onRollChange)
    var targetRoll by remember { mutableFloatStateOf(0f) }
    val visualRoll by animateFloatAsState(
        targetValue = targetRoll,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "yoke_angle"
    )
    val visualAngleDeg = visualRoll * 45f

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .width(156.dp)
            .height(126.dp)
            .testTag("virtual_yoke")
            .pointerInput(enabled) {
                if (!enabled) {
                    targetRoll = 0f
                    return@pointerInput
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val halfSpan = (size.width * 0.42f).coerceAtLeast(1f)
                    val startX = down.position.x
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        val r = ((change.position.x - startX) / halfSpan).coerceIn(-1f, 1f)
                        targetRoll = r
                        currentOnRoll(r)
                    }
                    targetRoll = 0f
                    currentOnRoll(0f)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.58f

            // Base circular sutil de columna de dirección (fija)
            drawCircle(
                color = Color(0xFF15191F).copy(alpha = 0.42f),
                radius = 52.dp.toPx(),
                center = Offset(cx, cy)
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.10f),
                radius = 52.dp.toPx(),
                center = Offset(cx, cy),
                style = Stroke(1.dp.toPx())
            )

            // Marcas de escala superiores (-45° / 0° / +45°)
            for (deg in listOf(-45f, -22.5f, 0f, 22.5f, 45f)) {
                val rad = Math.toRadians((deg - 90f).toDouble())
                val rIn = 46.dp.toPx()
                val rOut = if (deg == 0f) 56.dp.toPx() else 52.dp.toPx()
                drawLine(
                    color = if (deg == 0f) AvionicsGreen.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.25f),
                    start = Offset(cx + kotlin.math.cos(rad).toFloat() * rIn, cy + kotlin.math.sin(rad).toFloat() * rIn),
                    end = Offset(cx + kotlin.math.cos(rad).toFloat() * rOut, cy + kotlin.math.sin(rad).toFloat() * rOut),
                    strokeWidth = if (deg == 0f) 2.dp.toPx() else 1.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Cuerpo giratorio del yugo (-45°..+45°)
            rotate(degrees = visualAngleDeg, pivot = Offset(cx, cy)) {
                val armSpan = 56.dp.toPx()
                val barY = cy + 12.dp.toPx()

                // Barra inferior / radios metálicos sombreados
                val spokePath = Path().apply {
                    moveTo(cx - armSpan, barY)
                    lineTo(cx + armSpan, barY)
                }
                // Sombra de barra
                drawPath(
                    path = spokePath,
                    color = Color.Black.copy(alpha = 0.55f),
                    style = Stroke(width = 16.dp.toPx(), cap = StrokeCap.Round)
                )
                drawLine(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF4C5563), Color(0xFF2B313B), Color(0xFF1A1E24)),
                        startY = barY - 7.dp.toPx(),
                        endY = barY + 7.dp.toPx()
                    ),
                    start = Offset(cx - armSpan, barY),
                    end = Offset(cx + armSpan, barY),
                    strokeWidth = 13.dp.toPx(),
                    cap = StrokeCap.Round
                )

                // Cuernos anatómicos izquierdo y derecho
                for (side in listOf(-1f, 1f)) {
                    val hx = cx + side * armSpan
                    val hornTopY = cy - 38.dp.toPx()

                    // Sombra del cuerno
                    drawLine(
                        color = Color.Black.copy(alpha = 0.52f),
                        start = Offset(hx + 2.dp.toPx(), barY + 3.dp.toPx()),
                        end = Offset(hx + side * 4.dp.toPx() + 2.dp.toPx(), hornTopY + 3.dp.toPx()),
                        strokeWidth = 19.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    // Cuerpo del grip mate oscuro
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color(0xFF1A1E24), Color(0xFF3E4652), Color(0xFF21262E)),
                            startX = hx - 9.dp.toPx(),
                            endX = hx + 9.dp.toPx()
                        ),
                        start = Offset(hx, barY),
                        end = Offset(hx + side * 4.dp.toPx(), hornTopY),
                        strokeWidth = 16.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    // Estrías ergonómicas antideslizantes
                    for (g in 0..3) {
                        val gy = hornTopY + 12.dp.toPx() + g * 8.5.dp.toPx()
                        drawLine(
                            color = Color.White.copy(alpha = 0.14f),
                            start = Offset(hx - 6.dp.toPx() + side * 1.5.dp.toPx(), gy),
                            end = Offset(hx + 6.dp.toPx() + side * 1.5.dp.toPx(), gy),
                            strokeWidth = 1.1.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                    // Tapa superior del cuerno con sutil borde metálico
                    drawCircle(
                        color = Color(0xFF2F3640),
                        radius = 7.dp.toPx(),
                        center = Offset(hx + side * 4.dp.toPx(), hornTopY)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.22f),
                        radius = 7.dp.toPx(),
                        center = Offset(hx + side * 4.dp.toPx(), hornTopY),
                        style = Stroke(0.9.dp.toPx())
                    )
                }

                // Columna y cubo central del yugo
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.55f),
                    topLeft = Offset(cx - 22.dp.toPx(), cy - 12.dp.toPx()),
                    size = Size(44.dp.toPx(), 34.dp.toPx()),
                    cornerRadius = CornerRadius(10.dp.toPx())
                )
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF47505D), Color(0xFF232830), Color(0xFF161A20)),
                        startY = cy - 14.dp.toPx(),
                        endY = cy + 18.dp.toPx()
                    ),
                    topLeft = Offset(cx - 21.dp.toPx(), cy - 14.dp.toPx()),
                    size = Size(42.dp.toPx(), 32.dp.toPx()),
                    cornerRadius = CornerRadius(9.dp.toPx())
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.20f),
                    topLeft = Offset(cx - 21.dp.toPx(), cy - 14.dp.toPx()),
                    size = Size(42.dp.toPx(), 32.dp.toPx()),
                    cornerRadius = CornerRadius(9.dp.toPx()),
                    style = Stroke(1.dp.toPx())
                )

                // Indicador central sutil (verde al nivel, azul al virar)
                val centerAccent = if (abs(visualRoll) > 0.08f) AvionicsBlue else AvionicsGreen
                drawCircle(
                    color = centerAccent.copy(alpha = 0.85f),
                    radius = 5.5.dp.toPx(),
                    center = Offset(cx, cy + 2.dp.toPx())
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.35f),
                    radius = 5.5.dp.toPx(),
                    center = Offset(cx, cy + 2.dp.toPx()),
                    style = Stroke(0.9.dp.toPx())
                )
            }
        }
    }
}
