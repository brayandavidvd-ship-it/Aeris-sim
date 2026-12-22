package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.physics.AssistPhase
import com.example.physics.TelemetryUiState
import com.example.render.CameraMode
import com.example.ui.theme.AvionicsBlue
import com.example.ui.theme.AvionicsBlueContainer
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.CockpitBorder
import com.example.ui.theme.CockpitDeep
import com.example.ui.theme.CockpitSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Superposición de controles HUD glass-lite sin blur en vuelo:
 * - Parte inferior central 100% despejada para los instrumentos de la cabina 3D (E3 fix).
 * - Bandejas compactas en esquinas inferiores (izquierda junto a GAS, derecha junto al joystick).
 * - Barra lateral colapsable para TRIM / LUZ / HUD.
 * - Conserva todos los testTag, >= 48.dp y bloqueo visual 2x/3x.
 */
@Composable
fun FlightControlsOverlay(
    telemetry: TelemetryUiState,
    cameraMode: CameraMode,
    hudEnabled: Boolean,
    clockText: String,
    weatherLabel: String,
    onJoystickChange: (roll: Float, pitch: Float) -> Unit,
    onYawChange: (yaw: Float) -> Unit,
    onThrottleChange: (Float) -> Unit,
    onCycleFlaps: () -> Unit,
    onToggleGear: () -> Unit,
    onBrakesChange: (Boolean) -> Unit,
    onToggleLights: () -> Unit,
    onToggleAutopilot: () -> Unit,
    onAdjustTrim: (Float) -> Unit,
    onResetTrim: () -> Unit,
    onCycleCamera: () -> Unit,
    onToggleHud: () -> Unit,
    onOpenMap: () -> Unit,
    onOpenChecklist: () -> Unit,
    onRequestAtc: () -> Unit,
    onOpenReplay: () -> Unit,
    onPauseMenu: () -> Unit,
    easyFlightMode: Boolean = true,
    onAutoTakeoff: () -> Unit = {},
    onAutoLanding: () -> Unit = {},
    onCannonChange: (Boolean) -> Unit = {},
    onFireMissile: () -> Unit = {},
    timeScale: Int = 1,
    timeScaleNotice: String? = null,
    onCycleTimeScale: () -> Unit = {},
    onSkipCinematicLanding: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val controlsLocked = timeScale > 1
    var controlsExpanded by remember { mutableStateOf(false) }
    val headerShadow = remember {
        Shadow(
            color = Color.Black.copy(alpha = 0.7f),
            offset = Offset(0f, 1.5f),
            blurRadius = 4f
        )
    }

    // Modo cinemático de aterrizaje: ocultar controles y dejar únicamente chip de fase y Saltar
    if (telemetry.cinematicLandingActive) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            HudGlassSurface(
                shape = RoundedCornerShape(50),
                tintAlpha = 0.62f,
                borderColor = AvionicsGreen.copy(alpha = 0.55f),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .testTag("cinematic_phase_chip")
            ) {
                Text(
                    text = telemetry.cinematicPhaseLabel.ifBlank { "Aterrizaje cinemático" },
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
            }
            HudGlassActionPill(
                label = "Saltar",
                active = true,
                activeTint = AvionicsBlueContainer,
                activeContent = TextPrimary,
                borderColor = AvionicsBlue.copy(alpha = 0.6f),
                minHeightDp = 48,
                horizontalPaddingDp = 22,
                tag = "cinematic_skip_button",
                modifier = Modifier.align(Alignment.BottomEnd),
                onClick = onSkipCinematicLanding
            )
        }
        return
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        // ─── BARRA SUPERIOR TRANSLÚCIDA (sin blur) ────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            HudGlassSurface(
                shape = RoundedCornerShape(50),
                tintAlpha = 0.55f
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        telemetry.aircraftType.shortName,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            shadow = headerShadow
                        ),
                        color = TextPrimary
                    )
                    Text("$clockText · $weatherLabel", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Text(
                        "COMB ${(telemetry.fuelRatio * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (telemetry.fuelRatio < 0.2f) WarningAmber else AvionicsGreen
                    )
                    Text("${telemetry.fps} FPS", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val apLabelTop = when {
                    telemetry.autopilotEnabled && telemetry.autopilotAltHold -> "PA ALT"
                    telemetry.autopilotEnabled -> "PA HDG"
                    else -> "PA"
                }
                val onSurfaceTop = telemetry.onGround || telemetry.onWater
                val isAssistingTop = if (onSurfaceTop) {
                    telemetry.assistPhase == AssistPhase.AUTO_TAKEOFF
                } else {
                    telemetry.assistPhase == AssistPhase.AUTO_LANDING
                }

                // PA siempre visible
                HudGlassActionPill(
                    label = apLabelTop,
                    active = telemetry.autopilotEnabled,
                    activeTint = AvionicsBlueContainer,
                    activeContent = TextPrimary,
                    borderColor = if (telemetry.autopilotEnabled) AvionicsBlue.copy(alpha = 0.50f) else Color.White.copy(alpha = 0.16f),
                    minHeightDp = 48,
                    horizontalPaddingDp = 12,
                    tag = "autopilot_button",
                    onClick = onToggleAutopilot
                )

                // ATERRIZAR / DESPEGAR siempre visible en modo Fácil (fuera de Combate)
                if (easyFlightMode && !telemetry.combatActive) {
                    HudGlassActionPill(
                        label = if (onSurfaceTop) {
                            if (isAssistingTop) "CANCELAR" else "DESPEGAR"
                        } else {
                            if (isAssistingTop) "CANCELAR" else "ATERRIZAR"
                        },
                        active = isAssistingTop,
                        activeTint = Color(0xFF1F3E31),
                        activeContent = AvionicsGreen,
                        borderColor = if (isAssistingTop) AvionicsGreen.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.18f),
                        minHeightDp = 48,
                        horizontalPaddingDp = 12,
                        tag = if (onSurfaceTop) "auto_takeoff_button" else "auto_land_button",
                        onClick = if (onSurfaceTop) onAutoTakeoff else onAutoLanding
                    )
                }

                // Botón desplegable Controles (agrupa FLAP, TREN, FRENO, TRIM, LUZ, HUD)
                HudGlassSurface(
                    shape = RoundedCornerShape(50),
                    tintAlpha = if (controlsExpanded) 0.62f else 0.50f,
                    borderColor = if (controlsExpanded) AvionicsBlue.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.16f),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable { controlsExpanded = !controlsExpanded }
                        .testTag("controls_toggle_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Tune,
                            contentDescription = "Controles de vuelo",
                            tint = if (controlsExpanded) AvionicsBlue else TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Controles",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (controlsExpanded) AvionicsBlue else TextPrimary
                        )
                    }
                }

                // Pastilla 1x / 2x / 3x
                HudGlassActionPill(
                    label = "${timeScale}x",
                    active = controlsLocked,
                    activeTint = Color(0xFF4F3B20),
                    activeContent = WarningAmber,
                    borderColor = if (controlsLocked) WarningAmber.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.16f),
                    minHeightDp = 48,
                    horizontalPaddingDp = 12,
                    tag = "time_scale_button",
                    onClick = onCycleTimeScale
                )

                HudGlassSurface(
                    shape = RoundedCornerShape(50),
                    tintAlpha = 0.55f
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onCycleCamera, modifier = Modifier.testTag("camera_button")) {
                            Icon(Icons.Outlined.Videocam, contentDescription = stringResource(R.string.cd_camera), tint = TextPrimary)
                        }
                        IconButton(onClick = onOpenMap, modifier = Modifier.testTag("map_button")) {
                            Icon(Icons.Outlined.Map, contentDescription = stringResource(R.string.cd_map), tint = TextPrimary)
                        }
                        IconButton(onClick = onOpenChecklist, modifier = Modifier.testTag("checklist_button")) {
                            Icon(Icons.Outlined.Checklist, contentDescription = stringResource(R.string.cd_checklist), tint = TextPrimary)
                        }
                        IconButton(onClick = onRequestAtc, modifier = Modifier.testTag("atc_button")) {
                            Icon(Icons.Outlined.Radio, contentDescription = stringResource(R.string.cd_atc), tint = AvionicsGreen)
                        }
                        IconButton(onClick = onOpenReplay, modifier = Modifier.testTag("replay_button")) {
                            Icon(Icons.Outlined.PlayCircle, contentDescription = stringResource(R.string.cd_replay), tint = TextPrimary)
                        }
                        IconButton(onClick = onPauseMenu, modifier = Modifier.testTag("pause_button")) {
                            Icon(Icons.Outlined.Pause, contentDescription = stringResource(R.string.cd_pause), tint = TextPrimary)
                        }
                    }
                }
            }
        }

        // Aviso de restricción AGL 2x/3x o bloqueo manual cuando está en 2x/3x
        val bannerText = when {
            timeScaleNotice != null -> timeScaleNotice
            controlsLocked -> "Controles bloqueados en ${timeScale}x · Pulsa ${timeScale}x para volver a 1x"
            else -> null
        }
        if (bannerText != null) {
            HudGlassSurface(
                shape = RoundedCornerShape(50),
                tintAlpha = 0.60f,
                borderColor = WarningAmber.copy(alpha = 0.50f),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 58.dp)
                    .testTag(if (timeScaleNotice != null) "time_scale_notice_banner" else "time_scale_lock_banner")
            ) {
                Text(
                    text = bannerText,
                    style = MaterialTheme.typography.labelMedium,
                    color = WarningAmber,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }

        // ─── BARRA COMPACTA SUPERIOR-DERECHA DESPLEGABLE (spring) ────────────
        val trimPct = (telemetry.trimPitch * 100f).roundToInt()
        val trimLabel = when {
            trimPct > 0 -> "TRIM +$trimPct%"
            trimPct < 0 -> "TRIM $trimPct%"
            else -> "TRIM 0%"
        }
        val trimActive = abs(trimPct) >= 2

        AnimatedVisibility(
            visible = controlsExpanded,
            enter = fadeIn(tween(160)) + expandVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)),
            exit = fadeOut(tween(120)) + shrinkVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 56.dp, end = 176.dp)
        ) {
            HudGlassSurface(
                shape = RoundedCornerShape(20.dp),
                tintAlpha = 0.62f,
                borderColor = AvionicsBlue.copy(alpha = 0.35f)
            ) {
                Column(
                    modifier = Modifier.padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        HudGlassActionPill(
                            label = "FLAP ${(telemetry.flaps * 100).roundToInt()}%",
                            active = telemetry.flaps > 0.1f,
                            enabled = !controlsLocked,
                            activeTint = AvionicsBlueContainer,
                            activeContent = TextPrimary,
                            borderColor = if (telemetry.flaps > 0.1f) AvionicsBlue.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.14f),
                            minHeightDp = 48,
                            horizontalPaddingDp = 12,
                            tag = "flaps_button",
                            onClick = onCycleFlaps
                        )
                        HudGlassActionPill(
                            label = if (telemetry.gearDown) "TREN ▼" else "TREN ▲",
                            active = telemetry.gearDown,
                            enabled = !controlsLocked,
                            activeTint = Color(0xFF1F3E31),
                            activeContent = AvionicsGreen,
                            borderColor = if (telemetry.gearDown) AvionicsGreen.copy(alpha = 0.48f) else Color.White.copy(alpha = 0.14f),
                            minHeightDp = 48,
                            horizontalPaddingDp = 12,
                            tag = "gear_button",
                            onClick = onToggleGear
                        )
                        HoldActionPill(
                            label = "FRENO",
                            active = telemetry.brakes,
                            minHeightDp = 48,
                            enabled = !controlsLocked,
                            tag = "brakes_button",
                            onPressChange = onBrakesChange
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        RepeatHoldButton(
                            label = "TR-",
                            enabled = !controlsLocked,
                            tag = "trim_down_button",
                            onStep = { onAdjustTrim(-0.05f) }
                        )
                        HudGlassSurface(
                            shape = RoundedCornerShape(50),
                            tintAlpha = if (trimActive) 0.65f else 0.36f,
                            tintColor = if (trimActive) AvionicsBlueContainer else CockpitDeep,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .alpha(if (controlsLocked) 0.45f else 1f)
                                .testTag("trim_chip")
                                .pointerInput(controlsLocked) {
                                    if (!controlsLocked) {
                                        detectTapGestures(onDoubleTap = { onResetTrim() })
                                    }
                                }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 10.dp)
                            ) {
                                Text(
                                    text = trimLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (trimActive) TextPrimary else TextSecondary
                                )
                            }
                        }
                        RepeatHoldButton(
                            label = "TR+",
                            enabled = !controlsLocked,
                            tag = "trim_up_button",
                            onStep = { onAdjustTrim(0.05f) }
                        )
                        VerticalDivider(
                            modifier = Modifier
                                .height(22.dp)
                                .padding(horizontal = 2.dp),
                            color = Color.White.copy(alpha = 0.16f)
                        )
                        HudGlassActionPill(
                            label = "LUZ",
                            active = telemetry.lightsOn,
                            activeTint = Color(0xFF1E3E30),
                            activeContent = AvionicsGreen,
                            borderColor = if (telemetry.lightsOn) AvionicsGreen.copy(alpha = 0.48f) else Color.White.copy(alpha = 0.14f),
                            minHeightDp = 48,
                            horizontalPaddingDp = 12,
                            tag = "lights_button",
                            onClick = onToggleLights
                        )
                        HudGlassActionPill(
                            label = "HUD",
                            active = hudEnabled,
                            activeTint = AvionicsBlueContainer,
                            activeContent = TextPrimary,
                            borderColor = if (hudEnabled) AvionicsBlue.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.14f),
                            minHeightDp = 48,
                            horizontalPaddingDp = 12,
                            tag = "hud_toggle_button",
                            onClick = onToggleHud
                        )
                    }
                }
            }
        }

        // ─── ESQUINA INFERIOR IZQUIERDA COMPACTA: GAS + ◄ / ► ─────────────────
        // (Centro inferior 100% despejado para el tablero y pedales de la cabina 3D)
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = 4.dp)
                .alpha(if (controlsLocked) 0.42f else 1f),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ThrottleLever(
                throttle = telemetry.throttle,
                enabled = !controlsLocked,
                onThrottleChange = onThrottleChange
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                HoldActionPill(
                    label = "◄",
                    active = false,
                    minHeightDp = 48,
                    enabled = !controlsLocked,
                    tag = "rudder_left_button",
                    modifier = Modifier.width(52.dp),
                    onPressChange = { pressed -> onYawChange(if (pressed) -0.85f else 0f) }
                )
                HoldActionPill(
                    label = "►",
                    active = false,
                    minHeightDp = 48,
                    enabled = !controlsLocked,
                    tag = "rudder_right_button",
                    modifier = Modifier.width(52.dp),
                    onPressChange = { pressed -> onYawChange(if (pressed) 0.85f else 0f) }
                )
            }
        }

        // ─── ESQUINA INFERIOR DERECHA COMPACTA: JOYSTICK (y armas en combate) ──
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (telemetry.combatActive) {
                Column(
                    modifier = Modifier.alpha(if (controlsLocked) 0.42f else 1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    val missileReady = telemetry.combatMissileCooldownPct >= 0.99f
                    HudGlassActionPill(
                        label = if (missileReady) "MISIL" else "${(telemetry.combatMissileCooldownPct * 100).roundToInt()}%",
                        active = missileReady,
                        enabled = !controlsLocked,
                        activeTint = Color(0xFF4F3B20),
                        activeContent = WarningAmber,
                        borderColor = if (missileReady) WarningAmber.copy(alpha = 0.50f) else Color.White.copy(alpha = 0.14f),
                        minHeightDp = 48,
                        horizontalPaddingDp = 12,
                        tag = "missile_button",
                        onClick = onFireMissile
                    )
                    HoldActionPill(
                        label = "CAÑÓN",
                        active = false,
                        minHeightDp = 48,
                        enabled = !controlsLocked,
                        tag = "cannon_button",
                        onPressChange = onCannonChange
                    )
                }
            }

            VirtualJoystick(
                enabled = !controlsLocked,
                modifier = Modifier
                    .alpha(if (controlsLocked) 0.40f else 1f)
                    .testTag("virtual_joystick"),
                onChange = onJoystickChange
            )
        }
    }
}

@Composable
private fun HudGlassActionPill(
    label: String,
    active: Boolean,
    activeTint: Color,
    activeContent: Color,
    borderColor: Color,
    minHeightDp: Int,
    horizontalPaddingDp: Int,
    tag: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = tween(durationMillis = 80),
        label = "hud_btn_scale"
    )
    val bgColor = when {
        !enabled -> CockpitSurface.copy(alpha = 0.24f)
        active -> activeTint.copy(alpha = 0.78f)
        pressed -> Color(0xFF283A4E).copy(alpha = 0.68f)
        else -> CockpitDeep.copy(alpha = 0.46f)
    }
    val txtColor = when {
        !enabled -> TextSecondary.copy(alpha = 0.55f)
        active -> activeContent
        else -> TextPrimary
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .scale(scale)
            .heightIn(min = minHeightDp.dp)
            .clip(RoundedCornerShape(50))
            .background(bgColor)
            .border(
                width = if (pressed && enabled) 1.2.dp else 0.75.dp,
                color = if (pressed && enabled) AvionicsBlue.copy(alpha = 0.65f) else borderColor,
                shape = RoundedCornerShape(50)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .testTag(tag)
            .padding(horizontal = horizontalPaddingDp.dp, vertical = 10.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 11.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = txtColor,
            maxLines = 1
        )
    }
}

@Composable
private fun RepeatHoldButton(
    label: String,
    tag: String,
    enabled: Boolean = true,
    onStep: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val currentStep by rememberUpdatedState(onStep)
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = tween(durationMillis = 70),
        label = "repeat_btn_scale"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .scale(scale)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(
                when {
                    !enabled -> CockpitSurface.copy(alpha = 0.24f)
                    pressed -> AvionicsBlueContainer.copy(alpha = 0.72f)
                    else -> CockpitDeep.copy(alpha = 0.46f)
                }
            )
            .border(
                width = 0.75.dp,
                color = if (pressed) AvionicsBlue.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.14f),
                shape = RoundedCornerShape(50)
            )
            .testTag(tag)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    currentStep()
                    val repeatJob = scope.launch {
                        delay(300L)
                        while (true) {
                            currentStep()
                            delay(110L)
                        }
                    }
                    waitForUpOrCancellation()
                    repeatJob.cancel()
                    pressed = false
                }
            }
            .padding(horizontal = 14.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) TextPrimary else TextSecondary
        )
    }
}

@Composable
private fun VirtualJoystick(
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onChange: (roll: Float, pitch: Float) -> Unit
) {
    var knobX by remember { mutableFloatStateOf(0f) }
    var knobY by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .size(104.dp)
            .pointerInput(enabled) {
                if (!enabled) {
                    knobX = 0f; knobY = 0f
                    return@pointerInput
                }
                val maxR = size.width * 0.36f
                detectDragGestures(
                    onDragEnd = {
                        knobX = 0f; knobY = 0f
                        onChange(0f, 0f)
                    },
                    onDragCancel = {
                        knobX = 0f; knobY = 0f
                        onChange(0f, 0f)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        var nx = knobX + dragAmount.x
                        var ny = knobY + dragAmount.y
                        val dist = sqrt(nx * nx + ny * ny)
                        if (dist > maxR) {
                            nx = nx / dist * maxR
                            ny = ny / dist * maxR
                        }
                        knobX = nx
                        knobY = ny
                        onChange((nx / maxR).coerceIn(-1f, 1f), (ny / maxR).coerceIn(-1f, 1f))
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val rOuter = size.width * 0.45f
            // Base translúcida con reflejo superior interior
            drawCircle(CockpitDeep.copy(alpha = 0.42f), radius = rOuter, center = c)
            drawCircle(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.White.copy(alpha = 0.14f), Color.Transparent),
                    startY = c.y - rOuter,
                    endY = c.y
                ),
                radius = rOuter - 2.dp.toPx(),
                center = c
            )
            drawCircle(Color.White.copy(alpha = 0.22f), radius = rOuter, center = c, style = Stroke(1.2.dp.toPx()))
            drawCircle(CockpitBorder.copy(alpha = 0.35f), radius = rOuter * 0.56f, center = c, style = Stroke(0.8.dp.toPx()))
            drawLine(Color.White.copy(alpha = 0.18f), Offset(c.x - rOuter * 0.72f, c.y), Offset(c.x + rOuter * 0.72f, c.y), 0.9.dp.toPx())
            drawLine(Color.White.copy(alpha = 0.18f), Offset(c.x, c.y - rOuter * 0.72f), Offset(c.x, c.y + rOuter * 0.72f), 0.9.dp.toPx())

            val kc = Offset(c.x + knobX, c.y + knobY)
            // Halo sutil y pomo con reflejo diagonal
            drawCircle(AvionicsBlue.copy(alpha = 0.16f), radius = 29.dp.toPx(), center = kc)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF4F88C2).copy(alpha = 0.92f), AvionicsBlueContainer.copy(alpha = 0.90f)),
                    center = Offset(kc.x - 6.dp.toPx(), kc.y - 6.dp.toPx()),
                    radius = 28.dp.toPx()
                ),
                radius = 23.dp.toPx(),
                center = kc
            )
            drawCircle(AvionicsBlue.copy(alpha = 0.9f), radius = 20.dp.toPx(), center = kc, style = Stroke(1.6.dp.toPx()))
            drawCircle(Color.White.copy(alpha = 0.36f), radius = 5.dp.toPx(), center = Offset(kc.x - 6.dp.toPx(), kc.y - 6.dp.toPx()))
        }
    }
}

@Composable
private fun ThrottleLever(
    throttle: Float,
    enabled: Boolean = true,
    onThrottleChange: (Float) -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        HudGlassSurface(
            shape = RoundedCornerShape(50),
            tintAlpha = 0.46f,
            modifier = Modifier.padding(bottom = 5.dp)
        ) {
            Text(
                text = "GAS ${(throttle * 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (throttle > 0.88f) WarningAmber else TextPrimary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
            )
        }
        Box(
            modifier = Modifier
                .width(56.dp)
                .height(132.dp)
                .testTag("throttle_lever")
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectDragGestures { change, _ ->
                        change.consume()
                        val t = 1f - (change.position.y / size.height).coerceIn(0f, 1f)
                        onThrottleChange(t)
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        val t = 1f - (offset.y / size.height).coerceIn(0f, 1f)
                        onThrottleChange(t)
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackW = 14.dp.toPx()
                val left = (size.width - trackW) * 0.5f
                val padY = 12.dp.toPx()
                val trackH = size.height - padY * 2f

                // Carcasa translúcida + borde fino cristal
                drawRoundRect(
                    color = CockpitDeep.copy(alpha = 0.46f),
                    topLeft = Offset.Zero,
                    size = size,
                    cornerRadius = CornerRadius(18.dp.toPx())
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.18f),
                    topLeft = Offset.Zero,
                    size = size,
                    cornerRadius = CornerRadius(18.dp.toPx()),
                    style = Stroke(0.9.dp.toPx())
                )

                // Marcas graduadas (0%, 25%, 50%, 75%, 100%)
                for (i in 0..4) {
                    val y = padY + trackH * (i / 4f)
                    val tickW = if (i == 0 || i == 2 || i == 4) 8.dp.toPx() else 5.dp.toPx()
                    drawLine(
                        color = Color.White.copy(alpha = if (i == 0) 0.45f else 0.22f),
                        start = Offset(left - tickW - 3.dp.toPx(), y),
                        end = Offset(left - 3.dp.toPx(), y),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawLine(
                        color = Color.White.copy(alpha = if (i == 0) 0.45f else 0.22f),
                        start = Offset(left + trackW + 3.dp.toPx(), y),
                        end = Offset(left + trackW + 3.dp.toPx() + tickW, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                // Canal central
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.42f),
                    topLeft = Offset(left, padY),
                    size = Size(trackW, trackH),
                    cornerRadius = CornerRadius(7.dp.toPx())
                )

                // Relleno en gradiente (azul aviación -> ámbar sobre 88%)
                val fillH = trackH * throttle.coerceIn(0f, 1f)
                val fillBrush = if (throttle > 0.88f) {
                    Brush.verticalGradient(
                        colors = listOf(WarningAmber, AvionicsBlue),
                        startY = padY,
                        endY = padY + trackH
                    )
                } else {
                    Brush.verticalGradient(
                        colors = listOf(AvionicsBlue, Color(0xFF285F96)),
                        startY = padY + trackH - fillH,
                        endY = padY + trackH
                    )
                }
                if (fillH > 1f) {
                    drawRoundRect(
                        brush = fillBrush,
                        topLeft = Offset(left, size.height - padY - fillH),
                        size = Size(trackW, fillH),
                        cornerRadius = CornerRadius(7.dp.toPx())
                    )
                }

                // Palanca metálica con reflejo
                val knobY = size.height - padY - fillH
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFFF1F5F9), Color(0xFFB4C3D4)),
                        startY = knobY - 8.dp.toPx(),
                        endY = knobY + 8.dp.toPx()
                    ),
                    topLeft = Offset(7.dp.toPx(), knobY - 8.dp.toPx()),
                    size = Size(size.width - 14.dp.toPx(), 16.dp.toPx()),
                    cornerRadius = CornerRadius(8.dp.toPx())
                )
                drawLine(
                    color = CockpitDeep.copy(alpha = 0.55f),
                    start = Offset(13.dp.toPx(), knobY),
                    end = Offset(size.width - 13.dp.toPx(), knobY),
                    strokeWidth = 1.5.dp.toPx()
                )
            }
        }
    }
}

@Composable
private fun HoldActionPill(
    label: String,
    active: Boolean,
    minHeightDp: Int,
    tag: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onPressChange: (Boolean) -> Unit
) {
    val currentChange by rememberUpdatedState(onPressChange)
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = tween(durationMillis = 70),
        label = "hold_btn_scale"
    )
    val lit = active || pressed

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .scale(scale)
            .height(minHeightDp.dp)
            .clip(RoundedCornerShape(50))
            .background(
                when {
                    !enabled -> CockpitSurface.copy(alpha = 0.24f)
                    active -> Color(0xFF4F3B20).copy(alpha = 0.80f)
                    pressed -> AvionicsBlueContainer.copy(alpha = 0.72f)
                    else -> CockpitDeep.copy(alpha = 0.46f)
                }
            )
            .border(
                width = if (lit) 1.dp else 0.75.dp,
                color = when {
                    active -> WarningAmber.copy(alpha = 0.55f)
                    pressed -> AvionicsBlue.copy(alpha = 0.65f)
                    else -> Color.White.copy(alpha = 0.14f)
                },
                shape = RoundedCornerShape(50)
            )
            .testTag(tag)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    currentChange(true)
                    waitForUpOrCancellation()
                    pressed = false
                    currentChange(false)
                }
            }
            .padding(horizontal = 12.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 11.sp,
                fontWeight = if (lit) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = if (!enabled) TextSecondary else if (active) WarningAmber else TextPrimary,
            maxLines = 1
        )
    }
}
