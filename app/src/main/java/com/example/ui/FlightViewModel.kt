package com.example.ui

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AtcVoiceController
import com.example.audio.ProceduralAudioEngine
import com.example.data.PersistedSettings
import com.example.data.SettingsRepository
import com.example.input.ControlInput
import com.example.input.ExternalInputHandler
import com.example.input.GamepadMapping
import com.example.input.HapticFeedbackController
import com.example.input.TiltController
import com.example.modes.CombatSystem
import com.example.modes.GameMode
import com.example.modes.GameModeEvaluator
import com.example.modes.ModeUiState
import com.example.physics.AircraftCatalog
import com.example.physics.AircraftType
import com.example.physics.AircraftUpgrades
import com.example.physics.AssistPhase
import com.example.physics.AutoLandPhase
import com.example.physics.FlightPhysicsEngine
import com.example.physics.FlightState
import com.example.physics.ReplayBuffer
import com.example.physics.TelemetryUiState
import com.example.physics.UpgradeCategory
import com.example.render.CameraMode
import com.example.render.FlightRenderer
import com.example.render.QualityLevel
import com.example.ui.components.MapReliefCache
import com.example.world.Airfield
import com.example.world.AirTrafficSystem
import com.example.world.WeatherPreset
import com.example.world.WeatherState
import com.example.world.WorldAirfields
import com.example.world.WorldMacroLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Pasos del flujo de menús limpio (5 pasos + créditos). */
enum class MenuStep {
    HOME,
    HANGAR,
    MODE,
    WEATHER_TIME,
    DEPARTURE_MAP,
    CREDITS
}

/**
 * Coordinador principal (MVVM) de Aeris Sim 3.0.
 * Gestiona física 120 Hz con origen flotante, modo Fácil/Asistentes, 6 aeronaves,
 * 6 aeródromos, tráfico aéreo IA en vivo (10 aviones), aceleración segura 1x/2x/3x,
 * mejoras persistentes y modo Combate independiente.
 */
class FlightViewModel(application: Application) : AndroidViewModel(application) {
    private val fixedDt = 1f / 120f
    private var physicsAccum = 0f
    private var uiPushAccum = 0f
    private var emergencyTimer = 0f
    private var emergencyTriggered = false
    private val visitedAirfields = HashSet<String>()

    val input = ControlInput()
    val externalInput = ExternalInputHandler(input)
    val weather = WeatherState()
    val replayBuffer = ReplayBuffer(capacity = 1200)
    val physics = FlightPhysicsEngine(AircraftCatalog.cessna)
    val combatSystem = CombatSystem()
    val airTraffic = AirTrafficSystem(planeCount = 10)

    @Volatile private var cannonHeld = false
    @Volatile private var currentTimeScale = 1
    @Volatile private var landingPointsAwardedForCurrentSession = false
    @Volatile private var hasAwardedLandingSinceTakeoff = false
    private var airborneTimeSec = 0f
    private val pendingGlActions = ConcurrentLinkedQueue<() -> Unit>()

    private fun enqueueGlAction(action: () -> Unit) {
        pendingGlActions.add(action)
    }

    private fun awardCinematicLandingPointsOnce() {
        if (!landingPointsAwardedForCurrentSession) {
            landingPointsAwardedForCurrentSession = true
            hasAwardedLandingSinceTakeoff = true
            awardFlightPoints(120)
        }
    }

    private val prevState = FlightState()
    private val currState = FlightState()
    private val audioEngine = ProceduralAudioEngine()
    private val atcController = AtcVoiceController(application)
    private val tiltController = TiltController(application, input)
    private val haptics = HapticFeedbackController(application)
    private val modeEvaluator = GameModeEvaluator()
    private val settingsRepo = SettingsRepository(application)

    private val _telemetry = MutableStateFlow(TelemetryUiState())
    val telemetry: StateFlow<TelemetryUiState> = _telemetry.asStateFlow()

    private val _settings = MutableStateFlow(PersistedSettings())
    val settings: StateFlow<PersistedSettings> = _settings.asStateFlow()

    private val _modeState = MutableStateFlow(ModeUiState())
    val modeState: StateFlow<ModeUiState> = _modeState.asStateFlow()

    private val _inMenu = MutableStateFlow(true)
    val inMenu: StateFlow<Boolean> = _inMenu.asStateFlow()

    private val _menuStep = MutableStateFlow(MenuStep.HOME)
    val menuStep: StateFlow<MenuStep> = _menuStep.asStateFlow()

    private val _timeScale = MutableStateFlow(1)
    val timeScale: StateFlow<Int> = _timeScale.asStateFlow()

    private val _timeScaleNotice = MutableStateFlow<String?>(null)
    val timeScaleNotice: StateFlow<String?> = _timeScaleNotice.asStateFlow()
    private var noticeClearJob: Job? = null

    private val _showLandingPicker = MutableStateFlow(false)
    val showLandingPicker: StateFlow<Boolean> = _showLandingPicker.asStateFlow()

    private val _cameraMode = MutableStateFlow(CameraMode.ORBIT)
    val cameraMode: StateFlow<CameraMode> = _cameraMode.asStateFlow()

    private val _showPauseDialog = MutableStateFlow(false)
    val showPauseDialog: StateFlow<Boolean> = _showPauseDialog.asStateFlow()

    private val _landingToast = MutableStateFlow<String?>(null)
    val landingToast: StateFlow<String?> = _landingToast.asStateFlow()
    private var landingToastJob: Job? = null
    @Volatile private var wasTakeoffCineActive = false
    @Volatile private var wasLandingCineActive = false

    private val _showSettings = MutableStateFlow(false)
    val showSettings: StateFlow<Boolean> = _showSettings.asStateFlow()

    private val _showUpgrades = MutableStateFlow(false)
    val showUpgrades: StateFlow<Boolean> = _showUpgrades.asStateFlow()

    private val _showMap = MutableStateFlow(false)
    val showMap: StateFlow<Boolean> = _showMap.asStateFlow()

    private val _replayActive = MutableStateFlow(false)
    val replayActive: StateFlow<Boolean> = _replayActive.asStateFlow()

    private val _replayPlaying = MutableStateFlow(true)
    val replayPlaying: StateFlow<Boolean> = _replayPlaying.asStateFlow()

    private val _replayProgress = MutableStateFlow(0f)
    val replayProgress: StateFlow<Float> = _replayProgress.asStateFlow()

    private val _weatherClockText = MutableStateFlow("12:15")
    val weatherClockText: StateFlow<String> = _weatherClockText.asStateFlow()

    private val _autoDayCycle = MutableStateFlow(false)
    val autoDayCycle: StateFlow<Boolean> = _autoDayCycle.asStateFlow()

    private val _thermalStatusLabel = MutableStateFlow("Normal")
    val thermalStatusLabel: StateFlow<String> = _thermalStatusLabel.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _loadingProgress = MutableStateFlow(0f)
    val loadingProgress: StateFlow<Float> = _loadingProgress.asStateFlow()

    private val _loadingLabel = MutableStateFlow<String?>(null)
    val loadingLabel: StateFlow<String?> = _loadingLabel.asStateFlow()

    private var preloadJob: Job? = null
    private var latestFps = 60
    private var latestRenderScale = 1.0f
    private var powerManager: PowerManager? = null
    private var thermalListener: Any? = null

    val renderer: FlightRenderer

    init {
        physics.resetOnAirfield(currState, WorldAirfields.costaSur, startAirborne = false)
        prevState.copyFrom(currState)

        renderer = FlightRenderer(
            context = application,
            weather = weather,
            replayBuffer = replayBuffer,
            onFrameUpdate = ::onGlFrameUpdate,
            onFpsMeasured = { fps, scale ->
                latestFps = fps
                latestRenderScale = scale
            }
        )
        renderer.combatSystem = combatSystem
        renderer.airTraffic = airTraffic
        renderer.cinematicLanding = physics.cinematicLanding
        renderer.cinematicTakeoff = physics.cinematicTakeoff
        renderer.cameraMode = CameraMode.ORBIT
        renderer.setUseMetricUnits(_settings.value.useMetricUnits)

        audioEngine.start()
        registerThermalListener(application)
        loadPersistedSettings()
    }

    private fun loadPersistedSettings() {
        viewModelScope.launch {
            val saved = settingsRepo.settingsFlow.first()
            _settings.value = saved
            applySettingsToSystems(saved)
            val startAf = WorldAirfields.byCode(saved.selectedAirfieldCode)
            physics.resetOnAirfield(currState, startAf, startAirborne = false)
            prevState.copyFrom(currState)
            renderer.syncStateImmediately(currState)
            visitedAirfields.add(startAf.code)
            pushTelemetrySnapshot()
        }
    }

    private fun applySettingsToSystems(s: PersistedSettings) {
        physics.spec = AircraftCatalog.byType(s.aircraftType)
        physics.upgrades = s.upgradesFor(s.aircraftType)
        physics.easyFlightMode = s.easyFlightMode
        renderer.activeAircraftType = s.aircraftType
        renderer.qualityLevel = s.qualityLevel
        renderer.setUseMetricUnits(s.useMetricUnits)
        weather.applyPreset(s.weatherPreset)
        weather.timeOfDayHours = s.timeOfDayHours
        weather.updateSunVector()
        _weatherClockText.value = weather.formattedClock()

        input.sensitivity = s.sensitivity
        input.tiltEnabled = s.tiltEnabled
        tiltController.setNeutralOffsets(s.tiltNeutralPitch, s.tiltNeutralRoll)
        externalInput.gamepadMapping = s.gamepadMapping
        haptics.enabled = s.hapticsEnabled
        audioEngine.enabled = s.audioEnabled
        audioEngine.masterVolume = s.masterVolume
        audioEngine.aircraftType = s.aircraftType
        atcController.enabled = s.atcVoiceEnabled
    }

    private fun registerThermalListener(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            powerManager = pm
            val listener = PowerManager.OnThermalStatusChangedListener { status ->
                val (factor, label) = when (status) {
                    PowerManager.THERMAL_STATUS_NONE,
                    PowerManager.THERMAL_STATUS_LIGHT -> 1.0f to "Normal"
                    PowerManager.THERMAL_STATUS_MODERATE -> 0.85f to "Moderado"
                    PowerManager.THERMAL_STATUS_SEVERE -> 0.72f to "Caliente"
                    else -> 0.62f to "Límite térmico"
                }
                renderer.thermalThrottleFactor = factor
                _thermalStatusLabel.value = label
            }
            thermalListener = listener
            pm.addThermalStatusListener(listener)
        }
    }

    private fun onGlFrameUpdate(frameDt: Float, outRenderState: FlightState) {
        while (true) {
            val action = pendingGlActions.poll() ?: break
            action()
        }
        if (input.requestToggleAutopilot) {
            input.requestToggleAutopilot = false
            toggleAutopilotOnGl()
        }
        if (input.requestNextCamera) {
            input.requestNextCamera = false
            cycleCameraOnGl()
        }
        if (input.requestPause) {
            input.requestPause = false
            openPauseDialog()
        }

        weather.update(frameDt)
        if (weather.lightningTriggeredEvent && !_inMenu.value) {
            audioEngine.triggerThunder()
        }

        if (_replayActive.value) {
            if (_replayPlaying.value) {
                val next = _replayProgress.value + frameDt * 0.045f
                _replayProgress.value = if (next > 1f) 0f else next
            }
            replayBuffer.applyFrame(_replayProgress.value, outRenderState)
            audioEngine.paused = true
            return
        }

        if (_inMenu.value || _showPauseDialog.value || _isLoading.value) {
            audioEngine.paused = true
            if (_inMenu.value) airTraffic.update(frameDt)
            outRenderState.copyFrom(currState)
            return
        }

        audioEngine.paused = false
        val activeScale = currentTimeScale
        if (activeScale > 1) {
            // Bloquear mandos manuales mientras corre aceleración 2x/3x
            input.touchPitch = 0f
            input.touchRoll = 0f
            input.touchYaw = 0f
            input.brakesHeld = false
            cannonHeld = false
        }
        input.mergeAxes()

        val scaledDt = frameDt * activeScale
        airTraffic.update(scaledDt)

        physicsAccum = (physicsAccum + scaledDt).coerceAtMost(0.22f)
        var stepsRun = 0
        while (physicsAccum >= fixedDt && stepsRun < 24) {
            stepsRun++
            prevState.copyFrom(currState)
            physics.step(currState, input, weather, fixedDt)

            // Transiciones de salida de cinemáticas de despegue y aterrizaje
            if (wasTakeoffCineActive && !currState.cinematicTakeoffActive) {
                _cameraMode.value = CameraMode.ORBIT
                renderer.cameraMode = CameraMode.ORBIT
                atcController.speakAtc("Control de vuelo entregado en cámara libre.", flush = false)
            }
            wasTakeoffCineActive = currState.cinematicTakeoffActive

            if (wasLandingCineActive && !currState.cinematicLandingActive && currState.cinematicLandingCompleted) {
                awardCinematicLandingPointsOnce()
                showLandingToast(physics.cinematicLanding.lastToastSummary)
            }
            wasLandingCineActive = currState.cinematicLandingActive

            physics.assistCompletedMessage?.let { msg ->
                atcController.speakAtc(msg, flush = false)
            }

            if (!currState.onGround && !currState.onWater) {
                airborneTimeSec += fixedDt
                if (currState.altitudeAglM >= 30f || airborneTimeSec >= 15f) {
                    hasAwardedLandingSinceTakeoff = false
                }
            } else {
                airborneTimeSec = 0f
            }

            if (physics.touchdownEvent) {
                resetTimeScaleInternal("aterrizaje")
                haptics.pulseTouchdown((kotlin.math.abs(physics.touchdownVerticalSpeedMs) / 7f).coerceIn(0.2f, 1f))
                val report = modeEvaluator.evaluateLanding(currState, physics.touchdownVerticalSpeedMs)
                if (report != null && !hasAwardedLandingSinceTakeoff) {
                    hasAwardedLandingSinceTakeoff = true
                    val bonusPts = (report.score / 2).coerceAtLeast(15)
                    awardFlightPoints(bonusPts)
                    if (report.score > _settings.value.bestLandingScore) {
                        updateSettings(_settings.value.copy(bestLandingScore = report.score))
                    }
                    val praise = when {
                        report.score >= 90 -> "¡Aterrizaje impecable!"
                        report.score >= 70 -> "¡Excelente toma de pista!"
                        report.score >= 50 -> "¡Buen aterrizaje, sigue así!"
                        else -> "Aterrizaje completado. ¡Buen intento!"
                    }
                    _modeState.update { it.copy(landingReport = null) }
                    if (!currState.cinematicLandingActive) {
                        showLandingToast("+$bonusPts pts · ${report.airfieldName} · $praise")
                    }
                    atcController.speakAtc("Aterrizaje registrado en ${report.airfieldName}, ${report.score} puntos.", flush = false)
                }
            }

            if (physics.damageEvent) {
                resetTimeScaleInternal("impacto detectado")
                haptics.pulseDamage()
                audioEngine.triggerImpact(physics.damageAmount)
            }

            if (combatSystem.active) {
                combatSystem.update(currState, cannonHeld, fixedDt)
                if (combatSystem.pendingCannonEvent) audioEngine.triggerCannonPulse()
                if (combatSystem.pendingMissileEvent) audioEngine.triggerMissileLaunch()
                if (combatSystem.pendingHitEvent) {
                    audioEngine.triggerImpact(0.45f)
                    haptics.pulseTouchdown(0.35f)
                    combatSystem.lastHitLabel?.let { lbl ->
                        atcController.speakAtc(lbl, flush = false)
                    }
                }
                val pts = combatSystem.consumePendingPoints()
                if (pts > 0) {
                    awardFlightPoints(pts)
                    if (combatSystem.score > _settings.value.combatBestScore) {
                        updateSettings(_settings.value.copy(combatBestScore = combatSystem.score))
                    }
                }
            }

            physicsAccum -= fixedDt
        }

        // Regla de seguridad obligatoria: volver a 1x ante baja altura, proximidad a pista o alertas
        enforceTimeScaleSafety()

        val alpha = (physicsAccum / fixedDt).coerceIn(0f, 1f)
        outRenderState.interpolate(prevState, currState, alpha)
        replayBuffer.sample(currState, frameDt)

        audioEngine.rpmNorm = currState.rpmNorm
        audioEngine.afterburner = currState.afterburner
        audioEngine.airspeedMs = currState.airspeedMs
        audioEngine.rainIntensity = weather.preset.rainIntensity
        audioEngine.stallWarning = currState.stallWarning
        audioEngine.engineFailed = currState.engineFailed
        if (currState.stallWarning) haptics.pulseStallTick()
        if (!currState.onGround && !currState.onWater && currState.turbulenceIntensity > 0.30f) {
            haptics.pulseTurbulence(currState.turbulenceIntensity)
        }
        atcController.checkPullUpAlert(currState.pullUpWarning)

        updateGameModes(frameDt)
        checkAirfieldDiscovery()

        uiPushAccum += frameDt
        if (uiPushAccum >= 0.05f) {
            uiPushAccum = 0f
            _weatherClockText.value = weather.formattedClock()
            pushTelemetrySnapshot()
        }
    }

    private fun checkAirfieldDiscovery() {
        val af = WorldAirfields.nearestAirfield(currState.absPosX, currState.absPosZ)
        val dist = WorldAirfields.distanceToDouble(af, currState.absPosX, currState.absPosZ)
        if (dist < 1600.0 && visitedAirfields.add(af.code)) {
            awardFlightPoints(60)
            atcController.speakAtc("Llegando a ${af.name}. +60 puntos de exploración.", flush = false)
        }
    }

    private fun awardFlightPoints(amount: Int) {
        if (amount <= 0) return
        var latest: PersistedSettings? = null
        _settings.update { cur ->
            cur.copy(flightPoints = cur.flightPoints + amount).also { latest = it }
        }
        latest?.let { updated ->
            viewModelScope.launch {
                settingsRepo.save(updated)
            }
        }
    }

    private fun updateGameModes(dt: Float) {
        val m = _modeState.value
        when (m.activeMode) {
            GameMode.RING_RACE -> {
                if (!m.raceFinished && !currState.onGround) {
                    val newElapsed = m.raceElapsedSec + dt
                    if (modeEvaluator.checkRingPass(currState, m.currentRingIndex)) {
                        val nextIdx = m.currentRingIndex + 1
                        val finished = nextIdx >= m.totalRings
                        renderer.currentRingIndex = nextIdx
                        awardFlightPoints(20)
                        _modeState.update {
                            it.copy(currentRingIndex = nextIdx, raceElapsedSec = newElapsed, raceFinished = finished)
                        }
                        if (finished) {
                            awardFlightPoints(100)
                            atcController.speakAtc("¡Carrera completada en ${newElapsed.toInt()} segundos!", flush = true)
                            val prevBest = _settings.value.bestRaceTimeSec
                            if (prevBest <= 0f || newElapsed < prevBest) {
                                updateSettings(_settings.value.copy(bestRaceTimeSec = newElapsed))
                            }
                        }
                    } else {
                        _modeState.update { it.copy(raceElapsedSec = newElapsed) }
                    }
                }
            }
            GameMode.TUTORIAL -> {
                if (!m.tutorialCompleted) {
                    val easy = _settings.value.easyFlightMode
                    val nextStep = modeEvaluator.updateTutorialStep(currState, m.tutorialStepIndex, easyMode = easy)
                    if (nextStep != m.tutorialStepIndex) {
                        val done = nextStep >= 5
                        _modeState.update {
                            it.copy(
                                tutorialStepIndex = nextStep,
                                tutorialCompleted = done,
                                tutorialHint = if (done) "¡Tutorial completado!" else modeEvaluator.tutorialHint(nextStep, easyMode = easy)
                            )
                        }
                        if (done) {
                            awardFlightPoints(80)
                            updateSettings(_settings.value.copy(tutorialCompleted = true))
                            atcController.speakAtc("Tutorial completado. Buen vuelo, capitán.", flush = true)
                        }
                    }
                }
            }
            GameMode.EMERGENCY -> {
                if (!emergencyTriggered && !currState.onGround) {
                    emergencyTimer += dt
                    if (emergencyTimer >= 8f) {
                        emergencyTriggered = true
                        physics.triggerEngineFailure(currState)
                        _modeState.update { it.copy(emergencyBanner = "EMERGENCIA: Fallo de motor. Planea hasta la pista más cercana.") }
                        atcController.announceEmergency("fallo de motor")
                    }
                }
            }
            else -> Unit
        }
    }

    private fun pushTelemetrySnapshot() {
        val (destAf, destDistM) = WorldAirfields.nextDestinationFrom(currState.absPosX, currState.absPosZ)
        val (nearWp, nearWpDistM) = WorldAirfields.nearestLandmarkWaypoint(currState.absPosX, currState.absPosZ)
        val nearAf = WorldAirfields.nearestAirfield(currState.absPosX, currState.absPosZ)
        val nearAfDistM = WorldAirfields.distanceToDouble(nearAf, currState.absPosX, currState.absPosZ)
        val nearAfDistKm = (nearAfDistM / 1000.0).toFloat()
        if (_cameraMode.value == CameraMode.TOWER && nearAfDistM > 5000.0) {
            _cameraMode.value = CameraMode.ORBIT
            renderer.cameraMode = CameraMode.ORBIT
        }
        val cardinal = WorldAirfields.headingToCardinal(currState.headingDeg)
        _telemetry.value = TelemetryUiState(
            aircraftType = physics.spec.type,
            posX = currState.position.x,
            posY = currState.position.y,
            posZ = currState.position.z,
            airspeedKt = currState.airspeedMs * 1.94384f,
            airspeedKmh = currState.airspeedMs * 3.6f,
            groundSpeedKt = currState.groundSpeedMs * 1.94384f,
            groundSpeedKmh = currState.groundSpeedMs * 3.6f,
            altitudeM = currState.position.y,
            altitudeFt = currState.position.y * 3.28084f,
            altitudeAglM = currState.altitudeAglM,
            altitudeAglFt = currState.altitudeAglM * 3.28084f,
            verticalSpeedMs = currState.verticalSpeedMs,
            verticalSpeedFpm = currState.verticalSpeedMs * 196.85f,
            headingDeg = currState.headingDeg,
            cardinalLabel = cardinal,
            pitchDeg = currState.pitchDeg,
            rollDeg = currState.rollDeg,
            aoaDeg = currState.aoaDeg,
            mach = currState.mach,
            gLoad = currState.gLoad,
            throttle = currState.throttle,
            rpmNorm = currState.rpmNorm,
            fuelRatio = currState.fuelRatio,
            engineTempC = currState.engineTempC,
            flaps = currState.flaps,
            gearDown = currState.gearTarget > 0.5f,
            brakes = currState.brakes > 0.5f,
            lightsOn = currState.lightsOn,
            trimPitch = currState.trimPitch,
            autopilotEnabled = currState.autopilotEnabled,
            autopilotAltHold = currState.autopilotAltHold,
            apTargetAltM = currState.apTargetAltM,
            apTargetAltFt = currState.apTargetAltM * 3.28084f,
            apTargetHeadingDeg = currState.apTargetHeadingDeg,
            assistPhase = currState.assistPhase,
            onGround = currState.onGround,
            onWater = currState.onWater,
            stallWarning = currState.stallWarning,
            inSpin = currState.inSpin,
            pullUpWarning = currState.pullUpWarning,
            overspeedWarning = currState.overspeedWarning,
            gWarning = currState.gWarning,
            engineFailed = currState.engineFailed,
            gearCollapsed = currState.gearCollapsed,
            health = currState.health,
            crashed = currState.crashed,
            crashReason = currState.crashReason,
            lastTouchdownFpm = currState.lastTouchdownVsMs * 196.85f,
            windSpeedKt = weather.currentWindSpeedMs * 1.94384f,
            windSpeedKmh = weather.currentWindSpeedMs * 3.6f,
            windDirDeg = weather.windDirDeg(),
            nextAirfieldCode = destAf.code,
            nextAirfieldName = destAf.name,
            nextAirfieldDistKm = destDistM / 1000f,
            combatActive = combatSystem.active,
            combatKills = combatSystem.kills,
            combatScore = combatSystem.score,
            combatWave = combatSystem.wave,
            combatLockTargetId = combatSystem.lockedTargetId,
            combatMissileCooldownPct = combatSystem.missileCooldownPct,
            combatMarkers = if (combatSystem.active) renderer.latestCombatMarkers else emptyList(),
            timeScale = currentTimeScale,
            assistTargetAirfieldCode = currState.assistTargetAirfieldCode,
            trafficMarkers = airTraffic.buildMarkers(),
            nearestLandmarkName = nearWp.label,
            nearestLandmarkDistKm = nearWpDistM / 1000f,
            apAvoidingTerrain = currState.apAvoidingTerrain,
            parkingBrake = currState.parkingBrake,
            cinematicTakeoffActive = currState.cinematicTakeoffActive,
            nearestAirfieldDistKm = nearAfDistKm,
            nearestAirfieldDistM = nearAfDistM,
            cinematicLandingActive = currState.cinematicLandingActive,
            cinematicLandingCompleted = currState.cinematicLandingCompleted,
            cinematicPhaseLabel = currState.cinematicPhaseLabel,
            fps = latestFps,
            renderScale = latestRenderScale
        )
    }

    private fun enforceTimeScaleSafety() {
        if (currentTimeScale <= 1) return
        val reason = when {
            currState.crashed -> "impacto"
            currState.engineFailed -> "fallo de motor"
            currState.pullUpWarning -> "proximidad al terreno"
            currState.stallWarning -> "velocidad baja"
            currState.overspeedWarning -> "velocidad excesiva"
            currState.onGround || currState.onWater -> "en superficie"
            currState.altitudeAglM < 120f -> "altura de seguridad"
            combatSystem.active && combatSystem.lockedTargetId != -1 -> "blanco de combate blocado"
            currState.cinematicTakeoffActive -> "despegue automático"
            currState.cinematicLandingActive -> "aterrizaje cinemático"
            currState.assistPhase == AssistPhase.AUTO_LANDING -> {
                val targetAf = WorldAirfields.byCode(currState.assistTargetAirfieldCode)
                if (WorldAirfields.distanceToDouble(targetAf, currState.absPosX, currState.absPosZ) < 1500.0) {
                    "aproximación final a ${targetAf.name}"
                } else null
            }
            else -> {
                val nearAf = WorldAirfields.nearestAirfield(currState.absPosX, currState.absPosZ)
                if (WorldAirfields.distanceToDouble(nearAf, currState.absPosX, currState.absPosZ) < 1500.0) {
                    "cerca de ${nearAf.name}"
                } else null
            }
        }
        if (reason != null) {
            resetTimeScaleInternal(reason)
        }
    }

    private fun showTimeScaleNotice(msg: String) {
        _timeScaleNotice.value = msg
        noticeClearJob?.cancel()
        noticeClearJob = viewModelScope.launch {
            delay(2600L)
            _timeScaleNotice.value = null
        }
    }

    private fun resetTimeScaleInternal(reason: String) {
        if (currentTimeScale == 1) return
        currentTimeScale = 1
        _timeScale.value = 1
        showTimeScaleNotice("Velocidad 1x: $reason")
        atcController.announceTimeWarpReset(reason)
    }

    fun cycleTimeScale() {
        val next = when (currentTimeScale) {
            1 -> 2
            2 -> 3
            else -> 1
        }
        if (next > 1) {
            if (_modeState.value.activeMode == GameMode.RING_RACE) {
                currentTimeScale = 1
                _timeScale.value = 1
                showTimeScaleNotice("Velocidad normal obligatoria en carrera")
                return
            }
            if (currState.onGround || currState.onWater || currState.altitudeAglM < 180f) {
                val msg = "Sube a 180 m sobre el suelo para 2x/3x"
                showTimeScaleNotice(msg)
                atcController.speakAtc(msg, flush = false)
                return
            }
            if (currState.crashed || currState.engineFailed || currState.stallWarning || currState.pullUpWarning) {
                val msg = "2x/3x desactivado por alerta activa"
                showTimeScaleNotice(msg)
                atcController.speakAtc(msg, flush = false)
                return
            }
            // Asegurar vuelo estable: piloto automático o aterrizaje asistido activo
            if (currState.assistPhase == AssistPhase.NONE && !currState.autopilotEnabled) {
                currState.autopilotEnabled = true
                currState.autopilotAltHold = true
                currState.apTargetAltM = currState.position.y.coerceAtLeast(180f)
                currState.apTargetHeadingDeg = currState.headingDeg
                currState.apTargetSpeedMs = currState.airspeedMs.coerceAtLeast(physics.spec.cruiseSpeedMs * 0.65f)
            }
            input.touchPitch = 0f
            input.touchRoll = 0f
            input.touchYaw = 0f
            input.brakesHeld = false
            cannonHeld = false
        }
        currentTimeScale = next
        _timeScale.value = next
        pushTelemetrySnapshot()
    }

    fun setMenuStep(step: MenuStep) {
        _menuStep.value = step
        renderer.isHangarView = _inMenu.value && step == MenuStep.HANGAR
        renderer.isWeatherPreviewStep = _inMenu.value && step == MenuStep.WEATHER_TIME
    }

    fun navigateMenuBack() {
        val prev = when (_menuStep.value) {
            MenuStep.CREDITS -> MenuStep.HOME
            MenuStep.DEPARTURE_MAP -> MenuStep.WEATHER_TIME
            MenuStep.WEATHER_TIME -> MenuStep.MODE
            MenuStep.MODE -> MenuStep.HANGAR
            MenuStep.HANGAR -> MenuStep.HOME
            MenuStep.HOME -> MenuStep.HOME
        }
        setMenuStep(prev)
    }

    private fun headingToCardinal(deg: Float): String {
        val norm = ((deg % 360f) + 360f) % 360f
        val idx = ((norm + 22.5f) / 45f).toInt() % 8
        return when (idx) {
            0 -> "N"
            1 -> "NE"
            2 -> "E"
            3 -> "SE"
            4 -> "S"
            5 -> "SO"
            6 -> "O"
            else -> "NO"
        }
    }

    // ---------- Acciones de usuario ----------

    fun startFlight(mode: GameMode = _modeState.value.activeMode) {
        selectMode(mode, resetNow = true)
        currentTimeScale = 1
        _timeScale.value = 1
        _inMenu.value = false
        renderer.isMenuBackground = false
        renderer.isHangarView = false
        renderer.isWeatherPreviewStep = false
        _replayActive.value = false
        renderer.showReplayPath = false
        _showSettings.value = false
        _showUpgrades.value = false
        _showMap.value = false
        _showLandingPicker.value = false
        _showPauseDialog.value = false
        _landingToast.value = null
        _cameraMode.value = CameraMode.ORBIT
        renderer.cameraMode = CameraMode.ORBIT
        val af = WorldAirfields.byCode(_settings.value.selectedAirfieldCode)
        physics.cinematicTakeoff.cancel()
        physics.cinematicLanding.cancel()
        wasTakeoffCineActive = false
        wasLandingCineActive = false
        landingPointsAwardedForCurrentSession = false
        hasAwardedLandingSinceTakeoff = false
        airborneTimeSec = 0f
        currState.cinematicTakeoffActive = false
        currState.cinematicLandingCompleted = false
        currState.cinematicLandingActive = false
        currState.cinematicPhaseLabel = ""
        launchAsyncPreload(af, _settings.value.qualityLevel == QualityLevel.ULTRA)
        if (mode == GameMode.LANDING_CHALLENGE) {
            atcController.announceLandingClearance(af.name)
        } else if (mode == GameMode.COMBAT) {
            atcController.speakAtc("Modo combate activo. Drones y globos en patrulla frente a ${af.name}.", flush = true)
        } else {
            atcController.announceTakeoffClearance(af.name, af.headingDeg.toInt(), weather.preset)
        }
    }

    private fun launchAsyncPreload(airfield: Airfield, isUltra: Boolean) {
        preloadJob?.cancel()
        _isLoading.value = true
        _loadingProgress.value = 0.06f
        _loadingLabel.value = if (isUltra) "Preparando mundo Ultra y relieves..." else "Cargando terreno de salida..."
        preloadJob = viewModelScope.launch {
            if (isUltra) {
                _loadingLabel.value = "Generando ciudades, granjas y tráfico marítimo..."
                withContext(Dispatchers.Default) {
                    if (!renderer.isUltraWorldPrepared()) {
                        renderer.prepareUltraWorldCpu()
                    }
                }
                _loadingProgress.value = 0.42f
            } else {
                _loadingProgress.value = 0.30f
            }

            _loadingLabel.value = "Construyendo mapa 2.5D y layout del mundo..."
            withContext(Dispatchers.Default) {
                if (MapReliefCache.peek() == null) {
                    MapReliefCache.getOrBuild()
                }
                WorldMacroLayout.getOrBuild()
            }
            _loadingProgress.value = 0.62f

            _loadingLabel.value = "Sincronizando malla de terreno alrededor de ${airfield.code}..."
            val startMs = System.currentTimeMillis()
            val maxWaitMs = 4500L
            while (System.currentTimeMillis() - startMs < maxWaitMs) {
                val terrainFrac = renderer.initialTerrainProgress(airfield.centerX, airfield.centerZ, radiusChunks = 2)
                val ultraOk = !isUltra || renderer.isUltraWorldUploaded()
                val mapped = (0.62f + terrainFrac * 0.36f).coerceIn(0.62f, 0.98f)
                _loadingProgress.value = mapped
                if (terrainFrac >= 0.999f && ultraOk) break
                delay(90L)
            }
            _loadingProgress.value = 1f
            _loadingLabel.value = "Listo para despegar"
            delay(180L)
            _isLoading.value = false
        }
    }

    fun selectAirfield(code: String) {
        val af = WorldAirfields.byCode(code)
        updateSettings(_settings.value.copy(selectedAirfieldCode = af.code))
        visitedAirfields.add(af.code)
        val m = _modeState.value.activeMode
        val startAirborne = !_inMenu.value && (m == GameMode.LANDING_CHALLENGE || m == GameMode.EMERGENCY || m == GameMode.COMBAT)
        input.resetFlightControls(initialThrottle = if (startAirborne) 0.65f else 0f)
        physicsAccum = 0f
        landingPointsAwardedForCurrentSession = false
        hasAwardedLandingSinceTakeoff = false
        airborneTimeSec = 0f
        replayBuffer.clear()
        physics.resetOnAirfield(currState, af, startAirborne = startAirborne)
        prevState.copyFrom(currState)
        renderer.syncStateImmediately(currState)
        if (m == GameMode.COMBAT) {
            combatSystem.start(af)
        }
        pushTelemetrySnapshot()
    }

    fun selectAircraft(type: AircraftType) {
        var resolvedMode = _modeState.value.activeMode
        if (resolvedMode == GameMode.COMBAT && !type.isCombatCapable) {
            resolvedMode = GameMode.FREE_FLIGHT
            combatSystem.stop()
            renderer.combatModeActive = false
            _modeState.update { it.copy(activeMode = resolvedMode) }
        }
        val startAirborne = !_inMenu.value && (resolvedMode == GameMode.LANDING_CHALLENGE || resolvedMode == GameMode.EMERGENCY || resolvedMode == GameMode.COMBAT)
        physics.spec = AircraftCatalog.byType(type)
        physics.upgrades = _settings.value.upgradesFor(type)
        renderer.activeAircraftType = type
        audioEngine.aircraftType = type
        input.resetFlightControls(initialThrottle = if (startAirborne) 0.65f else 0f)
        physicsAccum = 0f
        replayBuffer.clear()
        val af = WorldAirfields.byCode(_settings.value.selectedAirfieldCode)
        physics.resetOnAirfield(currState, af, startAirborne = startAirborne)
        prevState.copyFrom(currState)
        renderer.syncStateImmediately(currState)
        updateSettings(_settings.value.copy(aircraftType = type))
        pushTelemetrySnapshot()
    }

    fun selectMode(mode: GameMode, resetNow: Boolean = true) {
        emergencyTimer = 0f
        emergencyTriggered = false
        cannonHeld = false

        // Modo Combate exclusivo para cazas: si el usuario tenía civil, cambiamos automáticamente al VX-29
        if (mode == GameMode.COMBAT && !_settings.value.aircraftType.isCombatCapable) {
            val fighterType = AircraftType.FIGHTER
            physics.spec = AircraftCatalog.byType(fighterType)
            physics.upgrades = _settings.value.upgradesFor(fighterType)
            renderer.activeAircraftType = fighterType
            audioEngine.aircraftType = fighterType
            updateSettings(_settings.value.copy(aircraftType = fighterType))
        }

        val af = if (mode == GameMode.RING_RACE) WorldAirfields.costaSur else WorldAirfields.byCode(_settings.value.selectedAirfieldCode)
        val startAirborne = mode == GameMode.LANDING_CHALLENGE || mode == GameMode.EMERGENCY || mode == GameMode.COMBAT
        renderer.isRingRaceActive = mode == GameMode.RING_RACE
        renderer.currentRingIndex = 0

        if (mode == GameMode.COMBAT) {
            combatSystem.start(af)
            renderer.combatModeActive = true
        } else {
            combatSystem.stop()
            renderer.combatModeActive = false
        }

        if (mode == GameMode.RING_RACE) {
            currentTimeScale = 1
            _timeScale.value = 1
        }
        _modeState.value = ModeUiState(
            activeMode = mode,
            tutorialStepIndex = 0,
            tutorialHint = if (mode == GameMode.TUTORIAL) modeEvaluator.tutorialHint(0, easyMode = _settings.value.easyFlightMode) else "",
            tutorialCompleted = _settings.value.tutorialCompleted
        )
        if (resetNow) {
            input.resetFlightControls(initialThrottle = if (startAirborne) 0.65f else 0f)
            physicsAccum = 0f
            landingPointsAwardedForCurrentSession = false
            hasAwardedLandingSinceTakeoff = false
            airborneTimeSec = 0f
            replayBuffer.clear()
            physics.resetOnAirfield(currState, af, startAirborne = startAirborne)
            prevState.copyFrom(currState)
            renderer.syncStateImmediately(currState)
            pushTelemetrySnapshot()
        }
    }

    fun resetFlight() {
        startFlight(_modeState.value.activeMode)
    }

    fun toggleMenu() {
        val opening = !_inMenu.value
        _inMenu.value = opening
        renderer.isMenuBackground = opening
        renderer.isHangarView = opening && _menuStep.value == MenuStep.HANGAR
        renderer.isWeatherPreviewStep = opening && _menuStep.value == MenuStep.WEATHER_TIME
        currentTimeScale = 1
        _timeScale.value = 1
        cannonHeld = false
        if (opening) {
            _showMap.value = false
            _showLandingPicker.value = false
        }
    }

    fun openPauseDialog() {
        if (_inMenu.value) return
        _showPauseDialog.value = true
        cannonHeld = false
    }

    fun resumeFromPause() {
        _showPauseDialog.value = false
    }

    fun returnToMainMenu() {
        _showPauseDialog.value = false
        _showMap.value = false
        _showLandingPicker.value = false
        _showSettings.value = false
        _showUpgrades.value = false
        _landingToast.value = null
        _replayActive.value = false
        renderer.showReplayPath = false
        currentTimeScale = 1
        _timeScale.value = 1
        cannonHeld = false
        physics.cinematicTakeoff.cancel()
        physics.cinematicLanding.cancel()
        wasTakeoffCineActive = false
        wasLandingCineActive = false
        landingPointsAwardedForCurrentSession = false
        hasAwardedLandingSinceTakeoff = false
        airborneTimeSec = 0f
        combatSystem.stop()
        renderer.combatModeActive = false
        val af = WorldAirfields.byCode(_settings.value.selectedAirfieldCode)
        input.resetFlightControls(initialThrottle = 0f)
        physicsAccum = 0f
        replayBuffer.clear()
        physics.resetOnAirfield(currState, af, startAirborne = false)
        prevState.copyFrom(currState)
        renderer.syncStateImmediately(currState)
        _cameraMode.value = CameraMode.ORBIT
        renderer.cameraMode = CameraMode.ORBIT
        _menuStep.value = MenuStep.HOME
        _inMenu.value = true
        renderer.isMenuBackground = true
        renderer.isHangarView = false
        renderer.isWeatherPreviewStep = false
        pushTelemetrySnapshot()
    }

    private fun showLandingToast(msg: String?) {
        val text = msg ?: return
        _landingToast.value = text
        landingToastJob?.cancel()
        landingToastJob = viewModelScope.launch {
            delay(4500L)
            _landingToast.value = null
        }
    }

    fun dismissLandingToast() {
        landingToastJob?.cancel()
        _landingToast.value = null
    }

    // ---------- Asistentes de despegue y aterrizaje (Modo Fácil) ----------

    fun triggerAutoTakeoff() {
        enqueueGlAction {
            if (physics.cinematicTakeoff.active) {
                physics.cinematicTakeoff.cancel()
                currState.cinematicTakeoffActive = false
                currState.assistPhase = AssistPhase.NONE
                wasTakeoffCineActive = false
                atcController.speakAtc("Asistente de despegue cancelado.", flush = false)
            } else {
                val af = WorldAirfields.nearestAirfield(currState.absPosX, currState.absPosZ)
                val nearDistM = WorldAirfields.distanceToDouble(af, currState.absPosX, currState.absPosZ)
                if (!com.example.physics.CinematicTakeoffController.isTakeoffAllowed(currState.altitudeAglM, nearDistM)) {
                    return@enqueueGlAction
                }
                input.parkingBrake = false
                input.brakesHeld = false
                input.throttle = 0f
                input.pitch = 0f
                input.roll = 0f
                input.yaw = 0f
                input.trimPitch = 0f
                input.flapsStep = 1
                input.gearTargetDown = true
                currState.parkingBrake = false
                currState.brakes = 0f
                currState.assistTargetAirfieldCode = af.code
                currState.assistPhase = AssistPhase.NONE
                currState.autoLandPhase = AutoLandPhase.NONE
                currState.autopilotEnabled = false
                currentTimeScale = 1
                _timeScale.value = 1
                physics.cinematicTakeoff.start(currState, af, physics.spec)
                prevState.copyFrom(currState)
                renderer.syncStateImmediately(currState)
                wasTakeoffCineActive = true
                atcController.speakAtc("Despegue automático iniciado.", flush = false)
            }
            pushTelemetrySnapshot()
        }
    }

    fun triggerAutoLanding() {
        enqueueGlAction {
            if (currState.assistPhase == AssistPhase.AUTO_LANDING || physics.cinematicLanding.active) {
                currState.assistPhase = AssistPhase.NONE
                currState.autoLandPhase = AutoLandPhase.NONE
                if (physics.cinematicLanding.active) {
                    physics.cinematicLanding.cancel()
                    currState.cinematicLandingActive = false
                    currState.cinematicPhaseLabel = ""
                    wasLandingCineActive = false
                }
                atcController.speakAtc("Asistente de aterrizaje cancelado.", flush = false)
                pushTelemetrySnapshot()
            } else {
                _showLandingPicker.value = true
            }
        }
    }

    fun setShowLandingPicker(show: Boolean) {
        _showLandingPicker.value = show
    }

    fun startAutoLandingAt(code: String) {
        _showLandingPicker.value = false
        landingPointsAwardedForCurrentSession = false
        enqueueGlAction {
            val af = WorldAirfields.byCode(code)
            currState.assistTargetAirfieldCode = af.code
            currState.assistPhase = AssistPhase.AUTO_LANDING
            currState.autoLandPhase = AutoLandPhase.CRUISE_CLIMB
            currState.autopilotEnabled = false
            currState.cinematicLandingCompleted = false
            currState.cinematicLandingActive = false
            currState.cinematicPhaseLabel = ""
            val hdg = WorldAirfields.bearingDeg(
                currState.absPosX,
                currState.absPosZ,
                af.centerX.toDouble(),
                af.centerZ.toDouble()
            ).roundToInt()
            val distM = WorldAirfields.distanceToDouble(af, currState.absPosX, currState.absPosZ)
            if (distM < 1500.0 && currentTimeScale > 1) {
                currentTimeScale = 1
                _timeScale.value = 1
            }
            atcController.speakAtc("Aterrizaje automático hacia ${af.name}, rumbo $hdg grados.", flush = true)
            pushTelemetrySnapshot()
        }
    }

    fun skipActiveCinematic() {
        enqueueGlAction {
            if (physics.cinematicTakeoff.active) {
                val af = physics.cinematicTakeoff.skipToComplete(currState) ?: return@enqueueGlAction
                input.throttle = currState.throttle
                input.brakesHeld = false
                input.parkingBrake = false
                input.flapsStep = 0
                input.gearTargetDown = physics.spec.isAmphibious
                wasTakeoffCineActive = false
                prevState.copyFrom(currState)
                renderer.syncStateImmediately(currState)
                _cameraMode.value = CameraMode.ORBIT
                renderer.cameraMode = CameraMode.ORBIT
                atcController.speakAtc("Despegue completado desde ${af.name}.", flush = false)
                pushTelemetrySnapshot()
                return@enqueueGlAction
            }
            skipCinematicLandingOnGl()
        }
    }

    fun skipCinematicLanding() {
        enqueueGlAction { skipCinematicLandingOnGl() }
    }

    private fun skipCinematicLandingOnGl() {
        val af = physics.cinematicLanding.skipToComplete(currState) ?: return
        input.throttle = 0f
        input.brakesHeld = false
        input.parkingBrake = true
        input.flapsStep = 2
        input.gearTargetDown = true
        wasLandingCineActive = false
        prevState.copyFrom(currState)
        renderer.syncStateImmediately(currState)
        awardCinematicLandingPointsOnce()
        showLandingToast(physics.cinematicLanding.lastToastSummary)
        atcController.speakAtc("Aterrizaje completado en ${af.name}.", flush = false)
        pushTelemetrySnapshot()
    }

    fun dismissCinematicLandingCompleted() {
        dismissLandingToast()
        enqueueGlAction {
            currState.cinematicLandingCompleted = false
            pushTelemetrySnapshot()
        }
    }

    // ---------- Mejoras por aeronave (niveles 1–5) ----------

    fun purchaseUpgrade(type: AircraftType, category: UpgradeCategory): Boolean {
        val cur = _settings.value
        val curUpgrades = cur.upgradesFor(type)
        val curLevel = curUpgrades.levelOf(category)
        val cost = AircraftUpgrades.upgradeCost(curLevel) ?: return false
        if (cur.flightPoints < cost) return false

        val nextUpgrades = curUpgrades.upgraded(category)
        val updatedMap = cur.upgrades.toMutableMap().apply { put(type, nextUpgrades) }
        val updatedSettings = cur.copy(
            flightPoints = cur.flightPoints - cost,
            upgrades = updatedMap
        )
        if (type == physics.spec.type) {
            physics.upgrades = nextUpgrades
        }
        updateSettings(updatedSettings)
        return true
    }

    // ---------- Acciones exclusivas de Combate (bloqueadas en 2x/3x) ----------

    fun setCannonHeld(held: Boolean) {
        cannonHeld = held && combatSystem.active && currentTimeScale == 1
    }

    fun fireMissile() {
        if (combatSystem.active && currentTimeScale == 1) {
            combatSystem.tryFireMissile(currState)
        }
    }

    fun cycleCamera() {
        enqueueGlAction { cycleCameraOnGl() }
    }

    private fun cycleCameraOnGl() {
        val nearAf = WorldAirfields.nearestAirfield(currState.absPosX, currState.absPosZ)
        val towerOk = WorldAirfields.distanceToDouble(nearAf, currState.absPosX, currState.absPosZ) <= 5000.0
        val modes = CameraMode.entries.filter { it != CameraMode.TOWER || towerOk }
        val idx = modes.indexOf(_cameraMode.value)
        val next = modes[(idx + 1) % modes.size]
        _cameraMode.value = next
        renderer.cameraMode = next
    }

    fun selectCameraMode(mode: CameraMode) {
        enqueueGlAction {
            if (mode == CameraMode.TOWER) {
                val nearAf = WorldAirfields.nearestAirfield(currState.absPosX, currState.absPosZ)
                if (WorldAirfields.distanceToDouble(nearAf, currState.absPosX, currState.absPosZ) > 5000.0) {
                    return@enqueueGlAction
                }
            }
            _cameraMode.value = mode
            renderer.cameraMode = mode
        }
    }

    fun setCamera(mode: CameraMode) = selectCameraMode(mode)

    fun setTouchStick(roll: Float, pitch: Float) {
        if (currentTimeScale > 1) return
        input.touchRoll = roll
        input.touchPitch = pitch
    }

    fun setTouchYaw(yaw: Float) {
        if (currentTimeScale > 1) return
        input.touchYaw = yaw
    }

    fun setThrottle(value: Float) {
        if (currentTimeScale > 1) return
        val v = value.coerceIn(0f, 1f)
        enqueueGlAction {
            if (currentTimeScale > 1) return@enqueueGlAction
            input.throttle = v
            if (v > 0.10f && (input.parkingBrake || currState.parkingBrake)) {
                input.parkingBrake = false
                currState.parkingBrake = false
            }
        }
    }

    fun cycleFlaps() {
        enqueueGlAction {
            if (currentTimeScale > 1) return@enqueueGlAction
            input.flapsStep = (input.flapsStep + 1) % 3
            pushTelemetrySnapshot()
        }
    }

    fun toggleGear() {
        enqueueGlAction {
            if (currentTimeScale > 1) return@enqueueGlAction
            input.gearTargetDown = !input.gearTargetDown
            pushTelemetrySnapshot()
        }
    }

    fun toggleParkingBrake() {
        enqueueGlAction {
            if (currentTimeScale > 1) return@enqueueGlAction
            val next = !currState.parkingBrake
            input.parkingBrake = next
            currState.parkingBrake = next
            if (!next) input.brakesHeld = false
            pushTelemetrySnapshot()
        }
    }

    fun setBrakes(held: Boolean) {
        enqueueGlAction {
            if (currentTimeScale > 1) return@enqueueGlAction
            input.brakesHeld = held
        }
    }

    fun toggleLights() {
        enqueueGlAction {
            input.lightsOn = !input.lightsOn
            pushTelemetrySnapshot()
        }
    }

    fun toggleAutopilot() {
        enqueueGlAction { toggleAutopilotOnGl() }
    }

    private fun toggleAutopilotOnGl() {
        currState.assistPhase = AssistPhase.NONE
        currState.autoLandPhase = AutoLandPhase.NONE
        currState.autopilotEnabled = !currState.autopilotEnabled
        if (currState.autopilotEnabled) {
            currState.autopilotAltHold = true
            currState.apTargetAltM = currState.position.y.coerceAtLeast(180f)
            currState.apTargetHeadingDeg = currState.headingDeg
            currState.apTargetSpeedMs = currState.airspeedMs.coerceAtLeast(physics.spec.cruiseSpeedMs * 0.65f)
            atcController.speakAtc("Piloto automático conectado.", flush = false)
        } else {
            resetTimeScaleInternal("piloto automático desconectado")
            atcController.speakAtc("Piloto automático desconectado.", flush = false)
        }
        pushTelemetrySnapshot()
    }

    fun adjustTrim(delta: Float) {
        enqueueGlAction {
            if (currentTimeScale > 1) return@enqueueGlAction
            val next = (input.trimPitch + delta).coerceIn(-1.0f, 1.0f)
            input.trimPitch = next
            currState.trimPitch = next
            if (currState.autopilotEnabled && currState.autopilotAltHold) {
                currState.autopilotAltHold = false
            }
            pushTelemetrySnapshot()
        }
    }

    fun resetTrim() {
        enqueueGlAction {
            if (currentTimeScale > 1) return@enqueueGlAction
            input.trimPitch = 0f
            currState.trimPitch = 0f
            pushTelemetrySnapshot()
        }
    }

    fun requestAtcVector() {
        val (target, distM) = WorldAirfields.nextDestinationFrom(currState.absPosX, currState.absPosZ)
        val (nearWp, nearDistM) = WorldAirfields.nearestLandmarkWaypoint(currState.absPosX, currState.absPosZ)
        val dx = target.centerX - currState.position.x
        val dz = target.centerZ - currState.position.z
        val distKm = distM / 1000f
        val hdg = ((Math.toDegrees(atan2(dx.toDouble(), -dz.toDouble())).toFloat() % 360f) + 360f) % 360f
        if (currState.onGround) {
            val af = WorldAirfields.nearestAirfield(currState.absPosX, currState.absPosZ)
            atcController.announceTakeoffClearance(af.name, hdg.toInt(), weather.preset)
        } else {
            val refName = if (nearDistM < 4500f) nearWp.label else null
            atcController.announceHeadingVector(target.name, hdg.roundToInt(), distKm, refName)
        }
    }

    fun openReplay() {
        if (replayBuffer.size() < 4) return
        replayBuffer.rebuildPathVertices()
        _replayProgress.value = 0f
        _replayPlaying.value = true
        _replayActive.value = true
        renderer.showReplayPath = true
        renderer.cameraMode = CameraMode.CINEMATIC
        _cameraMode.value = CameraMode.CINEMATIC
    }

    fun closeReplay() {
        _replayActive.value = false
        renderer.showReplayPath = false
        renderer.cameraMode = CameraMode.ORBIT
        _cameraMode.value = CameraMode.ORBIT
    }

    fun setReplayPlaying(playing: Boolean) { _replayPlaying.value = playing }
    fun seekReplay(progress: Float) { _replayProgress.value = progress.coerceIn(0f, 1f) }
    fun dismissLandingReport() { _modeState.update { it.copy(landingReport = null) } }

    fun setShowSettings(show: Boolean) { _showSettings.value = show }
    fun setShowUpgrades(show: Boolean) { _showUpgrades.value = show }
    fun setShowMap(show: Boolean) { _showMap.value = show }

    fun setUseMetricUnits(metric: Boolean) {
        renderer.setUseMetricUnits(metric)
        updateSettings(_settings.value.copy(useMetricUnits = metric))
    }

    fun setEasyFlightMode(easy: Boolean) {
        physics.easyFlightMode = easy
        if (!easy && currState.assistPhase != AssistPhase.NONE) {
            currState.assistPhase = AssistPhase.NONE
            currState.autoLandPhase = AutoLandPhase.NONE
        }
        updateSettings(_settings.value.copy(easyFlightMode = easy))
    }

    fun setWeatherPreset(preset: WeatherPreset) {
        weather.applyPreset(preset)
        updateSettings(_settings.value.copy(weatherPreset = preset))
    }

    fun setTimeOfDay(hours: Float) {
        weather.timeOfDayHours = hours.coerceIn(0f, 23.95f)
        weather.updateSunVector()
        _weatherClockText.value = weather.formattedClock()
        updateSettings(_settings.value.copy(timeOfDayHours = weather.timeOfDayHours))
    }

    fun setAutoDayCycle(enabled: Boolean) {
        weather.autoCycleEnabled = enabled
        _autoDayCycle.value = enabled
    }

    fun calibrateTilt() {
        tiltController.calibrate()
        updateSettings(
            _settings.value.copy(
                tiltNeutralPitch = tiltController.getNeutralPitch(),
                tiltNeutralRoll = tiltController.getNeutralRoll()
            )
        )
    }

    fun setTiltEnabled(enabled: Boolean) {
        input.tiltEnabled = enabled
        if (enabled) tiltController.start() else tiltController.stop()
        updateSettings(_settings.value.copy(tiltEnabled = enabled))
    }

    fun setQuality(level: QualityLevel) {
        val enteringUltra = level == QualityLevel.ULTRA && _settings.value.qualityLevel != QualityLevel.ULTRA
        renderer.qualityLevel = level
        updateSettings(_settings.value.copy(qualityLevel = level))
        if (enteringUltra) {
            val af = WorldAirfields.byCode(_settings.value.selectedAirfieldCode)
            launchAsyncPreload(af, isUltra = true)
        }
    }

    fun setSensitivity(value: Float) {
        val v = value.coerceIn(0.4f, 1.8f)
        input.sensitivity = v
        updateSettings(_settings.value.copy(sensitivity = v))
    }

    fun setGamepadMapping(mapping: GamepadMapping) {
        externalInput.gamepadMapping = mapping
        updateSettings(_settings.value.copy(gamepadMapping = mapping))
    }

    fun setAudioEnabled(enabled: Boolean) {
        audioEngine.enabled = enabled
        updateSettings(_settings.value.copy(audioEnabled = enabled))
    }

    fun setMasterVolume(vol: Float) {
        val v = vol.coerceIn(0f, 1f)
        audioEngine.masterVolume = v
        updateSettings(_settings.value.copy(masterVolume = v))
    }

    fun setAtcVoiceEnabled(enabled: Boolean) {
        atcController.enabled = enabled
        updateSettings(_settings.value.copy(atcVoiceEnabled = enabled))
    }

    fun setHapticsEnabled(enabled: Boolean) {
        haptics.enabled = enabled
        updateSettings(_settings.value.copy(hapticsEnabled = enabled))
    }

    fun setHudEnabled(enabled: Boolean) {
        updateSettings(_settings.value.copy(hudEnabled = enabled))
    }

    private fun updateSettings(updated: PersistedSettings) {
        _settings.value = updated
        viewModelScope.launch {
            settingsRepo.save(updated)
        }
    }

    fun onResume() {
        if (_settings.value.tiltEnabled) tiltController.start()
        audioEngine.paused = _inMenu.value || _replayActive.value
    }

    fun onPause() {
        cannonHeld = false
        tiltController.stop()
        audioEngine.paused = true
    }

    override fun onCleared() {
        super.onCleared()
        preloadJob?.cancel()
        tiltController.stop()
        audioEngine.stop()
        atcController.shutdown()
        renderer.release()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val listener = thermalListener as? PowerManager.OnThermalStatusChangedListener
            if (listener != null) {
                powerManager?.removeThermalStatusListener(listener)
            }
        }
    }
}
