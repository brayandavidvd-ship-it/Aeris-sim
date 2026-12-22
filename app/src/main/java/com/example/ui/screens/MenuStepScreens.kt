package com.example.ui.screens

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.CompassCalibration
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FlightLand
import androidx.compose.material.icons.outlined.FlightTakeoff
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Landscape
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WbCloudy
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.PersistedSettings
import com.example.modes.GameMode
import com.example.physics.AircraftCatalog
import com.example.physics.AircraftSpec
import com.example.physics.AircraftType
import com.example.physics.AircraftUpgrades
import com.example.physics.UpgradeCategory
import com.example.ui.components.AircraftSilhouetteCanvas
import com.example.ui.components.GlassButton
import com.example.ui.components.GlassPanel
import com.example.ui.components.GlassPill
import com.example.ui.components.GreedyLabelPlacer
import com.example.ui.components.MAP_MAX_X
import com.example.ui.components.MAP_MAX_Z
import com.example.ui.components.MAP_MIN_X
import com.example.ui.components.MAP_MIN_Z
import com.example.ui.components.Map25DProjection
import com.example.ui.components.ModeIllustrationCanvas
import com.example.ui.components.SolidPrimaryButton
import com.example.ui.components.drawAirplaneIcon
import com.example.ui.components.drawHaloText
import com.example.ui.components.drawPoiIcon
import com.example.ui.components.rememberMapReliefBitmap
import com.example.ui.theme.AvionicsBlue
import com.example.ui.theme.AvionicsBlueContainer
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.CockpitDeep
import com.example.ui.theme.CockpitSurface
import com.example.ui.theme.CockpitSurfaceHigh
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import com.example.world.TrafficMarker
import com.example.world.WaypointKind
import com.example.world.WeatherPreset
import com.example.world.WorldAirfields
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ---------- PASO 1: INICIO LIMPIO (GLASS-LITE + ENTRADA ESCALONADA) ----------
@Composable
fun HomeMenuScreen(
    onPlay: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCredits: () -> Unit
) {
    val density = LocalDensity.current.density
    val aTitle = remember { Animatable(0f) }
    val aSub = remember { Animatable(0f) }
    val aPlay = remember { Animatable(0f) }
    val aSec = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch { aTitle.animateTo(1f, tween(360, easing = FastOutSlowInEasing)) }
        launch { delay(60); aSub.animateTo(1f, tween(360, easing = FastOutSlowInEasing)) }
        launch { delay(120); aPlay.animateTo(1f, tween(380, easing = FastOutSlowInEasing)) }
        launch { delay(180); aSec.animateTo(1f, tween(380, easing = FastOutSlowInEasing)) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0.0f to CockpitDeep.copy(alpha = 0.72f),
                        0.34f to CockpitDeep.copy(alpha = 0.42f),
                        0.55f to Color.Transparent,
                        1.0f to Color.Transparent
                    )
                )
            )
            .safeDrawingPadding()
            .padding(horizontal = 40.dp, vertical = 28.dp)
    ) {
        Column(
            modifier = Modifier.align(Alignment.CenterStart),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "AERIS SIM",
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = 52.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 6.sp,
                        shadow = androidx.compose.ui.graphics.Shadow(
                            color = Color.Black.copy(alpha = 0.65f),
                            offset = Offset(0f, 4f),
                            blurRadius = 14f
                        )
                    ),
                    color = TextPrimary,
                    modifier = Modifier.graphicsLayer {
                        alpha = aTitle.value
                        translationY = (1f - aTitle.value) * 24f * density
                    }
                )
                Text(
                    text = "Simulador de vuelo procedural",
                    style = MaterialTheme.typography.titleSmall.copy(
                        letterSpacing = 1.2.sp,
                        shadow = androidx.compose.ui.graphics.Shadow(
                            color = Color.Black.copy(alpha = 0.6f),
                            offset = Offset(0f, 2f),
                            blurRadius = 8f
                        )
                    ),
                    color = TextSecondary,
                    modifier = Modifier.graphicsLayer {
                        alpha = aSub.value
                        translationY = (1f - aSub.value) * 24f * density
                    }
                )
            }

            Spacer(Modifier.height(8.dp))

            SolidPrimaryButton(
                onClick = onPlay,
                modifier = Modifier
                    .height(54.dp)
                    .width(222.dp)
                    .graphicsLayer {
                        alpha = aPlay.value
                        translationY = (1f - aPlay.value) * 24f * density
                    }
                    .testTag("menu_play_button")
            ) {
                Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = Color(0xFF0B1218))
                Spacer(Modifier.width(8.dp))
                Text(
                    "JUGAR",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp
                    ),
                    color = Color(0xFF0B1218)
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.graphicsLayer {
                    alpha = aSec.value
                    translationY = (1f - aSec.value) * 24f * density
                }
            ) {
                GlassButton(
                    onClick = onOpenSettings,
                    tintAlpha = 0.56f,
                    modifier = Modifier.testTag("open_settings_button")
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Ajustes", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                }

                GlassButton(
                    onClick = onOpenCredits,
                    tintAlpha = 0.52f,
                    modifier = Modifier.testTag("open_credits_button")
                ) {
                    Icon(Icons.Outlined.Info, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Créditos", style = MaterialTheme.typography.labelLarge, color = TextPrimary.copy(alpha = 0.9f))
                }
            }
        }
    }
}

// ---------- PASO 2: HANGAR SHOWROOM (PESTAÑAS SEGMENTADAS AERONAVES | MEJORAS) ----------
@Composable
fun HangarMenuScreen(
    settings: PersistedSettings,
    onSelectAircraft: (AircraftType) -> Unit,
    onPurchaseUpgrade: (AircraftType, UpgradeCategory) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    val activeType = settings.aircraftType
    val activeSpec = AircraftCatalog.byType(activeType)
    val upgrades = settings.upgradesFor(activeType)
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Aeronaves, 1 = Mejoras
    val aircraftScrollState = rememberScrollState()
    val upgradesScrollState = rememberScrollState()
    val maxCruise = remember { AircraftCatalog.all.maxOf { it.cruiseSpeedMs } }
    val maxVne = remember { AircraftCatalog.all.maxOf { it.vneMs } }
    val maxRoll = remember { AircraftCatalog.all.maxOf { it.rollRateRad } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0.0f to CockpitDeep.copy(alpha = 0.62f),
                        0.46f to CockpitDeep.copy(alpha = 0.24f),
                        0.62f to Color.Transparent,
                        1.0f to Color.Transparent
                    )
                )
            )
            .safeDrawingPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        GlassPanel(
            shape = RoundedCornerShape(20.dp),
            tintAlpha = 0.60f,
            shadowElevation = 12.dp,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .widthIn(min = 360.dp, max = 450.dp)
                .fillMaxWidth(0.50f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Encabezado limpio sin truncar "Paso 2 de 5" ni "pts"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("menu_back_button")) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Atrás", tint = TextPrimary)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Hangar", style = MaterialTheme.typography.titleMedium, color = TextPrimary, maxLines = 1)
                            Text(
                                "Paso 2 de 5",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1
                            )
                        }
                    }
                    GlassPill(
                        tintColor = Color(0xFF1D3B2F),
                        tintAlpha = 0.72f,
                        borderColor = AvionicsGreen.copy(alpha = 0.45f),
                        useBackdrop = false,
                        modifier = Modifier.wrapContentWidth(unbounded = true)
                    ) {
                        Text(
                            text = "${settings.flightPoints} pts",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = AvionicsGreen,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Control segmentado: Aeronaves | Mejoras
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CockpitDeep.copy(alpha = 0.65f))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val tabs = listOf("Aeronaves (6)" to "hangar_tab_aircraft", "Mejoras" to "hangar_tab_upgrades")
                    tabs.forEachIndexed { idx, (label, tag) ->
                        val active = selectedTab == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (active) AvionicsBlue else Color.Transparent)
                                .clickable { selectedTab = idx }
                                .testTag(tag),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (active) Color(0xFF0B1218) else TextSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }

                // Contenido de pestaña activa con scrollbar lateral
                val activeScroll = if (selectedTab == 0) aircraftScrollState else upgradesScrollState
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (selectedTab == 0) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(end = 8.dp)
                                .verticalScroll(aircraftScrollState),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            for (spec in AircraftCatalog.all) {
                                val selected = activeType == spec.type
                                val specUp = settings.upgradesFor(spec.type)
                                val speedText = if (settings.useMetricUnits) {
                                    "${(spec.cruiseSpeedMs * 3.6f).roundToInt()} km/h"
                                } else {
                                    "${(spec.cruiseSpeedMs * 1.94384f).roundToInt()} kt"
                                }
                                val badge = when {
                                    spec.isCombatCapable -> "Combate"
                                    spec.isAmphibious -> "Anfibio"
                                    else -> "Civil"
                                }
                                AircraftShowroomCard(
                                    spec = spec,
                                    upgrades = specUp,
                                    speedText = speedText,
                                    categoryLabel = badge,
                                    selected = selected,
                                    onClick = { onSelectAircraft(spec.type) }
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(end = 8.dp)
                                .verticalScroll(upgradesScrollState),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Ficha de aeronave activa con barras VEL / VNE / AGI reales
                            Surface(
                                color = CockpitSurface.copy(alpha = 0.68f),
                                shape = RoundedCornerShape(13.dp),
                                border = BorderStroke(1.dp, AvionicsBlue.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = activeType.displayName,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = TextPrimary,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 2
                                        )
                                        Text(
                                            text = "${settings.flightPoints} pts",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = AvionicsGreen
                                        )
                                    }
                                    Text(
                                        text = activeSpec.description,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                        maxLines = 2
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        MiniStatBar("VEL", (activeSpec.cruiseSpeedMs / maxCruise).coerceIn(0.12f, 1f), AvionicsBlue, Modifier.weight(1f))
                                        MiniStatBar("VNE", (activeSpec.vneMs / maxVne).coerceIn(0.12f, 1f), AvionicsGreen, Modifier.weight(1f))
                                        MiniStatBar("AGI", (activeSpec.rollRateRad / maxRoll).coerceIn(0.12f, 1f), WarningAmber, Modifier.weight(1f))
                                    }
                                }
                            }

                            for (cat in UpgradeCategory.entries) {
                                val lvl = upgrades.levelOf(cat)
                                val cost = AircraftUpgrades.upgradeCost(lvl)
                                val canBuy = cost != null && settings.flightPoints >= cost
                                Surface(
                                    color = CockpitSurface.copy(alpha = 0.62f),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(cat.displayName, style = MaterialTheme.typography.labelLarge, color = TextPrimary, maxLines = 1)
                                                Text("$lvl/5", style = MaterialTheme.typography.labelSmall, color = AvionicsBlue)
                                            }
                                            Text(cat.subtitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                for (i in 1..AircraftUpgrades.MAX_LEVEL) {
                                                    Box(
                                                        modifier = Modifier
                                                            .width(22.dp)
                                                            .height(5.dp)
                                                            .clip(RoundedCornerShape(3.dp))
                                                            .background(if (i <= lvl) AvionicsBlue else CockpitSurfaceHigh.copy(alpha = 0.65f))
                                                    )
                                                }
                                            }
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        SolidPrimaryButton(
                                            onClick = { onPurchaseUpgrade(activeType, cat) },
                                            enabled = canBuy,
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("upgrade_${cat.name.lowercase()}_button")
                                        ) {
                                            Text(
                                                text = if (cost != null) "MEJORAR · $cost" else "MÁX",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = Color(0xFF0B1218),
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Fades sutiles en bordes superior/inferior al hacer scroll
                    if (activeScroll.value > 4) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .height(14.dp)
                                .background(Brush.verticalGradient(listOf(CockpitDeep.copy(alpha = 0.65f), Color.Transparent)))
                        )
                    }
                    if (activeScroll.maxValue > 0 && activeScroll.value < activeScroll.maxValue - 4) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(16.dp)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, CockpitDeep.copy(alpha = 0.72f))))
                        )
                    }

                    // Indicador de scroll lateral visible
                    if (activeScroll.maxValue > 0) {
                        Canvas(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .width(4.dp)
                                .padding(vertical = 4.dp)
                        ) {
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.14f),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                            val viewFrac = (size.height / (size.height + activeScroll.maxValue)).coerceIn(0.18f, 0.75f)
                            val thumbH = size.height * viewFrac
                            val progress = activeScroll.value.toFloat() / activeScroll.maxValue.toFloat()
                            val thumbY = (size.height - thumbH) * progress
                            drawRoundRect(
                                color = AvionicsBlue.copy(alpha = 0.85f),
                                topLeft = Offset(0f, thumbY),
                                size = Size(size.width, thumbH),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                        }
                    }
                }

                SolidPrimaryButton(
                    onClick = onNext,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("hangar_next_button")
                ) {
                    Text(
                        "SIGUIENTE: MODO",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color(0xFF0B1218)
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = Color(0xFF0B1218))
                }
            }
        }

        // Etiqueta discreta del avión en la vista orbital 3D (lado derecho libre)
        GlassPill(
            tintAlpha = 0.52f,
            borderColor = Color.White.copy(alpha = 0.18f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = 4.dp, end = 6.dp)
        ) {
            Text(
                text = "Arrastra para girar · ${activeType.displayName}",
                style = MaterialTheme.typography.labelSmall,
                color = TextPrimary.copy(alpha = 0.90f),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun AircraftShowroomCard(
    spec: AircraftSpec,
    upgrades: AircraftUpgrades,
    speedText: String,
    categoryLabel: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val totalUpgrades = (upgrades.engine + upgrades.agility + upgrades.fuel + upgrades.stability) - 4 // [0..16]
    val shape = RoundedCornerShape(13.dp)
    Surface(
        color = if (selected) AvionicsBlueContainer.copy(alpha = 0.72f) else CockpitSurface.copy(alpha = 0.54f),
        shape = shape,
        border = BorderStroke(
            width = if (selected) 1.4.dp else 1.dp,
            color = if (selected) AvionicsBlue.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.11f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clickable(onClick = onClick)
            .testTag("aircraft_${spec.type.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 64.dp, height = 36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(CockpitDeep.copy(alpha = 0.52f))
                    .border(BorderStroke(0.6.dp, Color.White.copy(alpha = 0.08f)), RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                AircraftSilhouetteCanvas(
                    type = spec.type,
                    tint = if (selected) AvionicsBlue else TextPrimary.copy(alpha = 0.85f),
                    modifier = Modifier.fillMaxSize().padding(3.dp)
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = spec.type.displayName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary,
                    maxLines = 2
                )
                Text(
                    text = "$speedText · $categoryLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) TextPrimary.copy(alpha = 0.88f) else TextSecondary,
                    maxLines = 1
                )
            }

            if (selected) {
                Surface(color = AvionicsBlue.copy(alpha = 0.28f), shape = RoundedCornerShape(50)) {
                    Text(
                        "Activa",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = AvionicsBlue,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            } else {
                Text(
                    text = "Niv ${1 + totalUpgrades / 4}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun MiniStatBar(label: String, ratio: Float, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = TextSecondary)
        Box(
            modifier = Modifier
                .weight(1f)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.12f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(ratio.coerceIn(0.08f, 1f))
                    .clip(RoundedCornerShape(2.dp))
                    .background(color.copy(alpha = 0.88f))
            )
        }
    }
}

// ---------- PASO 3: MODO DE JUEGO (CARRUSEL VERTICAL HERO CON PARALLAX) ----------
@Composable
fun ModeMenuScreen(
    selectedMode: GameMode,
    onSelectMode: (GameMode) -> Unit,
    onBack: () -> Unit
) {
    val modes = GameMode.entries
    val initialIdx = remember(selectedMode) { modes.indexOf(selectedMode).coerceAtLeast(0) }
    val pagerState = rememberPagerState(initialPage = initialIdx) { modes.size }
    val scope = rememberCoroutineScope()
    val settledMode = modes[pagerState.settledPage.coerceIn(0, modes.lastIndex)]
    val isSettled = !pagerState.isScrollInProgress && pagerState.currentPage == pagerState.settledPage

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CockpitDeep.copy(alpha = 0.42f))
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        GlassPanel(
            shape = RoundedCornerShape(20.dp),
            tintAlpha = 0.58f,
            shadowElevation = 12.dp,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Encabezado Paso 3 de 5 (sin botón SIGUIENTE en la barra)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("menu_back_button")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Atrás", tint = TextPrimary)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Modo de juego", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Text(
                            "Paso 3 de 5 · Desliza para explorar y elige tu misión",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Carrusel vertical centrado con peek de ~28.dp e indicadores laterales
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val heroHeight = (maxHeight - 76.dp).coerceIn(132.dp, 210.dp)
                    val verticalPeekPad = ((maxHeight - heroHeight) / 2f).coerceAtLeast(24.dp)

                    VerticalPager(
                        state = pagerState,
                        pageSize = PageSize.Fixed(heroHeight),
                        contentPadding = PaddingValues(vertical = verticalPeekPad),
                        pageSpacing = 12.dp,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(end = 22.dp)
                            .testTag("mode_vertical_pager")
                    ) { page ->
                        val mode = modes[page]
                        val centered = pagerState.settledPage == page
                        val pageOffset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                        val scale = (1f - abs(pageOffset).coerceIn(0f, 1f) * 0.06f)
                        val cardAlpha = (1f - abs(pageOffset).coerceIn(0f, 1f) * 0.42f)

                        ModeHeroCard(
                            mode = mode,
                            centered = centered,
                            parallaxOffset = if (centered) pageOffset * 48f else 0f,
                            icon = modeIcon(mode),
                            onClick = {
                                if (centered && isSettled) {
                                    onSelectMode(mode)
                                } else {
                                    scope.launch { pagerState.animateScrollToPage(page) }
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = cardAlpha
                                }
                        )
                    }

                    // Puntos indicadores a la derecha
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        modes.forEachIndexed { idx, _ ->
                            val active = pagerState.currentPage == idx
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable { scope.launch { pagerState.animateScrollToPage(idx) } },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(6.dp)
                                        .height(if (active) 20.dp else 7.dp)
                                        .clip(CircleShape)
                                        .background(if (active) AvionicsBlue else Color.White.copy(alpha = 0.25f))
                                )
                            }
                        }
                    }
                }

                // Botón ELEGIR centrado abajo que aparece únicamente al detenerse en una tarjeta
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = isSettled,
                        enter = fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 3 },
                        exit = fadeOut(tween(120))
                    ) {
                        SolidPrimaryButton(
                            onClick = { onSelectMode(settledMode) },
                            modifier = Modifier
                                .widthIn(min = 240.dp, max = 340.dp)
                                .height(50.dp)
                                .testTag("mode_choose_button")
                        ) {
                            Text(
                                "ELEGIR · ${settledMode.displayName.uppercase()}",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = Color(0xFF0B1218),
                                maxLines = 1
                            )
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = Color(0xFF0B1218))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeHeroCard(
    mode: GameMode,
    centered: Boolean,
    parallaxOffset: Float,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = if (mode == GameMode.COMBAT) WarningAmber else AvionicsGreen
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .shadow(if (centered) 8.dp else 2.dp, shape, ambientColor = Color.Black.copy(alpha = 0.45f))
            .clip(shape)
            .border(
                width = if (centered) 1.6.dp else 1.dp,
                color = if (centered) AvionicsBlue.copy(alpha = 0.90f) else Color.White.copy(alpha = 0.14f),
                shape = shape
            )
            .clickable(onClick = onClick)
            .testTag("mode_${mode.name.lowercase()}")
    ) {
        ModeIllustrationCanvas(
            mode = mode,
            selected = centered,
            parallaxOffset = parallaxOffset,
            modifier = Modifier.matchParentSize()
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                color = if (centered) accent.copy(alpha = 0.24f) else CockpitDeep.copy(alpha = 0.72f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, if (centered) accent.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.16f)),
                modifier = Modifier.size(46.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = if (centered) accent else TextPrimary.copy(alpha = 0.85f), modifier = Modifier.size(24.dp))
                }
            }
            Column(modifier = Modifier.fillMaxWidth(0.65f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    mode.displayName,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    maxLines = 1
                )
                Text(
                    mode.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary.copy(alpha = if (centered) 0.92f else 0.74f),
                    maxLines = 3
                )
            }
        }
    }
}

// ---------- PASO 4: CLIMA Y HORA (ESCENA 2D PROCEDURAL ANIMADA + ARCO SOLAR) ----------
@Composable
fun WeatherTimeMenuScreen(
    settings: PersistedSettings,
    selectedMode: GameMode,
    clockText: String,
    onSelectWeather: (WeatherPreset) -> Unit,
    onSelectTimeOfDay: (Float) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    val timePresets = remember {
        listOf(
            Triple("Amanecer", 6.5f, Icons.Outlined.WbTwilight),
            Triple("Mediodía", 12.25f, Icons.Outlined.WbSunny),
            Triple("Atardecer", 17.75f, Icons.Outlined.WbTwilight),
            Triple("Noche", 22.0f, Icons.Outlined.NightsStay)
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Escena procedural 2D ligera de cielo, sol/luna, nubes y lluvia/relámpagos (0% OpenGL pesado)
        WeatherSkyPreviewCanvas(
            timeOfDayHours = settings.timeOfDayHours,
            weatherPreset = settings.weatherPreset,
            modifier = Modifier.fillMaxSize()
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Barra superior limpia sobre el cielo vivo
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassPanel(
                    shape = RoundedCornerShape(16.dp),
                    tintAlpha = 0.56f,
                    shadowElevation = 6.dp
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(end = 14.dp, top = 4.dp, bottom = 4.dp)
                    ) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("menu_back_button")) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Atrás", tint = TextPrimary)
                        }
                        Column {
                            Text("Clima y Hora", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                "Paso 4 de 5 · ${selectedMode.displayName} · $clockText",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }

                SolidPrimaryButton(
                    onClick = onNext,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("mode_next_button")
                ) {
                    Text(
                        "SIGUIENTE: MAPA",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color(0xFF0B1218)
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = Color(0xFF0B1218))
                }
            }

            // Dock inferior translúcido con arco solar interactivo y 3 tarjetas compactas de clima
            GlassPanel(
                shape = RoundedCornerShape(20.dp),
                tintAlpha = 0.60f,
                shadowElevation = 10.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Arco solar interactivo + lectura horaria y accesos rápidos de hora
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1.25f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Arco solar", style = MaterialTheme.typography.labelMedium, color = AvionicsBlue)
                                Text(
                                    text = clockText,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                            }
                            SolarArcSlider(
                                timeHours = settings.timeOfDayHours,
                                presets = timePresets.map { it.second },
                                onTimeChanged = onSelectTimeOfDay,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .testTag("solar_arc_slider")
                            )
                        }

                        // Chips compactos de hora con imán visual y área táctil >= 48.dp
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            for ((label, hour, icon) in timePresets) {
                                val active = abs(settings.timeOfDayHours - hour) < 1.8f
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (active) AvionicsBlue else CockpitSurface.copy(alpha = 0.62f))
                                        .border(
                                            1.dp,
                                            if (active) AvionicsBlue else Color.White.copy(alpha = 0.14f),
                                            RoundedCornerShape(12.dp)
                                        )
                                        .clickable { onSelectTimeOfDay(hour) }
                                        .padding(horizontal = 6.dp, vertical = 6.dp)
                                        .testTag("time_${label.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Icon(
                                            icon,
                                            contentDescription = label,
                                            tint = if (active) Color(0xFF0B1218) else TextSecondary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.sp,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (active) Color(0xFF0B1218) else TextPrimary,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 3 tarjetas compactas de clima
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        for (w in WeatherPreset.entries) {
                            val active = settings.weatherPreset == w
                            val (ic, desc) = when (w) {
                                WeatherPreset.CLEAR -> Icons.Outlined.WbSunny to "Visibilidad ilimitada"
                                WeatherPreset.CLOUDY -> Icons.Outlined.WbCloudy to "Cielo cubierto y llovizna"
                                WeatherPreset.STORM -> Icons.Outlined.WarningAmber to "Turbulencia, lluvia y rayos"
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(if (active) AvionicsBlue else CockpitSurface.copy(alpha = 0.62f))
                                    .border(
                                        width = if (active) 1.5.dp else 1.dp,
                                        color = if (active) AvionicsBlue else Color.White.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(13.dp)
                                    )
                                    .clickable { onSelectWeather(w) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("weather_${w.name.lowercase()}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    ic,
                                    contentDescription = w.displayName,
                                    tint = if (active) Color(0xFF0B1218) else AvionicsBlue,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = w.displayName,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold
                                        ),
                                        color = if (active) Color(0xFF0B1218) else TextPrimary,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = if (active) Color(0xFF0B1218).copy(alpha = 0.80f) else TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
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

@Composable
private fun SolarArcSlider(
    timeHours: Float,
    presets: List<Float>,
    onTimeChanged: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    fun snapAndUpdate(rawX: Float, widthPx: Float) {
        if (widthPx <= 1f) return
        val rawHour = ((rawX / widthPx).coerceIn(0f, 1f) * 24f)
        val nearestPreset = presets.minByOrNull { abs(it - rawHour) }
        val snapped = if (nearestPreset != null && abs(nearestPreset - rawHour) < 0.55f) {
            nearestPreset
        } else {
            (rawHour * 4f).roundToInt() / 4f
        }
        onTimeChanged(snapped.coerceIn(0f, 23.75f))
    }

    val isDay = timeHours in 5.8f..18.5f
    Canvas(
        modifier = modifier
            .pointerInput(presets) {
                detectTapGestures { offset ->
                    snapAndUpdate(offset.x, size.width.toFloat())
                }
            }
            .pointerInput(presets) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    snapAndUpdate(change.position.x, size.width.toFloat())
                }
            }
    ) {
        val pad = 12.dp.toPx()
        val w = size.width - pad * 2f
        val baseY = size.height * 0.78f
        val arcH = size.height * 0.58f

        // Línea de horizonte
        drawLine(
            color = Color.White.copy(alpha = 0.20f),
            start = Offset(pad, baseY),
            end = Offset(pad + w, baseY),
            strokeWidth = 1.5.dp.toPx()
        )

        // Curva sinusoidal solar de 00h a 24h (pico a las 12h)
        val arcPath = Path()
        val steps = 36
        for (i in 0..steps) {
            val f = i / steps.toFloat()
            val h = f * 24f
            val x = pad + f * w
            val sunNorm = -cos((h / 24f) * 2f * PI.toFloat())
            val y = baseY - sunNorm * (arcH * 0.55f) - arcH * 0.22f
            if (i == 0) arcPath.moveTo(x, y) else arcPath.lineTo(x, y)
        }
        drawPath(
            arcPath,
            color = AvionicsBlue.copy(alpha = 0.45f),
            style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
        )

        // Puntos de imán para presets
        for (ph in presets) {
            val f = (ph / 24f).coerceIn(0f, 1f)
            val px = pad + f * w
            val sunNorm = -cos((ph / 24f) * 2f * PI.toFloat())
            val py = baseY - sunNorm * (arcH * 0.55f) - arcH * 0.22f
            drawCircle(Color.White.copy(alpha = 0.45f), radius = 3.dp.toPx(), center = Offset(px, py))
        }

        // Astro móvil actual
        val curF = (timeHours / 24f).coerceIn(0f, 1f)
        val cx = pad + curF * w
        val sunNorm = -cos((timeHours / 24f) * 2f * PI.toFloat())
        val cy = baseY - sunNorm * (arcH * 0.55f) - arcH * 0.22f
        val orbColor = if (isDay) Color(0xFFFFD166) else Color(0xFFD6E6FA)
        drawCircle(orbColor.copy(alpha = 0.25f), radius = 12.dp.toPx(), center = Offset(cx, cy))
        drawCircle(orbColor, radius = 7.dp.toPx(), center = Offset(cx, cy))
        drawCircle(Color(0xFF0B1218), radius = 7.dp.toPx(), center = Offset(cx, cy), style = Stroke(1.5.dp.toPx()))
    }
}

@Composable
private fun WeatherSkyPreviewCanvas(
    timeOfDayHours: Float,
    weatherPreset: WeatherPreset,
    modifier: Modifier = Modifier
) {
    val daylightTarget = ((-cos((timeOfDayHours / 24f) * 2f * PI.toFloat()) + 0.15f) / 1.15f).coerceIn(0f, 1f)
    val duskTarget = (1f - minOf(abs(timeOfDayHours - 6.3f), abs(timeOfDayHours - 17.8f)) / 2.2f).coerceIn(0f, 1f)
    val stormTarget = when (weatherPreset) {
        WeatherPreset.CLEAR -> 0f
        WeatherPreset.CLOUDY -> 0.42f
        WeatherPreset.STORM -> 1.0f
    }

    val daylight by animateFloatAsState(daylightTarget, tween(300), label = "sky_daylight")
    val dusk by animateFloatAsState(duskTarget, tween(300), label = "sky_dusk")
    val storm by animateFloatAsState(stormTarget, tween(300), label = "sky_storm")

    val baseTopDay = lerp(Color(0xFF1D4E89), Color(0xFF192431), storm)
    val baseMidDay = lerp(Color(0xFF4B8BBE), Color(0xFF314252), storm)
    val baseHorDay = lerp(Color(0xFF9AC8E8), Color(0xFF4B5D6D), storm)

    val topCol by animateColorAsState(
        lerp(Color(0xFF060B14), baseTopDay, daylight),
        tween(300),
        label = "sky_top"
    )
    val midCol by animateColorAsState(
        lerp(lerp(Color(0xFF0D192B), baseMidDay, daylight), Color(0xFF6A3D58), dusk * (1f - storm * 0.7f)),
        tween(300),
        label = "sky_mid"
    )
    val horCol by animateColorAsState(
        lerp(lerp(Color(0xFF132238), baseHorDay, daylight), Color(0xFFE38B52), dusk * (1f - storm * 0.75f)),
        tween(300),
        label = "sky_hor"
    )

    val inf = rememberInfiniteTransition(label = "weather_anim")
    val drift by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(18000, easing = LinearEasing), RepeatMode.Restart),
        label = "cloud_drift"
    )
    val rainClock by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "rain_fall"
    )
    val flashClock by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "storm_flash"
    )

    val stars = remember {
        List(36) { i ->
            val fx = ((i * 73 + 19) % 100) / 100f
            val fy = ((i * 41 + 7) % 58) / 100f
            val r = 1.0f + (i % 3) * 0.55f
            Triple(fx, fy, r)
        }
    }
    val rainDrops = remember {
        List(52) { i ->
            val fx = ((i * 61 + 11) % 100) / 100f
            val fOff = ((i * 37) % 100) / 100f
            fx to fOff
        }
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val lightningAlpha = if (weatherPreset == WeatherPreset.STORM && (flashClock in 0.78f..0.81f || flashClock in 0.83f..0.85f)) 0.22f else 0f

        drawRect(Brush.verticalGradient(listOf(topCol, midCol, horCol)))

        // Estrellas sutiles nocturnas
        val starAlpha = (1f - daylight * 1.4f).coerceIn(0f, 0.85f) * (1f - storm * 0.85f)
        if (starAlpha > 0.02f) {
            for ((sx, sy, sr) in stars) {
                drawCircle(Color.White.copy(alpha = starAlpha), radius = sr.dp.toPx(), center = Offset(sx * w, sy * h))
            }
        }

        // Sol o luna según la hora
        val normH = (timeOfDayHours / 24f).coerceIn(0f, 1f)
        val cx = w * (0.14f + normH * 0.72f)
        val elev = -cos(normH * 2f * PI.toFloat())
        val cy = h * (0.56f - elev * 0.36f)
        val orbAlpha = (1f - storm * 0.78f).coerceIn(0.15f, 1f)
        if (timeOfDayHours in 5.8f..18.5f) {
            drawCircle(Color(0xFFFFD884).copy(alpha = 0.26f * orbAlpha), radius = 58.dp.toPx(), center = Offset(cx, cy))
            drawCircle(Color(0xFFFFF0C2).copy(alpha = 0.92f * orbAlpha), radius = 22.dp.toPx(), center = Offset(cx, cy))
        } else {
            drawCircle(Color(0xFFCEE3FA).copy(alpha = 0.16f * orbAlpha), radius = 38.dp.toPx(), center = Offset(cx, cy))
            drawCircle(Color(0xFFE6F1FC).copy(alpha = 0.88f * orbAlpha), radius = 16.dp.toPx(), center = Offset(cx, cy))
        }

        // Capas de nubes suaves desplazándose
        val cloudAlpha = when (weatherPreset) {
            WeatherPreset.CLEAR -> 0.16f
            WeatherPreset.CLOUDY -> 0.42f
            WeatherPreset.STORM -> 0.62f
        }
        val cloudTint = lerp(Color(0xFF283442), Color(0xFFEFF5FB), daylight).let {
            lerp(it, Color(0xFF3E4956), storm * 0.72f)
        }
        for (i in 0 until 6) {
            val baseX = ((i * 0.22f + drift * (0.6f + (i % 2) * 0.4f)) % 1.3f - 0.15f) * w
            val baseY = h * (0.18f + (i % 3) * 0.11f)
            val cw = w * (0.20f + (i % 2) * 0.08f)
            val ch = h * 0.085f
            drawOval(cloudTint.copy(alpha = cloudAlpha), topLeft = Offset(baseX - cw * 0.5f, baseY), size = Size(cw, ch))
            drawOval(cloudTint.copy(alpha = cloudAlpha * 0.85f), topLeft = Offset(baseX - cw * 0.2f, baseY - ch * 0.28f), size = Size(cw * 0.72f, ch * 0.95f))
        }

        // Siluetas de montañas en horizonte
        val ridgeY = h * 0.68f
        val ridgePath = Path().apply {
            moveTo(0f, h)
            lineTo(0f, ridgeY + h * 0.05f)
            lineTo(w * 0.18f, ridgeY - h * 0.06f)
            lineTo(w * 0.36f, ridgeY + h * 0.02f)
            lineTo(w * 0.58f, ridgeY - h * 0.10f)
            lineTo(w * 0.80f, ridgeY - h * 0.02f)
            lineTo(w, ridgeY - h * 0.07f)
            lineTo(w, h)
            close()
        }
        drawPath(ridgePath, lerp(Color(0xFF0A111A), Color(0xFF1A2B3C), daylight * 0.55f))

        // Lluvia ligera (Nublado) o intensa (Tormenta), <= 52 partículas
        if (weatherPreset != WeatherPreset.CLEAR) {
            val count = if (weatherPreset == WeatherPreset.STORM) 52 else 22
            val streakColor = Color(0xFFBFD6EC).copy(alpha = if (weatherPreset == WeatherPreset.STORM) 0.42f else 0.22f)
            val len = if (weatherPreset == WeatherPreset.STORM) 22.dp.toPx() else 13.dp.toPx()
            for (i in 0 until count) {
                val (fx, fOff) = rainDrops[i]
                val py = ((fOff + rainClock) % 1f) * h
                val px = fx * w - py * 0.14f
                drawLine(
                    color = streakColor,
                    start = Offset(px, py),
                    end = Offset(px - len * 0.22f, py + len),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        if (lightningAlpha > 0f) {
            drawRect(Color(0xFFDCEBFF).copy(alpha = lightningAlpha))
        }
    }
}

private fun modeIcon(mode: GameMode): ImageVector = when (mode) {
    GameMode.FREE_FLIGHT -> Icons.Outlined.Explore
    GameMode.LANDING_CHALLENGE -> Icons.Outlined.FlightLand
    GameMode.RING_RACE -> Icons.Outlined.TrackChanges
    GameMode.EMERGENCY -> Icons.Outlined.WarningAmber
    GameMode.TUTORIAL -> Icons.Outlined.School
    GameMode.COMBAT -> Icons.Outlined.Radar
}

// ---------- PASO 4: MAPA DE SALIDA 2.5D INTERACTIVO (E2 CORREGIDO) ----------
@Composable
fun DepartureMapMenuScreen(
    settings: PersistedSettings,
    trafficMarkers: List<TrafficMarker>,
    onSelectAirfield: (String) -> Unit,
    onBack: () -> Unit,
    onTakeoff: () -> Unit
) {
    val reliefBitmap = rememberMapReliefBitmap()
    val selectedAf = WorldAirfields.byCode(settings.selectedAirfieldCode)
    val density = LocalDensity.current.density
    val haloPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            style = Paint.Style.STROKE
            strokeWidth = 4.5f
            strokeJoin = Paint.Join.ROUND
            color = 0xEA050A10.toInt()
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
            .background(CockpitDeep.copy(alpha = 0.36f))
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp)
    ) {
        GlassPanel(
            shape = RoundedCornerShape(20.dp),
            tintAlpha = 0.58f,
            shadowElevation = 12.dp,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("menu_back_button")) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Atrás", tint = TextPrimary)
                        }
                        Column {
                            Text("Mapa de Salida", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                "Paso 5 de 5 · Toca un hangar/aeródromo para despegar desde allí",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    GlassPill(
                        tintColor = Color(0xFF1D3B2F),
                        tintAlpha = 0.72f,
                        borderColor = AvionicsGreen.copy(alpha = 0.45f),
                        useBackdrop = false
                    ) {
                        Text(
                            text = "${trafficMarkers.size} vuelos IA activos",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = AvionicsGreen,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Marco del mapa 2.5D con borde glass, viñeta sutil y sombra
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.radialGradient(
                                listOf(Color(0xFF122334), Color(0xFF070E16))
                            )
                        )
                        .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)), RoundedCornerShape(14.dp))
                ) {
                    val vw = with(LocalDensity.current) { maxWidth.toPx() }.coerceAtLeast(1f)
                    val vh = with(LocalDensity.current) { maxHeight.toPx() }.coerceAtLeast(1f)
                    val tiltDeg = 38f
                    val camDistMult = 1.95f
                    val proj = remember(vw, vh) { Map25DProjection(vw, vh, tiltDeg = tiltDeg, cameraDistMultiplier = camDistMult) }
                    val placedLabels = remember(vw, vh, selectedAf.code) {
                        GreedyLabelPlacer.place(selectedAf.code, proj, vw, vh, density)
                    }

                    // Sombra suave bajo el mapa inclinado 2.5D
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                rotationX = tiltDeg
                                cameraDistance = (maxOf(vw, vh) * camDistMult) / density
                                scaleX = 0.96f
                                scaleY = 0.94f
                                translationY = 18f * density
                            }
                            .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    )

                    // Capa inclinada 2.5D del relieve hillshade (1024×640 cacheado) + rutas punteadas
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                rotationX = tiltDeg
                                cameraDistance = (maxOf(vw, vh) * camDistMult) / density
                                scaleX = 0.96f
                                scaleY = 0.96f
                            }
                            .clip(RoundedCornerShape(12.dp))
                    ) {
                        if (reliefBitmap != null) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawImage(
                                    image = reliefBitmap,
                                    dstOffset = IntOffset.Zero,
                                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                                    filterQuality = FilterQuality.Low
                                )
                                fun mapX(wx: Float) = ((wx - MAP_MIN_X) / (MAP_MAX_X - MAP_MIN_X)) * size.width
                                fun mapZ(wz: Float) = ((wz - MAP_MIN_Z) / (MAP_MAX_Z - MAP_MIN_Z)) * size.height

                                // Rutas punteadas sutiles entre aeródromos (alpha 0.30)
                                for (af in WorldAirfields.all) {
                                    if (af.code == WorldAirfields.costaSur.code) continue
                                    drawLine(
                                        color = AvionicsGreen.copy(alpha = 0.30f),
                                        start = Offset(mapX(WorldAirfields.costaSur.centerX), mapZ(WorldAirfields.costaSur.centerZ)),
                                        end = Offset(mapX(af.centerX), mapZ(af.centerZ)),
                                        strokeWidth = 1.6.dp.toPx(),
                                        pathEffect = dashedEffect
                                    )
                                }
                            }
                        } else {
                            // Placeholder shimmer mientras genera el mapa en Dispatchers.Default
                            MapShimmerPlaceholder()
                        }
                    }

                    // Capa billboard (NO inclinada): pines verticales, anillos, POIs, aviones IA y etiquetas sin colisión
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("departure_map_canvas")
                            .pointerInput(proj, selectedAf.code) {
                                detectTapGestures { tap ->
                                    // Desproyección exacta inversa para selección fiel sobre la perspectiva 2.5D
                                    val un = proj.unproject(tap.x, tap.y)
                                    var bestAf = selectedAf
                                    var bestD = Float.MAX_VALUE
                                    for (af in WorldAirfields.all) {
                                        // Comprobar distancia tanto en espacio de pantalla proyectado (pin) como desproyectado
                                        val pPin = proj.projectWorld(af.centerX, af.centerZ)
                                        val dPin = sqrt((tap.x - pPin.x) * (tap.x - pPin.x) + (tap.y - pPin.y) * (tap.y - pPin.y))
                                        val ax = ((af.centerX - MAP_MIN_X) / (MAP_MAX_X - MAP_MIN_X)) * vw
                                        val az = ((af.centerZ - MAP_MIN_Z) / (MAP_MAX_Z - MAP_MIN_Z)) * vh
                                        val dUn = sqrt((un.x - ax) * (un.x - ax) + (un.y - az) * (un.y - az))
                                        val d = minOf(dPin, dUn)
                                        if (d < bestD) {
                                            bestD = d
                                            bestAf = af
                                        }
                                    }
                                    if (bestD < 130f) {
                                        onSelectAirfield(bestAf.code)
                                    }
                                }
                            }
                    ) {
                        // POIs con iconos claros por tipo
                        for (wp in WorldAirfields.waypoints) {
                            if (wp.kind == WaypointKind.AIRFIELD) continue
                            val pt = proj.projectWorld(wp.x, wp.z)
                            val col = when (wp.kind) {
                                WaypointKind.PEAK, WaypointKind.CANYON -> WarningAmber
                                WaypointKind.LIGHTHOUSE -> Color(0xFFE0C878)
                                else -> AvionicsBlue
                            }
                            drawPoiIcon(wp.kind, pt.x, pt.y, 5.4.dp.toPx(), col)
                        }

                        // Tráfico IA (aviones azules más grandes y orientados)
                        for (t in trafficMarkers) {
                            val pt = proj.projectWorld(t.x, t.z)
                            drawAirplaneIcon(
                                cx = pt.x,
                                cy = pt.y,
                                radiusPx = 7.4.dp.toPx(),
                                headingDeg = t.headingDeg,
                                fillColor = AvionicsBlue,
                                outlineColor = Color.Black.copy(alpha = 0.45f)
                            )
                        }

                        // Pines verticales (billboard) con línea de anclaje e icono de pista orientada
                        for (af in WorldAirfields.all) {
                            val isSelected = af.code == selectedAf.code
                            val base = proj.projectWorld(af.centerX, af.centerZ)
                            val pinTop = Offset(base.x, base.y - (if (isSelected) 16.dp.toPx() else 10.dp.toPx()))
                            val half = maxOf(af.lengthM * 0.5f, 820f)
                            val sPt = proj.projectWorld(af.centerX - af.forwardX * half, af.centerZ - af.forwardZ * half)
                            val ePt = proj.projectWorld(af.centerX + af.forwardX * half, af.centerZ + af.forwardZ * half)
                            val pinCol = if (isSelected) WarningAmber else AvionicsGreen

                            // Pista orientada en el plano 2.5D
                            drawLine(Color.Black.copy(alpha = 0.65f), sPt, ePt, if (isSelected) 7.dp.toPx() else 5.dp.toPx(), StrokeCap.Round)
                            drawLine(pinCol, sPt, ePt, if (isSelected) 4.dp.toPx() else 2.8.dp.toPx(), StrokeCap.Round)

                            // Tallo vertical que refuerza el relieve 2.5D
                            drawLine(Color.Black.copy(alpha = 0.6f), base, pinTop, 3.dp.toPx(), StrokeCap.Round)
                            drawLine(pinCol, base, pinTop, 1.6.dp.toPx(), StrokeCap.Round)
                            drawCircle(Color.Black.copy(alpha = 0.5f), radius = 3.2.dp.toPx(), center = base)
                            drawCircle(pinCol, radius = if (isSelected) 5.5.dp.toPx() else 4.dp.toPx(), center = pinTop)
                            drawCircle(Color.White.copy(alpha = 0.9f), radius = if (isSelected) 2.2.dp.toPx() else 1.5.dp.toPx(), center = pinTop)
                        }

                        // Etiquetas colocadas sin colisión con halo oscuro (13sp aeródromos, 11sp POIs)
                        val nc = drawContext.canvas.nativeCanvas
                        for (lbl in placedLabels) {
                            val szPx = when {
                                lbl.isSelected -> 13.sp.toPx()
                                lbl.priority == 2 -> 12.sp.toPx()
                                else -> 10.5.sp.toPx()
                            }
                            val colArgb = when {
                                lbl.isSelected -> WarningAmber.toArgb()
                                lbl.priority == 2 -> TextPrimary.toArgb()
                                else -> TextSecondary.toArgb()
                            }
                            nc.drawHaloText(lbl.text, lbl.drawX, lbl.drawY + 4.dp.toPx(), szPx, colArgb, haloPaint, fillPaint)
                        }
                    }

                    // Anillo pulsante aislado SOLO para el aeródromo seleccionado (no recompone el mapa)
                    val selBase = proj.projectWorld(selectedAf.centerX, selectedAf.centerZ)
                    SelectedAirfieldPulseRing(
                        centerX = selBase.x,
                        centerY = selBase.y,
                        color = WarningAmber
                    )

                    // Viñeta ligera perimetral
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.radialGradient(
                                    colorStops = arrayOf(
                                        0.62f to Color.Transparent,
                                        1.0f to Color.Black.copy(alpha = 0.42f)
                                    )
                                )
                            )
                    )
                }

                // Tarjeta inferior GlassPanel con iconos para pista, rumbo y elevación + DESPEGAR
                GlassPanel(
                    shape = RoundedCornerShape(14.dp),
                    tintAlpha = 0.62f,
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "${selectedAf.name} (${selectedAf.code}) · ${selectedAf.biomeLabel}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AirportMetaChip(Icons.Outlined.Straighten, "Pista ${selectedAf.lengthM.roundToInt()} m")
                                AirportMetaChip(
                                    Icons.Outlined.CompassCalibration,
                                    "Rumbo ${selectedAf.headingDeg.roundToInt().toString().padStart(3, '0')}°"
                                )
                                AirportMetaChip(Icons.Outlined.Landscape, "Elev. ${selectedAf.elevationM.roundToInt()} m")
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        SolidPrimaryButton(
                            onClick = onTakeoff,
                            modifier = Modifier
                                .height(50.dp)
                                .width(174.dp)
                                .testTag("fly_button")
                        ) {
                            Icon(Icons.Outlined.FlightTakeoff, contentDescription = null, tint = Color(0xFF0B1218))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "DESPEGAR",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color(0xFF0B1218)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AirportMetaChip(icon: ImageVector, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = AvionicsBlue, modifier = Modifier.size(14.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1)
    }
}

@Composable
private fun SelectedAirfieldPulseRing(centerX: Float, centerY: Float, color: Color) {
    val transition = rememberInfiniteTransition(label = "sel_af_pulse")
    val p by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse_frac"
    )
    Canvas(modifier = Modifier.fillMaxSize()) {
        val r = (10f + p * 20f).dp.toPx()
        drawCircle(
            color = color.copy(alpha = (1f - p) * 0.55f),
            radius = r,
            center = Offset(centerX, centerY),
            style = Stroke(width = 2.dp.toPx())
        )
    }
}

@Composable
private fun MapShimmerPlaceholder() {
    val transition = rememberInfiniteTransition(label = "map_shimmer")
    val shift by transition.animateFloat(
        initialValue = -0.3f,
        targetValue = 1.3f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmer_x"
    )
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawRect(
            Brush.linearGradient(
                colors = listOf(Color(0xFF0F1D2C), Color(0xFF1D354C), Color(0xFF0F1D2C)),
                start = Offset(size.width * (shift - 0.35f), 0f),
                end = Offset(size.width * (shift + 0.35f), size.height)
            )
        )
    }
}

// ---------- CRÉDITOS (GLASS-LITE) ----------
@Composable
fun CreditsMenuScreen(onBack: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CockpitDeep.copy(alpha = 0.44f))
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        GlassPanel(
            shape = RoundedCornerShape(20.dp),
            tintAlpha = 0.62f,
            shadowElevation = 14.dp,
            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Créditos", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    IconButton(onClick = onBack, modifier = Modifier.testTag("menu_back_button")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Atrás", tint = TextPrimary)
                    }
                }
                Text("AERIS SIM · Versión 4.0 (Build 4)", style = MaterialTheme.typography.titleSmall, color = AvionicsBlue)
                Text(
                    "Simulador de vuelo móvil procedural construido con Kotlin, Jetpack Compose Material 3 y OpenGL ES 3.0 sin assets externos.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Text(
                    "• Física aerodinámica a 120 Hz con origen flotante de doble precisión.\n• 6 aeronaves procedurales, 6 aeródromos y tráfico aéreo IA en vivo.\n• Audio sintetizado en tiempo real y controlador aéreo (ATC) en español.",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary.copy(alpha = 0.88f)
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onBack) {
                        Text("Volver", color = AvionicsBlue)
                    }
                }
            }
        }
    }
}
