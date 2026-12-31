package com.darkkaiser.kotoba.core.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class JapaneseTtsManager @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private var tts: TextToSpeech? = null
    @Volatile
    private var isReady = false
    @Volatile
    private var isJapaneseAvailable = false
    private var pendingText: String? = null
    private var pendingSpeed: Float = 1.0f

    private fun ensureInitialized() {
        if (tts != null) return
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: return@TextToSpeech
                val langResult = engine.setLanguage(Locale.JAPANESE)
                isJapaneseAvailable = langResult != TextToSpeech.LANG_MISSING_DATA &&
                    langResult != TextToSpeech.LANG_NOT_SUPPORTED
                isReady = true
                pendingText?.let { text ->
                    pendingText = null
                    speakInternal(text, pendingSpeed)
                }
            } else {
                isReady = false
            }
        }
    }

    fun speak(text: String, speechRate: Float = 1.0f) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        ensureInitialized()
        if (!isReady) {
            pendingText = cleaned
            pendingSpeed = speechRate
            return
        }
        speakInternal(cleaned, speechRate)
    }

    private fun speakInternal(text: String, speechRate: Float) {
        val engine = tts ?: return
        engine.setSpeechRate(speechRate.coerceIn(0.5f, 1.8f))
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "kotoba_${System.currentTimeMillis()}")
    }

    fun stop() {
        tts?.stop()
    }

    fun isJapaneseVoiceReady(): Boolean = isReady && isJapaneseAvailable
}
