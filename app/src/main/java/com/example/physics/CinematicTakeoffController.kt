package com.example.physics

import com.example.world.Airfield
import com.example.world.WorldAirfields
import com.example.world.WorldTerrainSampler
import kotlin.math.max
import kotlin.math.sin

/**
 * Controlador determinista de cinemática de despegue automático (~11.0 s) en 3 planos continuos:
 * - Plano 1 (0%–35%): cámara baja lateral-trasera cerca de motores/hélice viendo empuje máximo y rodaje.
 * - Plano 2 (35%–70%): cámara a ras de pista lateral-frontal siguiendo aceleración y rotación del morro.
 * - Plano 3 (70%–100%): seguimiento amplio ascendente mientras guarda el tren y estabiliza sobre >80 m AGL,
 *   devolviendo el control suavemente al usuario en cámara Libre.
 */
class CinematicTakeoffController {

    companion object {
        const val DURATION_SEC = 11.0f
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

    private var targetAirfield: Airfield? = null
    private var startX = 0f
    private var startY = 0f
    private var startZ = 0f
    private var targetSpeedMs = 60f
    private var isAmphibious = false
    private var isJet = false
    private var gearHeightM = 1.5f

    fun start(state: FlightState, af: Airfield, spec: AircraftSpec) {
        active = true
        progress = 0f
        targetAirfield = af
        startX = state.position.x
        startY = af.elevationM + spec.gearHeightM
        startZ = state.position.z
        targetSpeedMs = max(spec.stallSpeedMs * 1.45f, spec.cruiseSpeedMs * 0.72f)
        isAmphibious = spec.isAmphibious
        isJet = spec.afterburnerMultiplier > 1.05f || spec.type == AircraftType.JET
        gearHeightM = spec.gearHeightM
        cameraShotIndex = 0
        cameraFovDeg = 42f
        phaseLabel = "Despegue · Potencia máxima (${af.code})"

        state.parkingBrake = false
        state.brakes = 0f
        state.lightsOn = true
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

    /** Salta inmediatamente a vuelo estabilizado sobre >95 m AGL con tren recogido. */
    fun skipToComplete(state: FlightState): Airfield? {
        val af = targetAirfield ?: return null
        val climbDist = af.lengthM * 0.85f + 950f
        val endX = af.centerX + af.forwardX * climbDist
        val endZ = af.centerZ + af.forwardZ * climbDist
        val endY = max(af.elevationM + 105f, WorldTerrainSampler.getSafeSurfaceHeight(endX, endZ) + 95f)
        state.setAbsolutePosition(endX.toDouble(), endY.toDouble(), endZ.toDouble())
        state.velocity.set(af.forwardX * targetSpeedMs, 4.5f, af.forwardZ * targetSpeedMs)
        state.angularVelocity.set(0f, 0f, 0f)
        state.orientation.setFromEulerYXZ(-af.headingRad, Math.toRadians(5.0).toFloat(), 0f)
        state.airspeedMs = targetSpeedMs
        state.groundSpeedMs = targetSpeedMs
        state.verticalSpeedMs = 4.5f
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
        state.pitchDeg = 5.0f
        state.rollDeg = 0f
        state.headingDeg = af.headingDeg
        state.altitudeAglM = max(0f, endY - WorldTerrainSampler.getSafeSurfaceHeight(endX, endZ))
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
        progress = (progress + dt / DURATION_SEC).coerceIn(0f, 1f)
        val t = progress

        val rollDist = af.lengthM * 0.56f
        val endDist = af.lengthM * 0.85f + 950f
        val totalDist: Float
        val y: Float
        val pitchDeg: Float
        val speed: Float
        val liftOffT = 0.50f

        if (t < liftOffT) {
            val u = t / liftOffT
            val ease = u * u
            totalDist = rollDist * ease
            y = af.elevationM + gearHeightM
            pitchDeg = if (u > 0.74f) ((u - 0.74f) / 0.26f) * 9.5f else 0f
            speed = targetSpeedMs * 0.78f * u
            state.onGround = true
            state.onWater = false
            state.gearTarget = 1f
            state.gearPosition = 1f
            state.flaps = 0.5f
            state.throttle = (0.35f + u * 0.65f).coerceIn(0f, 1f)
            state.afterburner = if (isJet) (u * 0.9f).coerceIn(0f, 1f) else 0f
        } else {
            val u = (t - liftOffT) / (1f - liftOffT)
            val smoothClimb = u * u * (3f - 2f * u)
            totalDist = rollDist + (endDist - rollDist) * u
            val targetClimbY = af.elevationM + 105f
            y = max(
                af.elevationM + gearHeightM + (targetClimbY - (af.elevationM + gearHeightM)) * smoothClimb,
                WorldTerrainSampler.getSafeSurfaceHeight(
                    startX + af.forwardX * totalDist,
                    startZ + af.forwardZ * totalDist
                ) + gearHeightM
            )
            pitchDeg = if (u < 0.65f) 10.5f else 10.5f - ((u - 0.65f) / 0.35f) * 5.5f
            speed = targetSpeedMs * (0.78f + u * 0.22f)
            state.onGround = false
            state.onWater = false
            if (!isAmphibious && u > 0.22f) {
                state.gearTarget = 0f
                state.gearPosition = (1f - ((u - 0.22f) / 0.45f)).coerceIn(0f, 1f)
            }
            state.flaps = (0.5f * (1f - u)).coerceIn(0f, 0.5f)
            state.throttle = if (u > 0.75f) 0.80f else 1.0f
            state.afterburner = if (isJet) (0.9f * (1f - u)).coerceIn(0f, 1f) else 0f
        }

        cameraShotIndex = when {
            t < 0.35f -> 0
            t < 0.70f -> 1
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

        val x = startX + af.forwardX * totalDist
        val z = startZ + af.forwardZ * totalDist
        val pitchRad = Math.toRadians(pitchDeg.toDouble()).toFloat()

        state.setAbsolutePosition(x.toDouble(), y.toDouble(), z.toDouble())
        state.orientation.setFromEulerYXZ(-af.headingRad, pitchRad, 0f)
        state.velocity.set(af.forwardX * speed, if (t >= liftOffT) speed * 0.14f else 0f, af.forwardZ * speed)
        state.angularVelocity.set(0f, 0f, 0f)
        state.airspeedMs = speed
        state.groundSpeedMs = speed
        state.verticalSpeedMs = state.velocity.y
        state.headingDeg = af.headingDeg
        state.pitchDeg = pitchDeg
        state.rollDeg = 0f
        state.parkingBrake = false
        state.brakes = 0f
        state.rpmNorm = (0.35f + state.throttle * 0.63f).coerceIn(0.35f, 0.98f)
        state.altitudeAglM = max(0f, y - WorldTerrainSampler.getSafeSurfaceHeight(x, z))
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
                // Plano 1 (0–35%): baja lateral-trasera cerca de motores/hélice viendo empuje máximo
                val shake = sin(progress * 110f) * 0.08f
                outCamPos.set(
                    px - af.forwardX * 11.5f + af.rightX * 5.8f,
                    py - 0.1f + shake,
                    pz - af.forwardZ * 11.5f + af.rightZ * 5.8f
                )
                outCamTarget.set(px + af.forwardX * 3.5f, py + 0.3f, pz + af.forwardZ * 3.5f)
            }
            1 -> {
                // Plano 2 (35–70%): ras de pista lateral-frontal siguiendo aceleración y rotación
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
                // Plano 3 (70–100%): seguimiento amplio ascendente guardando tren
                val u = ((progress - 0.70f) / 0.30f).coerceIn(0f, 1f)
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
