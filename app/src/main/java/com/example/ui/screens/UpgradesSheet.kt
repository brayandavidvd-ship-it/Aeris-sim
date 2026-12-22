package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.PersistedSettings
import com.example.physics.AircraftCatalog
import com.example.physics.AircraftType
import com.example.physics.AircraftUpgrades
import com.example.physics.UpgradeCategory
import com.example.ui.components.SolidPrimaryButton
import com.example.ui.theme.AvionicsBlue
import com.example.ui.theme.AvionicsBlueContainer
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.CockpitBorder
import com.example.ui.theme.CockpitDeep
import com.example.ui.theme.CockpitSurface
import com.example.ui.theme.CockpitSurfaceHigh
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Panel modal mate Material 3 para mejorar la aeronave activa (niveles 1–5).
 */
@Composable
fun UpgradesSheet(
    settings: PersistedSettings,
    onPurchase: (AircraftType, UpgradeCategory) -> Unit,
    onClose: () -> Unit
) {
    val type = settings.aircraftType
    val spec = AircraftCatalog.byType(type)
    val upgrades = settings.upgradesFor(type)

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
            border = BorderStroke(1.dp, CockpitBorder.copy(alpha = 0.65f)),
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Mejoras · ${type.displayName}",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = spec.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            color = Color(0xFF233E33),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = "${settings.flightPoints} pts",
                                style = MaterialTheme.typography.labelLarge,
                                color = AvionicsGreen,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                        IconButton(onClick = onClose, modifier = Modifier.testTag("close_upgrades_button")) {
                            Icon(Icons.Outlined.Close, contentDescription = "Cerrar mejoras", tint = TextPrimary)
                        }
                    }
                }

                for (category in UpgradeCategory.entries) {
                    val lvl = upgrades.levelOf(category)
                    val cost = AircraftUpgrades.upgradeCost(lvl)
                    val canBuy = cost != null && settings.flightPoints >= cost

                    Surface(
                        color = CockpitSurface.copy(alpha = 0.9f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(category.displayName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                    Text("Niv. $lvl/5", style = MaterialTheme.typography.labelSmall, color = AvionicsBlue)
                                }
                                Text(category.subtitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    for (i in 1..AircraftUpgrades.MAX_LEVEL) {
                                        Box(
                                            modifier = Modifier
                                                .width(28.dp)
                                                .height(6.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(if (i <= lvl) AvionicsBlue else CockpitSurfaceHigh)
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            SolidPrimaryButton(
                                onClick = { onPurchase(type, category) },
                                enabled = canBuy,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("upgrade_${category.name.lowercase()}_button")
                            ) {
                                Text(
                                    text = if (cost != null) "Mejorar · $cost" else "MÁX.",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color(0xFF0B1218)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
