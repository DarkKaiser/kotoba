package com.darkkaiser.kotoba.core.tts

import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class TtsAvailability {
    UNKNOWN,
    READY,
    MISSING_JAPANESE_VOICE,
    ENGINE_UNAVAILABLE
}

enum class TtsSpeakResult {
    STARTED,
    INITIALIZING,
    MISSING_JAPANESE_VOICE,
    ENGINE_UNAVAILABLE
}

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
    private var pendingResultCallback: ((TtsSpeakResult) -> Unit)? = null

    private val _availability = MutableStateFlow(TtsAvailability.UNKNOWN)
    val availability: StateFlow<TtsAvailability> = _availability

    private fun ensureInitialized() {
        if (tts != null) return
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: return@TextToSpeech
                val langResult = engine.setLanguage(Locale.JAPANESE)
                isJapaneseAvailable = langResult != TextToSpeech.LANG_MISSING_DATA &&
                    langResult != TextToSpeech.LANG_NOT_SUPPORTED
                isReady = true
                _availability.value = if (isJapaneseAvailable) {
                    TtsAvailability.READY
                } else {
                    TtsAvailability.MISSING_JAPANESE_VOICE
                }
                val text = pendingText
                val callback = pendingResultCallback
                pendingText = null
                pendingResultCallback = null
                if (text != null) {
                    if (isJapaneseAvailable) {
                        speakInternal(text, pendingSpeed)
                    } else {
                        callback?.invoke(TtsSpeakResult.MISSING_JAPANESE_VOICE)
                    }
                }
            } else {
                isReady = false
                _availability.value = TtsAvailability.ENGINE_UNAVAILABLE
                val callback = pendingResultCallback
                pendingText = null
                pendingResultCallback = null
                callback?.invoke(TtsSpeakResult.ENGINE_UNAVAILABLE)
            }
        }
    }

    fun speak(
        text: String,
        speechRate: Float = 1.0f,
        onDeferredResult: ((TtsSpeakResult) -> Unit)? = null
    ): TtsSpeakResult {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return TtsSpeakResult.STARTED
        ensureInitialized()
        if (!isReady) {
            if (_availability.value == TtsAvailability.ENGINE_UNAVAILABLE) {
                return TtsSpeakResult.ENGINE_UNAVAILABLE
            }
            pendingText = cleaned
            pendingSpeed = speechRate
            pendingResultCallback = onDeferredResult
            return TtsSpeakResult.INITIALIZING
        }
        if (!isJapaneseAvailable) {
            return TtsSpeakResult.MISSING_JAPANESE_VOICE
        }
        speakInternal(cleaned, speechRate)
        return TtsSpeakResult.STARTED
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

    companion object {
        private const val SLOW_RATE_MULTIPLIER = 0.65f
        private const val MIN_SLOW_RATE = 0.55f

        /**
         * 사용자 설정 TTS 속도 기준 느린 재생 배속을 계산합니다.
         */
        fun slowSpeechRate(baseRate: Float): Float =
            (baseRate * SLOW_RATE_MULTIPLIER).coerceAtLeast(MIN_SLOW_RATE)

        fun openTtsInstallOrSettings(context: Context) {
            val installIntent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val startedInstall = runCatching { context.startActivity(installIntent) }.isSuccess
            if (!startedInstall) {
                val settingsIntent = Intent("com.android.settings.TTS_SETTINGS").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(settingsIntent) }
            }
        }
    }
}
