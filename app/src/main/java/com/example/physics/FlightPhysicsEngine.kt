package com.example.physics

import com.example.input.ControlInput
import com.example.world.Airfield
import com.example.world.WeatherState
import com.example.world.WorldAirfields
import com.example.world.WorldTerrainSampler
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Motor de física aerodinámica por fuerzas a paso fijo de 120 Hz.
 * Cero asignaciones en step(): todos los vectores temporales están preasignados.
 * Soporta:
 * - Origen flotante en Double (absPosX/Y/Z) para vuelos de 20–30+ km sin jitter.
 * - Modo Fácil (auto-nivelación, auto-trim, protección de pérdida, rebotes suaves).
 * - Hidroavión anfibio (flotación, arrastre y despegue/amaraje en agua).
 * - Asistentes DESPEGAR y ATERRIZAR.
 * - Multiplicadores de mejoras por aeronave (niveles 1–5).
 */
class FlightPhysicsEngine(
    var spec: AircraftSpec = AircraftCatalog.cessna
) {
    var upgrades: AircraftUpgrades = AircraftUpgrades()
    var easyFlightMode: Boolean = true

    // Vectores temporales reutilizables
    private val tmpWind = Vec3()
    private val tmpAirVelWorld = Vec3()
    private val tmpAirVelLocal = Vec3()
    private val tmpForceWorld = Vec3()
    private val tmpForceLocal = Vec3()
    private val tmpForward = Vec3()
    private val tmpRight = Vec3()
    private val tmpUp = Vec3()
    private val tmpVelNorm = Vec3()
    private val tmpLiftDir = Vec3()
    private val tmpTmp = Vec3()

    private var simClock = 0f
    private var apTerrainCheckAccum = 0f
    private var apTerrainClearTimer = 0f
    private var apTempAvoidAltM: Float? = null
    private var apWasActive = false
    private var apRampTimer = 0f
    private var apRollFiltered = 0f
    private var apPitchFiltered = 0f
    private var apYawFiltered = 0f
    val cinematicTakeoff = CinematicTakeoffController()
    val cinematicLanding = CinematicLandingController()
    private var easyTargetBankFiltered = 0f
    private var easyTargetPitchFiltered = 0f

    // Parámetros base del piloto automático PD (expuestos para pruebas JVM)
    val apKpRoll = 0.055f
    val apKdRoll = 0.14f
    val apKpPitch = 0.07f
    val apKdPitch = 0.18f
    val apRampDurationSec = 1.5f
    val apTerrainHysteresisSec = 3.0f

    fun resetAutopilotState() {
        apTerrainCheckAccum = 0f
        apTerrainClearTimer = 0f
        apTempAvoidAltM = null
        apWasActive = false
        apRampTimer = 0f
        apRollFiltered = 0f
        apPitchFiltered = 0f
        apYawFiltered = 0f
    }

    // Eventos transitorios leídos por el coordinador (háptica, audio, puntuación)
    var touchdownEvent = false
    var touchdownVerticalSpeedMs = 0f
    var damageEvent = false
    var damageAmount = 0f
    var assistCompletedMessage: String? = null

    fun resetOnAirfield(
        state: FlightState,
        airfield: Airfield = WorldAirfields.costaSur,
        startAirborne: Boolean = false
    ) {
        state.crashed = false
        state.crashReason = ""
        state.health = 1f
        state.engineFailed = false
        state.gearCollapsed = false
        val effectiveFuelCap = spec.fuelCapacityKg * upgrades.fuelCapacityMultiplier()
        state.fuelKg = effectiveFuelCap
        state.fuelRatio = 1f
        state.engineTempC = 68f
        state.stallWarning = false
        state.inSpin = false
        state.pullUpWarning = false
        state.overspeedWarning = false
        state.gWarning = false
        state.autopilotEnabled = false
        state.autopilotAltHold = true
        state.apAvoidingTerrain = false
        resetAutopilotState()
        cinematicTakeoff.cancel()
        cinematicLanding.cancel()
        state.cinematicTakeoffActive = false
        state.cinematicLandingActive = false
        state.cinematicLandingCompleted = false
        state.cinematicPhaseLabel = ""
        state.assistPhase = AssistPhase.NONE
        state.autoLandPhase = AutoLandPhase.NONE
        state.assistTargetAirfieldCode = airfield.code
        state.lastTouchdownVsMs = 0f
        state.turbulenceIntensity = 0f
        state.angularVelocity.set(0f, 0f, 0f)
        state.aileron = 0f
        state.elevator = 0f
        state.rudder = 0f
        state.flaps = 0f
        state.brakes = if (startAirborne) 0f else 1f
        state.parkingBrake = !startAirborne
        state.trimPitch = 0f
        state.afterburner = 0f
        state.propAngleRad = 0f
        state.aoaDeg = 0f
        state.sideslipDeg = 0f
        state.gLoad = 1f
        state.verticalSpeedMs = 0f
        state.onWater = false
        assistCompletedMessage = null
        easyTargetBankFiltered = 0f
        easyTargetPitchFiltered = 0f

        if (startAirborne) {
            val sx = (airfield.centerX - airfield.forwardX * 1900f).toDouble()
            val sz = (airfield.centerZ - airfield.forwardZ * 1900f).toDouble()
            val surfaceH = WorldTerrainSampler.getSafeSurfaceHeight(sx.toFloat(), sz.toFloat())
            val sy = max(airfield.elevationM + 260f, surfaceH + 180f).toDouble()
            state.setAbsolutePosition(sx, sy, sz)
            val initSpeed = spec.cruiseSpeedMs
            state.velocity.set(airfield.forwardX * initSpeed, 0f, airfield.forwardZ * initSpeed)
            state.orientation.setFromEulerYXZ(-airfield.headingRad, -0.01f, 0f)
            state.airspeedMs = initSpeed
            state.groundSpeedMs = initSpeed
            val speedOfSound = (340.3f - state.position.y * 0.004f).coerceAtLeast(295f)
            state.mach = initSpeed / speedOfSound
            state.throttle = 0.65f
            state.rpmNorm = 0.72f
            state.gearTarget = 1f
            state.gearPosition = 1f
            state.onGround = false
        } else {
            val sx = airfield.takeoffSpawnX().toDouble()
            val sz = airfield.takeoffSpawnZ().toDouble()
            val sy = (airfield.elevationM + spec.gearHeightM).toDouble()
            state.setAbsolutePosition(sx, sy, sz)
            state.velocity.set(0f, 0f, 0f)
            state.orientation.setFromEulerYXZ(-airfield.headingRad, 0f, 0f)
            state.airspeedMs = 0f
            state.groundSpeedMs = 0f
            state.mach = 0f
            state.throttle = 0f
            state.rpmNorm = 0.22f
            state.gearTarget = 1f
            state.gearPosition = 1f
            state.onGround = true
        }
        val groundH = WorldTerrainSampler.getSafeSurfaceHeight(state.position.x, state.position.z)
        state.altitudeAglM = max(0f, state.position.y - groundH)
        state.headingDeg = state.orientation.headingDeg(tmpTmp)
        state.pitchDeg = state.orientation.pitchDeg(tmpTmp)
        state.rollDeg = state.orientation.rollDeg(tmpRight, tmpUp)
        state.apTargetAltM = max(airfield.elevationM + 350f, state.position.y + 120f)
        state.apTargetHeadingDeg = airfield.headingDeg
        state.apTargetSpeedMs = spec.cruiseSpeedMs * 0.85f
    }

    /** Ejecuta un único paso fijo de integración aerodinámica (dt = 1/120 s). */
    fun step(state: FlightState, input: ControlInput, weather: WeatherState, dt: Float) {
        touchdownEvent = false
        damageEvent = false
        damageAmount = 0f
        assistCompletedMessage = null
        simClock += dt

        if (state.crashed) {
            state.velocity.scale(0.92f)
            state.rpmNorm *= 0.94f
            state.afterburner = 0f
            return
        }

        // Actualización de sistemas discretos
        state.lightsOn = input.lightsOn
        state.gearTarget = if (input.gearTargetDown && !state.gearCollapsed) 1f else 0f
        val gearSpeed = 0.45f
        if (state.gearPosition < state.gearTarget) {
            state.gearPosition = min(state.gearTarget, state.gearPosition + gearSpeed * dt)
        } else if (state.gearPosition > state.gearTarget) {
            state.gearPosition = max(state.gearTarget, state.gearPosition - gearSpeed * dt)
        }

        val targetFlaps = input.flapsFraction()
        state.flaps += (targetFlaps - state.flaps) * min(1f, dt * 3.5f)
        // Desactivación automática del freno de estacionamiento al subir GAS > 10% o en asistentes
        if (input.throttle > 0.10f && input.parkingBrake) {
            input.parkingBrake = false
        }
        state.parkingBrake = input.parkingBrake
        state.brakes = if (input.brakesHeld || (state.onGround && state.parkingBrake)) 1f else 0f
        state.trimPitch = input.trimPitch.coerceIn(-1.0f, 1.0f)

        // Cinemática de despegue automático en 3 planos (~11 s)
        if (cinematicTakeoff.active) {
            val done = cinematicTakeoff.step(state, dt)
            if (done) {
                val af = WorldAirfields.byCode(state.assistTargetAirfieldCode)
                input.throttle = 0.78f
                input.flapsStep = 0
                input.gearTargetDown = !spec.isAmphibious
                input.parkingBrake = false
                input.brakesHeld = false
                assistCompletedMessage = "Despegue completado desde ${af.name}. Cámara Libre activa."
            }
            return
        }

        // Fase B cinemática sobre rieles (Hermite + Fase 4 de estacionamiento diferenciado)
        if (cinematicLanding.active) {
            val done = cinematicLanding.step(state, dt)
            if (cinematicLanding.touchdownHapticPending) {
                cinematicLanding.touchdownHapticPending = false
                touchdownEvent = true
                touchdownVerticalSpeedMs = -1.6f
                state.lastTouchdownVsMs = -1.6f
            }
            if (done) {
                val af = WorldAirfields.byCode(state.assistTargetAirfieldCode)
                input.throttle = 0f
                input.brakesHeld = false
                input.parkingBrake = true
                input.flapsStep = 0
                input.gearTargetDown = true
                assistCompletedMessage = cinematicLanding.lastToastSummary
                    ?: "Aterrizaje completado en ${af.name}."
            }
            return
        }

        // Mandos: asistente automático, piloto automático o piloto manual
        var cmdPitch = input.pitch
        var cmdRoll = input.roll
        var cmdYaw = input.yaw
        var cmdThrottle = input.throttle

        val manualOverride = abs(input.pitch) > 0.45f || abs(input.roll) > 0.45f
        if (state.assistPhase != AssistPhase.NONE && manualOverride) {
            state.assistPhase = AssistPhase.NONE
            state.autoLandPhase = AutoLandPhase.NONE
            state.cinematicTakeoffActive = false
            state.cinematicLandingActive = false
            state.cinematicPhaseLabel = ""
            cinematicTakeoff.cancel()
            cinematicLanding.cancel()
            assistCompletedMessage = "Asistente cancelado: control manual."
        }

        when (state.assistPhase) {
            AssistPhase.AUTO_TAKEOFF -> {
                state.apAvoidingTerrain = false
                input.parkingBrake = false
                state.parkingBrake = false
                val out = runAutoTakeoff(state, input, dt)
                cmdPitch = out.first
                cmdRoll = out.second
                cmdYaw = out.third
                cmdThrottle = input.throttle
            }
            AssistPhase.AUTO_LANDING -> {
                state.apAvoidingTerrain = false
                val af = WorldAirfields.byCode(state.assistTargetAirfieldCode)
                if (!state.onGround && !state.onWater && cinematicLanding.shouldCapture(state, af)) {
                    cinematicLanding.start(state, af, spec.gearHeightM, combatClass = spec.type.isCombatCapable)
                    state.cinematicLandingActive = true
                    state.cinematicLandingCompleted = false
                    state.cinematicPhaseLabel = cinematicLanding.phaseLabel
                    state.autoLandPhase = AutoLandPhase.GLIDESLOPE
                    input.flapsStep = 2
                    input.gearTargetDown = true
                    input.parkingBrake = false
                    return
                }
                val out = runAutoLanding(state, input, dt)
                cmdPitch = out.first
                cmdRoll = out.second
                cmdYaw = out.third
                cmdThrottle = input.throttle
            }
            AssistPhase.NONE -> {
                if (state.autopilotEnabled) {
                    if (manualOverride) {
                        state.autopilotEnabled = false
                        state.autopilotAltHold = true
                        state.apAvoidingTerrain = false
                        resetAutopilotState()
                    } else {
                        if (!apWasActive) {
                            apWasActive = true
                            apRampTimer = 0f
                            apRollFiltered = state.aileron.coerceIn(-0.4f, 0.4f)
                            apPitchFiltered = (state.elevator - state.trimPitch * 0.5f).coerceIn(-0.4f, 0.4f)
                            apYawFiltered = state.rudder.coerceIn(-0.2f, 0.2f)
                            apTerrainCheckAccum = 0.10f // evaluar terreno en el primer tick
                            apTerrainClearTimer = 0f
                        }
                        apRampTimer = min(apRampDurationSec, apRampTimer + dt)
                        val rampT = (apRampTimer / apRampDurationSec).coerceIn(0f, 1f)
                        val rampGain = rampT * rampT * (3f - 2f * rampT)

                        // Evaluación de evasión de terreno a ~10 Hz (lookahead 500–3500 m, lateral ±150 m)
                        apTerrainCheckAccum += dt
                        if (apTerrainCheckAccum >= 0.10f) {
                            val checkDt = apTerrainCheckAccum
                            apTerrainCheckAccum = 0f
                            val hRad = Math.toRadians(state.headingDeg.toDouble())
                            val fx = sin(hRad).toFloat()
                            val fz = -kotlin.math.cos(hRad).toFloat()
                            val rx = kotlin.math.cos(hRad).toFloat()
                            val rz = sin(hRad).toFloat()
                            var maxTerrainAhead = WorldTerrainSampler.getSafeSurfaceHeight(state.position.x, state.position.z)
                            val dists = floatArrayOf(500f, 1000f, 1750f, 2500f, 3500f)
                            for (d in dists) {
                                for (lat in floatArrayOf(-150f, 0f, 150f)) {
                                    val sx = state.position.x + fx * d + rx * lat
                                    val sz = state.position.z + fz * d + rz * lat
                                    val sh = WorldTerrainSampler.getSafeSurfaceHeight(sx, sz)
                                    if (sh > maxTerrainAhead) maxTerrainAhead = sh
                                }
                            }
                            val desiredAvoidAlt = maxTerrainAhead + 180f
                            val effectiveCruiseRef = if (state.autopilotAltHold) state.apTargetAltM else state.position.y
                            if (effectiveCruiseRef - maxTerrainAhead < 150f || state.position.y - maxTerrainAhead < 150f) {
                                apTempAvoidAltM = max(apTempAvoidAltM ?: 0f, desiredAvoidAlt)
                                state.apAvoidingTerrain = true
                                apTerrainClearTimer = 0f
                            } else if (state.apAvoidingTerrain) {
                                apTerrainClearTimer += checkDt
                                if (apTerrainClearTimer >= apTerrainHysteresisSec) {
                                    state.apAvoidingTerrain = false
                                    apTempAvoidAltM = null
                                    apTerrainClearTimer = 0f
                                }
                            }
                        }

                        val groundHere = WorldTerrainSampler.getSafeSurfaceHeight(state.position.x, state.position.z)
                        val activeTargetAlt = if (state.apAvoidingTerrain && apTempAvoidAltM != null) {
                            apTempAvoidAltM!!
                        } else {
                            max(state.apTargetAltM, groundHere + 150f)
                        }

                        // Ajuste leve de ganancia según clase de aeronave (evita sobreoscilación en cazas ágiles)
                        val airframeDampScale = when (spec.type) {
                            AircraftType.FIGHTER, AircraftType.STEALTH -> 0.80f
                            AircraftType.JET -> 0.90f
                            else -> 1.0f
                        }

                        // Control lateral PD + filtro paso bajo exponencial (alpha = 1 - exp(-dt * 4.5))
                        val hdgErr = wrapAngleDeg(state.apTargetHeadingDeg - state.headingDeg)
                        val targetBankDeg = if (abs(hdgErr) < 1.2f) {
                            0f
                        } else {
                            (hdgErr * 1.15f).coerceIn(-24f, 24f)
                        }
                        val rollRateDegPerSec = -Math.toDegrees(state.angularVelocity.z.toDouble()).toFloat()
                        val rawRollCmd = ((apKpRoll * airframeDampScale) * (targetBankDeg - state.rollDeg) -
                            (apKdRoll * airframeDampScale) * rollRateDegPerSec).coerceIn(-1f, 1f)
                        val alphaRoll = 1f - exp(-dt * 4.5f)
                        apRollFiltered += (rawRollCmd - apRollFiltered) * alphaRoll
                        cmdRoll = (apRollFiltered * rampGain).coerceIn(-1f, 1f)

                        // Control vertical PD + banda muerta ±4.0 m + filtro paso bajo (alpha = 1 - exp(-dt * 4.0))
                        if (state.autopilotAltHold || state.apAvoidingTerrain) {
                            val altErr = activeTargetAlt - state.position.y
                            val targetPitchDeg = if (abs(altErr) <= 4.0f) {
                                0f
                            } else {
                                (altErr * 0.09f).coerceIn(-9f, 12f)
                            }
                            val pitchRateDegPerSec = Math.toDegrees(state.angularVelocity.x.toDouble()).toFloat()
                            val rawPitchCmd = ((apKpPitch * airframeDampScale) * (targetPitchDeg - state.pitchDeg) -
                                (apKdPitch * airframeDampScale) * pitchRateDegPerSec).coerceIn(-1f, 1f)
                            val alphaPitch = 1f - exp(-dt * 4.0f)
                            apPitchFiltered += (rawPitchCmd - apPitchFiltered) * alphaPitch
                            cmdPitch = (apPitchFiltered * rampGain).coerceIn(-1f, 1f)
                        }

                        // Amortiguador ligero de guiñada (yaw damper) + coordinación mínima en viraje
                        val yawRateDegPerSec = Math.toDegrees(state.angularVelocity.y.toDouble()).toFloat()
                        val rawYawCmd = (yawRateDegPerSec * 0.018f + cmdRoll * 0.14f).coerceIn(-0.45f, 0.45f)
                        val alphaYaw = 1f - exp(-dt * 5.0f)
                        apYawFiltered += (rawYawCmd - apYawFiltered) * alphaYaw
                        cmdYaw = (apYawFiltered * rampGain).coerceIn(-0.45f, 0.45f)

                        val spdErr = state.apTargetSpeedMs - state.airspeedMs
                        val boost = if (state.apAvoidingTerrain && activeTargetAlt > state.position.y + 15f) 0.18f else 0f
                        cmdThrottle = (state.throttle + spdErr * 0.008f + boost * dt * 3f).coerceIn(0.15f, 1.0f)
                        input.throttle = cmdThrottle
                    }
                } else {
                    if (apWasActive) {
                        resetAutopilotState()
                    }
                    state.apAvoidingTerrain = false
                    if (easyFlightMode && !state.onGround && !state.onWater) {
                        val rollRateDegPerSec = -Math.toDegrees(state.angularVelocity.z.toDouble()).toFloat()
                        val pitchRateDegPerSec = Math.toDegrees(state.angularVelocity.x.toDouble()).toFloat()

                        // Límite de alabeo ±44° escalado suavemente por agilidad para todos los aviones
                        val agilityScale = 0.94f + ((spec.rollRateRad - 1.18f) / 2.47f).coerceIn(0f, 1f) * 0.10f
                        val easyBankLimitDeg = 44f * agilityScale

                        // Yugo giratorio: filtro exponencial rápido al presionar/arrastrar + amortiguación crítica al soltar
                        val rawTargetBankDeg = if (abs(input.roll) < 0.06f) 0f else (input.roll.coerceIn(-1f, 1f) * easyBankLimitDeg)
                        val bankFilterRate = if (abs(input.roll) >= 0.06f) 9.0f else 6.2f
                        val bankAlpha = 1f - exp(-dt * bankFilterRate)
                        easyTargetBankFiltered += (rawTargetBankDeg - easyTargetBankFiltered) * bankAlpha
                        val rollKp = if (abs(input.roll) >= 0.06f) 0.108f else 0.100f
                        val rollKd = 0.14f + (spec.rollRateRad - 1.2f).coerceAtLeast(0f) * 0.015f
                        cmdRoll = (rollKp * (easyTargetBankFiltered - state.rollDeg) - rollKd * rollRateDegPerSec)
                            .coerceIn(-1f, 1f)
                        if (abs(input.yaw) < 0.06f) {
                            val bankNorm = (state.rollDeg / easyBankLimitDeg).coerceIn(-1f, 1f)
                            val rollInputCoupling = if (abs(input.roll) >= 0.06f) input.roll.coerceIn(-1f, 1f) * 0.22f else 0f
                            cmdYaw = (cmdRoll * 0.34f + bankNorm * 0.18f + rollInputCoupling +
                                Math.toDegrees(state.angularVelocity.y.toDouble()).toFloat() * 0.008f)
                                .coerceIn(-0.78f, 0.78f)
                        }

                        // Botones verticales ▲/▼: cabeceo ágil (+20° subir / -16° bajar, seguro <25 m AGL) y auto-nivelado suave a 0°
                        val liftCompDeg = (abs(state.rollDeg) / easyBankLimitDeg).coerceIn(0f, 1f) * 3.2f
                        val rawTargetPitchDeg = when {
                            state.stallWarning -> -4.0f
                            input.pitch > 0.08f -> (input.pitch.coerceIn(0f, 1f) * 20.0f) + liftCompDeg
                            input.pitch < -0.08f -> {
                                val minSafePitch = if (state.altitudeAglM < 25f) 0f else -16.0f
                                (input.pitch.coerceIn(-1f, 0f) * 16.0f).coerceAtLeast(minSafePitch)
                            }
                            else -> liftCompDeg
                        }
                        val pitchFilterRate = if (abs(input.pitch) > 0.08f) 8.0f else 5.5f
                        val pitchAlpha = 1f - exp(-dt * pitchFilterRate)
                        easyTargetPitchFiltered += (rawTargetPitchDeg - easyTargetPitchFiltered) * pitchAlpha
                        val pitchKp = if (abs(input.pitch) > 0.08f) 0.115f else 0.095f
                        val pitchKd = 0.20f + (spec.pitchRateRad - 0.9f).coerceAtLeast(0f) * 0.045f
                        cmdPitch = (pitchKp * (easyTargetPitchFiltered - state.pitchDeg) - pitchKd * pitchRateDegPerSec)
                            .coerceIn(-0.98f, 0.98f)
                    } else {
                        easyTargetBankFiltered = state.rollDeg
                        easyTargetPitchFiltered = state.pitchDeg
                    }
                }
            }
        }

        // Suavizado mecánico de superficies de control (trim actúa como autoridad continua de hasta ±0.50)
        val surfResp = min(1f, dt * 11f)
        state.elevator += ((cmdPitch + state.trimPitch * 0.50f).coerceIn(-1f, 1f) - state.elevator) * surfResp
        state.aileron += (cmdRoll.coerceIn(-1f, 1f) - state.aileron) * surfResp
        state.rudder += (cmdYaw.coerceIn(-1f, 1f) - state.rudder) * surfResp

        // Planta motriz y consumo de combustible con mejoras aplicadas
        state.throttle = cmdThrottle.coerceIn(0f, 1f)
        val fuelAvailable = state.fuelKg > 0.2f && !state.engineFailed
        val targetRpm = if (fuelAvailable) 0.18f + state.throttle * 0.82f else 0f
        val rpmRate = when (spec.type) {
            AircraftType.CESSNA, AircraftType.SEAPLANE -> 2.7f
            AircraftType.TURBOPROP -> 2.1f
            AircraftType.JET -> 1.5f
            AircraftType.FIGHTER, AircraftType.STEALTH -> 1.85f
        }
        state.rpmNorm += (targetRpm - state.rpmNorm) * min(1f, dt * rpmRate)

        val abTarget = if (fuelAvailable && spec.afterburnerMultiplier > 1.05f && state.throttle > 0.88f) {
            ((state.throttle - 0.88f) / 0.12f).coerceIn(0f, 1f)
        } else 0f
        state.afterburner += (abTarget - state.afterburner) * min(1f, dt * 5f)

        val altM = max(0f, state.position.y)
        val airDensity = 1.225f * exp(-altM / 8500f)
        val thrustFactor = airDensity / 1.225f
        val effectiveMaxThrust = spec.maxThrustN * upgrades.thrustMultiplier()
        val thrustN = if (fuelAvailable) {
            effectiveMaxThrust * state.rpmNorm * (0.35f + 0.65f * thrustFactor) *
                (1f + (spec.afterburnerMultiplier - 1f) * state.afterburner)
        } else 0f

        val effectiveFuelCap = spec.fuelCapacityKg * upgrades.fuelCapacityMultiplier()
        if (fuelAvailable) {
            val burn = thrustN * spec.fuelBurnRateKgPerNs * upgrades.fuelBurnMultiplier() * dt * (1f + state.afterburner * 1.4f)
            state.fuelKg = max(0f, state.fuelKg - burn)
            state.fuelRatio = (state.fuelKg / effectiveFuelCap).coerceIn(0f, 1f)
        } else {
            state.fuelRatio = 0f
        }

        val targetTemp = if (fuelAvailable) 62f + state.rpmNorm * 145f + state.afterburner * 180f else 24f
        state.engineTempC += (targetTemp - state.engineTempC) * min(1f, dt * 0.45f)
        state.propAngleRad = (state.propAngleRad + state.rpmNorm * 95f * dt) % (PI.toFloat() * 2f)

        // Viento y turbulencia local (atenuada en modo Fácil para exploración cómoda)
        val turbScale = if (easyFlightMode) 0.42f else 1.0f
        val turb = weather.preset.turbulence * turbScale
        val turbWaveX = sin(simClock * 3.1f + state.position.z * 0.01f) * turb * 3.2f
        val turbWaveY = sin(simClock * 2.7f + state.position.x * 0.01f) * turb * 2.6f
        val turbWaveZ = sin(simClock * 3.7f) * turb * 3.0f
        state.turbulenceIntensity = turb * (0.3f + 0.7f * min(1f, state.airspeedMs / spec.cruiseSpeedMs))

        tmpWind.set(
            weather.currentWindX * (if (easyFlightMode) 0.55f else 1f) + turbWaveX,
            turbWaveY,
            weather.currentWindZ * (if (easyFlightMode) 0.55f else 1f) + turbWaveZ
        )
        tmpAirVelWorld.set(
            state.velocity.x - tmpWind.x,
            state.velocity.y - tmpWind.y,
            state.velocity.z - tmpWind.z
        )

        val airspeedSq = tmpAirVelWorld.lengthSq()
        val airspeed = sqrt(airspeedSq)
        state.airspeedMs = airspeed
        state.groundSpeedMs = sqrt(state.velocity.x * state.velocity.x + state.velocity.z * state.velocity.z)
        state.verticalSpeedMs = state.velocity.y
        val speedOfSound = (340.3f - altM * 0.004f).coerceAtLeast(295f)
        state.mach = airspeed / speedOfSound

        state.orientation.rotateToLocal(tmpAirVelWorld.x, tmpAirVelWorld.y, tmpAirVelWorld.z, tmpAirVelLocal)
        state.orientation.rotateToWorld(0f, 0f, -1f, tmpForward)
        state.orientation.rotateToWorld(1f, 0f, 0f, tmpRight)
        state.orientation.rotateToWorld(0f, 1f, 0f, tmpUp)

        // Ángulo de ataque (AoA) y resbalamiento (beta)
        val forwardSpeed = -tmpAirVelLocal.z
        val aoaRad = if (airspeed > 3f) atan2(-tmpAirVelLocal.y, max(1f, abs(forwardSpeed))) else 0f
        val sideslipRad = if (airspeed > 3f) atan2(tmpAirVelLocal.x, max(1f, abs(forwardSpeed))) else 0f
        state.aoaDeg = Math.toDegrees(aoaRad.toDouble()).toFloat()
        state.sideslipDeg = Math.toDegrees(sideslipRad.toDouble()).toFloat()

        // Detección de pérdida (stall) y barrena (spin) — protegida en modo Fácil
        val inAir = !state.onGround && !state.onWater
        val rawStall = inAir && airspeed > 6f &&
            (abs(state.aoaDeg) > spec.stallAngleDeg - 0.5f || airspeed < spec.stallSpeedMs * (1f - state.flaps * 0.14f))
        state.stallWarning = rawStall
        state.inSpin = !easyFlightMode && rawStall && abs(state.sideslipDeg) > 10f && abs(state.rollDeg) > 25f

        // Fuerzas aerodinámicas
        val massKg = spec.emptyMassKg + state.fuelKg
        val groundH = WorldTerrainSampler.getSafeSurfaceHeight(state.position.x, state.position.z)
        val agl = state.position.y - groundH
        state.altitudeAglM = max(0f, agl)

        val groundEffectFactor = if (agl < spec.wingSpanM * 0.9f) {
            1f + (1f - (agl / (spec.wingSpanM * 0.9f)).coerceIn(0f, 1f)) * 0.14f
        } else 1f

        val qDyn = 0.5f * airDensity * airspeedSq
        val cl = spec.computeCl(aoaRad, state.flaps) * groundEffectFactor
        val cd = spec.computeCd(cl, aoaRad, state.flaps, state.gearPosition) / groundEffectFactor
        val liftN = qDyn * spec.wingAreaM2 * cl
        val dragN = qDyn * spec.wingAreaM2 * cd

        tmpForceWorld.set(0f, -massKg * 9.81f, 0f)
        tmpForceWorld.addScaled(tmpForward, thrustN)

        if (airspeed > 0.5f) {
            tmpVelNorm.set(tmpAirVelWorld).scale(1f / airspeed)
            tmpForceWorld.addScaled(tmpVelNorm, -dragN)
            tmpRight.crossTo(tmpVelNorm, tmpLiftDir).normalize()
            tmpForceWorld.addScaled(tmpLiftDir, liftN)
            val sideForceN = -qDyn * spec.wingAreaM2 * 0.30f * sideslipRad
            tmpForceWorld.addScaled(tmpRight, sideForceN)
        }

        // Factor de carga G sentido por el piloto
        tmpForceLocal.set(tmpForceWorld.x, tmpForceWorld.y + massKg * 9.81f, tmpForceWorld.z)
        val accelUp = tmpForceLocal.dot(tmpUp) / massKg
        state.gLoad += ((accelUp / 9.81f) - state.gLoad) * min(1f, dt * 10f)

        // Avisos estructurales (en modo Fácil no rompe el avión por exceso puntual de G/velocidad)
        state.overspeedWarning = airspeed > spec.vneMs * upgrades.speedLimitMultiplier()
        state.gWarning = state.gLoad > spec.positiveGLimit * 0.92f || state.gLoad < spec.negativeGLimit * 0.92f
        if (!easyFlightMode) {
            if (state.overspeedWarning) {
                applyDamage(state, 0.06f * dt, "Sobreesfuerzo aerodinámico")
            }
            if (state.gLoad > spec.positiveGLimit * 1.15f || state.gLoad < spec.negativeGLimit * 1.25f) {
                applyDamage(state, 0.14f * dt, "Sobrecarga estructural G")
            }
        }

        // Integración lineal
        val invMass = 1f / massKg
        state.velocity.x += tmpForceWorld.x * invMass * dt
        state.velocity.y += tmpForceWorld.y * invMass * dt
        state.velocity.z += tmpForceWorld.z * invMass * dt

        // Asistencia suave de velocidad vertical al mantener ▲/▼ en modo Fácil (sin afectar PA ni modo Realista)
        if (easyFlightMode && !state.autopilotEnabled && inAir && airspeed > spec.stallSpeedMs * 0.9f) {
            if (input.pitch > 0.08f && !state.stallWarning) {
                val climbAssist = input.pitch.coerceIn(0f, 1f) * (7.5f + spec.cruiseSpeedMs * 0.045f)
                state.velocity.y += (climbAssist - state.velocity.y).coerceAtLeast(0f) * (1f - exp(-dt * 2.4f))
            } else if (input.pitch < -0.08f && state.altitudeAglM >= 25f) {
                val sinkAssist = input.pitch.coerceIn(-1f, 0f) * (6.5f + spec.cruiseSpeedMs * 0.04f)
                state.velocity.y += (sinkAssist - state.velocity.y).coerceAtMost(0f) * (1f - exp(-dt * 2.4f))
            }
        }

        // Respuesta rotacional con agilidad mejorada y amortiguación en modo Fácil
        val agility = upgrades.agilityMultiplier()
        val controlAuth = (airspeed / (spec.stallSpeedMs * 1.1f)).coerceIn(0.08f, 1.35f)
        val speedTrim = if (airspeed > spec.cruiseSpeedMs * 1.4f) 0.72f else 1f
        var targetPitchRate = state.elevator * spec.pitchRateRad * agility * controlAuth * speedTrim
        var targetRollRate = -state.aileron * spec.rollRateRad * agility * controlAuth * speedTrim
        var targetYawRate = -state.rudder * spec.yawRateRad * agility * controlAuth

        if (inAir && airspeed > 10f) {
            val stability = upgrades.stabilityMultiplier() * (if (easyFlightMode) 1.35f else 1f)
            targetPitchRate -= aoaRad * 0.25f * stability
            targetYawRate -= sideslipRad * 0.65f * stability
            val turnCoordFactor = if (easyFlightMode && !state.autopilotEnabled) 0.85f * 1.7f else 0.85f
            targetYawRate -= sin(Math.toRadians(state.rollDeg.toDouble())).toFloat() * (9.81f / max(22f, airspeed)) * turnCoordFactor
        }

        // Protección contra pérdida y barrena en modo Fácil
        if (state.stallWarning) {
            if (easyFlightMode) {
                if (state.pitchDeg > 4f) targetPitchRate -= 0.42f
                targetRollRate += Math.toRadians(state.rollDeg.toDouble()).toFloat() * 1.5f
            } else {
                targetPitchRate -= 0.75f
                if (state.inSpin) {
                    targetRollRate += 1.65f * (if (state.rollDeg >= 0f) 1f else -1f)
                    targetYawRate += 0.95f * (if (state.rollDeg >= 0f) -1f else 1f)
                }
            }
        }

        // Limitar cabeceo y alabeo extremos en modo Fácil cuando no hay asistente
        if (easyFlightMode && inAir && state.assistPhase == AssistPhase.NONE) {
            if (state.rollDeg > 55f && targetRollRate < 0f) targetRollRate = 0.6f
            if (state.rollDeg < -55f && targetRollRate > 0f) targetRollRate = -0.6f
            if (state.pitchDeg > 35f && targetPitchRate > 0f) targetPitchRate = -0.5f
            if (state.pitchDeg < -30f && targetPitchRate < 0f) targetPitchRate = 0.5f
        }

        if (inAir && turb > 0.05f) {
            targetRollRate += sin(simClock * 4.3f) * turb * 0.35f
            targetPitchRate += sin(simClock * 3.5f + 1f) * turb * 0.22f
        }

        if (state.onGround || state.onWater) {
            val taxiTurn = -state.rudder * (state.groundSpeedMs * 0.045f).coerceIn(0f, 0.95f)
            targetYawRate = taxiTurn
            targetRollRate = Math.toRadians(state.rollDeg.toDouble()).toFloat() * 4.2f
            if (state.elevator < -0.1f && state.pitchDeg < 0.5f) {
                targetPitchRate = max(0f, targetPitchRate)
            }
        }

        val angResp = min(1f, dt * (if (easyFlightMode) 9.5f else 8.0f))
        state.angularVelocity.x += (targetPitchRate - state.angularVelocity.x) * angResp
        state.angularVelocity.y += (targetYawRate - state.angularVelocity.y) * angResp
        state.angularVelocity.z += (targetRollRate - state.angularVelocity.z) * angResp

        state.orientation.integrateLocalOmega(
            state.angularVelocity.x,
            state.angularVelocity.y,
            state.angularVelocity.z,
            dt
        )

        // Integración de posición en Double (origen flotante para 20–30+ km sin jitter)
        state.absPosX += (state.velocity.x * dt).toDouble()
        state.absPosY += (state.velocity.y * dt).toDouble()
        state.absPosZ += (state.velocity.z * dt).toDouble()
        state.syncFloatPosition()

        // Contacto con suelo / agua / tren o flotadores
        handleGroundContact(state, massKg, dt)

        // Sincronizar Double en caso de corrección de altura
        state.absPosX = state.position.x.toDouble()
        state.absPosY = state.position.y.toDouble()
        state.absPosZ = state.position.z.toDouble()

        // Métricas de actitud y navegación
        state.headingDeg = state.orientation.headingDeg(tmpTmp)
        state.pitchDeg = state.orientation.pitchDeg(tmpTmp)
        state.rollDeg = state.orientation.rollDeg(tmpRight, tmpUp)

        state.pullUpWarning = !state.onGround && !state.onWater && state.gearPosition < 0.8f &&
            state.altitudeAglM < 130f && state.verticalSpeedMs < -8.5f
    }

    /** Asistente de despegue: acelera, mantiene eje de pista, rota suavemente y recoge el tren. */
    private fun runAutoTakeoff(state: FlightState, input: ControlInput, dt: Float): Triple<Float, Float, Float> {
        val af = WorldAirfields.byCode(state.assistTargetAirfieldCode)
        input.flapsStep = 1 // 50%
        input.brakesHeld = false
        input.throttle = min(1f, input.throttle + dt * 0.85f)

        val hdgErr = wrapAngleDeg(af.headingDeg - state.headingDeg)
        val yawCmd = (hdgErr * 0.08f).coerceIn(-0.45f, 0.45f)
        val rollCmd = (-state.rollDeg * 0.06f).coerceIn(-0.5f, 0.5f)
        val vrSpeed = spec.stallSpeedMs * 1.18f

        var pitchCmd = 0f
        if (state.onGround || state.onWater) {
            if (state.airspeedMs >= vrSpeed) {
                pitchCmd = ((9.5f - state.pitchDeg) * 0.14f).coerceIn(0f, 0.72f)
            }
        } else {
            pitchCmd = ((11.0f - state.pitchDeg) * 0.12f).coerceIn(-0.4f, 0.65f)
            if (state.altitudeAglM > 42f && !spec.isAmphibious) {
                input.gearTargetDown = false
            }
            if (state.altitudeAglM > 140f) {
                input.flapsStep = 0
                input.throttle = 0.75f
                state.assistPhase = AssistPhase.NONE
                state.autopilotEnabled = true
                state.autopilotAltHold = true
                state.apTargetAltM = max(af.elevationM + 260f, state.position.y + 40f)
                state.apTargetHeadingDeg = state.headingDeg
                state.apTargetSpeedMs = spec.cruiseSpeedMs * 0.85f
                assistCompletedMessage = "Despegue completado. Piloto automático activo."
            }
        }
        return Triple(pitchCmd, rollCmd, yawCmd)
    }

    /**
     * Asistente de aterrizaje confiable en 4 fases:
     * 1) CRUISE_CLIMB: muestrea terreno 1–4 km adelante y asciende sobre cumbres hacia IAF (~3 km detrás de cabecera).
     * 2) FINAL_ALIGN: reduce velocidad, flaps 50%, tren abajo y alinea al eje con tolerancias firmes (<=15° y <=120 m).
     * 3) GLIDESLOPE: senda de descenso constante (~3.7°), flaps 100%, piso seguro terreno+25 m.
     * 4) FLARE_ROLLOUT: recogida suave <=12 m AGL, gases 0%, eje con timón y frenado <=5 km/h.
     */
    private fun runAutoLanding(state: FlightState, input: ControlInput, dt: Float): Triple<Float, Float, Float> {
        val af = WorldAirfields.byCode(state.assistTargetAirfieldCode)
        val tdX = af.centerX - af.forwardX * (af.lengthM * 0.5f - 150f)
        val tdZ = af.centerZ - af.forwardZ * (af.lengthM * 0.5f - 150f)
        val iafX = af.centerX - af.forwardX * (af.lengthM * 0.5f + 3000f)
        val iafZ = af.centerZ - af.forwardZ * (af.lengthM * 0.5f + 3000f)

        val relTdX = state.position.x - tdX
        val relTdZ = state.position.z - tdZ
        val alongFromTd = relTdX * af.forwardX + relTdZ * af.forwardZ
        val crossTrack = relTdX * af.rightX + relTdZ * af.rightZ
        val distToTd = sqrt(relTdX * relTdX + relTdZ * relTdZ)
        val distToIaf = sqrt((iafX - state.position.x) * (iafX - state.position.x) + (iafZ - state.position.z) * (iafZ - state.position.z))
        val hdgDiffToRunway = abs(wrapAngleDeg(af.headingDeg - state.headingDeg))

        // Rodaje en pista / agua tras el contacto (Fase 4)
        if (state.onGround || state.onWater) {
            state.autoLandPhase = AutoLandPhase.FLARE_ROLLOUT
            input.throttle = 0f
            input.brakesHeld = true
            input.flapsStep = 2
            input.gearTargetDown = true
            val hdgErr = wrapAngleDeg(af.headingDeg - state.headingDeg - (crossTrack * 0.12f).coerceIn(-12f, 12f))
            val yawCmd = (hdgErr * 0.055f).coerceIn(-0.45f, 0.45f)
            val rollCmd = (-state.rollDeg * 0.08f).coerceIn(-0.35f, 0.35f)
            val pitchCmd = (-state.pitchDeg * 0.09f).coerceIn(-0.25f, 0.15f)
            if (state.groundSpeedMs <= 1.39f) {
                input.brakesHeld = false
                state.assistPhase = AssistPhase.NONE
                state.autoLandPhase = AutoLandPhase.NONE
                assistCompletedMessage = "Aterrizaje completado en ${af.name}."
            }
            return Triple(pitchCmd, rollCmd, yawCmd)
        }

        // Muestreo de terreno anticipado (1–4 km) a lo largo de la ruta hacia IAF y frente al avión
        val dirToIafX = if (distToIaf > 1f) (iafX - state.position.x) / distToIaf else af.forwardX
        val dirToIafZ = if (distToIaf > 1f) (iafZ - state.position.z) / distToIaf else af.forwardZ
        val fwdX = kotlin.math.sin(Math.toRadians(state.headingDeg.toDouble())).toFloat()
        val fwdZ = -kotlin.math.cos(Math.toRadians(state.headingDeg.toDouble())).toFloat()
        var maxRouteTerrainH = WorldTerrainSampler.getSafeSurfaceHeight(state.position.x, state.position.z)
        val lookLimit = min(4000f, max(1200f, distToIaf))
        for (stepIdx in 1..6) {
            val d = lookLimit * (stepIdx / 6f)
            val shRoute = WorldTerrainSampler.getSafeSurfaceHeight(
                state.position.x + dirToIafX * d,
                state.position.z + dirToIafZ * d
            )
            if (shRoute > maxRouteTerrainH) maxRouteTerrainH = shRoute
            if (d <= 2200f) {
                val shFwd = WorldTerrainSampler.getSafeSurfaceHeight(
                    state.position.x + fwdX * d,
                    state.position.z + fwdZ * d
                )
                if (shFwd > maxRouteTerrainH) maxRouteTerrainH = shFwd
            }
        }
        val safeCruiseAltM = max(af.elevationM + 350f, maxRouteTerrainH + 180f)

        // Inicialización o transiciones de fase
        if (state.autoLandPhase == AutoLandPhase.NONE) {
            val alreadyLinedUp = alongFromTd in -3800f..-350f &&
                abs(crossTrack) <= 120f &&
                hdgDiffToRunway <= 15f &&
                maxRouteTerrainH < af.elevationM + 140f
            state.autoLandPhase = if (alreadyLinedUp) AutoLandPhase.GLIDESLOPE else AutoLandPhase.CRUISE_CLIMB
        }

        when (state.autoLandPhase) {
            AutoLandPhase.CRUISE_CLIMB -> {
                val clearOfRidges = state.position.y >= maxRouteTerrainH + 85f
                val nearIaf = distToIaf < 1350f || (alongFromTd in -3900f..-1100f && abs(crossTrack) < 950f)
                if (nearIaf && clearOfRidges) {
                    state.autoLandPhase = AutoLandPhase.FINAL_ALIGN
                }
            }
            AutoLandPhase.FINAL_ALIGN -> {
                // Si se pasó el umbral o está muy desviado cerca de pista, re-captura IAF sin girar en círculos
                if (alongFromTd > -350f || (alongFromTd > -900f && (abs(crossTrack) > 260f || hdgDiffToRunway > 38f))) {
                    state.autoLandPhase = AutoLandPhase.CRUISE_CLIMB
                } else if (hdgDiffToRunway <= 15f && abs(crossTrack) <= 120f && alongFromTd < -420f) {
                    state.autoLandPhase = AutoLandPhase.GLIDESLOPE
                }
            }
            AutoLandPhase.GLIDESLOPE -> {
                if (state.altitudeAglM <= 12f && alongFromTd in -af.lengthM * 0.60f..af.lengthM * 0.55f) {
                    state.autoLandPhase = AutoLandPhase.FLARE_ROLLOUT
                } else if (alongFromTd > af.lengthM * 0.55f || abs(crossTrack) > 260f) {
                    state.autoLandPhase = AutoLandPhase.CRUISE_CLIMB
                }
            }
            AutoLandPhase.FLARE_ROLLOUT, AutoLandPhase.NONE -> Unit
        }

        var targetHeading = af.headingDeg
        var maxBankDeg = 25f
        var targetAlt = safeCruiseAltM
        var targetSpeed = spec.cruiseSpeedMs * 0.72f
        var targetPitchOverride: Float? = null

        when (state.autoLandPhase) {
            AutoLandPhase.CRUISE_CLIMB -> {
                input.flapsStep = 0
                input.gearTargetDown = spec.isAmphibious && WorldTerrainSampler.getHeight(state.position.x, state.position.z) < 0f
                input.brakesHeld = false
                val br = atan2(iafX - state.position.x, -(iafZ - state.position.z))
                targetHeading = ((Math.toDegrees(br.toDouble()).toFloat()) + 360f) % 360f
                maxBankDeg = 26f
                // Al acercarse al IAF sin obstáculos, desciende gradualmente a altura de captura (~310 m sobre pista)
                val captureAlt = max(af.elevationM + 310f, maxRouteTerrainH + 160f)
                targetAlt = if (distToIaf < 2600f) captureAlt else safeCruiseAltM
                targetSpeed = if (distToIaf < 2400f) min(spec.cruiseSpeedMs * 0.62f, spec.stallSpeedMs * 1.48f) else spec.cruiseSpeedMs * 0.80f
            }
            AutoLandPhase.FINAL_ALIGN -> {
                input.flapsStep = 1 // 50%
                input.gearTargetDown = true
                input.brakesHeld = false
                // Punto de intercepción adelantado sobre el eje para capturar suavemente sin sobrepasar
                val interceptAlong = (alongFromTd + 850f).coerceIn(-3400f, -500f)
                val aimX = tdX + af.forwardX * interceptAlong
                val aimZ = tdZ + af.forwardZ * interceptAlong
                val br = atan2(aimX - state.position.x, -(aimZ - state.position.z))
                val interceptHdg = ((Math.toDegrees(br.toDouble()).toFloat()) + 360f) % 360f
                val centerlineHdg = (af.headingDeg + (-crossTrack * 0.11f).coerceIn(-32f, 32f) + 360f) % 360f
                targetHeading = if (abs(crossTrack) > 160f) interceptHdg else centerlineHdg
                maxBankDeg = 22f
                val distRem = max(0f, -alongFromTd)
                val glideCaptureAlt = af.elevationM + spec.gearHeightM + min(340f, max(220f, distRem * 0.068f))
                val groundHere = WorldTerrainSampler.getSafeSurfaceHeight(state.position.x, state.position.z)
                targetAlt = max(glideCaptureAlt, max(groundHere + 110f, maxRouteTerrainH + 90f))
                targetSpeed = min(spec.cruiseSpeedMs * 0.56f, spec.stallSpeedMs * 1.36f)
            }
            AutoLandPhase.GLIDESLOPE -> {
                input.flapsStep = 2 // 100%
                input.gearTargetDown = true
                input.brakesHeld = false
                targetHeading = (af.headingDeg + (-crossTrack * 0.16f).coerceIn(-18f, 18f) + 360f) % 360f
                maxBankDeg = 16f
                val distRem = max(0f, -alongFromTd)
                val glideAlt = af.elevationM + spec.gearHeightM + distRem * 0.0647f // ~3.7°
                val aheadH = WorldTerrainSampler.getSafeSurfaceHeight(
                    state.position.x + af.forwardX * 320f,
                    state.position.z + af.forwardZ * 320f
                )
                val underH = WorldTerrainSampler.getSafeSurfaceHeight(state.position.x, state.position.z)
                val floorAlt = if (distRem > 380f) max(aheadH, underH) + 25f else af.elevationM
                targetAlt = max(glideAlt, floorAlt)
                targetSpeed = spec.stallSpeedMs * 1.22f
            }
            AutoLandPhase.FLARE_ROLLOUT -> {
                input.flapsStep = 2
                input.gearTargetDown = true
                input.brakesHeld = false
                targetHeading = (af.headingDeg + (-crossTrack * 0.14f).coerceIn(-10f, 10f) + 360f) % 360f
                maxBankDeg = 8f
                targetSpeed = spec.stallSpeedMs * 1.02f
                targetPitchOverride = if (state.altitudeAglM > 3.5f) 4.2f else 2.8f
            }
            AutoLandPhase.NONE -> Unit
        }

        val hdgErr = wrapAngleDeg(targetHeading - state.headingDeg)
        val targetRoll = (hdgErr * 1.15f).coerceIn(-maxBankDeg, maxBankDeg)
        val rollCmd = ((targetRoll - state.rollDeg) * 0.065f).coerceIn(-0.55f, 0.55f)
        val yawCmd = (hdgErr * 0.032f).coerceIn(-0.35f, 0.35f)

        val desiredPitchDeg = targetPitchOverride ?: run {
            val altErr = targetAlt - state.position.y
            val baseDescent = if (state.autoLandPhase == AutoLandPhase.GLIDESLOPE) -2.4f else 0f
            (altErr * 0.11f + baseDescent).coerceIn(-9f, 12f)
        }
        val pitchCmd = ((desiredPitchDeg - state.pitchDeg) * 0.12f).coerceIn(-0.58f, 0.58f)

        if (state.autoLandPhase == AutoLandPhase.FLARE_ROLLOUT) {
            input.throttle = 0f
        } else {
            val spdErr = targetSpeed - state.airspeedMs
            if (spdErr < -8f) {
                // Corte de gases si llega pasado de velocidad para evitar sobrevuelos/giros infinitos
                input.throttle = 0.02f
            } else {
                input.throttle = (input.throttle + spdErr * 0.016f * dt * 10f).coerceIn(0.04f, 0.85f)
            }
        }
        return Triple(pitchCmd, rollCmd, yawCmd)
    }

    private fun handleGroundContact(state: FlightState, massKg: Float, dt: Float) {
        val rawTerrainH = WorldTerrainSampler.getHeight(state.position.x, state.position.z)
        val overWater = rawTerrainH < WorldTerrainSampler.SEA_LEVEL
        val surfaceH = max(WorldTerrainSampler.SEA_LEVEL, rawTerrainH)
        val gearClearance = if (spec.isAmphibious && overWater) {
            1.45f // Altura de flotadores sobre el agua
        } else if (state.gearPosition > 0.35f && !state.gearCollapsed) {
            spec.gearHeightM
        } else 0.72f
        val targetBottom = surfaceH + gearClearance
        val wasOnSurface = state.onGround || state.onWater

        if (state.position.y <= targetBottom) {
            val penetration = targetBottom - state.position.y
            state.position.y = targetBottom

            if (overWater) {
                if (spec.isAmphibious) {
                    // Flotación suave para el hidroavión anfibio C-206
                    state.onWater = true
                    state.onGround = false
                    if (!wasOnSurface && state.velocity.y < -0.6f) {
                        touchdownEvent = true
                        touchdownVerticalSpeedMs = state.velocity.y
                        state.lastTouchdownVsMs = state.velocity.y
                    }
                    state.velocity.y = max(0f, state.velocity.y * 0.55f + penetration * 2.4f)
                    // Arrastre hidrodinámico al deslizar sobre agua
                    val waterDrag = (0.045f + state.brakes * 0.22f) * 9.81f
                    alignHorizontalGroundMotion(state, waterDrag, dt)
                    return
                } else {
                    state.onGround = true
                    state.onWater = false
                    if (easyFlightMode || state.assistPhase == AssistPhase.AUTO_LANDING) {
                        // Rebote suave de seguridad en modo Fácil o auto-landing
                        state.velocity.y = max(5.5f, abs(state.velocity.y) * 0.5f)
                        state.onGround = false
                        touchdownEvent = true
                        touchdownVerticalSpeedMs = -3f
                        return
                    }
                    if (state.groundSpeedMs > 8f) {
                        triggerCrash(state, "Amaraje forzoso en mar abierto")
                        return
                    }
                }
            } else {
                state.onGround = true
                state.onWater = false
            }

            // Detección de toque de aterrizaje en tierra/pista
            if (!wasOnSurface && state.velocity.y < -0.6f) {
                val vs = abs(state.velocity.y)
                touchdownEvent = true
                touchdownVerticalSpeedMs = state.velocity.y
                state.lastTouchdownVsMs = state.velocity.y

                val inSafeAutoLandCorridor = state.assistPhase == AssistPhase.AUTO_LANDING &&
                    abs(state.rollDeg) <= 35f &&
                    (state.autoLandPhase == AutoLandPhase.FLARE_ROLLOUT ||
                        state.autoLandPhase == AutoLandPhase.GLIDESLOPE ||
                        WorldAirfields.findRunwayUnder(state.position.x, state.position.z) != null)

                if (easyFlightMode || inSafeAutoLandCorridor) {
                    if (inSafeAutoLandCorridor && state.gearPosition < 0.8f) {
                        state.gearPosition = 1f
                        state.gearCollapsed = false
                    }
                    // En modo Fácil / corredor seguro de auto-landing no hay siniestro por toque firme
                    if (vs > (if (inSafeAutoLandCorridor) 8.5f else 6.5f)) {
                        state.velocity.y = min(4.0f, vs * 0.35f)
                        state.onGround = false
                        return
                    }
                } else {
                    if (state.gearPosition < 0.45f) {
                        applyDamage(state, 0.35f, "Aterrizaje sin tren desplegado")
                        state.gearCollapsed = true
                    } else if (vs > 9.5f) {
                        triggerCrash(state, "Impacto violento al aterrizar")
                        return
                    } else if (vs > 5.0f) {
                        applyDamage(state, ((vs - 4.5f) * 0.08f).coerceAtMost(0.45f), "Aterrizaje brusco")
                    }
                    if (abs(state.rollDeg) > 22f) {
                        applyDamage(state, 0.25f, "Ala tocó pista")
                    }
                }
            }

            // Suspensión muelle-amortiguador
            val springAccel = (penetration * spec.gearSpringK - state.velocity.y * spec.gearDampingC) / massKg
            state.velocity.y = max(0f, state.velocity.y + max(0f, springAccel) * dt)

            if (state.parkingBrake && !overWater && state.groundSpeedMs <= 2.0f) {
                // Freno de estacionamiento fijo a baja velocidad: mantiene el avión inmóvil en pista
                state.velocity.set(0f, 0f, 0f)
                state.angularVelocity.set(0f, 0f, 0f)
                state.airspeedMs = 0f
                state.groundSpeedMs = 0f
                state.brakes = 1f
            } else {
                if (state.parkingBrake && !overWater) {
                    state.brakes = 1f
                }
                val onRunway = WorldAirfields.findRunwayUnder(state.position.x, state.position.z) != null
                val rollingFriction = (if (onRunway) 0.022f else 0.088f) +
                    (if (state.gearCollapsed) 0.32f else 0f)
                val brakeDecel = state.brakes * spec.maxBrakeDecel * upgrades.brakeMultiplier() + rollingFriction * 9.81f
                alignHorizontalGroundMotion(state, brakeDecel, dt)
            }
        } else if (state.position.y > targetBottom + 0.35f) {
            state.onGround = false
            state.onWater = false
        }
    }

    private fun alignHorizontalGroundMotion(state: FlightState, brakeDecel: Float, dt: Float) {
        state.orientation.rotateToWorld(0f, 0f, -1f, tmpForward)
        tmpForward.y = 0f
        val fwdLen = tmpForward.length()
        if (fwdLen > 1e-4f) {
            tmpForward.scale(1f / fwdLen)
        } else {
            tmpForward.set(0f, 0f, -1f)
        }
        tmpRight.set(-tmpForward.z, 0f, tmpForward.x)

        val fwdSpeed = state.velocity.x * tmpForward.x + state.velocity.z * tmpForward.z
        val sideSpeed = state.velocity.x * tmpRight.x + state.velocity.z * tmpRight.z

        val newFwd = if (abs(fwdSpeed) > brakeDecel * dt) {
            fwdSpeed - sign(fwdSpeed) * brakeDecel * dt
        } else 0f
        val newSide = sideSpeed * max(0f, 1f - dt * 6.5f)

        state.velocity.x = tmpForward.x * newFwd + tmpRight.x * newSide
        state.velocity.z = tmpForward.z * newFwd + tmpRight.z * newSide
    }

    private fun applyDamage(state: FlightState, amount: Float, reason: String) {
        if (amount <= 0f) return
        state.health = max(0f, state.health - amount)
        damageEvent = true
        damageAmount = amount
        if (state.health <= 0f) {
            triggerCrash(state, reason)
        }
    }

    private fun triggerCrash(state: FlightState, reason: String) {
        state.health = 0f
        state.crashed = true
        state.crashReason = reason
        state.throttle = 0f
        state.afterburner = 0f
        damageEvent = true
        damageAmount = 1f
    }

    fun triggerEngineFailure(state: FlightState) {
        state.engineFailed = true
    }

    private fun wrapAngleDeg(deg: Float): Float {
        var a = deg % 360f
        if (a > 180f) a -= 360f
        if (a < -180f) a += 360f
        return a
    }
}
