package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.input.GamepadMapping
import com.example.physics.AircraftType
import com.example.physics.AircraftUpgrades
import com.example.render.QualityLevel
import com.example.world.WeatherPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.aerisDataStore by preferencesDataStore(name = "aeris_sim_prefs")

data class PersistedSettings(
    val aircraftType: AircraftType = AircraftType.CESSNA,
    val selectedAirfieldCode: String = "SCSC",
    val qualityLevel: QualityLevel = QualityLevel.AUTO,
    val weatherPreset: WeatherPreset = WeatherPreset.CLEAR,
    val timeOfDayHours: Float = 12.25f,
    val useMetricUnits: Boolean = true,      // Sistema Internacional por defecto (km/h, m, m/s)
    val easyFlightMode: Boolean = true,      // Física Fácil (Asistida) por defecto
    val sensitivity: Float = 1.0f,
    val tiltEnabled: Boolean = false,
    val tiltNeutralPitch: Float = 0f,
    val tiltNeutralRoll: Float = 0f,
    val gamepadMapping: GamepadMapping = GamepadMapping.STANDARD,
    val audioEnabled: Boolean = true,
    val masterVolume: Float = 0.72f,
    val atcVoiceEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val hudEnabled: Boolean = true,
    val bestLandingScore: Int = 0,
    val bestRaceTimeSec: Float = 0f,
    val combatBestScore: Int = 0,
    val tutorialCompleted: Boolean = false,
    val flightPoints: Int = 300,             // Inicio confirmado con 300 pts
    val upgrades: Map<AircraftType, AircraftUpgrades> = AircraftType.entries.associateWith { AircraftUpgrades() }
) {
    fun upgradesFor(type: AircraftType): AircraftUpgrades = upgrades[type] ?: AircraftUpgrades()
}

/**
 * Repositorio local basado en Preferences DataStore para guardar ajustes, puntos y mejoras (niveles 1–5).
 */
class SettingsRepository(private val context: Context) {
    private object Keys {
        val AIRCRAFT = stringPreferencesKey("aircraft_type")
        val AIRFIELD = stringPreferencesKey("selected_airfield")
        val QUALITY = stringPreferencesKey("quality_level")
        val WEATHER = stringPreferencesKey("weather_preset")
        val TIME_OF_DAY = floatPreferencesKey("time_of_day")
        val METRIC_UNITS = booleanPreferencesKey("use_metric_units")
        val EASY_MODE = booleanPreferencesKey("easy_flight_mode")
        val SENSITIVITY = floatPreferencesKey("sensitivity")
        val TILT_ENABLED = booleanPreferencesKey("tilt_enabled")
        val TILT_PITCH = floatPreferencesKey("tilt_neutral_pitch")
        val TILT_ROLL = floatPreferencesKey("tilt_neutral_roll")
        val GAMEPAD_MAP = stringPreferencesKey("gamepad_mapping")
        val AUDIO_ON = booleanPreferencesKey("audio_enabled")
        val VOLUME = floatPreferencesKey("master_volume")
        val ATC_ON = booleanPreferencesKey("atc_enabled")
        val HAPTICS_ON = booleanPreferencesKey("haptics_enabled")
        val HUD_ON = booleanPreferencesKey("hud_enabled")
        val BEST_LANDING = intPreferencesKey("best_landing_score")
        val BEST_RACE_SEC = floatPreferencesKey("best_race_sec")
        val COMBAT_BEST = intPreferencesKey("combat_best_score")
        val TUTORIAL_DONE = booleanPreferencesKey("tutorial_completed")
        val FLIGHT_POINTS = intPreferencesKey("flight_points")

        fun engine(t: AircraftType) = intPreferencesKey("upg_${t.id}_engine")
        fun agility(t: AircraftType) = intPreferencesKey("upg_${t.id}_agility")
        fun fuel(t: AircraftType) = intPreferencesKey("upg_${t.id}_fuel")
        fun stability(t: AircraftType) = intPreferencesKey("upg_${t.id}_stability")
    }

    val settingsFlow: Flow<PersistedSettings> = context.aerisDataStore.data.map { p ->
        val upgMap = AircraftType.entries.associateWith { t ->
            AircraftUpgrades(
                engine = (p[Keys.engine(t)] ?: 1).coerceIn(1, AircraftUpgrades.MAX_LEVEL),
                agility = (p[Keys.agility(t)] ?: 1).coerceIn(1, AircraftUpgrades.MAX_LEVEL),
                fuel = (p[Keys.fuel(t)] ?: 1).coerceIn(1, AircraftUpgrades.MAX_LEVEL),
                stability = (p[Keys.stability(t)] ?: 1).coerceIn(1, AircraftUpgrades.MAX_LEVEL)
            )
        }
        PersistedSettings(
            aircraftType = AircraftType.entries.find { it.id == p[Keys.AIRCRAFT] } ?: AircraftType.CESSNA,
            selectedAirfieldCode = p[Keys.AIRFIELD] ?: "SCSC",
            qualityLevel = QualityLevel.entries.find { it.name == p[Keys.QUALITY] } ?: QualityLevel.AUTO,
            weatherPreset = WeatherPreset.entries.find { it.name == p[Keys.WEATHER] } ?: WeatherPreset.CLEAR,
            timeOfDayHours = p[Keys.TIME_OF_DAY] ?: 12.25f,
            useMetricUnits = p[Keys.METRIC_UNITS] ?: true,
            easyFlightMode = p[Keys.EASY_MODE] ?: true,
            sensitivity = p[Keys.SENSITIVITY] ?: 1.0f,
            tiltEnabled = p[Keys.TILT_ENABLED] ?: false,
            tiltNeutralPitch = p[Keys.TILT_PITCH] ?: 0f,
            tiltNeutralRoll = p[Keys.TILT_ROLL] ?: 0f,
            gamepadMapping = GamepadMapping.entries.find { it.name == p[Keys.GAMEPAD_MAP] } ?: GamepadMapping.STANDARD,
            audioEnabled = p[Keys.AUDIO_ON] ?: true,
            masterVolume = p[Keys.VOLUME] ?: 0.72f,
            atcVoiceEnabled = p[Keys.ATC_ON] ?: true,
            hapticsEnabled = p[Keys.HAPTICS_ON] ?: true,
            hudEnabled = p[Keys.HUD_ON] ?: true,
            bestLandingScore = p[Keys.BEST_LANDING] ?: 0,
            bestRaceTimeSec = p[Keys.BEST_RACE_SEC] ?: 0f,
            combatBestScore = p[Keys.COMBAT_BEST] ?: 0,
            tutorialCompleted = p[Keys.TUTORIAL_DONE] ?: false,
            flightPoints = p[Keys.FLIGHT_POINTS] ?: 300,
            upgrades = upgMap
        )
    }

    suspend fun save(settings: PersistedSettings) {
        context.aerisDataStore.edit { p ->
            p[Keys.AIRCRAFT] = settings.aircraftType.id
            p[Keys.AIRFIELD] = settings.selectedAirfieldCode
            p[Keys.QUALITY] = settings.qualityLevel.name
            p[Keys.WEATHER] = settings.weatherPreset.name
            p[Keys.TIME_OF_DAY] = settings.timeOfDayHours
            p[Keys.METRIC_UNITS] = settings.useMetricUnits
            p[Keys.EASY_MODE] = settings.easyFlightMode
            p[Keys.SENSITIVITY] = settings.sensitivity
            p[Keys.TILT_ENABLED] = settings.tiltEnabled
            p[Keys.TILT_PITCH] = settings.tiltNeutralPitch
            p[Keys.TILT_ROLL] = settings.tiltNeutralRoll
            p[Keys.GAMEPAD_MAP] = settings.gamepadMapping.name
            p[Keys.AUDIO_ON] = settings.audioEnabled
            p[Keys.VOLUME] = settings.masterVolume
            p[Keys.ATC_ON] = settings.atcVoiceEnabled
            p[Keys.HAPTICS_ON] = settings.hapticsEnabled
            p[Keys.HUD_ON] = settings.hudEnabled
            p[Keys.BEST_LANDING] = settings.bestLandingScore
            p[Keys.BEST_RACE_SEC] = settings.bestRaceTimeSec
            p[Keys.COMBAT_BEST] = settings.combatBestScore
            p[Keys.TUTORIAL_DONE] = settings.tutorialCompleted
            p[Keys.FLIGHT_POINTS] = settings.flightPoints
            for (t in AircraftType.entries) {
                val u = settings.upgradesFor(t)
                p[Keys.engine(t)] = u.engine
                p[Keys.agility(t)] = u.agility
                p[Keys.fuel(t)] = u.fuel
                p[Keys.stability(t)] = u.stability
            }
        }
    }
}
