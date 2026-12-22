package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FlightLand
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.physics.TelemetryUiState
import com.example.ui.theme.AvionicsBlue
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.CockpitBorder
import com.example.ui.theme.CockpitDeep
import com.example.ui.theme.CockpitSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.world.WorldAirfields
import kotlin.math.roundToInt

/**
 * Selector compacto Material 3 de pista destino para el aterrizaje asistido.
 * Ordena los 6 aeródromos por distancia mostrando nombre, bioma, km y rumbo real.
 */
@Composable
fun LandingDestinationSheet(
    telemetry: TelemetryUiState,
    onSelectAirfield: (String) -> Unit,
    onClose: () -> Unit
) {
    val options = WorldAirfields.all
        .map { af ->
            val distKm = WorldAirfields.distanceTo(af, telemetry.posX, telemetry.posZ) / 1000f
            val brg = WorldAirfields.bearingDeg(
                telemetry.posX.toDouble(),
                telemetry.posZ.toDouble(),
                af.centerX.toDouble(),
                af.centerZ.toDouble()
            )
            val card = WorldAirfields.headingToCardinal(brg)
            Triple(af, distKm, "$card ${brg.roundToInt().toString().padStart(3, '0')}°")
        }
        .sortedBy { it.second }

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
            border = BorderStroke(1.dp, CockpitBorder.copy(alpha = 0.7f)),
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Elegir pista de destino",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "El piloto automático alineará, bajará tren y aterrizará allí",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    IconButton(onClick = onClose, modifier = Modifier.testTag("close_landing_picker_button")) {
                        Icon(Icons.Outlined.Close, contentDescription = "Cerrar selector", tint = TextPrimary)
                    }
                }

                Column(
                    modifier = Modifier
                        .heightIn(max = 280.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for ((af, distKm, bearingText) in options) {
                        Surface(
                            color = CockpitSurface.copy(alpha = 0.9f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, CockpitBorder.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable { onSelectAirfield(af.code) }
                                .testTag("landing_dest_${af.code.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Outlined.FlightLand, contentDescription = null, tint = AvionicsGreen)
                                    Column {
                                        Text(
                                            text = "${af.name} (${af.code})",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = TextPrimary
                                        )
                                        Text(
                                            text = "${af.biomeLabel} · Pista ${af.lengthM.roundToInt()} m",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "${String.format("%.1f", distKm)} km",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = AvionicsBlue
                                    )
                                    Text(
                                        text = "Rumbo $bearingText",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
