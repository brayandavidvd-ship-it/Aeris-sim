package com.example.physics

import com.example.world.Airfield
import com.example.world.WorldAirfields
import com.example.world.WorldTerrainSampler
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan

/**
 * Controlador determinista de cinemática de despegue automático en 3 planos continuos:
 * - Regla estricta: solo permitido con `agl < 10.0f` y `nearestAirfieldDistM <= 1800.0`.
 * - Antes del frame 0 hace snap determinista a la cabecera de pista (+25 m adentro).
 * - Muestrea el terreno a 500..3500 m (±150 m lateral) y calcula
 *   `safeClimbAlt = max(runwayElevation + 150.0, maxTerrainAhead + 180.0)`,
 *   modulando el ángulo de ascenso (+8°..+15° según empuje/peso).
 */
class CinematicTakeoffController {

    companion object {
        const val DURATION_SEC = 11.0f
        const val MAX_AIRFIELD_DIST_M = 1800.0
        const val MAX_AGL_M = 10.0f
        const val THRESHOLD_INSET_M = 25.0
        val TERRAIN_LOOKAHEAD_M = doubleArrayOf(500.0, 1000.0, 1750.0, 2500.0, 3500.0)
        val TERRAIN_LATERAL_M = doubleArrayOf(-150.0, 0.0, 150.0)

        /** Regla única de visibilidad y activación de despegue automático. */
        fun isTakeoffAllowed(aglM: Float, nearestAirfieldDistM: Double): Boolean {
            return aglM < MAX_AGL_M && nearestAirfieldDistM <= MAX_AIRFIELD_DIST_M
        }

        /** Calcula la altitud segura de ascenso evitando montañas por delante de la pista. */
        fun computeSafeClimbAltitudeM(af: Airfield): Double {
            val thrX = af.centerX.toDouble() - af.forwardX.toDouble() * (af.lengthM.toDouble() * 0.5)
            val thrZ = af.centerZ.toDouble() - af.forwardZ.toDouble() * (af.lengthM.toDouble() * 0.5)
            var maxTerrain = af.elevationM.toDouble()
            for (d in TERRAIN_LOOKAHEAD_M) {
                for (lat in TERRAIN_LATERAL_M) {
                    val sx = (thrX + af.forwardX.toDouble() * d + af.rightX.toDouble() * lat).toFloat()
                    val sz = (thrZ + af.forwardZ.toDouble() * d + af.rightZ.toDouble() * lat).toFloat()
                    val h = WorldTerrainSampler.getSafeSurfaceHeight(sx, sz).toDouble()
                    if (h > maxTerrain) maxTerrain = h
                }
            }
            return max(af.elevationM.toDouble() + 150.0, maxTerrain + 180.0)
        }

        /** Calcula el ángulo de ascenso (+8°..+15°) según relación empuje/peso de la aeronave. */
        fun computeClimbAngleDeg(spec: AircraftSpec): Float {
            val twRatio = (spec.maxThrustN / max(1f, spec.emptyMassKg * 9.81f)).coerceIn(0.15f, 1.4f)
            return (8.0f + ((twRatio - 0.15f) / 1.25f) * 7.0f).coerceIn(8.0f, 15.0f)
        }

        /** Snap determinista del FlightState a la cabecera de pista antes del frame 0. */
        fun snapToRunwayThreshold(state: FlightState, af: Airfield, spec: AircraftSpec) {
            val thrX = af.centerX.toDouble() - af.forwardX.toDouble() * (af.lengthM.toDouble() * 0.5)
            val thrZ = af.centerZ.toDouble() - af.forwardZ.toDouble() * (af.lengthM.toDouble() * 0.5)
            val spawnX = thrX + af.forwardX.toDouble() * THRESHOLD_INSET_M
            val spawnZ = thrZ + af.forwardZ.toDouble() * THRESHOLD_INSET_M
            val spawnY = af.elevationM.toDouble() + spec.gearHeightM.toDouble()

            state.setAbsolutePosition(spawnX, spawnY, spawnZ)
            state.orientation.setFromEulerYXZ(-af.headingRad, 0f, 0f)
            state.velocity.set(0f, 0f, 0f)
            state.angularVelocity.set(0f, 0f, 0f)
            state.headingDeg = af.headingDeg
            state.pitchDeg = 0.0f
            state.rollDeg = 0.0f
            state.airspeedMs = 0f
            state.groundSpeedMs = 0f
            state.verticalSpeedMs = 0f
            state.parkingBrake = false
            state.brakes = 0f
            state.throttle = 0.0f
            state.afterburner = 0f
            state.rpmNorm = 0.18f
            state.gearTarget = 1.0f
            state.gearPosition = 1.0f
            state.flaps = 0.5f
            state.elevator = 0f
            state.aileron = 0f
            state.rudder = 0f
            state.trimPitch = 0f
            state.onGround = true
            state.onWater = false
            state.altitudeAglM = max(0f, spec.gearHeightM)
        }
    }

    var active: Boolean = false
        private set
    var progress: Float = 0f
        private set
    var phaseLabel: String = ""
        private set
    var cameraShotIndex: Int = 0
        private set
    var cameraFovDeg: Float = 42f
        private set
    var safeClimbAltM: Double = 166.0
        private set
    var climbAngleDeg: Float = 10.0f
        private set

    private var targetAirfield: Airfield? = null
    private var startX = 0.0
    private var startY = 0.0
    private var startZ = 0.0
    private var targetSpeedMs = 60f
    private var climbEndDistM = 2800.0
    private var totalDurationSec = DURATION_SEC
    private var isAmphibious = false
    private var isJet = false
    private var gearHeightM = 1.5f

    fun start(state: FlightState, af: Airfield, spec: AircraftSpec) {
        snapToRunwayThreshold(state, af, spec)

        active = true
        progress = 0f
        targetAirfield = af
        startX = state.absPosX
        startY = state.absPosY
        startZ = state.absPosZ
        safeClimbAltM = computeSafeClimbAltitudeM(af)
        climbAngleDeg = computeClimbAngleDeg(spec)
        targetSpeedMs = max(spec.stallSpeedMs * 1.45f, spec.cruiseSpeedMs * 0.72f)
        isAmphibious = spec.isAmphibious
        isJet = spec.afterburnerMultiplier > 1.05f || spec.type == AircraftType.JET
        gearHeightM = spec.gearHeightM

        val rollDist = af.lengthM.toDouble() * 0.56
        val altDelta = max(120.0, safeClimbAltM - startY)
        val tanAngle = tan(Math.toRadians(climbAngleDeg.toDouble())).coerceAtLeast(0.14)
        val climbDistNeeded = max(1100.0, altDelta / tanAngle)
        climbEndDistM = rollDist + climbDistNeeded
        // Ajustar suavemente duración si hay montañas muy altas para que la velocidad parezca natural
        val airTimeSec = (climbDistNeeded / max(32.0, targetSpeedMs * 0.88)).toFloat().coerceIn(5.5f, 16.0f)
        totalDurationSec = (5.5f + airTimeSec).coerceIn(DURATION_SEC, 21.5f)

        cameraShotIndex = 0
        cameraFovDeg = 42f
        phaseLabel = "Despegue · Potencia máxima (${af.code})"

        state.cinematicTakeoffActive = true
        state.cinematicLandingActive = false
        state.cinematicPhaseLabel = phaseLabel
    }

    fun cancel() {
        active = false
        progress = 0f
        phaseLabel = ""
        targetAirfield = null
    }

    /** Salta inmediatamente a vuelo estabilizado en `safeClimbAltM` con tren recogido. */
    fun skipToComplete(state: FlightState): Airfield? {
        val af = targetAirfield ?: return null
        val endX = startX + af.forwardX.toDouble() * climbEndDistM
        val endZ = startZ + af.forwardZ.toDouble() * climbEndDistM
        val localTerrain = WorldTerrainSampler.getSafeSurfaceHeight(endX.toFloat(), endZ.toFloat()).toDouble()
        val endY = max(safeClimbAltM, localTerrain + 180.0)
        state.setAbsolutePosition(endX, endY, endZ)
        state.velocity.set(af.forwardX * targetSpeedMs, 2.5f, af.forwardZ * targetSpeedMs)
        state.angularVelocity.set(0f, 0f, 0f)
        state.orientation.setFromEulerYXZ(-af.headingRad, Math.toRadians(3.0).toFloat(), 0f)
        state.airspeedMs = targetSpeedMs
        state.groundSpeedMs = targetSpeedMs
        state.verticalSpeedMs = 2.5f
        state.throttle = 0.78f
        state.rpmNorm = 0.82f
        state.afterburner = 0f
        state.brakes = 0f
        state.parkingBrake = false
        state.flaps = 0f
        state.gearTarget = if (isAmphibious) 1f else 0f
        state.gearPosition = if (isAmphibious) 1f else 0f
        state.onGround = false
        state.onWater = false
        state.pitchDeg = 3.0f
        state.rollDeg = 0f
        state.headingDeg = af.headingDeg
        state.altitudeAglM = max(0f, (endY - localTerrain).toFloat())
        state.assistPhase = AssistPhase.NONE
        state.cinematicTakeoffActive = false
        state.cinematicPhaseLabel = ""
        active = false
        progress = 1f
        targetAirfield = null
        return af
    }

    /** Avanza la cinemática de despegue. Devuelve true al completar y entregar control. */
    fun step(state: FlightState, dt: Float): Boolean {
        val af = targetAirfield ?: return false
        progress = (progress + dt / max(1f, totalDurationSec)).coerceIn(0f, 1f)
        val t = progress

        val rollDist = af.lengthM.toDouble() * 0.56
        val liftOffT = (5.5f / totalDurationSec).coerceIn(0.28f, 0.52f)
        val totalDist: Double
        val y: Double
        val pitchDeg: Float
        val speed: Float

        if (t < liftOffT) {
            val u = t / liftOffT
            val ease = u * u
            totalDist = rollDist * ease
            y = startY
            pitchDeg = if (u > 0.74f) ((u - 0.74f) / 0.26f) * climbAngleDeg.coerceAtMost(10f) else 0f
            speed = targetSpeedMs * 0.78f * u
            state.onGround = true
            state.onWater = false
            state.gearTarget = 1f
            state.gearPosition = 1f
            state.flaps = 0.5f
            state.throttle = (0.20f + u * 0.80f).coerceIn(0f, 1f)
            state.afterburner = if (isJet) (u * 0.9f).coerceIn(0f, 1f) else 0f
        } else {
            val u = (t - liftOffT) / (1f - liftOffT)
            val smoothClimb = (u * u * (3f - 2f * u)).toDouble()
            totalDist = rollDist + (climbEndDistM - rollDist) * u
            val sampleX = (startX + af.forwardX.toDouble() * totalDist).toFloat()
            val sampleZ = (startZ + af.forwardZ.toDouble() * totalDist).toFloat()
            val localTerrain = WorldTerrainSampler.getSafeSurfaceHeight(sampleX, sampleZ).toDouble()
            val baseClimbY = startY + (safeClimbAltM - startY) * smoothClimb
            // Nunca quedar por debajo del margen de seguridad local (terreno + 35 m progresando a +180 m)
            val terrainBuffer = (35.0 + 145.0 * u)
            y = max(baseClimbY, localTerrain + terrainBuffer)

            // Modular suavemente entre climbAngleDeg y nivelado final
            pitchDeg = when {
                u < 0.15f -> climbAngleDeg * (0.72f + (u / 0.15f) * 0.28f)
                u < 0.75f -> climbAngleDeg
                else -> climbAngleDeg * (1f - ((u - 0.75f) / 0.25f) * 0.72f)
            }.coerceIn(2.5f, 15.0f)
            speed = targetSpeedMs * (0.78f + u * 0.22f)
            state.onGround = false
            state.onWater = false
            if (!isAmphibious && u > 0.18f) {
                state.gearTarget = 0f
                state.gearPosition = (1f - ((u - 0.18f) / 0.35f)).coerceIn(0f, 1f)
            }
            state.flaps = (0.5f * (1f - u * 1.4f)).coerceIn(0f, 0.5f)
            state.throttle = if (u > 0.80f) 0.80f else 1.0f
            state.afterburner = if (isJet) (0.9f * (1f - u)).coerceIn(0f, 1f) else 0f
        }

        val shot1End = liftOffT * 0.70f
        val shot2End = liftOffT + (1f - liftOffT) * 0.42f
        cameraShotIndex = when {
            t < shot1End -> 0
            t < shot2End -> 1
            else -> 2
        }
        cameraFovDeg = when (cameraShotIndex) {
            0 -> 42f
            1 -> 48f
            else -> 56f
        }
        phaseLabel = when (cameraShotIndex) {
            0 -> "Despegue · Potencia máxima (${af.code})"
            1 -> "Despegue · Rotación en pista (${af.code})"
            else -> "Despegue · Ascenso seguro (${af.code})"
        }

        val x = startX + af.forwardX.toDouble() * totalDist
        val z = startZ + af.forwardZ.toDouble() * totalDist
        val pitchRad = Math.toRadians(pitchDeg.toDouble()).toFloat()

        state.setAbsolutePosition(x, y, z)
        state.orientation.setFromEulerYXZ(-af.headingRad, pitchRad, 0f)
        val vy = if (t >= liftOffT) speed * sin(pitchRad) else 0f
        val vh = if (t >= liftOffT) speed * kotlin.math.cos(pitchRad) else speed
        state.velocity.set(af.forwardX * vh, vy, af.forwardZ * vh)
        state.angularVelocity.set(0f, 0f, 0f)
        state.airspeedMs = speed
        state.groundSpeedMs = vh
        state.verticalSpeedMs = vy
        state.headingDeg = af.headingDeg
        state.pitchDeg = pitchDeg
        state.rollDeg = 0f
        state.parkingBrake = false
        state.brakes = 0f
        state.rpmNorm = (0.18f + state.throttle * 0.80f).coerceIn(0.18f, 0.98f)
        state.altitudeAglM = max(
            0f,
            (y - WorldTerrainSampler.getSafeSurfaceHeight(x.toFloat(), z.toFloat()).toDouble()).toFloat()
        )
        state.cinematicTakeoffActive = true
        state.cinematicPhaseLabel = phaseLabel

        if (progress >= 1f) {
            skipToComplete(state)
            return true
        }
        return false
    }

    /** Pose de cámara para los 3 planos de película de despegue. */
    fun computeCameraPose(
        state: FlightState,
        outCamPos: Vec3,
        outCamTarget: Vec3
    ) {
        val af = targetAirfield ?: WorldAirfields.nearestAirfield(state.absPosX, state.absPosZ)
        val px = state.position.x
        val py = state.position.y
        val pz = state.position.z

        when (cameraShotIndex) {
            0 -> {
                val shake = sin(progress * 110f) * 0.08f
                outCamPos.set(
                    px - af.forwardX * 11.5f + af.rightX * 5.8f,
                    py - 0.1f + shake,
                    pz - af.forwardZ * 11.5f + af.rightZ * 5.8f
                )
                outCamTarget.set(px + af.forwardX * 3.5f, py + 0.3f, pz + af.forwardZ * 3.5f)
            }
            1 -> {
                val forwardLead = 18f
                val side = 22f
                outCamPos.set(
                    px + af.forwardX * forwardLead - af.rightX * side,
                    max(af.elevationM + 2.4f, py - 0.8f),
                    pz + af.forwardZ * forwardLead - af.rightZ * side
                )
                outCamTarget.set(px + af.forwardX * 2f, py + 0.8f, pz + af.forwardZ * 2f)
            }
            else -> {
                val u = ((progress - 0.65f) / 0.35f).coerceIn(0f, 1f)
                val back = 24f + u * 16f
                val lift = 5.5f + u * 10f
                outCamPos.set(
                    px - af.forwardX * back + af.rightX * (10f + u * 6f),
                    py + lift,
                    pz - af.forwardZ * back + af.rightZ * (10f + u * 6f)
                )
                outCamTarget.set(px + af.forwardX * 10f, py + 1.5f, pz + af.forwardZ * 10f)
            }
        }
    }
}
