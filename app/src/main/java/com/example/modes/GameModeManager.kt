package com.example.modes

import com.example.physics.FlightState
import com.example.world.Airfield
import com.example.world.WorldAirfields
import kotlin.math.abs
import kotlin.math.sqrt

enum class GameMode(val displayName: String, val subtitle: String, val combatOnly: Boolean = false) {
    FREE_FLIGHT("Vuelo libre", "Explora 6 aeródromos y tráfico en vivo"),
    LANDING_CHALLENGE("Aterrizaje", "Aproximación final con puntuación de suavidad"),
    RING_RACE("Carrera por aros", "10 aros aéreos desde Costa Sur a Sierra Norte"),
    EMERGENCY("Emergencia", "Fallo de motor aleatorio y aterrizaje seguro"),
    TUTORIAL("Tutorial", "Despegue y vuelo guiado paso a paso"),
    COMBAT("Combate", "Drones y globos en patrulla (munición infinita)", combatOnly = true)
}

data class ChecklistItem(
    val id: String,
    val title: String,
    val detail: String,
    val checked: Boolean = false
)

data class LandingScoreReport(
    val score: Int,
    val grade: String,
    val verticalSpeedFpm: Int,
    val centerlineOffsetM: Float,
    val airfieldName: String
)

data class ModeUiState(
    val activeMode: GameMode = GameMode.FREE_FLIGHT,
    val currentRingIndex: Int = 0,
    val totalRings: Int = WorldAirfields.raceRings.size,
    val raceElapsedSec: Float = 0f,
    val raceFinished: Boolean = false,
    val landingReport: LandingScoreReport? = null,
    val tutorialStepIndex: Int = 0,
    val tutorialCompleted: Boolean = false,
    val tutorialHint: String = "",
    val emergencyBanner: String? = null
)

object TakeoffChecklistFactory {
    fun initial(): List<ChecklistItem> = listOf(
        ChecklistItem("lights", "Luces de navegación", "Encender luces de punta de ala y estrobos"),
        ChecklistItem("flaps", "Flaps de despegue", "Configurar flaps en posición 50%"),
        ChecklistItem("gear", "Tren de aterrizaje", "Confirmar tren bajado y bloqueado"),
        ChecklistItem("brakes", "Frenos de estacionamiento", "Liberar frenos antes de dar gases"),
        ChecklistItem("atc", "Autorización ATC", "Solicitar permiso de despegue a la torre"),
        ChecklistItem("throttle", "Potencia de despegue", "Avanzar palanca de gases al 100%")
    )
}

/**
 * Evaluador de modos de juego: puntuación de aterrizaje, progreso en carrera por aros,
 * pasos del tutorial interactivo y detección de emergencia.
 */
class GameModeEvaluator {
    private val tutorialSteps = listOf(
        "Paso 1/5: Libera los frenos y ajusta los flaps al 50%.",
        "Paso 2/5: Avanza la palanca de gases por encima del 80%.",
        "Paso 3/5: Al alcanzar velocidad, tira suavemente del joystick o pulsa DESPEGAR.",
        "Paso 4/5: Asciende por encima de 100 m y repliega el tren (TREN).",
        "Paso 5/5: ¡Excelente vuelo! Activa el piloto automático (PA) o vuela libremente."
    )

    fun evaluateLanding(state: FlightState, touchdownVsMs: Float): LandingScoreReport? {
        val af: Airfield = WorldAirfields.findRunwayUnder(state.position.x, state.position.z)
            ?: return null
        val vsFpm = abs(touchdownVsMs * 196.85f).toInt()
        val dx = state.position.x - af.centerX
        val dz = state.position.z - af.centerZ
        val across = abs(dx * af.rightX + dz * af.rightZ)

        val vsPenalty = (vsFpm * 0.08f).toInt()
        val alignPenalty = (across * 2.2f).toInt()
        val rollPenalty = (abs(state.rollDeg) * 1.8f).toInt()
        val gearPenalty = if (state.gearPosition < 0.5f) 45 else 0
        val score = (100 - vsPenalty - alignPenalty - rollPenalty - gearPenalty).coerceIn(0, 100)

        val grade = when {
            score >= 90 -> "Mantequilla (Excelente)"
            score >= 75 -> "Aterrizaje suave"
            score >= 55 -> "Aterrizaje aceptable"
            else -> "Aterrizaje brusco"
        }
        return LandingScoreReport(
            score = score,
            grade = grade,
            verticalSpeedFpm = vsFpm,
            centerlineOffsetM = across,
            airfieldName = af.name
        )
    }

    fun checkRingPass(state: FlightState, currentIndex: Int): Boolean {
        if (currentIndex >= WorldAirfields.raceRings.size) return false
        val ring = WorldAirfields.raceRings[currentIndex]
        val dx = state.position.x - ring.x
        val dy = state.position.y - ring.y
        val dz = state.position.z - ring.z
        val dist = sqrt(dx * dx + dy * dy + dz * dz)
        return dist <= ring.radiusM * 1.15f
    }

    fun tutorialHint(stepIndex: Int): String =
        tutorialSteps[stepIndex.coerceIn(0, tutorialSteps.lastIndex)]

    fun updateTutorialStep(state: FlightState, step: Int): Int {
        return when (step) {
            0 -> if (state.brakes < 0.1f && state.flaps >= 0.4f) 1 else 0
            1 -> if (state.throttle >= 0.78f) 2 else 1
            2 -> if (!state.onGround && state.altitudeAglM > 12f) 3 else 2
            3 -> if (state.position.y > 100f && state.gearTarget < 0.5f) 4 else 3
            4 -> if (state.autopilotEnabled || state.position.y > 200f) 5 else 4
            else -> step
        }
    }
}
