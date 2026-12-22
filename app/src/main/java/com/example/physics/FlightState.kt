package com.example.physics

/**
 * Fase de asistencia automática de vuelo (modo Fácil / Exploración).
 */
enum class AssistPhase {
    NONE,
    AUTO_TAKEOFF,
    AUTO_LANDING
}

/** Sub-fases deterministas para el aterrizaje asistido en 4 etapas. */
enum class AutoLandPhase {
    NONE,
    CRUISE_CLIMB,
    FINAL_ALIGN,
    GLIDESLOPE,
    FLARE_ROLLOUT
}

/**
 * Marcador 2D en pantalla para un blanco activo en modo Combate.
 */
data class CombatTargetMarker(
    val id: Int,
    val label: String,
    val kindName: String,
    val screenX: Float, // [0..1] normalizado
    val screenY: Float, // [0..1] normalizado (0 arriba, 1 abajo)
    val distanceM: Float,
    val isLocked: Boolean,
    val inFront: Boolean
)

/**
 * Estado físico completo de la aeronave (mutable y reutilizable sin asignaciones).
 * Usa origen flotante (absPosX/Y/Z en Double) sincronizado con position (Float)
 * para eliminar vibración o z-fighting en vuelos de 20–30+ km.
 */
class FlightState {
    var absPosX = 0.0
    var absPosY = 18.0
    var absPosZ = 0.0

    val position = Vec3(0f, 18f, 0f)
    val velocity = Vec3(0f, 0f, 0f)
    val orientation = Quat()
    val angularVelocity = Vec3(0f, 0f, 0f) // local: x=pitch, y=yaw, z=roll

    // Aerodinámica y planta motriz
    var airspeedMs = 0f
    var groundSpeedMs = 0f
    var verticalSpeedMs = 0f
    var altitudeAglM = 0f
    var aoaDeg = 0f
    var sideslipDeg = 0f
    var mach = 0f
    var gLoad = 1f
    var headingDeg = 0f
    var pitchDeg = 0f
    var rollDeg = 0f

    var throttle = 0f
    var rpmNorm = 0.22f
    var afterburner = 0f
    var propAngleRad = 0f
    var fuelKg = 140f
    var fuelRatio = 1f
    var engineTempC = 65f

    // Superficies de control y sistemas [0..1] o [-1..1]
    var aileron = 0f
    var elevator = 0f
    var rudder = 0f
    var flaps = 0f
    var gearPosition = 1f // 1 = desplegado, 0 = retraído
    var gearTarget = 1f
    var brakes = 0f
    var parkingBrake = true
    var lightsOn = true
    var trimPitch = 0f

    // Contacto, agua y salud
    var onGround = true
    var onWater = false
    var stallWarning = false
    var inSpin = false
    var pullUpWarning = false
    var overspeedWarning = false
    var gWarning = false
    var engineFailed = false
    var gearCollapsed = false
    var health = 1f // 1 = intacto, 0 = siniestro
    var crashed = false
    var crashReason = ""
    var lastTouchdownVsMs = 0f
    var turbulenceIntensity = 0f

    // Piloto automático y asistentes (modo Fácil)
    var autopilotEnabled = false
    var autopilotAltHold = true
    var apTargetAltM = 450f
    var apTargetHeadingDeg = 0f
    var apTargetSpeedMs = 65f
    var apAvoidingTerrain = false
    var assistPhase: AssistPhase = AssistPhase.NONE
    var autoLandPhase: AutoLandPhase = AutoLandPhase.NONE
    var assistTargetAirfieldCode: String = "SCSC"
    var cinematicTakeoffActive = false
    var cinematicLandingActive = false
    var cinematicLandingCompleted = false
    var cinematicPhaseLabel: String = ""

    fun setAbsolutePosition(x: Double, y: Double, z: Double) {
        absPosX = x
        absPosY = y
        absPosZ = z
        position.set(x.toFloat(), y.toFloat(), z.toFloat())
    }

    fun syncFloatPosition() {
        position.set(absPosX.toFloat(), absPosY.toFloat(), absPosZ.toFloat())
    }

    fun copyFrom(src: FlightState) {
        absPosX = src.absPosX
        absPosY = src.absPosY
        absPosZ = src.absPosZ
        position.set(src.position)
        velocity.set(src.velocity)
        orientation.set(src.orientation)
        angularVelocity.set(src.angularVelocity)
        airspeedMs = src.airspeedMs
        groundSpeedMs = src.groundSpeedMs
        verticalSpeedMs = src.verticalSpeedMs
        altitudeAglM = src.altitudeAglM
        aoaDeg = src.aoaDeg
        sideslipDeg = src.sideslipDeg
        mach = src.mach
        gLoad = src.gLoad
        headingDeg = src.headingDeg
        pitchDeg = src.pitchDeg
        rollDeg = src.rollDeg
        throttle = src.throttle
        rpmNorm = src.rpmNorm
        afterburner = src.afterburner
        propAngleRad = src.propAngleRad
        fuelKg = src.fuelKg
        fuelRatio = src.fuelRatio
        engineTempC = src.engineTempC
        aileron = src.aileron
        elevator = src.elevator
        rudder = src.rudder
        flaps = src.flaps
        gearPosition = src.gearPosition
        gearTarget = src.gearTarget
        brakes = src.brakes
        parkingBrake = src.parkingBrake
        lightsOn = src.lightsOn
        trimPitch = src.trimPitch
        onGround = src.onGround
        onWater = src.onWater
        stallWarning = src.stallWarning
        inSpin = src.inSpin
        pullUpWarning = src.pullUpWarning
        overspeedWarning = src.overspeedWarning
        gWarning = src.gWarning
        engineFailed = src.engineFailed
        gearCollapsed = src.gearCollapsed
        health = src.health
        crashed = src.crashed
        crashReason = src.crashReason
        lastTouchdownVsMs = src.lastTouchdownVsMs
        turbulenceIntensity = src.turbulenceIntensity
        autopilotEnabled = src.autopilotEnabled
        autopilotAltHold = src.autopilotAltHold
        apTargetAltM = src.apTargetAltM
        apTargetHeadingDeg = src.apTargetHeadingDeg
        apTargetSpeedMs = src.apTargetSpeedMs
        apAvoidingTerrain = src.apAvoidingTerrain
        assistPhase = src.assistPhase
        autoLandPhase = src.autoLandPhase
        assistTargetAirfieldCode = src.assistTargetAirfieldCode
        cinematicTakeoffActive = src.cinematicTakeoffActive
        cinematicLandingActive = src.cinematicLandingActive
        cinematicLandingCompleted = src.cinematicLandingCompleted
        cinematicPhaseLabel = src.cinematicPhaseLabel
    }

    /** Interpola suavemente entre prev y curr para el render a 60 FPS sin saltos. */
    fun interpolate(prev: FlightState, curr: FlightState, alpha: Float) {
        copyFrom(curr)
        val a = alpha.toDouble()
        absPosX = prev.absPosX + (curr.absPosX - prev.absPosX) * a
        absPosY = prev.absPosY + (curr.absPosY - prev.absPosY) * a
        absPosZ = prev.absPosZ + (curr.absPosZ - prev.absPosZ) * a
        syncFloatPosition()
        prev.velocity.lerpTo(curr.velocity, alpha, velocity)
        prev.orientation.slerpTo(curr.orientation, alpha, orientation)
        aileron = prev.aileron + (curr.aileron - prev.aileron) * alpha
        elevator = prev.elevator + (curr.elevator - prev.elevator) * alpha
        rudder = prev.rudder + (curr.rudder - prev.rudder) * alpha
        flaps = prev.flaps + (curr.flaps - prev.flaps) * alpha
        gearPosition = prev.gearPosition + (curr.gearPosition - prev.gearPosition) * alpha
        afterburner = prev.afterburner + (curr.afterburner - prev.afterburner) * alpha
    }
}

/** Snapshot inmutable y ligero enviado a Jetpack Compose (~20 Hz). */
data class TelemetryUiState(
    val aircraftType: AircraftType = AircraftType.CESSNA,
    val posX: Float = 0f,
    val posY: Float = 18f,
    val posZ: Float = 0f,
    val airspeedKt: Float = 0f,
    val airspeedKmh: Float = 0f,
    val groundSpeedKt: Float = 0f,
    val groundSpeedKmh: Float = 0f,
    val altitudeM: Float = 0f,
    val altitudeFt: Float = 0f,
    val altitudeAglM: Float = 0f,
    val altitudeAglFt: Float = 0f,
    val verticalSpeedMs: Float = 0f,
    val verticalSpeedFpm: Float = 0f,
    val headingDeg: Float = 0f,
    val cardinalLabel: String = "N",
    val pitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val aoaDeg: Float = 0f,
    val mach: Float = 0f,
    val gLoad: Float = 1f,
    val throttle: Float = 0f,
    val rpmNorm: Float = 0.2f,
    val fuelRatio: Float = 1f,
    val engineTempC: Float = 65f,
    val flaps: Float = 0f,
    val gearDown: Boolean = true,
    val brakes: Boolean = false,
    val parkingBrake: Boolean = true,
    val lightsOn: Boolean = true,
    val trimPitch: Float = 0f,
    val autopilotEnabled: Boolean = false,
    val autopilotAltHold: Boolean = true,
    val apTargetAltM: Float = 450f,
    val apTargetAltFt: Float = 1500f,
    val apTargetHeadingDeg: Float = 0f,
    val apAvoidingTerrain: Boolean = false,
    val assistPhase: AssistPhase = AssistPhase.NONE,
    val cinematicTakeoffActive: Boolean = false,
    val cinematicLandingActive: Boolean = false,
    val cinematicLandingCompleted: Boolean = false,
    val cinematicPhaseLabel: String = "",
    val onGround: Boolean = true,
    val onWater: Boolean = false,
    val stallWarning: Boolean = false,
    val inSpin: Boolean = false,
    val pullUpWarning: Boolean = false,
    val overspeedWarning: Boolean = false,
    val gWarning: Boolean = false,
    val engineFailed: Boolean = false,
    val gearCollapsed: Boolean = false,
    val health: Float = 1f,
    val crashed: Boolean = false,
    val crashReason: String = "",
    val lastTouchdownFpm: Float = 0f,
    val windSpeedKt: Float = 4f,
    val windSpeedKmh: Float = 7f,
    val windDirDeg: Float = 240f,
    val nextAirfieldCode: String = "SSSN",
    val nextAirfieldName: String = "Sierra Norte",
    val nextAirfieldDistKm: Float = 8.0f,
    val nearestAirfieldDistKm: Float = 0.0f,
    val nearestAirfieldDistM: Double = 0.0,
    val combatActive: Boolean = false,
    val combatKills: Int = 0,
    val combatScore: Int = 0,
    val combatWave: Int = 1,
    val combatLockTargetId: Int = -1,
    val combatMissileCooldownPct: Float = 1f,
    val combatMarkers: List<CombatTargetMarker> = emptyList(),
    val timeScale: Int = 1,
    val assistTargetAirfieldCode: String = "SCSC",
    val trafficMarkers: List<com.example.world.TrafficMarker> = emptyList(),
    val nearestLandmarkName: String = "Costa Sur",
    val nearestLandmarkDistKm: Float = 0f,
    val fps: Int = 60,
    val renderScale: Float = 1f
)
