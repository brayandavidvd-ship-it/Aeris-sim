package com.example.input

/**
 * Estado unificado de entrada de vuelo (táctil, giroscopio, gamepad y teclado/ratón).
 * Mutable y reutilizable en el loop de física de 120 Hz sin asignaciones.
 */
class ControlInput {
    // Ejes primarios normalizados [-1..1]
    @Volatile var pitch = 0f
    @Volatile var roll = 0f
    @Volatile var yaw = 0f
    @Volatile var throttle = 0f // [0..1]

    // Entradas separadas por fuente para fusión limpia
    @Volatile var touchPitch = 0f
    @Volatile var touchRoll = 0f
    @Volatile var touchYaw = 0f

    @Volatile var tiltPitch = 0f
    @Volatile var tiltRoll = 0f
    @Volatile var tiltEnabled = false

    @Volatile var gamepadPitch = 0f
    @Volatile var gamepadRoll = 0f
    @Volatile var gamepadYaw = 0f
    @Volatile var gamepadThrottleActive = false
    @Volatile var gamepadThrottle = 0f

    @Volatile var keyPitch = 0f
    @Volatile var keyRoll = 0f
    @Volatile var keyYaw = 0f

    // Controles discretos
    @Volatile var flapsStep = 0      // 0, 1, 2 (0%, 50%, 100%)
    @Volatile var gearTargetDown = true
    @Volatile var parkingBrake = true
    @Volatile var brakesHeld = false
    @Volatile var lightsOn = true
    @Volatile var trimPitch = 0f     // [-1.0..1.0]
    @Volatile var sensitivity = 1.0f // [0.4..1.8]

    // Banderas de eventos de un solo ciclo
    @Volatile var requestToggleAutopilot = false
    @Volatile var requestNextCamera = false
    @Volatile var requestPause = false

    fun mergeAxes() {
        val rawPitch = (touchPitch + keyPitch + gamepadPitch + if (tiltEnabled) tiltPitch else 0f)
            .coerceIn(-1f, 1f)
        val rawRoll = (touchRoll + keyRoll + gamepadRoll + if (tiltEnabled) tiltRoll else 0f)
            .coerceIn(-1f, 1f)
        val rawYaw = (touchYaw + keyYaw + gamepadYaw).coerceIn(-1f, 1f)

        pitch = rawPitch * sensitivity
        roll = rawRoll * sensitivity
        yaw = rawYaw * sensitivity
        if (gamepadThrottleActive) {
            throttle = gamepadThrottle.coerceIn(0f, 1f)
            if (throttle > 0.10f) parkingBrake = false
        }
    }

    fun resetFlightControls(initialThrottle: Float = 0f) {
        pitch = 0f; roll = 0f; yaw = 0f
        touchPitch = 0f; touchRoll = 0f; touchYaw = 0f
        keyPitch = 0f; keyRoll = 0f; keyYaw = 0f
        gamepadPitch = 0f; gamepadRoll = 0f; gamepadYaw = 0f
        gamepadThrottleActive = false
        gamepadThrottle = initialThrottle.coerceIn(0f, 1f)
        throttle = initialThrottle.coerceIn(0f, 1f)
        flapsStep = 0
        gearTargetDown = true
        parkingBrake = initialThrottle <= 0.05f
        brakesHeld = false
        trimPitch = 0f
        requestToggleAutopilot = false
        requestNextCamera = false
        requestPause = false
    }

    fun flapsFraction(): Float = when (flapsStep) {
        1 -> 0.5f
        2 -> 1.0f
        else -> 0.0f
    }
}

/** Esquema de mapeo configurable para gamepad Bluetooth. */
enum class GamepadMapping(val displayName: String) {
    STANDARD("Estándar (Izq: Cabeceo/Alabeo)"),
    SOUTHPAW("Zurdo (Der: Cabeceo/Alabeo)")
}
