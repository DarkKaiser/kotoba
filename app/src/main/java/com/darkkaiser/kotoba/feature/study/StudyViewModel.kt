package com.darkkaiser.kotoba.feature.study

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.darkkaiser.kotoba.core.model.JlptLevel
import com.darkkaiser.kotoba.core.model.MemorizeOrder
import com.darkkaiser.kotoba.core.model.MemorizeTarget
import com.darkkaiser.kotoba.core.model.SrsRating
import com.darkkaiser.kotoba.core.tts.JapaneseTtsManager
import com.darkkaiser.kotoba.data.local.dao.WordWithState
import com.darkkaiser.kotoba.data.local.dao.WordbookSummary
import com.darkkaiser.kotoba.data.local.entity.UserStudyStateEntity
import com.darkkaiser.kotoba.data.preferences.UserPreferences
import com.darkkaiser.kotoba.data.preferences.UserPreferencesRepository
import com.darkkaiser.kotoba.data.repository.KotobaRepository
import com.darkkaiser.kotoba.feature.detail.DetailNavigationHolder
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.random.Random

sealed interface StudyScope {
    val label: String

    data object AllTargets : StudyScope {
        override val label: String = "전체 암기대상"
    }

    data object SrsDue : StudyScope {
        override val label: String = "오늘 SRS 복습"
    }

    data class Jlpt(val level: JlptLevel) : StudyScope {
        override val label: String = "JLPT ${level.label}"
    }

    data class Wordbook(val id: Long, val name: String) : StudyScope {
        override val label: String = name
    }
}

data class StudySnackbar(
    val message: String,
    val canUndoSrs: Boolean = false
)

data class StudyUiState(
    val scope: StudyScope = StudyScope.AllTargets,
    val prefs: UserPreferences = UserPreferences(),
    val deck: List<WordWithState> = emptyList(),
    val currentIndex: Int = 0,
    val isAnswerRevealed: Boolean = false,
    val totalInScope: Int = 0,
    val memorizedInScope: Int = 0,
    val dueReviewCount: Int = 0,
    val wordbooks: List<WordbookSummary> = emptyList(),
    val canGoBackHistory: Boolean = false,
    val snackbarEvent: StudySnackbar? = null
) {
    val currentWord: WordWithState?
        get() = deck.getOrNull(currentIndex)

    val canSeek: Boolean
        get() = deck.size > 1 && prefs.memorizeOrder != MemorizeOrder.RANDOM
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class StudyViewModel @Inject constructor(
    private val repository: KotobaRepository,
    private val prefsRepo: UserPreferencesRepository,
    private val ttsManager: JapaneseTtsManager,
    private val detailNavHolder: DetailNavigationHolder
) : ViewModel() {

    private val selectedScope = MutableStateFlow<StudyScope>(StudyScope.AllTargets)
    private val currentIndex = MutableStateFlow(0)
    private val isRevealed = MutableStateFlow(false)
    private val historyStack = ArrayDeque<Int>()
    private val snackbarEvent = MutableStateFlow<StudySnackbar?>(null)
    private var lastSrsUndo: Pair<Int, UserStudyStateEntity>? = null
    private var lastOrderApplied: MemorizeOrder? = null
    private var restoredInitialPosition = false

    private val wordbookFilterIds = selectedScope.flatMapLatest { scope ->
        if (scope is StudyScope.Wordbook) {
            repository.observeWordIdsInWordbook(scope.id)
        } else {
            flowOf(emptyList())
        }
    }

    val uiState: StateFlow<StudyUiState> = combine(
        repository.observeAllVisibleWords(),
        prefsRepo.preferencesFlow,
        selectedScope,
        wordbookFilterIds,
        repository.observeWordbookSummaries(),
        currentIndex,
        isRevealed,
        snackbarEvent
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val allWords = arr[0] as List<WordWithState>
        val prefs = arr[1] as UserPreferences
        val scope = arr[2] as StudyScope
        @Suppress("UNCHECKED_CAST")
        val wbWordIds = (arr[3] as List<Long>).toSet()
        @Suppress("UNCHECKED_CAST")
        val wordbooks = arr[4] as List<WordbookSummary>
        val rawIndex = arr[5] as Int
        val revealed = arr[6] as Boolean
        val snack = arr[7] as StudySnackbar?

        val now = System.currentTimeMillis()
        val dueCount = allWords.count { it.isTarget && it.nextReviewAt in 1L..now }

        val scopedAll = when (scope) {
            StudyScope.AllTargets -> allWords.filter { it.isTarget }
            StudyScope.SrsDue -> allWords.filter { it.isTarget && it.nextReviewAt in 1L..now }
            is StudyScope.Jlpt -> allWords.filter { it.isTarget && it.jlptLevel == scope.level.code }
            is StudyScope.Wordbook -> allWords.filter { it.id in wbWordIds }
        }

        val sorted = when (prefs.memorizeOrder) {
            MemorizeOrder.RANDOM -> scopedAll
            MemorizeOrder.EXPRESSION -> scopedAll.sortedBy { it.expression }
            MemorizeOrder.READING -> scopedAll.sortedBy { it.reading }
            MemorizeOrder.MEANING -> scopedAll.sortedBy { it.meaning }
        }

        // 순차 모드 최초 복원
        var effectiveIndex = rawIndex
        if (!restoredInitialPosition && sorted.isNotEmpty() && scope == StudyScope.AllTargets) {
            restoredInitialPosition = true
            if (prefs.memorizeOrder != MemorizeOrder.RANDOM && prefs.lastStudyOrder == prefs.memorizeOrder) {
                effectiveIndex = prefs.lastStudyPosition.coerceIn(0, sorted.lastIndex)
                if (effectiveIndex != rawIndex) currentIndex.value = effectiveIndex
            }
        }
        if (lastOrderApplied != null && lastOrderApplied != prefs.memorizeOrder) {
            effectiveIndex = 0
            currentIndex.value = 0
            historyStack.clear()
        }
        lastOrderApplied = prefs.memorizeOrder

        val clampedIndex = if (sorted.isEmpty()) 0 else effectiveIndex.coerceIn(0, sorted.lastIndex)
        val memorizedCount = scopedAll.count { it.isMemorized }

        StudyUiState(
            scope = scope,
            prefs = prefs,
            deck = sorted,
            currentIndex = clampedIndex,
            isAnswerRevealed = revealed || prefs.showMeaningByDefault,
            totalInScope = scopedAll.size,
            memorizedInScope = memorizedCount,
            dueReviewCount = dueCount,
            wordbooks = wordbooks,
            canGoBackHistory = historyStack.isNotEmpty(),
            snackbarEvent = snack
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StudyUiState())

    fun selectScope(scope: StudyScope) {
        selectedScope.value = scope
        currentIndex.value = 0
        isRevealed.value = false
        historyStack.clear()
    }

    fun toggleReveal() {
        isRevealed.update { !it }
    }

    fun speakCurrent() {
        val state = uiState.value
        val word = state.currentWord ?: return
        ttsManager.speak(word.reading.ifBlank { word.expression }, state.prefs.ttsSpeed)
    }

    fun nextWord() {
        val state = uiState.value
        val deck = state.deck
        if (deck.isEmpty()) return

        val curr = state.currentIndex
        if (historyStack.lastOrNull() != curr) {
            if (historyStack.size >= 100) historyStack.removeFirst()
            historyStack.addLast(curr)
        }

        val unmemorizedIndices = deck.indices.filter { !deck[it].isMemorized }
        val nextIdx = if (state.prefs.memorizeOrder == MemorizeOrder.RANDOM) {
            val pool = if (unmemorizedIndices.isNotEmpty()) unmemorizedIndices else deck.indices.toList()
            val candidates = if (pool.size > 1) pool.filter { it != curr } else pool
            candidates[Random.nextInt(candidates.size)]
        } else {
            val forward = ((curr + 1) until deck.size).firstOrNull { !deck[it].isMemorized }
            val wrap = (0 until curr).firstOrNull { !deck[it].isMemorized }
            forward ?: wrap ?: ((curr + 1) % deck.size)
        }

        currentIndex.value = nextIdx
        isRevealed.value = false
        persistSequentialPosition(state.prefs.memorizeOrder, nextIdx)
        autoSpeakIfEnabled(deck.getOrNull(nextIdx), state.prefs)
    }

    fun previousWord() {
        val state = uiState.value
        if (state.deck.isEmpty()) return

        val prevIdx = if (historyStack.isNotEmpty()) {
            historyStack.removeLast().coerceIn(0, state.deck.lastIndex)
        } else if (state.prefs.memorizeOrder != MemorizeOrder.RANDOM) {
            (state.currentIndex - 1 + state.deck.size) % state.deck.size
        } else {
            snackbarEvent.value = StudySnackbar("이전 암기 기록이 없습니다.")
            return
        }

        currentIndex.value = prevIdx
        isRevealed.value = false
        persistSequentialPosition(state.prefs.memorizeOrder, prevIdx)
        autoSpeakIfEnabled(state.deck.getOrNull(prevIdx), state.prefs)
    }

    fun seekTo(position: Int) {
        val state = uiState.value
        if (state.deck.isEmpty()) return
        val clamped = position.coerceIn(0, state.deck.lastIndex)
        if (clamped != state.currentIndex) {
            if (historyStack.size >= 100) historyStack.removeFirst()
            historyStack.addLast(state.currentIndex)
            currentIndex.value = clamped
            isRevealed.value = false
            persistSequentialPosition(state.prefs.memorizeOrder, clamped)
        }
    }

    fun rateSrs(rating: SrsRating) {
        val state = uiState.value
        val word = state.currentWord ?: return
        val prevIndex = state.currentIndex
        viewModelScope.launch {
            val prevState = repository.getStudyState(word.id) ?: UserStudyStateEntity(wordId = word.id)
            lastSrsUndo = prevIndex to prevState
            repository.applySrsRating(word.id, rating)
            nextWord()
            snackbarEvent.value = StudySnackbar(
                message = "'${word.expression}' · ${rating.label} 처리됨",
                canUndoSrs = true
            )
        }
    }

    fun undoLastSrs() {
        val (prevIndex, prevState) = lastSrsUndo ?: return
        lastSrsUndo = null
        viewModelScope.launch {
            repository.restoreStudyState(prevState)
            val deck = uiState.value.deck
            if (deck.isNotEmpty()) {
                currentIndex.value = prevIndex.coerceIn(0, deck.lastIndex)
            }
            isRevealed.value = false
            snackbarEvent.value = StudySnackbar("직전 SRS 평가를 되돌렸습니다.")
        }
    }

    fun toggleMemorizedCurrent(markCompleted: Boolean) {
        val word = uiState.value.currentWord ?: return
        viewModelScope.launch {
            repository.setMemorized(word.id, markCompleted, mode = "FLASHCARD")
            if (markCompleted) {
                nextWord()
            }
        }
    }

    fun rememorizeAll() {
        viewModelScope.launch {
            repository.rememorizeAllTargets()
            snackbarEvent.value = StudySnackbar("암기 대상 단어를 모두 미암기 상태로 초기화했습니다.")
        }
    }

    fun setMemorizeTarget(target: MemorizeTarget) {
        viewModelScope.launch { prefsRepo.setMemorizeTarget(target) }
    }

    fun setMemorizeOrder(order: MemorizeOrder) {
        viewModelScope.launch { prefsRepo.setMemorizeOrder(order) }
    }

    fun toggleShowMeaning() {
        val curr = uiState.value.prefs.showMeaningByDefault
        viewModelScope.launch { prefsRepo.setShowMeaningByDefault(!curr) }
    }

    fun prepareDetailNavigation(): Long? {
        val state = uiState.value
        val current = state.currentWord ?: return null
        detailNavHolder.setWordSequence(state.deck.map { it.id })
        return current.id
    }

    fun clearSnackbar() {
        snackbarEvent.value = null
    }

    private fun persistSequentialPosition(order: MemorizeOrder, position: Int) {
        if (order != MemorizeOrder.RANDOM && selectedScope.value == StudyScope.AllTargets) {
            viewModelScope.launch { prefsRepo.saveLastStudyPosition(order, position) }
        }
    }

    private fun autoSpeakIfEnabled(word: WordWithState?, prefs: UserPreferences) {
        if (prefs.autoPlayTts && word != null) {
            ttsManager.speak(word.reading.ifBlank { word.expression }, prefs.ttsSpeed)
        }
    }
}
