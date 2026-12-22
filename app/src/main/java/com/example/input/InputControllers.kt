package com.example.input

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.abs

/**
 * Control opcional por inclinación del dispositivo (acelerómetro/giroscopio)
 * con calibración de punto neutro y filtro paso-bajo.
 */
class TiltController(context: Context, private val input: ControlInput) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val sensor: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var active = false
    private var neutralPitch = 0.0f
    private var neutralRoll = 0.0f
    private var lastRawPitch = 0.0f
    private var lastRawRoll = 0.0f
    private var filteredPitch = 0.0f
    private var filteredRoll = 0.0f

    fun start() {
        if (active || sensor == null) return
        sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        active = true
    }

    fun stop() {
        if (!active) return
        sensorManager?.unregisterListener(this)
        active = false
        input.tiltPitch = 0f
        input.tiltRoll = 0f
    }

    fun calibrate() {
        neutralPitch = lastRawPitch
        neutralRoll = lastRawRoll
    }

    fun setNeutralOffsets(pitch: Float, roll: Float) {
        neutralPitch = pitch
        neutralRoll = roll
    }

    fun getNeutralPitch(): Float = neutralPitch
    fun getNeutralRoll(): Float = neutralRoll

    override fun onSensorChanged(event: SensorEvent) {
        // En horizontal (sensorLandscape): X es adelante/atrás relativo, Y es izq/der
        val x = event.values[0] / 9.81f
        val y = event.values[1] / 9.81f
        lastRawPitch = x
        lastRawRoll = y

        if (!input.tiltEnabled) {
            input.tiltPitch = 0f
            input.tiltRoll = 0f
            return
        }

        val dp = applyDeadzone((lastRawPitch - neutralPitch) * 2.2f, 0.07f)
        val dr = applyDeadzone((lastRawRoll - neutralRoll) * 2.2f, 0.07f)
        filteredPitch += (dp - filteredPitch) * 0.22f
        filteredRoll += (dr - filteredRoll) * 0.22f

        input.tiltPitch = filteredPitch.coerceIn(-1f, 1f)
        input.tiltRoll = filteredRoll.coerceIn(-1f, 1f)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun applyDeadzone(v: Float, dz: Float): Float =
        if (abs(v) < dz) 0f else ((v - dz * kotlin.math.sign(v)) / (1f - dz)).coerceIn(-1f, 1f)
}

/**
 * Procesador de Gamepad Bluetooth (InputDevice/MotionEvent) y Teclado/Ratón
 * para Android con periféricos y Chromebooks.
 */
class ExternalInputHandler(private val input: ControlInput) {
    var gamepadMapping: GamepadMapping = GamepadMapping.STANDARD

    fun handleMotionEvent(event: MotionEvent): Boolean {
        val isJoystick = (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
            (event.source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
        if (!isJoystick || event.action != MotionEvent.ACTION_MOVE) return false

        val lx = deadzone(event.getAxisValue(MotionEvent.AXIS_X))
        val ly = deadzone(event.getAxisValue(MotionEvent.AXIS_Y))
        val rx = deadzone(event.getAxisValue(MotionEvent.AXIS_Z))
        val ry = deadzone(event.getAxisValue(MotionEvent.AXIS_RZ))
        val lTrigger = event.getAxisValue(MotionEvent.AXIS_LTRIGGER).coerceIn(0f, 1f)
        val rTrigger = event.getAxisValue(MotionEvent.AXIS_RTRIGGER).coerceIn(0f, 1f)

        if (gamepadMapping == GamepadMapping.STANDARD) {
            input.gamepadRoll = lx
            input.gamepadPitch = ly
            input.gamepadYaw = rx
        } else {
            input.gamepadRoll = rx
            input.gamepadPitch = ry
            input.gamepadYaw = lx
        }

        if (rTrigger > 0.05f || lTrigger > 0.05f) {
            input.gamepadThrottleActive = true
            input.gamepadThrottle = (input.throttle + (rTrigger - lTrigger) * 0.03f).coerceIn(0f, 1f)
        } else {
            input.gamepadThrottleActive = false
        }
        return true
    }

    fun handleKeyDown(keyCode: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_DPAD_UP -> { input.keyPitch = -0.85f; true }
        KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_DPAD_DOWN -> { input.keyPitch = 0.85f; true }
        KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_DPAD_LEFT -> { input.keyRoll = -0.9f; true }
        KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_DPAD_RIGHT -> { input.keyRoll = 0.9f; true }
        KeyEvent.KEYCODE_Q -> { input.keyYaw = -0.85f; true }
        KeyEvent.KEYCODE_E -> { input.keyYaw = 0.85f; true }
        KeyEvent.KEYCODE_R, KeyEvent.KEYCODE_SHIFT_LEFT -> {
            input.throttle = (input.throttle + 0.08f).coerceIn(0f, 1f); true
        }
        KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_CTRL_LEFT -> {
            input.throttle = (input.throttle - 0.08f).coerceIn(0f, 1f); true
        }
        KeyEvent.KEYCODE_B, KeyEvent.KEYCODE_SPACE -> { input.brakesHeld = true; true }
        KeyEvent.KEYCODE_G -> { input.gearTargetDown = !input.gearTargetDown; true }
        KeyEvent.KEYCODE_L -> { input.lightsOn = !input.lightsOn; true }
        KeyEvent.KEYCODE_P -> { input.requestToggleAutopilot = true; true }
        KeyEvent.KEYCODE_C -> { input.requestNextCamera = true; true }
        KeyEvent.KEYCODE_ESCAPE -> { input.requestPause = true; true }
        else -> false
    }

    fun handleKeyUp(keyCode: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_DPAD_DOWN -> { input.keyPitch = 0f; true }
        KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_DPAD_RIGHT -> { input.keyRoll = 0f; true }
        KeyEvent.KEYCODE_Q, KeyEvent.KEYCODE_E -> { input.keyYaw = 0f; true }
        KeyEvent.KEYCODE_B, KeyEvent.KEYCODE_SPACE -> { input.brakesHeld = false; true }
        else -> false
    }

    private fun deadzone(v: Float): Float =
        if (abs(v) < 0.12f) 0f else v.coerceIn(-1f, 1f)
}

/**
 * Controlador háptico para turbulencia, aterrizaje, pérdida y daño.
 * Protegido para API 26+ (VibrationEffect) y minSdk 24.
 */
class HapticFeedbackController(context: Context) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val mgr = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        mgr?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    var enabled: Boolean = true
    private var lastPulseMs: Long = 0L

    fun pulseTouchdown(intensity: Float) {
        pulse(durationMs = (45 + (intensity * 90).toLong()).coerceIn(35, 160), amp = (90 + (intensity * 165).toInt()).coerceIn(50, 255))
    }

    fun pulseStallTick() {
        val now = System.currentTimeMillis()
        if (now - lastPulseMs < 240L) return
        lastPulseMs = now
        pulse(durationMs = 35L, amp = 110)
    }

    fun pulseTurbulence(intensity: Float) {
        if (intensity < 0.28f) return
        val now = System.currentTimeMillis()
        if (now - lastPulseMs < 380L) return
        lastPulseMs = now
        pulse(durationMs = 24L, amp = (intensity * 95).toInt().coerceIn(25, 120))
    }

    fun pulseDamage() {
        pulse(durationMs = 190L, amp = 240)
    }

    private fun pulse(durationMs: Long, amp: Int) {
        if (!enabled || vibrator?.hasVibrator() != true) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(durationMs, amp))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(durationMs)
        }
    }
}
