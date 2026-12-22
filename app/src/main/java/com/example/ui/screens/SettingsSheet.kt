package com.example.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.PersistedSettings
import com.example.input.GamepadMapping
import com.example.render.QualityLevel
import com.example.ui.theme.AvionicsBlue
import com.example.ui.theme.AvionicsBlueContainer
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.CockpitBorder
import com.example.ui.theme.CockpitDeep
import com.example.ui.theme.CockpitSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.world.WeatherPreset
import kotlin.math.roundToInt

/**
 * Panel completo de configuración Material 3 mate.
 */
@Composable
fun SettingsSheet(
    settings: PersistedSettings,
    thermalLabel: String,
    clockText: String,
    autoDayCycle: Boolean,
    onQualityChange: (QualityLevel) -> Unit,
    onWeatherChange: (WeatherPreset) -> Unit,
    onTimeOfDayChange: (Float) -> Unit,
    onAutoDayCycleChange: (Boolean) -> Unit,
    onSensitivityChange: (Float) -> Unit,
    onTiltEnabledChange: (Boolean) -> Unit,
    onCalibrateTilt: () -> Unit,
    onGamepadMappingChange: (GamepadMapping) -> Unit,
    onAudioEnabledChange: (Boolean) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onAtcEnabledChange: (Boolean) -> Unit,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onEasyFlightModeChange: (Boolean) -> Unit = {},
    onUseMetricUnitsChange: (Boolean) -> Unit = {},
    onClose: () -> Unit
) {
    var showUltraDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(18.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = CockpitDeep.copy(alpha = 0.96f),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, CockpitBorder.copy(alpha = 0.6f)),
            modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Ajustes de Aeris Sim", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Text("Estado térmico: $thermalLabel", style = MaterialTheme.typography.labelSmall, color = AvionicsGreen)
                    }
                    IconButton(onClick = onClose, modifier = Modifier.testTag("close_settings_button")) {
                        Icon(Icons.Outlined.Close, contentDescription = "Cerrar ajustes", tint = TextPrimary)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Física de vuelo y sistema de unidades
                    Text("Física de vuelo", style = MaterialTheme.typography.labelLarge, color = AvionicsBlue)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = settings.easyFlightMode,
                            onClick = { onEasyFlightModeChange(true) },
                            label = { Text("Fácil (Asistida)", style = MaterialTheme.typography.labelSmall) },
                            shape = RoundedCornerShape(50),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = CockpitSurface,
                                labelColor = TextSecondary,
                                selectedContainerColor = Color(0xFF233E33),
                                selectedLabelColor = AvionicsGreen
                            ),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("physics_easy_chip")
                        )
                        FilterChip(
                            selected = !settings.easyFlightMode,
                            onClick = { onEasyFlightModeChange(false) },
                            label = { Text("Realista", style = MaterialTheme.typography.labelSmall) },
                            shape = RoundedCornerShape(50),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = CockpitSurface,
                                labelColor = TextSecondary,
                                selectedContainerColor = AvionicsBlueContainer,
                                selectedLabelColor = TextPrimary
                            ),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("physics_real_chip")
                        )
                    }

                    Text("Unidades de vuelo", style = MaterialTheme.typography.labelLarge, color = AvionicsBlue)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = settings.useMetricUnits,
                            onClick = { onUseMetricUnitsChange(true) },
                            label = { Text("Internacional (km/h, m)", style = MaterialTheme.typography.labelSmall) },
                            shape = RoundedCornerShape(50),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = CockpitSurface,
                                labelColor = TextSecondary,
                                selectedContainerColor = Color(0xFF233E33),
                                selectedLabelColor = AvionicsGreen
                            ),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("units_metric_chip")
                        )
                        FilterChip(
                            selected = !settings.useMetricUnits,
                            onClick = { onUseMetricUnitsChange(false) },
                            label = { Text("Aeronáutico (kt, ft)", style = MaterialTheme.typography.labelSmall) },
                            shape = RoundedCornerShape(50),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = CockpitSurface,
                                labelColor = TextSecondary,
                                selectedContainerColor = AvionicsBlueContainer,
                                selectedLabelColor = TextPrimary
                            ),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("units_aviation_chip")
                        )
                    }

                    // Calidad gráfica (chips rápidos + tarjeta dedicada Ultra con aviso)
                    Text("Calidad gráfica", style = MaterialTheme.typography.labelLarge, color = AvionicsBlue)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (q in listOf(QualityLevel.AUTO, QualityLevel.LOW, QualityLevel.MEDIUM, QualityLevel.HIGH)) {
                            val active = settings.qualityLevel == q
                            FilterChip(
                                selected = active,
                                onClick = { onQualityChange(q) },
                                label = { Text(q.displayName, style = MaterialTheme.typography.labelSmall) },
                                shape = RoundedCornerShape(50),
                                border = null,
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = CockpitSurface,
                                    labelColor = TextSecondary,
                                    selectedContainerColor = AvionicsBlueContainer,
                                    selectedLabelColor = TextPrimary
                                ),
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    val ultraActive = settings.qualityLevel == QualityLevel.ULTRA
                    Surface(
                        color = if (ultraActive) Color(0xFF283444) else CockpitSurface.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            1.dp,
                            if (ultraActive) AvionicsBlue.copy(alpha = 0.75f) else CockpitBorder.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("ultra_mode_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = if (ultraActive) "Ultra · Activo" else "Modo Ultra (gama alta)",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (ultraActive) AvionicsBlue else TextPrimary
                                )
                                Text(
                                    text = "Aeronaves 32-seg, terreno 3 octavas, ciudades densas, autos, molinos, granjas solares y barcos.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                            FilledTonalButton(
                                onClick = {
                                    if (ultraActive) onQualityChange(QualityLevel.HIGH)
                                    else showUltraDialog = true
                                },
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = if (ultraActive) CockpitDeep else AvionicsBlueContainer,
                                    contentColor = TextPrimary
                                ),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("ultra_mode_button")
                            ) {
                                Text(if (ultraActive) "Desactivar" else "Activar Ultra")
                            }
                        }
                    }

                    // Clima y hora
                    Text("Clima y hora solar ($clockText)", style = MaterialTheme.typography.labelLarge, color = AvionicsBlue)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (w in WeatherPreset.entries) {
                            val active = settings.weatherPreset == w
                            FilterChip(
                                selected = active,
                                onClick = { onWeatherChange(w) },
                                label = { Text(w.displayName, style = MaterialTheme.typography.labelSmall) },
                                shape = RoundedCornerShape(50),
                                border = null,
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = CockpitSurface,
                                    labelColor = TextSecondary,
                                    selectedContainerColor = Color(0xFF233E33),
                                    selectedLabelColor = AvionicsGreen
                                ),
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                    Slider(
                        value = settings.timeOfDayHours,
                        onValueChange = onTimeOfDayChange,
                        valueRange = 0f..23.9f
                    )
                    SwitchRow("Ciclo día/noche automático", checked = autoDayCycle, onCheckedChange = onAutoDayCycleChange)

                    // Controles y calibración
                    Text("Controles y sensibilidad (${String.format("%.1f", settings.sensitivity)}x)", style = MaterialTheme.typography.labelLarge, color = AvionicsBlue)
                    Slider(
                        value = settings.sensitivity,
                        onValueChange = onSensitivityChange,
                        valueRange = 0.4f..1.8f
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Switch(checked = settings.tiltEnabled, onCheckedChange = onTiltEnabledChange)
                            Text("Control por inclinación (Giro/Acel)", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        }
                        FilledTonalButton(
                            onClick = onCalibrateTilt,
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = AvionicsBlueContainer,
                                contentColor = TextPrimary
                            ),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Calibrar")
                        }
                    }

                    Text("Mapeo de Gamepad Bluetooth", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (m in GamepadMapping.entries) {
                            val active = settings.gamepadMapping == m
                            FilterChip(
                                selected = active,
                                onClick = { onGamepadMappingChange(m) },
                                label = { Text(m.displayName, style = MaterialTheme.typography.labelSmall) },
                                shape = RoundedCornerShape(50),
                                border = null,
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = CockpitSurface,
                                    labelColor = TextSecondary,
                                    selectedContainerColor = AvionicsBlueContainer,
                                    selectedLabelColor = TextPrimary
                                ),
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    // Audio, ATC y Háptica
                    Text("Audio procedural (${(settings.masterVolume * 100).roundToInt()}%)", style = MaterialTheme.typography.labelLarge, color = AvionicsBlue)
                    SwitchRow("Síntesis de audio en tiempo real", settings.audioEnabled, onAudioEnabledChange)
                    Slider(value = settings.masterVolume, onValueChange = onVolumeChange, valueRange = 0f..1f)
                    SwitchRow("Controlador aéreo por voz (ATC español)", settings.atcVoiceEnabled, onAtcEnabledChange)
                    SwitchRow("Vibración háptica", settings.hapticsEnabled, onHapticsEnabledChange)
                }
            }
        }
    }

    if (showUltraDialog) {
        AlertDialog(
            onDismissRequest = { showUltraDialog = false },
            containerColor = CockpitDeep,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Activar modo Ultra (gama alta)") },
            text = {
                Text(
                    "El modo Ultra añade mundo vivo 3D muy denso (ciudades con luces nocturnas, autos animados, aerogeneradores, granjas solares y barcos), terreno de 3 octavas, aeronaves más suaves y bloom contenido. Puede aumentar el consumo de batería y temperatura en dispositivos de gama media."
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { showUltraDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("ultra_dialog_cancel")
                ) {
                    Text("Cancelar", color = TextSecondary)
                }
            },
            confirmButton = {
                FilledTonalButton(
                    onClick = {
                        showUltraDialog = false
                        onQualityChange(QualityLevel.ULTRA)
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = AvionicsBlueContainer,
                        contentColor = TextPrimary
                    ),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("ultra_dialog_confirm")
                ) {
                    Text("Activar Ultra")
                }
            }
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
