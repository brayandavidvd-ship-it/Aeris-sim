package com.example.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import com.example.data.PersistedSettings
import com.example.modes.GameMode
import com.example.physics.AircraftType
import com.example.physics.UpgradeCategory
import com.example.ui.MenuStep
import com.example.world.TrafficMarker
import com.example.world.WeatherPreset

/**
 * Enrutador limpio del flujo de menús de 5 pasos (Inicio -> Hangar -> Modo -> Clima/Hora -> Mapa de Salida)
 * más pantalla de Créditos, manteniendo la escena 3D en vivo de fondo.
 */
@Composable
fun MainMenuOverlay(
    menuStep: MenuStep,
    settings: PersistedSettings,
    selectedMode: GameMode,
    clockText: String,
    trafficMarkers: List<TrafficMarker>,
    onChangeStep: (MenuStep) -> Unit,
    onBackStep: () -> Unit,
    onSelectAircraft: (AircraftType) -> Unit,
    onSelectAirfield: (String) -> Unit,
    onSelectMode: (GameMode) -> Unit,
    onSelectWeather: (WeatherPreset) -> Unit,
    onSelectTimeOfDay: (Float) -> Unit,
    onPurchaseUpgrade: (AircraftType, UpgradeCategory) -> Unit,
    onOpenSettings: () -> Unit,
    onFly: () -> Unit
) {
    Crossfade(
        targetState = menuStep,
        animationSpec = tween(durationMillis = 220),
        label = "menu_step_crossfade"
    ) { step ->
        when (step) {
            MenuStep.HOME -> HomeMenuScreen(
                onPlay = { onChangeStep(MenuStep.HANGAR) },
                onOpenSettings = onOpenSettings,
                onOpenCredits = { onChangeStep(MenuStep.CREDITS) }
            )
            MenuStep.HANGAR -> HangarMenuScreen(
                settings = settings,
                onSelectAircraft = onSelectAircraft,
                onPurchaseUpgrade = onPurchaseUpgrade,
                onBack = onBackStep,
                onNext = { onChangeStep(MenuStep.MODE) }
            )
            MenuStep.MODE -> ModeMenuScreen(
                selectedMode = selectedMode,
                onSelectMode = { mode ->
                    onSelectMode(mode)
                    onChangeStep(MenuStep.WEATHER_TIME)
                },
                onBack = onBackStep
            )
            MenuStep.WEATHER_TIME -> WeatherTimeMenuScreen(
                settings = settings,
                selectedMode = selectedMode,
                clockText = clockText,
                onSelectWeather = onSelectWeather,
                onSelectTimeOfDay = onSelectTimeOfDay,
                onBack = onBackStep,
                onNext = { onChangeStep(MenuStep.DEPARTURE_MAP) }
            )
            MenuStep.DEPARTURE_MAP -> DepartureMapMenuScreen(
                settings = settings,
                trafficMarkers = trafficMarkers,
                onSelectAirfield = onSelectAirfield,
                onBack = onBackStep,
                onTakeoff = onFly
            )
            MenuStep.CREDITS -> CreditsMenuScreen(onBack = onBackStep)
        }
    }
}
