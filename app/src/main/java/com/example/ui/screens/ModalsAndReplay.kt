package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.modes.GameMode
import com.example.modes.LandingScoreReport
import com.example.modes.ModeUiState
import com.example.ui.theme.AvionicsBlue
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.CockpitBorder
import com.example.ui.theme.CockpitDeep
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber

/** Banner de progreso para Tutorial, Carrera por Aros o Emergencia. */
@Composable
fun ActiveModeBanner(
    modeState: ModeUiState,
    modifier: Modifier = Modifier
) {
    val text = when (modeState.activeMode) {
        GameMode.RING_RACE -> {
            if (modeState.raceFinished) {
                "¡Carrera completada! Tiempo: ${String.format("%.1f", modeState.raceElapsedSec)} s"
            } else {
                "Aro ${modeState.currentRingIndex + 1}/${modeState.totalRings} · ${String.format("%.1f", modeState.raceElapsedSec)} s"
            }
        }
        GameMode.TUTORIAL -> modeState.tutorialHint
        GameMode.EMERGENCY -> modeState.emergencyBanner
        else -> null
    } ?: return

    val accentCol = when (modeState.activeMode) {
        GameMode.EMERGENCY -> DangerCrimson
        GameMode.RING_RACE -> WarningAmber
        else -> AvionicsBlue
    }

    Surface(
        color = CockpitDeep.copy(alpha = 0.84f),
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, accentCol.copy(alpha = 0.55f)),
        modifier = modifier
            .safeDrawingPadding()
            .padding(top = 56.dp, start = 14.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = TextPrimary,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}

/** Modal de puntuación del Desafío de Aterrizaje. */
@Composable
fun LandingReportDialog(
    report: LandingScoreReport,
    onContinue: () -> Unit,
    onRetry: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Surface(
            color = CockpitDeep.copy(alpha = 0.96f),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, CockpitBorder.copy(alpha = 0.7f)),
            modifier = Modifier.widthIn(max = 380.dp).fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Evaluación de aterrizaje", style = MaterialTheme.typography.titleMedium, color = TextSecondary)
                Text("${report.score} pts", style = MaterialTheme.typography.displayLarge, color = AvionicsGreen)
                Text(report.grade, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                Text(
                    "${report.airfieldName} · Tasa: -${report.verticalSpeedFpm} fpm · Desvío eje: ${String.format("%.1f", report.centerlineOffsetM)} m",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
                    TextButton(onClick = onRetry) { Text("Reintentar", color = TextSecondary) }
                    Button(
                        onClick = onContinue,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = AvionicsBlue, contentColor = Color(0xFF0E141A)),
                        modifier = Modifier.height(48.dp)
                    ) { Text("Continuar") }
                }
            }
        }
    }
}

/** Modal cuando la aeronave sufre un siniestro. */
@Composable
fun CrashDialog(
    reason: String,
    onReplay: () -> Unit,
    onReset: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Surface(
            color = CockpitDeep.copy(alpha = 0.96f),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, DangerCrimson.copy(alpha = 0.65f)),
            modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Vuelo finalizado", style = MaterialTheme.typography.titleMedium, color = DangerCrimson)
                Text(reason, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(onClick = onReplay) { Text("Ver repetición", color = TextSecondary) }
                    Button(
                        onClick = onReset,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = AvionicsBlue, contentColor = Color(0xFF0E141A)),
                        modifier = Modifier.height(48.dp).testTag("crash_reset_button")
                    ) {
                        Text("Reiniciar")
                    }
                }
            }
        }
    }
}

/** Barra inferior de control de repetición con trayectoria 3D. */
@Composable
fun ReplayControlBar(
    playing: Boolean,
    progress: Float,
    onTogglePlay: () -> Unit,
    onSeek: (Float) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = CockpitDeep.copy(alpha = 0.92f),
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, CockpitBorder.copy(alpha = 0.7f)),
        modifier = modifier
            .safeDrawingPadding()
            .padding(bottom = 14.dp, start = 24.dp, end = 24.dp)
            .widthIn(max = 560.dp)
            .fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onTogglePlay, modifier = Modifier.testTag("replay_play_pause_button")) {
                Icon(
                    imageVector = if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    contentDescription = "Reproducir o pausar repetición",
                    tint = TextPrimary
                )
            }
            Text("REPETICIÓN 3D", style = MaterialTheme.typography.labelSmall, color = AvionicsBlue)
            Slider(
                value = progress,
                onValueChange = onSeek,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onClose, modifier = Modifier.testTag("replay_close_button")) {
                Icon(Icons.Outlined.Close, contentDescription = "Cerrar repetición", tint = TextPrimary)
            }
        }
    }
}

/** Diálogo M3 mate de pausa con Reanudar, Reiniciar vuelo y Volver al menú principal. */
@Composable
fun PauseDialog(
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onMainMenu: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("pause_dialog_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = CockpitDeep.copy(alpha = 0.94f),
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, CockpitBorder.copy(alpha = 0.72f)),
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("pause_dialog")
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Vuelo en pausa",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary
                )
                Button(
                    onClick = onResume,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AvionicsBlue,
                        contentColor = Color(0xFF0E141A)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("pause_resume_button")
                ) {
                    Text("Reanudar")
                }
                OutlinedButton(
                    onClick = onRestart,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, CockpitBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("pause_restart_button")
                ) {
                    Text("Reiniciar vuelo", color = TextPrimary)
                }
                TextButton(
                    onClick = onMainMenu,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("pause_main_menu_button")
                ) {
                    Text("Volver al menú principal", color = TextSecondary)
                }
            }
        }
    }
}

/** Aviso horizontal discreto glass-lite al completar aterrizaje y estacionamiento. */
@Composable
fun DiscreteLandingToast(
    message: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = !message.isNullOrBlank(),
        enter = fadeIn(tween(260)) + slideInVertically { -it / 2 },
        exit = fadeOut(tween(260)) + slideOutVertically { -it / 2 },
        modifier = modifier
            .safeDrawingPadding()
            .padding(top = 60.dp, start = 16.dp, end = 16.dp)
    ) {
        Surface(
            color = CockpitDeep.copy(alpha = 0.78f),
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, AvionicsGreen.copy(alpha = 0.55f)),
            onClick = onDismiss,
            modifier = Modifier
                .widthIn(max = 560.dp)
                .testTag("landing_toast_banner")
        ) {
            Text(
                text = message.orEmpty(),
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
            )
        }
    }
}

