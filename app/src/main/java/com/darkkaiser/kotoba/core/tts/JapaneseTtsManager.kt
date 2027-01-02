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
    private val lock = Any()
    private var tts: TextToSpeech? = null
    private var isReady = false
    private var isJapaneseAvailable = false
    private var pendingText: String? = null
    private var pendingSpeed: Float = 1.0f
    private var pendingResultCallback: ((TtsSpeakResult) -> Unit)? = null

    private val _availability = MutableStateFlow(TtsAvailability.UNKNOWN)
    val availability: StateFlow<TtsAvailability> = _availability

    private fun ensureInitializedLocked() {
        if (tts != null && _availability.value == TtsAvailability.ENGINE_UNAVAILABLE) {
            runCatching { tts?.shutdown() }
            tts = null
            isReady = false
            isJapaneseAvailable = false
            _availability.value = TtsAvailability.UNKNOWN
        }
        if (tts != null) return
        var syncInitStatus: Int? = null
        var createdEngine: TextToSpeech? = null
        createdEngine = TextToSpeech(context) { status ->
            var deferredText: String? = null
            var deferredSpeed = 1.0f
            var deferredCallback: ((TtsSpeakResult) -> Unit)? = null
            var deferredResult: TtsSpeakResult? = null
            var engineToSpeak: TextToSpeech? = null

            synchronized(lock) {
                if (tts == null) {
                    // 생성자 반환 전 동기 콜백이 실행된 경우: 반환 직후 반영
                    syncInitStatus = status
                    return@TextToSpeech
                }
                // 이미 새 엔진으로 교체된 오래된 콜백이면 무시
                if (tts !== createdEngine) return@TextToSpeech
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
                    deferredText = pendingText
                    deferredSpeed = pendingSpeed
                    deferredCallback = pendingResultCallback
                    pendingText = null
                    pendingResultCallback = null
                    if (deferredText != null) {
                        if (isJapaneseAvailable) {
                            engineToSpeak = engine
                        } else {
                            deferredResult = TtsSpeakResult.MISSING_JAPANESE_VOICE
                        }
                    }
                } else {
                    isReady = false
                    isJapaneseAvailable = false
                    _availability.value = TtsAvailability.ENGINE_UNAVAILABLE
                    deferredCallback = pendingResultCallback
                    pendingText = null
                    pendingResultCallback = null
                    deferredResult = TtsSpeakResult.ENGINE_UNAVAILABLE
                }
            }

            val targetEngine = engineToSpeak
            val targetText = deferredText
            val targetResult = deferredResult
            if (targetEngine != null && targetText != null) {
                speakInternal(targetEngine, targetText, deferredSpeed)
            } else if (targetResult != null) {
                deferredCallback?.invoke(targetResult)
            }
        }
        tts = createdEngine
        // 생성자 내부에서 동기 실행된 초기화 결과가 있으면 즉시 반영
        when (syncInitStatus) {
            TextToSpeech.SUCCESS -> {
                val langResult = createdEngine.setLanguage(Locale.JAPANESE)
                isJapaneseAvailable = langResult != TextToSpeech.LANG_MISSING_DATA &&
                    langResult != TextToSpeech.LANG_NOT_SUPPORTED
                isReady = true
                _availability.value = if (isJapaneseAvailable) {
                    TtsAvailability.READY
                } else {
                    TtsAvailability.MISSING_JAPANESE_VOICE
                }
            }
            null -> Unit
            else -> {
                isReady = false
                isJapaneseAvailable = false
                _availability.value = TtsAvailability.ENGINE_UNAVAILABLE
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
        val engineToSpeak: TextToSpeech? = synchronized(lock) {
            ensureInitializedLocked()
            if (_availability.value == TtsAvailability.ENGINE_UNAVAILABLE) {
                return TtsSpeakResult.ENGINE_UNAVAILABLE
            }
            if (!isReady) {
                pendingText = cleaned
                pendingSpeed = speechRate
                pendingResultCallback = onDeferredResult
                return TtsSpeakResult.INITIALIZING
            }
            val engine = tts ?: return TtsSpeakResult.ENGINE_UNAVAILABLE
            if (!isJapaneseAvailable) {
                // 음성 데이터 설치 후 앱으로 돌아왔을 때 재시도하면 즉시 사용 가능하도록 재확인
                val langResult = engine.setLanguage(Locale.JAPANESE)
                isJapaneseAvailable = langResult != TextToSpeech.LANG_MISSING_DATA &&
                    langResult != TextToSpeech.LANG_NOT_SUPPORTED
                if (!isJapaneseAvailable) {
                    return TtsSpeakResult.MISSING_JAPANESE_VOICE
                }
                _availability.value = TtsAvailability.READY
            }
            engine
        }
        if (engineToSpeak == null) return TtsSpeakResult.ENGINE_UNAVAILABLE
        speakInternal(engineToSpeak, cleaned, speechRate)
        return TtsSpeakResult.STARTED
    }

    private fun speakInternal(engine: TextToSpeech, text: String, speechRate: Float) {
        engine.setSpeechRate(speechRate.coerceIn(0.5f, 1.8f))
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "kotoba_${System.currentTimeMillis()}")
    }

    fun stop() {
        synchronized(lock) { tts }?.stop()
    }

    fun isJapaneseVoiceReady(): Boolean = synchronized(lock) { isReady && isJapaneseAvailable }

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
