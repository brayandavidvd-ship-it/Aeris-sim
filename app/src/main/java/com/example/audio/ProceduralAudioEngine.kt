package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.physics.AircraftType
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

/**
 * Motor de audio procedural en tiempo real (sin archivos externos) usando AudioTrack.
 * Sintetiza: pistón/hélice, hidroavión, turbohélice doble, jet, caza, furtivo,
 * viento, lluvia, truenos, alarma de pérdida, impacto y efectos suaves de combate.
 */
class ProceduralAudioEngine {
    private val sampleRate = 22050
    private val chunkSize = 512

    @Volatile var enabled = true
    @Volatile var masterVolume = 0.7f
    @Volatile var aircraftType = AircraftType.CESSNA
    @Volatile var rpmNorm = 0.22f
    @Volatile var afterburner = 0f
    @Volatile var airspeedMs = 0f
    @Volatile var rainIntensity = 0f
    @Volatile var stallWarning = false
    @Volatile var engineFailed = false
    @Volatile var paused = true

    @Volatile private var thunderEnvelope = 0f
    @Volatile private var crunchEnvelope = 0f
    @Volatile private var cannonEnvelope = 0f
    @Volatile private var missileEnvelope = 0f
    @Volatile private var running = false

    private var audioTrack: AudioTrack? = null
    private var workerThread: Thread? = null

    private var propPhase = 0.0
    private var jetPhase = 0.0
    private var stallPhase = 0.0
    private var windFilter = 0f
    private var rainFilter = 0f
    private var rngSeed = 0x12345678

    fun start() {
        if (running) return
        running = true
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(chunkSize * 4)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioTrack = track
        track.play()

        workerThread = thread(start = true, isDaemon = true, name = "AerisAudioSynth") {
            val pcm = ShortArray(chunkSize)
            val invSr = 1.0 / sampleRate
            while (running) {
                if (paused || !enabled) {
                    pcm.fill(0)
                    try {
                        track.write(pcm, 0, chunkSize)
                        Thread.sleep(24)
                    } catch (_: Throwable) {
                        break
                    }
                    continue
                }

                val vol = masterVolume.coerceIn(0f, 1f)
                val rpm = if (engineFailed) 0f else rpmNorm.coerceIn(0f, 1.1f)
                val ab = afterburner.coerceIn(0f, 1f)
                val windGain = (airspeedMs / 180f).coerceIn(0f, 1f) * 0.24f
                val rainGain = rainIntensity.coerceIn(0f, 1f) * 0.16f

                for (i in 0 until chunkSize) {
                    val white = nextNoise()
                    var sample = 0f

                    // 1. Planta motriz procedural para las 6 aeronaves
                    if (rpm > 0.01f) {
                        when (aircraftType) {
                            AircraftType.CESSNA -> {
                                val baseFreq = 28.0 + rpm * 78.0
                                propPhase = (propPhase + baseFreq * invSr) % 1.0
                                val pulse = sin(propPhase * 2.0 * PI).toFloat()
                                val blade = sin(propPhase * 4.0 * PI).toFloat() * 0.45f
                                val rasp = sin(propPhase * 6.0 * PI).toFloat() * 0.18f
                                sample += (pulse + blade + rasp) * (0.12f + rpm * 0.18f)
                            }
                            AircraftType.SEAPLANE -> {
                                val baseFreq = 24.0 + rpm * 66.0
                                propPhase = (propPhase + baseFreq * invSr) % 1.0
                                val pulse = sin(propPhase * 2.0 * PI).toFloat()
                                val blade = sin(propPhase * 3.0 * PI).toFloat() * 0.50f
                                val rumble = sin(propPhase * 5.0 * PI).toFloat() * 0.15f
                                sample += (pulse + blade + rumble) * (0.13f + rpm * 0.19f)
                            }
                            AircraftType.TURBOPROP -> {
                                val propFreq = 46.0 + rpm * 92.0
                                propPhase = (propPhase + propFreq * invSr) % 1.0
                                val hum = sin(propPhase * 2.0 * PI).toFloat() * 0.48f +
                                    sin(propPhase * 4.0 * PI).toFloat() * 0.30f
                                jetPhase = (jetPhase + (310.0 + rpm * 540.0) * invSr) % 1.0
                                val whine = sin(jetPhase * 2.0 * PI).toFloat() * 0.05f
                                windFilter += (white - windFilter) * (0.04f + rpm * 0.06f)
                                sample += hum * (0.10f + rpm * 0.16f) + whine + windFilter * 0.12f
                            }
                            AircraftType.JET -> {
                                val whineFreq = 420.0 + rpm * 980.0
                                jetPhase = (jetPhase + whineFreq * invSr) % 1.0
                                val whine = sin(jetPhase * 2.0 * PI).toFloat() * 0.06f
                                windFilter += (white - windFilter) * (0.04f + rpm * 0.08f)
                                sample += whine + windFilter * (0.14f + rpm * 0.22f)
                            }
                            AircraftType.FIGHTER -> {
                                val turbineFreq = 520.0 + rpm * 1250.0
                                jetPhase = (jetPhase + turbineFreq * invSr) % 1.0
                                val whine = sin(jetPhase * 2.0 * PI).toFloat() * 0.07f
                                windFilter += (white - windFilter) * (0.06f + rpm * 0.14f + ab * 0.15f)
                                sample += whine + windFilter * (0.18f + rpm * 0.26f + ab * 0.34f)
                            }
                            AircraftType.STEALTH -> {
                                val turbineFreq = 460.0 + rpm * 1120.0
                                jetPhase = (jetPhase + turbineFreq * invSr) % 1.0
                                val whine = sin(jetPhase * 2.0 * PI).toFloat() * 0.05f
                                windFilter += (white - windFilter) * (0.05f + rpm * 0.12f + ab * 0.18f)
                                sample += whine + windFilter * (0.16f + rpm * 0.28f + ab * 0.38f)
                            }
                        }
                    }

                    // 2. Viento aerodinámico según velocidad
                    if (windGain > 0.005f) {
                        rainFilter += (white - rainFilter) * 0.12f
                        sample += (white - rainFilter) * windGain
                    }

                    // 3. Lluvia procedural
                    if (rainGain > 0.005f) {
                        sample += white * rainGain * 0.65f
                    }

                    // 4. Truenos
                    if (thunderEnvelope > 0.002f) {
                        windFilter += (white - windFilter) * 0.015f
                        sample += windFilter * thunderEnvelope * 0.85f
                        thunderEnvelope *= 0.99991f
                    }

                    // 5. Daño / impacto / baja de blanco
                    if (crunchEnvelope > 0.002f) {
                        sample += white * crunchEnvelope * 0.72f
                        crunchEnvelope *= 0.9994f
                    }

                    // 6. Efecto discreto de cañón y misil en modo Combate
                    if (cannonEnvelope > 0.002f) {
                        sample += white * cannonEnvelope * 0.26f
                        cannonEnvelope *= 0.9965f
                    }
                    if (missileEnvelope > 0.002f) {
                        windFilter += (white - windFilter) * 0.08f
                        sample += windFilter * missileEnvelope * 0.42f
                        missileEnvelope *= 0.9995f
                    }

                    // 7. Alarma de pérdida
                    if (stallWarning) {
                        stallPhase = (stallPhase + 880.0 * invSr) % 1.0
                        val gate = if (sin(System.currentTimeMillis() * 0.018) > 0.0) 1f else 0f
                        sample += sin(stallPhase * 2.0 * PI).toFloat() * 0.20f * gate
                    }

                    val clamped = (sample * vol).coerceIn(-0.98f, 0.98f)
                    pcm[i] = (clamped * 32767f).toInt().toShort()
                }

                try {
                    track.write(pcm, 0, chunkSize)
                } catch (_: Throwable) {
                    break
                }
            }
        }
    }

    fun triggerThunder() { thunderEnvelope = 1.0f }
    fun triggerImpact(intensity: Float = 0.8f) { crunchEnvelope = intensity.coerceIn(0.25f, 1.0f) }
    fun triggerCannonPulse() { cannonEnvelope = 0.9f }
    fun triggerMissileLaunch() { missileEnvelope = 0.95f }

    fun stop() {
        running = false
        try {
            workerThread?.join(250)
        } catch (_: InterruptedException) {
        }
        workerThread = null
        audioTrack?.let {
            try {
                it.stop()
                it.release()
            } catch (_: Throwable) {
            }
        }
        audioTrack = null
    }

    private fun nextNoise(): Float {
        var x = rngSeed
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rngSeed = x
        return ((x and 0xFFFF) / 32767.5f) - 1f
    }
}
