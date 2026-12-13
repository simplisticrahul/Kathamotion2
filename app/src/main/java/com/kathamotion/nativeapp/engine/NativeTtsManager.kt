package com.kathamotion.nativeapp.engine

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

class NativeTtsManager(context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = (status == TextToSpeech.SUCCESS)
            if (ready) {
                val hi = Locale("hi", "IN")
                val res = tts?.isLanguageAvailable(hi) ?: TextToSpeech.LANG_NOT_SUPPORTED
                if (res >= TextToSpeech.LANG_AVAILABLE) {
                    tts?.language = hi
                } else {
                    tts?.language = Locale.US
                }
            }
        }
    }

    fun speak(text: String) {
        if (!ready || text.isBlank()) return
        val hasDevanagari = text.any { it in '\u0900'..'\u097F' }
        val targetLocale = if (hasDevanagari) Locale("hi", "IN") else Locale.US
        if ((tts?.isLanguageAvailable(targetLocale) ?: TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE) {
            tts?.language = targetLocale
        }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "shot_${System.currentTimeMillis()}")
    }

    fun stop() {
        tts?.stop()
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
