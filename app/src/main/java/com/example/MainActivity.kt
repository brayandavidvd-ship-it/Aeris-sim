package com.example

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.render.CameraMode
import com.example.render.CockpitFocusZone
import com.example.render.FlightGlSurfaceView
import com.example.render.QualityLevel
import com.example.ui.FlightViewModel
import com.example.ui.MenuStep
import com.example.ui.components.CockpitChecklistSheet
import com.example.ui.components.FighterHudOverlay
import com.example.ui.components.FlightControlsOverlay
import com.example.ui.components.FullNavigationMapOverlay
import com.example.ui.components.HudGlassSurface
import com.example.ui.components.LoadingScreenOverlay
import com.example.ui.components.LocalMenuBackdrop
import com.example.ui.components.MapReliefCache
import com.example.ui.components.MinimapCorner
import com.example.ui.components.rememberMenuBackdropState
import com.example.ui.screens.ActiveModeBanner
import com.example.ui.screens.CrashDialog
import com.example.ui.screens.LandingDestinationSheet
import com.example.ui.screens.LandingReportDialog
import com.example.ui.screens.MainMenuOverlay
import com.example.ui.screens.ReplayControlBar
import com.example.ui.screens.SettingsSheet
import com.example.ui.screens.UpgradesSheet
import com.example.ui.theme.AerisSimTheme
import com.example.ui.theme.AvionicsBlue
import com.example.ui.theme.CockpitSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.world.WorldAirfields
import kotlinx.coroutines.delay

/**
 * Actividad principal inmersiva (horizontal, pantalla completa, edge-to-edge)
 * que aloja el motor OpenGL ES 3.0 bajo la interfaz de aviónica en Jetpack Compose.
 */
class MainActivity : ComponentActivity() {
    private val viewModel: FlightViewModel by viewModels()
    private var glSurfaceView: FlightGlSurfaceView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        setContent {
            AerisSimTheme {
                val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
                val settings by viewModel.settings.collectAsStateWithLifecycle()
                val modeState by viewModel.modeState.collectAsStateWithLifecycle()
                val checklist by viewModel.checklist.collectAsStateWithLifecycle()
                val inMenu by viewModel.inMenu.collectAsStateWithLifecycle()
                val menuStep by viewModel.menuStep.collectAsStateWithLifecycle()
                val timeScale by viewModel.timeScale.collectAsStateWithLifecycle()
                val timeScaleNotice by viewModel.timeScaleNotice.collectAsStateWithLifecycle()
                val showLandingPicker by viewModel.showLandingPicker.collectAsStateWithLifecycle()
                val cameraMode by viewModel.cameraMode.collectAsStateWithLifecycle()
                val showSettings by viewModel.showSettings.collectAsStateWithLifecycle()
                val showUpgrades by viewModel.showUpgrades.collectAsStateWithLifecycle()
                val showMap by viewModel.showMap.collectAsStateWithLifecycle()
                val showChecklist by viewModel.showChecklist.collectAsStateWithLifecycle()
                val replayActive by viewModel.replayActive.collectAsStateWithLifecycle()
                val replayPlaying by viewModel.replayPlaying.collectAsStateWithLifecycle()
                val replayProgress by viewModel.replayProgress.collectAsStateWithLifecycle()
                val clockText by viewModel.weatherClockText.collectAsStateWithLifecycle()
                val autoDayCycle by viewModel.autoDayCycle.collectAsStateWithLifecycle()
                val thermalLabel by viewModel.thermalStatusLabel.collectAsStateWithLifecycle()
                val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
                val loadingProgress by viewModel.loadingProgress.collectAsStateWithLifecycle()
                val loadingLabel by viewModel.loadingLabel.collectAsStateWithLifecycle()

                // Estado glass-lite estático para menús (sin blur en vivo sobre el 3D)
                val backdropState = rememberMenuBackdropState()
                var cockpitFocus by remember { mutableStateOf(CockpitFocusZone.PILOT) }
                var showCockpitHint by remember { mutableStateOf(false) }

                var lastWeatherPreset by remember { mutableStateOf(settings.weatherPreset) }
                var lastTimeHours by remember { mutableStateOf(settings.timeOfDayHours) }

                LaunchedEffect(inMenu, menuStep, settings.weatherPreset, settings.timeOfDayHours) {
                    val envChanged = settings.weatherPreset != lastWeatherPreset ||
                        settings.timeOfDayHours != lastTimeHours
                    lastWeatherPreset = settings.weatherPreset
                    lastTimeHours = settings.timeOfDayHours
                    if (inMenu) {
                        backdropState.requestCapture(
                            glSurfaceView,
                            delayMs = if (envChanged) 300L else 120L
                        )
                    } else {
                        backdropState.clear()
                        cockpitFocus = CockpitFocusZone.PILOT
                        viewModel.renderer.resetCockpitFocusImmediate()
                    }
                }

                LaunchedEffect(cameraMode, inMenu) {
                    if (cameraMode != CameraMode.COCKPIT || inMenu) {
                        cockpitFocus = CockpitFocusZone.PILOT
                        viewModel.renderer.resetCockpitFocusImmediate()
                        showCockpitHint = false
                    } else {
                        showCockpitHint = true
                        delay(4500L)
                        showCockpitHint = false
                    }
                }

                // Gestión limpia del botón atrás en overlays, zoom de cabina, sub-pasos del menú y vuelo
                BackHandler(
                    enabled = showSettings || showUpgrades || showMap || showChecklist ||
                        showLandingPicker || replayActive || !inMenu || menuStep != MenuStep.HOME ||
                        (cameraMode == CameraMode.COCKPIT && cockpitFocus != CockpitFocusZone.PILOT)
                ) {
                    when {
                        showSettings -> viewModel.setShowSettings(false)
                        showUpgrades -> viewModel.setShowUpgrades(false)
                        showLandingPicker -> viewModel.setShowLandingPicker(false)
                        showMap -> viewModel.setShowMap(false)
                        showChecklist -> viewModel.setShowChecklist(false)
                        replayActive -> viewModel.closeReplay()
                        cameraMode == CameraMode.COCKPIT && !inMenu && cockpitFocus != CockpitFocusZone.PILOT -> {
                            cockpitFocus = CockpitFocusZone.PILOT
                            viewModel.renderer.setCockpitFocusZone(CockpitFocusZone.PILOT)
                        }
                        inMenu && menuStep != MenuStep.HOME -> viewModel.navigateMenuBack()
                        else -> viewModel.toggleMenu()
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    // Superficie 3D OpenGL ES 3.0 siempre activa
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            FlightGlSurfaceView(
                                context = ctx,
                                renderer = viewModel.renderer,
                                externalInput = viewModel.externalInput,
                                onCockpitFocusChanged = { next ->
                                    cockpitFocus = next
                                    showCockpitHint = false
                                }
                            ).also {
                                glSurfaceView = it
                            }
                        }
                    )

                    // HUD y controles de vuelo cuando no estamos en menú ni repetición
                    if (!inMenu && !replayActive) {
                        val showCockpitPill = cameraMode == CameraMode.COCKPIT &&
                            !telemetry.cinematicLandingActive &&
                            (cockpitFocus != CockpitFocusZone.PILOT || showCockpitHint)

                        val cockpitPillContent: @Composable () -> Unit = {
                            AnimatedVisibility(
                                visible = showCockpitPill,
                                enter = fadeIn(),
                                exit = fadeOut()
                            ) {
                                if (cockpitFocus != CockpitFocusZone.PILOT) {
                                    HudGlassSurface(
                                        shape = RoundedCornerShape(50),
                                        tintAlpha = 0.56f,
                                        borderColor = AvionicsBlue.copy(alpha = 0.50f),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(50))
                                            .clickable {
                                                cockpitFocus = CockpitFocusZone.PILOT
                                                viewModel.renderer.setCockpitFocusZone(CockpitFocusZone.PILOT)
                                            }
                                            .testTag("cockpit_zoom_back_button")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Outlined.ArrowBack,
                                                contentDescription = "Volver a vista piloto",
                                                tint = AvionicsBlue,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "Vista piloto · ${cockpitFocus.displayName}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = TextPrimary
                                            )
                                        }
                                    }
                                } else {
                                    HudGlassSurface(
                                        shape = RoundedCornerShape(50),
                                        tintAlpha = 0.42f,
                                        modifier = Modifier.testTag("cockpit_zoom_hint_pill")
                                    ) {
                                        Text(
                                            text = "Toca el tablero o techo para acercar",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (settings.hudEnabled && !telemetry.cinematicLandingActive) {
                            FighterHudOverlay(
                                telemetry = telemetry,
                                useMetricUnits = settings.useMetricUnits,
                                easyFlightMode = settings.easyFlightMode,
                                topCenterSlot = cockpitPillContent
                            )
                        } else if (!settings.hudEnabled && cameraMode == CameraMode.COCKPIT &&
                            cockpitFocus != CockpitFocusZone.PILOT && !telemetry.cinematicLandingActive
                        ) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .safeDrawingPadding()
                                    .padding(top = 56.dp)
                            ) {
                                cockpitPillContent()
                            }
                        }

                        if (!telemetry.cinematicLandingActive) {
                            ActiveModeBanner(
                                modeState = modeState,
                                modifier = Modifier.align(Alignment.TopStart)
                            )

                            MinimapCorner(
                                telemetry = telemetry,
                                currentRingIndex = modeState.currentRingIndex,
                                ringRaceActive = modeState.activeMode == com.example.modes.GameMode.RING_RACE,
                                onClick = { viewModel.setShowMap(true) },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .safeDrawingPadding()
                                    .padding(top = 56.dp, end = 12.dp)
                            )
                        }

                        FlightControlsOverlay(
                            telemetry = telemetry,
                            cameraMode = cameraMode,
                            hudEnabled = settings.hudEnabled,
                            clockText = clockText,
                            weatherLabel = settings.weatherPreset.displayName,
                            onJoystickChange = viewModel::setTouchStick,
                            onYawChange = viewModel::setTouchYaw,
                            onThrottleChange = viewModel::setThrottle,
                            onCycleFlaps = viewModel::cycleFlaps,
                            onToggleGear = viewModel::toggleGear,
                            onBrakesChange = viewModel::setBrakes,
                            onToggleLights = viewModel::toggleLights,
                            onToggleAutopilot = viewModel::toggleAutopilot,
                            onAdjustTrim = viewModel::adjustTrim,
                            onResetTrim = viewModel::resetTrim,
                            onCycleCamera = viewModel::cycleCamera,
                            onToggleHud = { viewModel.setHudEnabled(!settings.hudEnabled) },
                            onOpenMap = { viewModel.setShowMap(true) },
                            onOpenChecklist = { viewModel.setShowChecklist(true) },
                            onRequestAtc = viewModel::requestAtcVector,
                            onOpenReplay = viewModel::openReplay,
                            onPauseMenu = viewModel::toggleMenu,
                            easyFlightMode = settings.easyFlightMode,
                            onAutoTakeoff = viewModel::triggerAutoTakeoff,
                            onAutoLanding = viewModel::triggerAutoLanding,
                            onSkipCinematicLanding = viewModel::skipCinematicLanding,
                            onCannonChange = viewModel::setCannonHeld,
                            onFireMissile = viewModel::fireMissile,
                            timeScale = timeScale,
                            timeScaleNotice = timeScaleNotice,
                            onCycleTimeScale = viewModel::cycleTimeScale
                        )
                    }

                    // Barra de repetición cinemática 3D
                    AnimatedVisibility(
                        visible = replayActive,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.align(Alignment.BottomCenter)
                    ) {
                        ReplayControlBar(
                            playing = replayPlaying,
                            progress = replayProgress,
                            onTogglePlay = { viewModel.setReplayPlaying(!replayPlaying) },
                            onSeek = viewModel::seekReplay,
                            onClose = viewModel::closeReplay
                        )
                    }

                    // Menú limpio de 4 pasos + Créditos sobre fondo borroso estático cacheado
                    AnimatedVisibility(
                        visible = inMenu && !showSettings && !showUpgrades,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        CompositionLocalProvider(LocalMenuBackdrop provides backdropState) {
                            MainMenuOverlay(
                                menuStep = menuStep,
                                settings = settings,
                                selectedMode = modeState.activeMode,
                                clockText = clockText,
                                trafficMarkers = telemetry.trafficMarkers,
                                onChangeStep = viewModel::setMenuStep,
                                onBackStep = viewModel::navigateMenuBack,
                                onSelectAircraft = viewModel::selectAircraft,
                                onSelectAirfield = viewModel::selectAirfield,
                                onSelectMode = { mode -> viewModel.selectMode(mode, resetNow = true) },
                                onSelectWeather = viewModel::setWeatherPreset,
                                onSelectTimeOfDay = viewModel::setTimeOfDay,
                                onPurchaseUpgrade = viewModel::purchaseUpgrade,
                                onOpenSettings = { viewModel.setShowSettings(true) },
                                onFly = { viewModel.startFlight() }
                            )
                        }
                    }

                    // Reporte de puntuación de aterrizaje
                    val landingReport = modeState.landingReport
                    if (landingReport != null && !inMenu && !replayActive && !telemetry.crashed) {
                        LandingReportDialog(
                            report = landingReport,
                            onContinue = viewModel::dismissLandingReport,
                            onRetry = {
                                viewModel.dismissLandingReport()
                                viewModel.resetFlight()
                            }
                        )
                    } else if (telemetry.cinematicLandingCompleted && !inMenu && !replayActive && !telemetry.crashed) {
                        val destAf = remember(telemetry.assistTargetAirfieldCode) {
                            WorldAirfields.byCode(telemetry.assistTargetAirfieldCode)
                        }
                        AlertDialog(
                            onDismissRequest = viewModel::dismissCinematicLandingCompleted,
                            containerColor = CockpitSurface,
                            titleContentColor = TextPrimary,
                            textContentColor = TextSecondary,
                            modifier = Modifier.testTag("cinematic_landing_done_dialog"),
                            title = {
                                Text(
                                    text = "Aterrizaje completado",
                                    style = MaterialTheme.typography.titleLarge
                                )
                            },
                            text = {
                                Text(
                                    text = "Detenido en el eje central de ${destAf.name} (${destAf.code}) a 0 km/h.",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            },
                            confirmButton = {
                                Button(
                                    onClick = viewModel::dismissCinematicLandingCompleted,
                                    colors = ButtonDefaults.buttonColors(containerColor = AvionicsBlue),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("cinematic_done_continue_button")
                                ) {
                                    Text("Continuar")
                                }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = {
                                        viewModel.dismissCinematicLandingCompleted()
                                        viewModel.resetFlight()
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("cinematic_done_new_flight_button")
                                ) {
                                    Text("Nuevo vuelo", color = TextSecondary)
                                }
                            }
                        )
                    }

                    // Modal de siniestro
                    if (telemetry.crashed && !inMenu && !replayActive) {
                        CrashDialog(
                            reason = telemetry.crashReason,
                            onReplay = viewModel::openReplay,
                            onReset = viewModel::resetFlight
                        )
                    }

                    // Mapa completo interactivo
                    if (showMap) {
                        FullNavigationMapOverlay(
                            telemetry = telemetry,
                            currentRingIndex = modeState.currentRingIndex,
                            ringRaceActive = modeState.activeMode == com.example.modes.GameMode.RING_RACE,
                            onClose = { viewModel.setShowMap(false) }
                        )
                    }

                    // Selector de pista destino para aterrizaje asistido
                    if (showLandingPicker && !inMenu && !replayActive) {
                        LandingDestinationSheet(
                            telemetry = telemetry,
                            onSelectAirfield = viewModel::startAutoLandingAt,
                            onClose = { viewModel.setShowLandingPicker(false) }
                        )
                    }

                    // Checklist interactivo de despegue
                    if (showChecklist) {
                        CockpitChecklistSheet(
                            items = checklist,
                            onToggleItem = viewModel::toggleChecklistItem,
                            onReset = viewModel::resetChecklist,
                            onRequestAtc = viewModel::requestAtcVector,
                            onClose = { viewModel.setShowChecklist(false) }
                        )
                    }

                    // Panel de mejoras por aeronave
                    if (showUpgrades) {
                        UpgradesSheet(
                            settings = settings,
                            onPurchase = viewModel::purchaseUpgrade,
                            onClose = { viewModel.setShowUpgrades(false) }
                        )
                    }

                    // Ajustes completos
                    if (showSettings) {
                        SettingsSheet(
                            settings = settings,
                            thermalLabel = thermalLabel,
                            clockText = clockText,
                            autoDayCycle = autoDayCycle,
                            onQualityChange = viewModel::setQuality,
                            onWeatherChange = viewModel::setWeatherPreset,
                            onTimeOfDayChange = viewModel::setTimeOfDay,
                            onAutoDayCycleChange = viewModel::setAutoDayCycle,
                            onSensitivityChange = viewModel::setSensitivity,
                            onTiltEnabledChange = viewModel::setTiltEnabled,
                            onCalibrateTilt = viewModel::calibrateTilt,
                            onGamepadMappingChange = viewModel::setGamepadMapping,
                            onAudioEnabledChange = viewModel::setAudioEnabled,
                            onVolumeChange = viewModel::setMasterVolume,
                            onAtcEnabledChange = viewModel::setAtcVoiceEnabled,
                            onHapticsEnabledChange = viewModel::setHapticsEnabled,
                            onEasyFlightModeChange = viewModel::setEasyFlightMode,
                            onUseMetricUnitsChange = viewModel::setUseMetricUnits,
                            onClose = { viewModel.setShowSettings(false) }
                        )
                    }
                    // Pantalla de carga completa con progreso real (malla de terreno + Ultra + mapa 2.5D)
                    LoadingScreenOverlay(
                        visible = isLoading,
                        progress = loadingProgress,
                        isUltra = settings.qualityLevel == QualityLevel.ULTRA,
                        statusLabel = loadingLabel
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        glSurfaceView?.onResume()
        viewModel.onResume()
        hideSystemBars()
    }

    override fun onPause() {
        super.onPause()
        viewModel.onPause()
        glSurfaceView?.onPause()
    }

    override fun onDestroy() {
        MapReliefCache.recycle()
        super.onDestroy()
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
