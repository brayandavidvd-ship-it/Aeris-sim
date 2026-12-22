package com.example.world

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

enum class WeatherPreset(
    val displayName: String,
    val cloudCoverage: Float,
    val rainIntensity: Float,
    val fogDensity: Float,
    val baseWindMs: Float,
    val gustAmplitudeMs: Float,
    val turbulence: Float,
    val lightningEnabled: Boolean
) {
    CLEAR(
        displayName = "Despejado",
        cloudCoverage = 0.24f,
        rainIntensity = 0.0f,
        fogDensity = 0.000055f,
        baseWindMs = 2.8f,
        gustAmplitudeMs = 1.2f,
        turbulence = 0.05f,
        lightningEnabled = false
    ),
    CLOUDY(
        displayName = "Nublado",
        cloudCoverage = 0.66f,
        rainIntensity = 0.12f,
        fogDensity = 0.00011f,
        baseWindMs = 6.2f,
        gustAmplitudeMs = 3.2f,
        turbulence = 0.24f,
        lightningEnabled = false
    ),
    STORM(
        displayName = "Tormenta",
        cloudCoverage = 0.88f,
        rainIntensity = 0.88f,
        fogDensity = 0.000115f,
        baseWindMs = 11.5f,
        gustAmplitudeMs = 6.8f,
        turbulence = 0.65f,
        lightningEnabled = true
    )
}

/**
 * Estado atmosférico: hora del día (mediodía despejado por defecto),
 * viento con rachas, lluvia, relámpagos y dirección solar/lunar.
 */
class WeatherState {
    var preset: WeatherPreset = WeatherPreset.CLEAR
    var timeOfDayHours: Float = 12.25f // Mediodía despejado por defecto
    var autoCycleEnabled: Boolean = false
    var cycleSpeedHoursPerSec: Float = 0.03f

    var windDirRad: Float = Math.toRadians(245.0).toFloat()
    var currentWindX: Float = 0f
    var currentWindZ: Float = 0f
    var currentWindSpeedMs: Float = 2.8f
    var currentGust: Float = 0f

    var sunDirX: Float = 0f
    var sunDirY: Float = 1f
    var sunDirZ: Float = 0f
    var sunElevation: Float = 1f
    var lightningFlash: Float = 0f
    var lightningTriggeredEvent: Boolean = false
    var simTimeSec: Float = 0f

    private var nextLightningTimer: Float = 5.5f

    init {
        updateSunVector()
    }

    fun applyPreset(newPreset: WeatherPreset) {
        preset = newPreset
        lightningFlash = 0f
        nextLightningTimer = 4.0f
    }

    fun update(dt: Float) {
        simTimeSec += dt
        lightningTriggeredEvent = false

        if (autoCycleEnabled) {
            timeOfDayHours = (timeOfDayHours + cycleSpeedHoursPerSec * dt) % 24f
        }
        updateSunVector()

        // Rachas de viento suaves con armónicos no periódicos
        val gustWave = sin(simTimeSec * 0.42f) * 0.55f +
            sin(simTimeSec * 1.13f + 1.2f) * 0.30f +
            sin(simTimeSec * 2.31f + 0.4f) * 0.15f
        currentGust = gustWave * preset.gustAmplitudeMs
        currentWindSpeedMs = max(0f, preset.baseWindMs + currentGust)

        val dirShift = sin(simTimeSec * 0.11f) * 0.12f
        val dir = windDirRad + dirShift
        currentWindX = cos(dir) * currentWindSpeedMs
        currentWindZ = sin(dir) * currentWindSpeedMs

        // Rayos y destellos en tormenta
        if (preset.lightningEnabled) {
            nextLightningTimer -= dt
            if (nextLightningTimer <= 0f) {
                lightningFlash = 1.0f
                lightningTriggeredEvent = true
                nextLightningTimer = 4.5f + ((sin(simTimeSec * 7.13f) * 0.5f + 0.5f) * 6.5f)
            }
        }
        if (lightningFlash > 0f) {
            lightningFlash = max(0f, lightningFlash - dt * 2.8f)
        }
    }

    fun updateSunVector() {
        // 6:00 amanecer Este (+X), 12:00 zenit Sur-Arriba, 18:00 atardecer Oeste (-X)
        val angle = ((timeOfDayHours - 6.0f) / 12.0f) * PI.toFloat()
        val sx = cos(angle) * 0.92f
        val sy = sin(angle) * 0.88f + 0.04f
        val sz = -0.36f
        val invLen = 1f / kotlin.math.sqrt(sx * sx + sy * sy + sz * sz)
        sunDirX = sx * invLen
        sunDirY = sy * invLen
        sunDirZ = sz * invLen
        sunElevation = sunDirY
    }

    fun windDirDeg(): Float {
        val deg = Math.toDegrees(windDirRad.toDouble()).toFloat()
        return ((deg % 360f) + 360f) % 360f
    }

    fun formattedClock(): String {
        val h = timeOfDayHours.toInt().coerceIn(0, 23)
        val m = ((timeOfDayHours - h) * 60f).toInt().coerceIn(0, 59)
        return String.format("%02d:%02d", h, m)
    }
}
