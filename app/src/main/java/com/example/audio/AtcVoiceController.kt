package com.example.audio

import android.content.Context
import android.speech.tts.TextToSpeech
import com.example.world.WeatherPreset
import java.util.Locale

/**
 * Controlador aéreo (ATC) y alertas de proximidad al terreno mediante TextToSpeech en español.
 */
class AtcVoiceController(context: Context) : TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var ready = false
    var enabled = true
    private var lastPullUpMs = 0L
    private var lastCalloutMs = 0L

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val esEs = Locale("es", "ES")
            val res = tts?.setLanguage(esEs)
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.setLanguage(Locale("es", "MX"))
            }
            tts?.setSpeechRate(1.04f)
            tts?.setPitch(0.96f)
            ready = true
        }
    }

    fun speakAtc(message: String, flush: Boolean = false) {
        if (!enabled || !ready) return
        val now = System.currentTimeMillis()
        if (!flush && now - lastCalloutMs < 1800L) return
        lastCalloutMs = now
        val mode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        tts?.speak(message, mode, null, "aeris_atc_$now")
    }

    fun announceTakeoffClearance(
        airfieldName: String,
        headingDeg: Int,
        weatherPreset: WeatherPreset? = null
    ) {
        val windDesc = when (weatherPreset) {
            WeatherPreset.STORM -> "viento fuerte, precaución por turbulencia"
            WeatherPreset.CLOUDY -> "viento moderado"
            WeatherPreset.CLEAR, null -> "viento en calma"
        }
        speakAtc("Torre $airfieldName, autorizado a despegar, rumbo $headingDeg, $windDesc.", flush = true)
    }

    fun announceLandingClearance(airfieldName: String) {
        speakAtc("Torre $airfieldName, autorizado a aterrizar. Mantenga senda de planeo con luces PAPI.", flush = true)
    }

    fun announceHeadingVector(targetName: String, headingDeg: Int, distKm: Float, nearLandmark: String? = null) {
        val km = String.format("%.1f", distKm)
        val ref = if (!nearLandmark.isNullOrBlank() && nearLandmark != targetName) {
            ", sobrevolando cerca de $nearLandmark"
        } else ""
        speakAtc("Aeris uno$ref. Proceda hacia $targetName, rumbo $headingDeg grados, distancia $km kilómetros.", flush = true)
    }

    fun announceTimeWarpReset(reason: String) {
        speakAtc("Velocidad normal 1x restaurada: $reason.", flush = false)
    }

    fun announceEmergency(reason: String) {
        speakAtc("Atención, emergencia a bordo: $reason. Mantenga velocidad y busque pista cercana.", flush = true)
    }

    fun checkPullUpAlert(active: Boolean) {
        if (!active || !enabled || !ready) return
        val now = System.currentTimeMillis()
        if (now - lastPullUpMs < 2400L) return
        lastPullUpMs = now
        tts?.speak("¡Atención! Ascienda. Pull up.", TextToSpeech.QUEUE_FLUSH, null, "aeris_pullup_$now")
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
    }
}
