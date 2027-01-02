package com.darkkaiser.kotoba.feature.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.darkkaiser.kotoba.core.furigana.FuriganaParser
import com.darkkaiser.kotoba.core.tts.JapaneseTtsManager
import com.darkkaiser.kotoba.core.tts.TtsSpeakResult
import com.darkkaiser.kotoba.data.local.dao.WordWithState
import com.darkkaiser.kotoba.data.local.dao.WordbookSummary
import com.darkkaiser.kotoba.data.local.entity.HanjaEntity
import com.darkkaiser.kotoba.data.local.entity.WordExampleEntity
import com.darkkaiser.kotoba.data.preferences.UserPreferences
import com.darkkaiser.kotoba.data.preferences.UserPreferencesRepository
import com.darkkaiser.kotoba.data.repository.KotobaRepository
import com.darkkaiser.kotoba.ui.components.WordEditorPayload
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DetailSnackbar(
    val message: String,
    val openTtsSettings: Boolean = false
)

data class WordDetailUiState(
    val isLoaded: Boolean = false,
    val word: WordWithState? = null,
    val examples: List<WordExampleEntity> = emptyList(),
    val hanjaList: List<HanjaEntity> = emptyList(),
    val wordbooks: List<WordbookSummary> = emptyList(),
    val belongingWordbookIds: Set<Long> = emptySet(),
    val prefs: UserPreferences = UserPreferences(),
    val sequencePosition: Int = -1,
    val sequenceTotal: Int = 0,
    val deletedOrHidden: Boolean = false,
    val snackbarEvent: DetailSnackbar? = null
) {
    val canMovePrev: Boolean get() = sequencePosition > 0
    val canMoveNext: Boolean get() = sequencePosition >= 0 && sequencePosition < sequenceTotal - 1
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class WordDetailViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val repository: KotobaRepository,
    private val prefsRepo: UserPreferencesRepository,
    private val ttsManager: JapaneseTtsManager,
    private val detailNavHolder: DetailNavigationHolder
) : ViewModel() {

    private val initialWordId: Long = savedStateHandle.get<Long>("wordId") ?: -1L
    private val currentWordId: StateFlow<Long> = savedStateHandle.getStateFlow(KEY_CURRENT_WORD_ID, initialWordId)
    private val deletedOrHidden = MutableStateFlow(false)
    private val snackbarEvent = MutableStateFlow<DetailSnackbar?>(null)

    private val wordFlow = currentWordId.flatMapLatest { repository.observeWord(it) }
    private val examplesFlow = currentWordId.flatMapLatest { repository.observeExamples(it) }
    private val belongingWbFlow = currentWordId.flatMapLatest { repository.observeWordbookIdsForWord(it) }
    private val hanjaFlow = wordFlow.flatMapLatest { w ->
        flow {
            emit(if (w != null) repository.lookupHanjaForExpression(w.expression) else emptyList())
        }
    }

    val uiState: StateFlow<WordDetailUiState> = combine(
        wordFlow,
        examplesFlow,
        hanjaFlow,
        repository.observeWordbookSummaries(),
        belongingWbFlow,
        prefsRepo.preferencesFlow,
        deletedOrHidden,
        snackbarEvent
    ) { arr ->
        val word = arr[0] as WordWithState?
        @Suppress("UNCHECKED_CAST")
        val examples = arr[1] as List<WordExampleEntity>
        @Suppress("UNCHECKED_CAST")
        val hanja = arr[2] as List<HanjaEntity>
        @Suppress("UNCHECKED_CAST")
        val wordbooks = arr[3] as List<WordbookSummary>
        @Suppress("UNCHECKED_CAST")
        val wbIds = (arr[4] as List<Long>).toSet()
        val prefs = arr[5] as UserPreferences
        val closed = arr[6] as Boolean
        val snack = arr[7] as DetailSnackbar?

        val seq = detailNavHolder.getSequence()
        val pos = if (word != null) seq.indexOf(word.id) else -1

        WordDetailUiState(
            isLoaded = true,
            word = word,
            examples = examples,
            hanjaList = hanja,
            wordbooks = wordbooks,
            belongingWordbookIds = wbIds,
            prefs = prefs,
            sequencePosition = pos,
            sequenceTotal = seq.size,
            deletedOrHidden = closed,
            snackbarEvent = snack
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WordDetailUiState())

    fun movePrev() {
        val seq = detailNavHolder.getSequence()
        val pos = seq.indexOf(currentWordId.value)
        if (pos > 0) savedStateHandle[KEY_CURRENT_WORD_ID] = seq[pos - 1]
    }

    fun moveNext() {
        val seq = detailNavHolder.getSequence()
        val pos = seq.indexOf(currentWordId.value)
        if (pos >= 0 && pos < seq.lastIndex) savedStateHandle[KEY_CURRENT_WORD_ID] = seq[pos + 1]
    }

    fun speakWord(slow: Boolean = false) {
        val word = uiState.value.word ?: return
        val baseSpeed = uiState.value.prefs.ttsSpeed
        val speed = if (slow) JapaneseTtsManager.slowSpeechRate(baseSpeed) else baseSpeed
        handleTtsResult(
            ttsManager.speak(
                word.reading.ifBlank { word.expression },
                speed,
                onDeferredResult = ::handleTtsResult
            )
        )
    }

    fun speakExample(sentenceRuby: String, slow: Boolean = false) {
        val plain = FuriganaParser.toPlainJapanese(sentenceRuby)
        val baseSpeed = uiState.value.prefs.ttsSpeed
        val speed = if (slow) JapaneseTtsManager.slowSpeechRate(baseSpeed) else baseSpeed
        handleTtsResult(
            ttsManager.speak(
                plain,
                speed,
                onDeferredResult = ::handleTtsResult
            )
        )
    }

    private fun handleTtsResult(result: TtsSpeakResult) {
        when (result) {
            TtsSpeakResult.MISSING_JAPANESE_VOICE -> {
                snackbarEvent.value = DetailSnackbar(
                    message = "기기에 일본어 음성 데이터가 없습니다.",
                    openTtsSettings = true
                )
            }
            TtsSpeakResult.ENGINE_UNAVAILABLE -> {
                snackbarEvent.value = DetailSnackbar(
                    message = "음성 합성(TTS) 엔진을 사용할 수 없습니다.",
                    openTtsSettings = true
                )
            }
            else -> Unit
        }
    }

    fun clearSnackbar() {
        snackbarEvent.value = null
    }

    fun toggleFurigana() {
        val curr = uiState.value.prefs.showFuriganaInExamples
        viewModelScope.launch { prefsRepo.setShowFuriganaInExamples(!curr) }
    }

    fun toggleTarget() {
        val w = uiState.value.word ?: return
        viewModelScope.launch { repository.setMemorizeTarget(w.id, !w.isTarget) }
    }

    fun toggleMemorized() {
        val w = uiState.value.word ?: return
        viewModelScope.launch { repository.setMemorized(w.id, !w.isMemorized) }
    }

    fun saveWordEdits(payload: WordEditorPayload) {
        val w = uiState.value.word ?: return
        viewModelScope.launch {
            repository.updateUserWord(
                wordId = w.id,
                expression = payload.expression,
                reading = payload.reading,
                meaning = payload.meaning,
                jlptLevel = payload.jlptLevel,
                posCodes = payload.posCodes,
                memo = payload.memo
            )
        }
    }

    fun addUserExample(sentenceRuby: String, translation: String) {
        val w = uiState.value.word ?: return
        if (sentenceRuby.isBlank() || translation.isBlank()) return
        viewModelScope.launch { repository.addUserExample(w.id, sentenceRuby, translation) }
    }

    fun deleteUserExample(exampleId: Long) {
        viewModelScope.launch { repository.deleteUserExample(exampleId) }
    }

    fun toggleWordbook(wordbookId: Long, add: Boolean) {
        val w = uiState.value.word ?: return
        viewModelScope.launch { repository.toggleWordInWordbook(wordbookId, w.id, add) }
    }

    fun createWordbookAndAdd(name: String) {
        val w = uiState.value.word ?: return
        viewModelScope.launch {
            val wbId = repository.createWordbook(name)
            repository.toggleWordInWordbook(wbId, w.id, true)
        }
    }

    fun deleteOrHideWord() {
        val w = uiState.value.word ?: return
        viewModelScope.launch {
            if (w.source == "USER") {
                repository.deleteUserWord(w.id)
            } else {
                repository.hideWord(w.id)
            }
            deletedOrHidden.value = true
        }
    }

    companion object {
        private const val KEY_CURRENT_WORD_ID = "current_word_id"
    }
}
