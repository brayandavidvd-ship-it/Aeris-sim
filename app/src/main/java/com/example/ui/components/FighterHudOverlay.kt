package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.physics.TelemetryUiState
import com.example.ui.theme.AvionicsBlue
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.CockpitDeep
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.WarningAmber
import kotlin.math.roundToInt

/**
 * HUD simplificado en Sistema Internacional por defecto (km/h, m, m/s, cardinal + rumbo).
 * Permite alternar a unidades aeronáuticas (kt, ft, fpm) desde Ajustes.
 * Oculta AoA / G / Mach en modo Fácil y muestra corchetes 2D de blancos solo en modo Combate.
 */
@Composable
fun FighterHudOverlay(
    telemetry: TelemetryUiState,
    useMetricUnits: Boolean = true,
    easyFlightMode: Boolean = true,
    topCenterSlot: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val textShadow = remember {
        Shadow(
            color = Color.Black.copy(alpha = 0.65f),
            offset = Offset(0f, 1.5f),
            blurRadius = 4f
        )
    }
    val critical = telemetry.stallWarning || telemetry.pullUpWarning

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val fullW = constraints.maxWidth.toFloat()
        val fullH = constraints.maxHeight.toFloat()

        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.45f
            val lineCol = when {
                critical -> DangerCrimson.copy(alpha = 0.92f)
                else -> AvionicsGreen.copy(alpha = 0.78f)
            }
            val shadowCol = Color.Black.copy(alpha = 0.42f)
            val strokeThin = 1.6.dp.toPx()
            val strokeShadow = 3.2.dp.toPx()

            fun drawShadowedLine(a: Offset, b: Offset) {
                drawLine(shadowCol, a, b, strokeShadow)
                drawLine(lineCol, a, b, strokeThin)
            }

            // Escala de cabeceo (horizonte y marcas cada 10 grados)
            rotate(-telemetry.rollDeg, pivot = Offset(cx, cy)) {
                val pxPerDeg = size.height / 76f
                for (deg in -40..40 step 10) {
                    val y = cy + (telemetry.pitchDeg - deg) * pxPerDeg
                    if (y < size.height * 0.16f || y > size.height * 0.72f) continue
                    val halfW = if (deg == 0) 94.dp.toPx() else 40.dp.toPx()
                    val gap = 18.dp.toPx()
                    drawShadowedLine(Offset(cx - halfW, y), Offset(cx - gap, y))
                    drawShadowedLine(Offset(cx + gap, y), Offset(cx + halfW, y))
                    if (deg != 0) {
                        val tick = if (deg > 0) 6.dp.toPx() else -6.dp.toPx()
                        drawShadowedLine(Offset(cx - halfW, y), Offset(cx - halfW, y + tick))
                        drawShadowedLine(Offset(cx + halfW, y), Offset(cx + halfW, y + tick))
                    }
                }
            }

            // Vector de velocidad (FPV)
            val fpvOffsetY = (telemetry.aoaDeg * 3.0f).coerceIn(-54f, 54f)
            val fpvY = cy + fpvOffsetY
            val r = 8.dp.toPx()
            drawCircle(shadowCol, radius = r, center = Offset(cx, fpvY), style = Stroke(strokeShadow))
            drawCircle(lineCol, radius = r, center = Offset(cx, fpvY), style = Stroke(strokeThin))
            drawShadowedLine(Offset(cx - r * 2.0f, fpvY), Offset(cx - r, fpvY))
            drawShadowedLine(Offset(cx + r, fpvY), Offset(cx + r * 2.0f, fpvY))
            drawShadowedLine(Offset(cx, fpvY - r), Offset(cx, fpvY - r * 1.8f))

            // Guías laterales suaves
            val tapeH = size.height * 0.28f
            val leftX = size.width * 0.25f
            val rightX = size.width * 0.75f
            drawShadowedLine(Offset(leftX, cy - tapeH * 0.5f), Offset(leftX, cy + tapeH * 0.5f))
            drawShadowedLine(Offset(rightX, cy - tapeH * 0.5f), Offset(rightX, cy + tapeH * 0.5f))
            drawLine(lineCol, Offset(leftX, cy), Offset(leftX - 8.dp.toPx(), cy), strokeThin)
            drawLine(lineCol, Offset(rightX, cy), Offset(rightX + 8.dp.toPx(), cy), strokeThin)
            drawRect(shadowCol, Offset(leftX - 8.dp.toPx(), cy - 1.dp.toPx()), Size(8.dp.toPx(), 2.dp.toPx()))
        }

        // Marcadores 2D discretos de blancos (SOLO en modo Combate)
        if (telemetry.combatActive) {
            for (marker in telemetry.combatMarkers) {
                val mx = (marker.screenX * fullW).roundToInt()
                val my = (marker.screenY * fullH).roundToInt()
                val accent = if (marker.isLocked) WarningAmber else AvionicsBlue
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.offset { IntOffset(mx - 36, my - 36) }
                ) {
                    Surface(
                        color = Color.Transparent,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(if (marker.isLocked) 2.dp else 1.2.dp, accent.copy(alpha = 0.9f)),
                        modifier = Modifier.size(28.dp)
                    ) {}
                    Surface(
                        color = CockpitDeep.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        val distText = if (marker.distanceM >= 1000f) {
                            "${String.format("%.1f", marker.distanceM / 1000f)} km"
                        } else {
                            "${marker.distanceM.roundToInt()} m"
                        }
                        Text(
                            text = "${marker.label} $distText",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = accent,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }

        // Columna superior centrada (separa rumbo, aviso de cabina, evasión PA y alertas con >= 6.dp)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(top = 56.dp)
        ) {
            HudCapsule {
                Text(
                    text = "${telemetry.cardinalLabel} ${telemetry.headingDeg.roundToInt().toString().padStart(3, '0')}°  ·  ${telemetry.nextAirfieldCode} ${String.format("%.1f", telemetry.nextAirfieldDistKm)} km",
                    style = MaterialTheme.typography.labelLarge.copy(shadow = textShadow),
                    color = TextPrimary
                )
            }

            if (topCenterSlot != null) {
                topCenterSlot()
            }

            if (telemetry.apAvoidingTerrain) {
                Surface(
                    color = CockpitDeep.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.65f))
                ) {
                    Text(
                        text = "PA: evitando terreno",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = WarningAmber,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }

            val topAlertText = when {
                telemetry.crashed -> "IMPACTO: ${telemetry.crashReason.uppercase()}"
                telemetry.pullUpWarning -> "¡ASCIENDA! · PULL UP"
                telemetry.stallWarning -> if (telemetry.inSpin) "PÉRDIDA / BARRENA" else "VELOCIDAD BAJA"
                telemetry.engineFailed -> "FALLO DE MOTOR"
                telemetry.overspeedWarning -> "VELOCIDAD MÁXIMA"
                telemetry.gWarning && !easyFlightMode -> "LÍMITE G"
                else -> null
            }
            if (topAlertText != null) {
                val alertColor = if (telemetry.overspeedWarning || telemetry.gWarning) WarningAmber else DangerCrimson
                Surface(
                    color = CockpitDeep.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = topAlertText,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = alertColor,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }

            if (telemetry.combatActive) {
                HudCapsule {
                    Text(
                        text = "Oleada ${telemetry.combatWave} · Bajas ${telemetry.combatKills} · ${telemetry.combatScore} pts",
                        style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                        color = WarningAmber
                    )
                }
            }
        }

        // Cápsula izquierda: Velocidad (km/h por defecto, opcional kt)
        HudCapsule(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .safeDrawingPadding()
                .padding(start = 104.dp, bottom = 52.dp)
        ) {
            Column(horizontalAlignment = Alignment.Start) {
                Text(
                    text = if (useMetricUnits) {
                        "${telemetry.airspeedKmh.roundToInt()} km/h"
                    } else {
                        "${telemetry.airspeedKt.roundToInt()} KT"
                    },
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        shadow = textShadow
                    ),
                    color = TextPrimary
                )
                if (!easyFlightMode) {
                    Text(
                        text = "M ${String.format("%.2f", telemetry.mach)} · ${String.format("%.1f", telemetry.gLoad)}G",
                        style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                        color = if (telemetry.gWarning) WarningAmber else AvionicsGreen
                    )
                    Text(
                        text = "AoA ${String.format("%.1f", telemetry.aoaDeg)}°",
                        style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                        color = TextPrimary.copy(alpha = 0.84f)
                    )
                } else {
                    Text(
                        text = if (telemetry.onWater) "En agua" else if (telemetry.onGround) "En pista" else "En vuelo",
                        style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                        color = AvionicsGreen
                    )
                }
            }
        }

        // Cápsula derecha: Altura y subida/bajada debajo de la píldora del minimapa con margen claro (>= 10 dp)
        HudCapsule(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .safeDrawingPadding()
                .padding(top = 212.dp, end = 12.dp)
        ) {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = if (useMetricUnits) {
                        "${telemetry.altitudeM.roundToInt()} m"
                    } else {
                        "${telemetry.altitudeFt.roundToInt()} FT"
                    },
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        shadow = textShadow
                    ),
                    color = TextPrimary
                )
                Text(
                    text = if (useMetricUnits) {
                        "Suelo ${telemetry.altitudeAglM.roundToInt()} m"
                    } else {
                        "AGL ${telemetry.altitudeAglFt.roundToInt()} ft"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                    color = AvionicsGreen
                )
                Text(
                    text = if (useMetricUnits) {
                        "${if (telemetry.verticalSpeedMs >= 0f) "+" else ""}${String.format("%.1f", telemetry.verticalSpeedMs)} m/s"
                    } else {
                        "VSI ${if (telemetry.verticalSpeedFpm >= 0f) "+" else ""}${telemetry.verticalSpeedFpm.roundToInt()}"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                    color = TextPrimary.copy(alpha = 0.84f)
                )
            }
        }
    }
}

@Composable
private fun HudCapsule(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        color = CockpitDeep.copy(alpha = 0.56f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) {
            content()
        }
    }
}
