package com.darkkaiser.kotoba.feature.study

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.darkkaiser.kotoba.core.furigana.FuriganaParser
import com.darkkaiser.kotoba.core.model.JlptLevel
import com.darkkaiser.kotoba.core.model.MemorizeOrder
import com.darkkaiser.kotoba.core.model.MemorizeTarget
import com.darkkaiser.kotoba.core.model.SrsRating
import com.darkkaiser.kotoba.core.tts.JapaneseTtsManager
import com.darkkaiser.kotoba.core.tts.TtsSpeakResult
import com.darkkaiser.kotoba.data.local.dao.WordWithState
import com.darkkaiser.kotoba.data.local.dao.WordbookSummary
import com.darkkaiser.kotoba.data.local.entity.UserStudyStateEntity
import com.darkkaiser.kotoba.data.local.entity.WordExampleEntity
import com.darkkaiser.kotoba.data.preferences.UserPreferences
import com.darkkaiser.kotoba.data.preferences.UserPreferencesRepository
import com.darkkaiser.kotoba.data.repository.KotobaRepository
import com.darkkaiser.kotoba.feature.detail.DetailNavigationHolder
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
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

internal fun StudyScope.toPreferenceKey(): String? = when (this) {
    StudyScope.AllTargets -> "ALL"
    StudyScope.SrsDue -> null
    is StudyScope.Jlpt -> "JLPT:${level.code}"
    is StudyScope.Wordbook -> "WORDBOOK:$id"
}

internal fun decodeStudyScope(
    key: String,
    wordbooks: List<WordbookSummary>
): StudyScope {
    val trimmed = key.trim()
    return when {
        trimmed.startsWith("JLPT:") -> {
            val code = trimmed.removePrefix("JLPT:")
            val level = JlptLevel.fromCode(code)
            if (level in JlptLevel.graded) StudyScope.Jlpt(level) else StudyScope.AllTargets
        }
        trimmed.startsWith("WORDBOOK:") -> {
            val id = trimmed.removePrefix("WORDBOOK:").toLongOrNull() ?: return StudyScope.AllTargets
            val matched = wordbooks.firstOrNull { it.id == id } ?: return StudyScope.AllTargets
            StudyScope.Wordbook(matched.id, matched.name)
        }
        else -> StudyScope.AllTargets
    }
}

data class StudySnackbar(
    val message: String,
    val canUndo: Boolean = false,
    val openTtsSettings: Boolean = false,
    val id: Long = nextSnackbarId.incrementAndGet()
)

private val nextSnackbarId = java.util.concurrent.atomic.AtomicLong(0L)

private data class StudyUndoEntry(
    val scope: StudyScope,
    val prevIndex: Int,
    val prevState: UserStudyStateEntity,
    val isSrs: Boolean,
    val logId: Long? = null
)

private data class DeckSnapshot(
    val isLoaded: Boolean = false,
    val requestedScope: StudyScope = StudyScope.AllTargets,
    val scope: StudyScope = StudyScope.AllTargets,
    val order: MemorizeOrder = MemorizeOrder.RANDOM,
    val deck: List<WordWithState> = emptyList(),
    val totalInScope: Int = 0,
    val memorizedInScope: Int = 0,
    val nonTargetCountInScope: Int = 0,
    val dueReviewCount: Int = 0,
    val wordbooks: List<WordbookSummary> = emptyList()
)

data class StudyUiState(
    val scope: StudyScope = StudyScope.AllTargets,
    val prefs: UserPreferences = UserPreferences(),
    val deck: List<WordWithState> = emptyList(),
    val currentIndex: Int = 0,
    val isAnswerRevealed: Boolean = false,
    val totalInScope: Int = 0,
    val memorizedInScope: Int = 0,
    val nonTargetCountInScope: Int = 0,
    val dueReviewCount: Int = 0,
    val todayStudyCount: Int = 0,
    val wordbooks: List<WordbookSummary> = emptyList(),
    val currentWordWordbookIds: Set<Long> = emptySet(),
    val currentWordExamples: List<WordExampleEntity> = emptyList(),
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
    private val canGoBackHistoryFlow = MutableStateFlow(false)
    private val snackbarQueue = MutableStateFlow<List<StudySnackbar>>(emptyList())
    private var lastStudyUndo: StudyUndoEntry? = null
    private var lastOrderApplied: MemorizeOrder? = null
    private val restoredInitialScope = MutableStateFlow(false)
    private var restoredInitialPosition = false
    private var pendingRandomStartScope: StudyScope? = null
    @Volatile
    private var pendingUndoWordId: Long? = null
    @Volatile
    private var pendingUndoScope: StudyScope? = null
    private var isSubmittingCardAction = false
    private var lastObservedTodayCount: Int? = null
    private var notifiedDailyGoalForSession = false

    private var initialPrefsSnapshot: UserPreferences = UserPreferences()

    private val memorizeOrderFlow = prefsRepo.preferencesFlow
        .map { it.memorizeOrder }
        .distinctUntilChanged()

    private val wordbookFilterIds = selectedScope.flatMapLatest { scope ->
        if (scope is StudyScope.Wordbook) {
            repository.observeWordIdsInWordbook(scope.id)
        } else {
            flowOf(emptyList())
        }
    }

    // 덱 필터·정렬은 순수 함수로 1회만 계산하고 Dispatchers.Default에서 처리해 메인 스레드 블로킹 및 상태 경합을 방지
    private val deckSnapshot: StateFlow<DeckSnapshot> = combine(
        repository.observeAllVisibleWords(),
        memorizeOrderFlow,
        selectedScope,
        wordbookFilterIds,
        repository.observeWordbookSummaries(),
        repository.observeReviewClock()
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val allWords = arr[0] as List<WordWithState>
        val memorizeOrder = arr[1] as MemorizeOrder
        val rawScope = arr[2] as StudyScope
        @Suppress("UNCHECKED_CAST")
        val wbWordIds = arr[3] as List<Long>
        @Suppress("UNCHECKED_CAST")
        val wordbooks = arr[4] as List<WordbookSummary>
        val now = arr[5] as Long

        val wbSet = wbWordIds.toSet()
        val scope = if (rawScope is StudyScope.Wordbook) {
            val matched = wordbooks.firstOrNull { it.id == rawScope.id }
            when {
                matched == null -> StudyScope.AllTargets
                matched.name != rawScope.name -> StudyScope.Wordbook(matched.id, matched.name)
                else -> rawScope
            }
        } else {
            rawScope
        }

        val dueCount = allWords.count { it.isTarget && it.nextReviewAt in 1L..now }

        val scopedAll = when (scope) {
            StudyScope.AllTargets -> allWords.filter { it.isTarget }
            StudyScope.SrsDue -> allWords.filter { it.isTarget && it.nextReviewAt in 1L..now }
            is StudyScope.Jlpt -> allWords.filter { it.isTarget && it.jlptLevel == scope.level.code }
            is StudyScope.Wordbook -> allWords.filter { it.id in wbSet }
        }

        val sorted = when (memorizeOrder) {
            MemorizeOrder.RANDOM -> scopedAll
            MemorizeOrder.EXPRESSION -> scopedAll.sortedBy { it.expression }
            MemorizeOrder.READING -> scopedAll.sortedBy { it.reading }
            MemorizeOrder.MEANING -> scopedAll.sortedBy { it.meaning }
        }

        val memorizedCount = scopedAll.count { it.isMemorized }
        val nonTargetCount = when (scope) {
            is StudyScope.Jlpt -> allWords.count { !it.isTarget && it.jlptLevel == scope.level.code }
            StudyScope.AllTargets -> allWords.count { !it.isTarget }
            else -> 0
        }

        DeckSnapshot(
            isLoaded = true,
            requestedScope = rawScope,
            scope = scope,
            order = memorizeOrder,
            deck = sorted,
            totalInScope = scopedAll.size,
            memorizedInScope = memorizedCount,
            nonTargetCountInScope = nonTargetCount,
            dueReviewCount = dueCount,
            wordbooks = wordbooks
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DeckSnapshot())

    private val currentWordIdFlow = combine(deckSnapshot, currentIndex) { snap, idx ->
        if (snap.deck.isEmpty()) null else snap.deck[idx.coerceIn(0, snap.deck.lastIndex)].id
    }.distinctUntilChanged()

    private val currentWordWordbookIds = currentWordIdFlow.flatMapLatest { wordId ->
        if (wordId != null) repository.observeWordbookIdsForWord(wordId)
        else flowOf(emptyList())
    }

    private val currentWordExamples = currentWordIdFlow.flatMapLatest { wordId ->
        if (wordId != null) repository.observeExamples(wordId)
        else flowOf(emptyList())
    }

    // WhileSubscribed(5000)이 실제로 작동하도록 덱 보정·초기 위치 복원을 uiState 활성 구독 중에만 수행
    private val deckSyncEffectFlow = combine(deckSnapshot, restoredInitialScope) { snap, scopeReady ->
        snap to scopeReady
    }.onEach { (snap, scopeReady) ->
        if (!snap.isLoaded || !scopeReady) return@onEach

        val rawScope = selectedScope.value
        // 현재 선택된 범위로 계산된 스냅샷에서 보정(단어장 삭제·이름 변경)이 일어난 경우에만 반영
        if (snap.requestedScope == rawScope && snap.scope != snap.requestedScope) {
            selectedScope.value = snap.scope
            if (snap.scope == StudyScope.AllTargets) {
                currentIndex.value = 0
                isRevealed.value = false
                clearHistory()
            }
        }

        if (!restoredInitialPosition &&
            snap.requestedScope == selectedScope.value &&
            snap.deck.isNotEmpty()
        ) {
            restoredInitialPosition = true
            val savedScope = decodeStudyScope(initialPrefsSnapshot.lastStudyScopeKey, snap.wordbooks)
            val targetIdx = if (snap.order != MemorizeOrder.RANDOM &&
                snap.scope == savedScope &&
                initialPrefsSnapshot.lastStudyOrder == snap.order
            ) {
                initialPrefsSnapshot.lastStudyPosition.coerceIn(0, snap.deck.lastIndex)
            } else if (snap.order == MemorizeOrder.RANDOM) {
                pickRandomStartIndex(snap.deck, snap.scope)
            } else {
                currentIndex.value.coerceIn(0, snap.deck.lastIndex)
            }
            if (targetIdx != currentIndex.value) {
                currentIndex.value = targetIdx
            }
        }

        if (pendingRandomStartScope == snap.scope && snap.deck.isNotEmpty()) {
            pendingRandomStartScope = null
            if (snap.order == MemorizeOrder.RANDOM) {
                val targetIdx = pickRandomStartIndex(snap.deck, snap.scope)
                if (targetIdx != currentIndex.value) {
                    currentIndex.value = targetIdx
                }
            }
        }

        if (lastOrderApplied != null && lastOrderApplied != snap.order) {
            currentIndex.value = if (snap.order == MemorizeOrder.RANDOM && snap.deck.isNotEmpty()) {
                pickRandomStartIndex(snap.deck, snap.scope)
            } else {
                0
            }
            clearHistory()
        }
        lastOrderApplied = snap.order

        val undoWordId = pendingUndoWordId
        if (undoWordId != null && snap.scope == pendingUndoScope) {
            val restoredIdx = snap.deck.indexOfFirst { it.id == undoWordId }
            if (restoredIdx >= 0) {
                pendingUndoWordId = null
                pendingUndoScope = null
                currentIndex.value = restoredIdx
            }
        }
    }

    private val goalNoticeFlow = combine(
        repository.observeTodayStudyCount(),
        prefsRepo.preferencesFlow.map { it.dailyGoal.coerceAtLeast(1) }.distinctUntilChanged()
    ) { todayCount, dailyGoal ->
        todayCount to dailyGoal
    }.onStart {
        // 다른 탭에서 목표를 이미 달성한 뒤 암기 탭으로 복귀했을 때 지연 스낵바가 뜨지 않도록 기준값 초기화
        lastObservedTodayCount = null
    }

    val uiState: StateFlow<StudyUiState> = combine(
        deckSyncEffectFlow,
        currentIndex,
        isRevealed,
        snackbarQueue,
        goalNoticeFlow,
        currentWordWordbookIds,
        currentWordExamples,
        canGoBackHistoryFlow,
        prefsRepo.preferencesFlow
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val snap = (arr[0] as Pair<DeckSnapshot, Boolean>).first
        val rawIndex = arr[1] as Int
        val revealed = arr[2] as Boolean
        @Suppress("UNCHECKED_CAST")
        val snack = (arr[3] as List<StudySnackbar>).firstOrNull()
        @Suppress("UNCHECKED_CAST")
        val goalPair = arr[4] as Pair<Int, Int>
        val todayCount = goalPair.first
        val dailyGoal = goalPair.second
        @Suppress("UNCHECKED_CAST")
        val wbIds = (arr[5] as List<Long>).toSet()
        @Suppress("UNCHECKED_CAST")
        val examples = arr[6] as List<WordExampleEntity>
        val canGoBack = arr[7] as Boolean
        val prefs = arr[8] as UserPreferences

        val clampedIndex = if (snap.deck.isEmpty()) 0 else rawIndex.coerceIn(0, snap.deck.lastIndex)

        StudyUiState(
            scope = snap.scope,
            prefs = prefs,
            deck = snap.deck,
            currentIndex = clampedIndex,
            isAnswerRevealed = revealed || prefs.showMeaningByDefault,
            totalInScope = snap.totalInScope,
            memorizedInScope = snap.memorizedInScope,
            nonTargetCountInScope = snap.nonTargetCountInScope,
            dueReviewCount = snap.dueReviewCount,
            todayStudyCount = todayCount,
            wordbooks = snap.wordbooks,
            currentWordWordbookIds = wbIds,
            currentWordExamples = examples,
            canGoBackHistory = canGoBack,
            snackbarEvent = snack
        ).also {
            val prev = lastObservedTodayCount
            lastObservedTodayCount = todayCount
            if (prev != null && !notifiedDailyGoalForSession && prev < dailyGoal && todayCount >= dailyGoal) {
                notifiedDailyGoalForSession = true
                enqueueSnackbar(StudySnackbar("오늘의 학습 목표(${dailyGoal}단어)를 달성했습니다!"))
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StudyUiState())

    init {
        viewModelScope.launch {
            val prefs = prefsRepo.getSnapshot()
            initialPrefsSnapshot = prefs
            val wordbooks = repository.observeWordbookSummaries().first()
            if (!restoredInitialScope.value) {
                val restored = decodeStudyScope(prefs.lastStudyScopeKey, wordbooks)
                if (restored != selectedScope.value) {
                    selectedScope.value = restored
                }
                restoredInitialScope.value = true
            }
        }
    }

    private fun pushHistory(index: Int) {
        if (historyStack.lastOrNull() != index) {
            if (historyStack.size >= 100) historyStack.removeFirst()
            historyStack.addLast(index)
            canGoBackHistoryFlow.value = historyStack.isNotEmpty()
        }
    }

    private fun popHistory(): Int? {
        if (historyStack.isEmpty()) return null
        val popped = historyStack.removeLast()
        canGoBackHistoryFlow.value = historyStack.isNotEmpty()
        return popped
    }

    private fun clearHistory() {
        historyStack.clear()
        canGoBackHistoryFlow.value = false
    }

    fun selectScope(scope: StudyScope) {
        if (scope is StudyScope.SrsDue) {
            repository.refreshReviewClock()
        }
        // 알림·다른 탭에서 명시적으로 범위를 지정한 경우 이후 초기 복원 로직이 덮어쓰지 않도록 표시
        restoredInitialScope.value = true
        restoredInitialPosition = true
        pendingUndoWordId = null
        pendingUndoScope = null

        val snap = deckSnapshot.value
        val isSameLoadedScope = selectedScope.value == scope &&
            scope !is StudyScope.SrsDue &&
            snap.isLoaded &&
            snap.scope == scope
        selectedScope.value = scope
        if (isSameLoadedScope) {
            pendingRandomStartScope = null
            currentIndex.value = if (snap.order == MemorizeOrder.RANDOM && snap.deck.isNotEmpty()) {
                pickRandomStartIndex(snap.deck, snap.scope)
            } else {
                0
            }
        } else {
            pendingRandomStartScope = scope
            currentIndex.value = 0
        }
        isRevealed.value = false
        clearHistory()
        scope.toPreferenceKey()?.let { key ->
            viewModelScope.launch { prefsRepo.saveLastStudyScope(key) }
        }
    }

    private fun pickRandomStartIndex(deck: List<WordWithState>, scope: StudyScope): Int {
        if (deck.size <= 1) return 0
        val pool = if (scope is StudyScope.SrsDue) {
            deck.indices.toList()
        } else {
            val unmemorized = deck.indices.filter { !deck[it].isMemorized }
            if (unmemorized.isNotEmpty()) unmemorized else deck.indices.toList()
        }
        return pool[Random.nextInt(pool.size)]
    }

    fun toggleReveal() {
        if (uiState.value.prefs.showMeaningByDefault) return
        isRevealed.update { !it }
    }

    fun speakCurrent(slow: Boolean = false) {
        val state = uiState.value
        val word = state.currentWord ?: return
        val speed = if (slow) JapaneseTtsManager.slowSpeechRate(state.prefs.ttsSpeed) else state.prefs.ttsSpeed
        val result = ttsManager.speak(
            word.reading.ifBlank { word.expression },
            speed,
            onDeferredResult = ::handleTtsResult
        )
        handleTtsResult(result)
    }

    fun speakExample(sentenceRuby: String, slow: Boolean = false) {
        val state = uiState.value
        val plain = FuriganaParser.toPlainJapanese(sentenceRuby)
        val speed = if (slow) JapaneseTtsManager.slowSpeechRate(state.prefs.ttsSpeed) else state.prefs.ttsSpeed
        val result = ttsManager.speak(
            plain,
            speed,
            onDeferredResult = ::handleTtsResult
        )
        handleTtsResult(result)
    }

    private fun handleTtsResult(result: TtsSpeakResult) {
        when (result) {
            TtsSpeakResult.MISSING_JAPANESE_VOICE -> {
                enqueueSnackbar(
                    StudySnackbar(
                        message = "기기에 일본어 음성 데이터가 없습니다.",
                        openTtsSettings = true
                    )
                )
            }
            TtsSpeakResult.ENGINE_UNAVAILABLE -> {
                enqueueSnackbar(
                    StudySnackbar(
                        message = "음성 합성(TTS) 엔진을 사용할 수 없습니다.",
                        openTtsSettings = true
                    )
                )
            }
            else -> Unit
        }
    }

    fun nextWord(
        justMemorizedWordId: Long? = null,
        hadUnmemorizedBefore: Boolean? = null
    ): Boolean {
        val state = uiState.value
        val deck = state.deck
        if (deck.isEmpty()) return false
        pendingUndoWordId = null
        pendingUndoScope = null

        val curr = state.currentIndex
        pushHistory(curr)

        val isSrsDueScope = state.scope is StudyScope.SrsDue
        val hadUnmemorized = !isSrsDueScope && (hadUnmemorizedBefore ?: deck.any { !it.isMemorized })
        val unmemorizedIndices = if (isSrsDueScope) {
            emptyList()
        } else {
            deck.indices.filter { idx ->
                val w = deck[idx]
                !w.isMemorized && w.id != justMemorizedWordId
            }
        }
        val completedAllInScope = !isSrsDueScope && justMemorizedWordId != null &&
            hadUnmemorized && unmemorizedIndices.isEmpty()
        val onlyCurrentUnmemorized = !isSrsDueScope && justMemorizedWordId == null &&
            deck.size > 1 && unmemorizedIndices.size == 1 && unmemorizedIndices[0] == curr

        val nextIdx = if (state.prefs.memorizeOrder == MemorizeOrder.RANDOM) {
            val pool = if (!isSrsDueScope && unmemorizedIndices.isNotEmpty() && !onlyCurrentUnmemorized) {
                unmemorizedIndices
            } else {
                deck.indices.toList()
            }
            val candidates = if (pool.size > 1) pool.filter { it != curr } else pool
            candidates[Random.nextInt(candidates.size)]
        } else if (isSrsDueScope) {
            (curr + 1) % deck.size
        } else if (onlyCurrentUnmemorized) {
            (curr + 1) % deck.size
        } else {
            val forward = ((curr + 1) until deck.size).firstOrNull {
                val w = deck[it]
                !w.isMemorized && w.id != justMemorizedWordId
            }
            val wrap = (0 until curr).firstOrNull {
                val w = deck[it]
                !w.isMemorized && w.id != justMemorizedWordId
            }
            forward ?: wrap ?: ((curr + 1) % deck.size)
        }

        if (onlyCurrentUnmemorized) {
            enqueueSnackbar(StudySnackbar("남은 미암기 단어가 1개입니다."))
        }

        currentIndex.value = nextIdx
        isRevealed.value = false
        persistSequentialPosition(state.prefs.memorizeOrder, nextIdx)
        autoSpeakIfEnabled(deck.getOrNull(nextIdx), state.prefs)
        return completedAllInScope
    }

    fun previousWord() {
        val state = uiState.value
        if (state.deck.isEmpty()) return
        pendingUndoWordId = null
        pendingUndoScope = null

        val popped = popHistory()
        val prevIdx = if (popped != null) {
            popped.coerceIn(0, state.deck.lastIndex)
        } else if (state.prefs.memorizeOrder != MemorizeOrder.RANDOM) {
            (state.currentIndex - 1 + state.deck.size) % state.deck.size
        } else {
            enqueueSnackbar(StudySnackbar("이전 암기 기록이 없습니다."))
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
            pendingUndoWordId = null
            pendingUndoScope = null
            pushHistory(state.currentIndex)
            currentIndex.value = clamped
            isRevealed.value = false
            persistSequentialPosition(state.prefs.memorizeOrder, clamped)
        }
    }

    fun rateSrs(rating: SrsRating) {
        if (isSubmittingCardAction) return
        val state = uiState.value
        val word = state.currentWord ?: return
        val prevIndex = state.currentIndex
        val isSrsDueScope = state.scope is StudyScope.SrsDue
        val hadUnmemorizedBefore = !isSrsDueScope && state.deck.any { !it.isMemorized }
        isSubmittingCardAction = true
        viewModelScope.launch {
            try {
                val prevState = repository.getStudyState(word.id) ?: UserStudyStateEntity(wordId = word.id)
                val logId = repository.applySrsRating(word.id, rating) ?: return@launch
                lastStudyUndo = StudyUndoEntry(
                    scope = state.scope,
                    prevIndex = prevIndex,
                    prevState = prevState,
                    isSrs = true,
                    logId = logId
                )
                val completedAllInScope = if (isSrsDueScope) {
                    // 오늘 복습 덱에서는 평가 즉시 해당 단어가 제거되어 뒤 단어가 현재 인덱스로 당겨짐
                    val remainingDeck = state.deck.filter { it.id != word.id }
                    if (remainingDeck.isEmpty()) {
                        currentIndex.value = 0
                    } else if (state.prefs.memorizeOrder == MemorizeOrder.RANDOM) {
                        currentIndex.value = Random.nextInt(remainingDeck.size)
                    } else {
                        currentIndex.value = prevIndex.coerceIn(0, remainingDeck.lastIndex)
                    }
                    isRevealed.value = false
                    autoSpeakIfEnabled(remainingDeck.getOrNull(currentIndex.value), state.prefs)
                    false
                } else {
                    nextWord(
                        justMemorizedWordId = if (rating != SrsRating.AGAIN) word.id else null,
                        hadUnmemorizedBefore = hadUnmemorizedBefore
                    )
                }
                val message = if (completedAllInScope) {
                    "'${word.expression}' · ${rating.label} · ${state.scope.label} 모두 암기!"
                } else {
                    "'${word.expression}' · ${rating.label} 처리됨"
                }
                enqueueSnackbar(
                    StudySnackbar(
                        message = message,
                        canUndo = true
                    )
                )
            } finally {
                isSubmittingCardAction = false
            }
        }
    }

    fun toggleWordbook(wordbookId: Long, add: Boolean) {
        val word = uiState.value.currentWord ?: return
        viewModelScope.launch {
            repository.toggleWordInWordbook(wordbookId, word.id, add)
        }
    }

    fun createWordbookAndAdd(name: String) {
        val word = uiState.value.currentWord ?: return
        if (name.isBlank()) return
        viewModelScope.launch {
            val wbId = repository.createWordbook(name)
            repository.toggleWordInWordbook(wbId, word.id, true)
            enqueueSnackbar(StudySnackbar("'${name.trim()}' 단어장에 담았습니다."))
        }
    }

    fun undoLastAction() {
        val entry = lastStudyUndo ?: return
        lastStudyUndo = null
        val targetWordId = entry.prevState.wordId
        val targetScope = entry.scope
        if (selectedScope.value == targetScope) {
            pendingUndoWordId = targetWordId
            pendingUndoScope = targetScope
        } else {
            pendingUndoWordId = null
            pendingUndoScope = null
        }
        viewModelScope.launch {
            repository.restoreStudyState(entry.prevState, entry.logId)
            val snap = deckSnapshot.value
            if (snap.isLoaded && snap.scope == targetScope) {
                val restoredIdx = snap.deck.indexOfFirst { it.id == targetWordId }
                if (restoredIdx >= 0 && pendingUndoWordId == targetWordId) {
                    pendingUndoWordId = null
                    pendingUndoScope = null
                    currentIndex.value = restoredIdx
                }
            }
            if (selectedScope.value == targetScope) {
                isRevealed.value = false
            }
            enqueueSnackbar(
                StudySnackbar(
                    if (entry.isSrs) "직전 SRS 평가를 되돌렸습니다." else "직전 암기완료 처리를 되돌렸습니다."
                )
            )
        }
    }

    fun toggleMemorizedCurrent(markCompleted: Boolean) {
        if (isSubmittingCardAction) return
        val state = uiState.value
        val word = state.currentWord ?: return
        val prevIndex = state.currentIndex
        val hadUnmemorizedBefore = state.scope !is StudyScope.SrsDue && state.deck.any { !it.isMemorized }
        isSubmittingCardAction = true
        viewModelScope.launch {
            try {
                val prevState = if (markCompleted) {
                    repository.getStudyState(word.id) ?: UserStudyStateEntity(wordId = word.id)
                } else null
                val logId = repository.setMemorized(word.id, markCompleted, mode = "FLASHCARD")
                if (markCompleted && logId == null) return@launch
                if (markCompleted && prevState != null) {
                    lastStudyUndo = StudyUndoEntry(
                        scope = state.scope,
                        prevIndex = prevIndex,
                        prevState = prevState,
                        isSrs = false,
                        logId = logId
                    )
                }
                if (markCompleted) {
                    val completedAllInScope = nextWord(
                        justMemorizedWordId = word.id,
                        hadUnmemorizedBefore = hadUnmemorizedBefore
                    )
                    val message = if (completedAllInScope) {
                        "'${word.expression}' 암기완료 · ${state.scope.label} 모두 암기!"
                    } else {
                        "'${word.expression}' 암기완료 처리됨"
                    }
                    enqueueSnackbar(
                        StudySnackbar(
                            message = message,
                            canUndo = true
                        )
                    )
                }
            } finally {
                isSubmittingCardAction = false
            }
        }
    }

    fun rememorizeAll() {
        viewModelScope.launch {
            repository.rememorizeAllTargets()
            enqueueSnackbar(StudySnackbar("암기 대상 단어를 모두 미암기 상태로 초기화했습니다."))
        }
    }

    fun rememorizeCurrentScope() {
        val state = uiState.value
        val ids = state.deck.map { it.id }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repository.bulkRememorize(ids)
            enqueueSnackbar(
                StudySnackbar("'${state.scope.label}' 범위의 ${ids.size}개 단어를 미암기 상태로 초기화했습니다.")
            )
        }
    }

    fun enableAllTargetsForCurrentJlpt() {
        val scope = uiState.value.scope as? StudyScope.Jlpt ?: return
        viewModelScope.launch {
            val ids = repository.getAllVisibleWordsOnce()
                .filter { it.jlptLevel == scope.level.code && !it.isTarget }
                .map { it.id }
            if (ids.isNotEmpty()) {
                repository.bulkSetTarget(ids, isTarget = true)
                enqueueSnackbar(StudySnackbar("${scope.level.label} 단어 ${ids.size}개를 암기대상으로 설정했습니다."))
            }
        }
    }

    fun enableAllTargets() {
        viewModelScope.launch {
            val ids = repository.getAllVisibleWordsOnce()
                .filter { !it.isTarget }
                .map { it.id }
            if (ids.isNotEmpty()) {
                repository.bulkSetTarget(ids, isTarget = true)
                enqueueSnackbar(StudySnackbar("전체 단어 ${ids.size}개를 암기대상으로 설정했습니다."))
            }
        }
    }

    fun setMemorizeTarget(target: MemorizeTarget) {
        viewModelScope.launch { prefsRepo.setMemorizeTarget(target) }
    }

    fun setMemorizeOrder(order: MemorizeOrder) {
        viewModelScope.launch { prefsRepo.setMemorizeOrder(order) }
    }

    fun toggleShowMeaning() {
        val next = !uiState.value.prefs.showMeaningByDefault
        if (!next) {
            isRevealed.value = false
        }
        viewModelScope.launch { prefsRepo.setShowMeaningByDefault(next) }
        enqueueSnackbar(
            StudySnackbar(
                if (next) "뜻 상시 표시를 켰습니다." else "뜻 상시 표시를 껐습니다."
            )
        )
    }

    fun prepareDetailNavigation(): Long? {
        val state = uiState.value
        val current = state.currentWord ?: return null
        detailNavHolder.setWordSequence(state.deck.map { it.id })
        return current.id
    }

    private fun enqueueSnackbar(event: StudySnackbar) {
        snackbarQueue.update { queue ->
            // 연속 평가·완료로 직전 실행 취소 스낵바가 쌓이는 것을 방지하고, 목표 달성/오류 메시지는 유실 없이 순차 표시
            if (event.canUndo) {
                queue.filterNot { it.canUndo } + event
            } else {
                queue + event
            }
        }
    }

    fun clearSnackbar(id: Long? = null) {
        snackbarQueue.update { queue ->
            when {
                queue.isEmpty() -> queue
                id != null -> queue.filterNot { it.id == id }
                else -> queue.drop(1)
            }
        }
    }

    private fun persistSequentialPosition(order: MemorizeOrder, position: Int) {
        val scopeKey = selectedScope.value.toPreferenceKey() ?: return
        if (order != MemorizeOrder.RANDOM) {
            viewModelScope.launch { prefsRepo.saveLastStudyPosition(scopeKey, order, position) }
        }
    }

    private fun autoSpeakIfEnabled(word: WordWithState?, prefs: UserPreferences) {
        if (prefs.autoPlayTts && word != null) {
            val result = ttsManager.speak(
                word.reading.ifBlank { word.expression },
                prefs.ttsSpeed,
                onDeferredResult = ::handleTtsResult
            )
            handleTtsResult(result)
        }
    }
}
