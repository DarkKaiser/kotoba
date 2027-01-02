package com.darkkaiser.kotoba.core.tts

import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import java.util.concurrent.Executors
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
    // TextToSpeech 생성·setLanguage·speak Binder IPC와 내부 상태 접근을 단일 백그라운드 스레드로 직렬화해
    // 메인 스레드 블로킹과 OnInitListener 간 락 경합을 방지합니다.
    private val ttsExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "kotoba-tts").apply { isDaemon = true }
    }
    private var tts: TextToSpeech? = null
    private var isInitInProgress = false
    private var isReady = false
    private var isJapaneseAvailable = false
    @Volatile
    private var readySnapshot = false
    @Volatile
    private var japaneseAvailableSnapshot = false
    private var pendingText: String? = null
    private var pendingSpeed: Float = 1.0f
    private var pendingResultCallback: ((TtsSpeakResult) -> Unit)? = null

    private val _availability = MutableStateFlow(TtsAvailability.UNKNOWN)
    val availability: StateFlow<TtsAvailability> = _availability

    private fun ensureInitializedOnWorker() {
        if (tts != null && _availability.value == TtsAvailability.ENGINE_UNAVAILABLE) {
            runCatching { tts?.shutdown() }
            tts = null
            isInitInProgress = false
            updateReadyFlags(ready = false, japaneseAvailable = false)
            _availability.value = TtsAvailability.UNKNOWN
        }
        if (tts != null || isInitInProgress) return
        isInitInProgress = true

        var createdEngine: TextToSpeech? = null
        val initListener = TextToSpeech.OnInitListener { status ->
            ttsExecutor.execute {
                val engine = createdEngine ?: return@execute
                // 이미 새 엔진으로 교체된 오래된 콜백이면 무시
                if (tts !== engine && tts != null) return@execute
                applyInitResultOnWorker(engine, status)
            }
        }
        createdEngine = runCatching { TextToSpeech(context, initListener) }.getOrNull()
        if (createdEngine == null) {
            isInitInProgress = false
            updateReadyFlags(ready = false, japaneseAvailable = false)
            _availability.value = TtsAvailability.ENGINE_UNAVAILABLE
            val callback = pendingResultCallback
            pendingText = null
            pendingResultCallback = null
            callback?.invoke(TtsSpeakResult.ENGINE_UNAVAILABLE)
            return
        }
        tts = createdEngine
    }

    private fun applyInitResultOnWorker(engine: TextToSpeech, status: Int) {
        isInitInProgress = false
        val deferredText = pendingText
        val deferredSpeed = pendingSpeed
        val deferredCallback = pendingResultCallback
        pendingText = null
        pendingResultCallback = null

        if (status == TextToSpeech.SUCCESS) {
            val langResult = engine.setLanguage(Locale.JAPANESE)
            val available = langResult != TextToSpeech.LANG_MISSING_DATA &&
                langResult != TextToSpeech.LANG_NOT_SUPPORTED
            updateReadyFlags(ready = true, japaneseAvailable = available)
            _availability.value = if (available) {
                TtsAvailability.READY
            } else {
                TtsAvailability.MISSING_JAPANESE_VOICE
            }
            if (deferredText != null) {
                if (available) {
                    speakInternal(engine, deferredText, deferredSpeed)
                } else {
                    deferredCallback?.invoke(TtsSpeakResult.MISSING_JAPANESE_VOICE)
                }
            }
        } else {
            updateReadyFlags(ready = false, japaneseAvailable = false)
            _availability.value = TtsAvailability.ENGINE_UNAVAILABLE
            deferredCallback?.invoke(TtsSpeakResult.ENGINE_UNAVAILABLE)
        }
    }

    private fun updateReadyFlags(ready: Boolean, japaneseAvailable: Boolean) {
        isReady = ready
        isJapaneseAvailable = japaneseAvailable
        readySnapshot = ready
        japaneseAvailableSnapshot = japaneseAvailable
    }

    fun speak(
        text: String,
        speechRate: Float = 1.0f,
        onDeferredResult: ((TtsSpeakResult) -> Unit)? = null
    ): TtsSpeakResult {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return TtsSpeakResult.STARTED

        val initialReturn = when {
            !readySnapshot -> TtsSpeakResult.INITIALIZING
            !japaneseAvailableSnapshot -> TtsSpeakResult.INITIALIZING
            else -> TtsSpeakResult.STARTED
        }

        ttsExecutor.execute {
            ensureInitializedOnWorker()
            if (_availability.value == TtsAvailability.ENGINE_UNAVAILABLE) {
                onDeferredResult?.invoke(TtsSpeakResult.ENGINE_UNAVAILABLE)
                return@execute
            }
            if (!isReady) {
                pendingText = cleaned
                pendingSpeed = speechRate
                pendingResultCallback = onDeferredResult
                return@execute
            }
            val engine = tts ?: run {
                onDeferredResult?.invoke(TtsSpeakResult.ENGINE_UNAVAILABLE)
                return@execute
            }
            if (!isJapaneseAvailable) {
                // 음성 데이터 설치 후 앱으로 돌아왔을 때 재시도하면 즉시 사용 가능하도록 재확인
                val langResult = engine.setLanguage(Locale.JAPANESE)
                val available = langResult != TextToSpeech.LANG_MISSING_DATA &&
                    langResult != TextToSpeech.LANG_NOT_SUPPORTED
                updateReadyFlags(ready = true, japaneseAvailable = available)
                if (!available) {
                    onDeferredResult?.invoke(TtsSpeakResult.MISSING_JAPANESE_VOICE)
                    return@execute
                }
                _availability.value = TtsAvailability.READY
            }
            speakInternal(engine, cleaned, speechRate)
        }
        return initialReturn
    }

    private fun speakInternal(engine: TextToSpeech, text: String, speechRate: Float) {
        engine.setSpeechRate(speechRate.coerceIn(0.5f, 1.8f))
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "kotoba_${System.currentTimeMillis()}")
    }

    fun stop() {
        ttsExecutor.execute {
            pendingText = null
            pendingResultCallback = null
            tts?.stop()
        }
    }

    fun isJapaneseVoiceReady(): Boolean = readySnapshot && japaneseAvailableSnapshot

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
