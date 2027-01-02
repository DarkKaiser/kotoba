package com.darkkaiser.kotoba.feature.quiz

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.darkkaiser.kotoba.core.model.JlptLevel
import com.darkkaiser.kotoba.core.model.QuizType
import com.darkkaiser.kotoba.core.tts.JapaneseTtsManager
import com.darkkaiser.kotoba.core.tts.TtsSpeakResult
import com.darkkaiser.kotoba.data.local.dao.WordWithState
import com.darkkaiser.kotoba.data.local.dao.WordbookSummary
import com.darkkaiser.kotoba.data.preferences.UserPreferencesRepository
import com.darkkaiser.kotoba.data.repository.KotobaRepository
import com.darkkaiser.kotoba.feature.detail.DetailNavigationHolder
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface QuizScope {
    val label: String
    data object AllTargets : QuizScope { override val label = "전체 암기대상" }
    data object SrsDue : QuizScope { override val label = "오늘 복습 (SRS)" }
    data object Unmemorized : QuizScope { override val label = "미암기 단어" }
    data class Jlpt(val level: JlptLevel) : QuizScope { override val label = "JLPT ${level.label}" }
    data class Wordbook(val id: Long, val name: String) : QuizScope { override val label = name }
}

enum class QuizPhase { SETUP, PLAYING, RESULT }

data class QuizSnackbar(
    val message: String,
    val openTtsSettings: Boolean = false
)

private data class QuizPrefsSlice(
    val quizType: QuizType,
    val quizQuestionCount: Int,
    val quizAutoAdvanceOnCorrect: Boolean,
    val enableVibration: Boolean
)

data class QuizUiState(
    val phase: QuizPhase = QuizPhase.SETUP,
    val selectedScope: QuizScope = QuizScope.AllTargets,
    val selectedType: QuizType = QuizType.EXPRESSION_TO_MEANING,
    val questionCount: Int = 10,
    val autoAdvanceOnCorrect: Boolean = false,
    val wordbooks: List<WordbookSummary> = emptyList(),
    val availableWordCount: Int = 0,
    val dueReviewCount: Int = 0,
    val totalVisibleWordCount: Int = 0,
    val enableVibration: Boolean = true,
    val questions: List<QuizQuestion> = emptyList(),
    val currentIndex: Int = 0,
    val selectedOptionIndex: Int? = null,
    val correctCount: Int = 0,
    val wrongWords: List<WordWithState> = emptyList(),
    val currentWordWordbookIds: Set<Long> = emptySet(),
    val snackbarEvent: QuizSnackbar? = null
) {
    val currentQuestion: QuizQuestion? get() = questions.getOrNull(currentIndex)
    val canStartQuiz: Boolean get() = availableWordCount > 0 && (availableWordCount >= 4 || totalVisibleWordCount >= 4)
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class QuizViewModel @Inject constructor(
    private val repository: KotobaRepository,
    private val prefsRepo: UserPreferencesRepository,
    private val ttsManager: JapaneseTtsManager,
    private val detailNavHolder: DetailNavigationHolder
) : ViewModel() {

    private val internalState = MutableStateFlow(QuizUiState())
    private var autoAdvanceJob: Job? = null
    private var startQuizJob: Job? = null

    private val selectedWordbookIds = internalState
        .map { it.selectedScope }
        .distinctUntilChanged()
        .flatMapLatest { scope ->
            if (scope is QuizScope.Wordbook) repository.observeWordIdsInWordbook(scope.id)
            else flowOf(emptyList())
        }

    private val currentWordWordbookIds = internalState
        .map { it.currentQuestion?.word?.id }
        .distinctUntilChanged()
        .flatMapLatest { wordId ->
            if (wordId != null) repository.observeWordbookIdsForWord(wordId)
            else flowOf(emptyList())
        }

    private val quizPrefsFlow = prefsRepo.preferencesFlow
        .map { prefs ->
            QuizPrefsSlice(
                quizType = prefs.quizType,
                quizQuestionCount = prefs.quizQuestionCount,
                quizAutoAdvanceOnCorrect = prefs.quizAutoAdvanceOnCorrect,
                enableVibration = prefs.enableVibration
            )
        }
        .distinctUntilChanged()

    val uiState: StateFlow<QuizUiState> = combine(
        internalState,
        repository.observeWordbookSummaries(),
        repository.observeAllVisibleWords(),
        selectedWordbookIds,
        currentWordWordbookIds,
        quizPrefsFlow,
        repository.observeReviewClock()
    ) { arr ->
        val state = arr[0] as QuizUiState
        @Suppress("UNCHECKED_CAST")
        val wordbooks = arr[1] as List<WordbookSummary>
        @Suppress("UNCHECKED_CAST")
        val allWords = arr[2] as List<WordWithState>
        @Suppress("UNCHECKED_CAST")
        val wbIds = arr[3] as List<Long>
        @Suppress("UNCHECKED_CAST")
        val currentWbIds = (arr[4] as List<Long>).toSet()
        val prefs = arr[5] as QuizPrefsSlice
        val now = arr[6] as Long

        val wbSet = wbIds.toSet()
        val rawScope = state.selectedScope
        val effectiveScope = if (rawScope is QuizScope.Wordbook) {
            val matched = wordbooks.firstOrNull { it.id == rawScope.id }
            when {
                matched == null -> QuizScope.AllTargets
                matched.name != rawScope.name -> QuizScope.Wordbook(matched.id, matched.name)
                else -> rawScope
            }
        } else {
            rawScope
        }

        val visibleWordIds = allWords.asSequence().map { it.id }.toHashSet()
        val filteredWrongWords = state.wrongWords.filter { it.id in visibleWordIds }

        val dueCount = allWords.count { it.isTarget && it.nextReviewAt in 1L..now }
        val available = when (effectiveScope) {
            QuizScope.AllTargets -> allWords.count { it.isTarget }
            QuizScope.SrsDue -> dueCount
            QuizScope.Unmemorized -> allWords.count { it.isTarget && !it.isMemorized }
            is QuizScope.Jlpt -> allWords.count { it.jlptLevel == effectiveScope.level.code }
            is QuizScope.Wordbook -> allWords.count { it.id in wbSet }
        }
        state.copy(
            selectedScope = effectiveScope,
            selectedType = prefs.quizType,
            questionCount = prefs.quizQuestionCount,
            autoAdvanceOnCorrect = prefs.quizAutoAdvanceOnCorrect,
            wordbooks = wordbooks,
            availableWordCount = available,
            dueReviewCount = dueCount,
            totalVisibleWordCount = allWords.size,
            enableVibration = prefs.enableVibration,
            wrongWords = filteredWrongWords,
            currentWordWordbookIds = currentWbIds
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), QuizUiState())

    fun selectScope(scope: QuizScope) {
        if (scope is QuizScope.SrsDue) {
            repository.refreshReviewClock()
        }
        internalState.update { it.copy(selectedScope = scope) }
    }

    fun selectType(type: QuizType) {
        internalState.update { it.copy(selectedType = type) }
        viewModelScope.launch { prefsRepo.setQuizType(type) }
    }

    fun selectCount(count: Int) {
        internalState.update { it.copy(questionCount = count) }
        viewModelScope.launch { prefsRepo.setQuizQuestionCount(count) }
    }

    fun setAutoAdvanceOnCorrect(enabled: Boolean) {
        internalState.update { it.copy(autoAdvanceOnCorrect = enabled) }
        viewModelScope.launch { prefsRepo.setQuizAutoAdvanceOnCorrect(enabled) }
    }

    fun cancelAutoAdvance() {
        autoAdvanceJob?.cancel()
        autoAdvanceJob = null
    }

    fun startQuiz(overrideWords: List<WordWithState>? = null) {
        cancelAutoAdvance()
        startQuizJob?.cancel()
        val effectiveScope = uiState.value.selectedScope
        startQuizJob = viewModelScope.launch {
            val allWords = repository.getAllVisibleWordsOnce()
            val prefs = prefsRepo.getSnapshot()
            val wordbookIds = if (overrideWords == null && effectiveScope is QuizScope.Wordbook) {
                repository.observeWordIdsInWordbook(effectiveScope.id).first().toSet()
            } else {
                emptySet()
            }
            val now = System.currentTimeMillis()
            val quizType = prefs.quizType

            val (targetPool, questions) = withContext(Dispatchers.Default) {
                val pool = overrideWords ?: when (effectiveScope) {
                    QuizScope.AllTargets -> allWords.filter { it.isTarget }
                    QuizScope.SrsDue -> allWords.filter { it.isTarget && it.nextReviewAt in 1L..now }
                    QuizScope.Unmemorized -> allWords.filter { it.isTarget && !it.isMemorized }
                    is QuizScope.Jlpt -> allWords.filter { it.jlptLevel == effectiveScope.level.code }
                    is QuizScope.Wordbook -> allWords.filter { it.id in wordbookIds }
                }
                if (pool.isEmpty() || (pool.size < 4 && allWords.size < 4)) {
                    pool to emptyList()
                } else {
                    val generated = QuizGenerator.generate(
                        targetPool = pool,
                        distractorPool = allWords,
                        quizType = quizType,
                        count = overrideWords?.size ?: prefs.quizQuestionCount
                    )
                    pool to generated
                }
            }

            if (targetPool.size < 4 && allWords.size < 4) {
                internalState.update { it.copy(snackbarEvent = QuizSnackbar("퀴즈를 시작하려면 최소 4개 이상의 단어가 필요합니다.")) }
                return@launch
            }
            if (targetPool.isEmpty()) {
                internalState.update { it.copy(snackbarEvent = QuizSnackbar("선택한 범위에 출제할 단어가 없습니다.")) }
                return@launch
            }
            if (questions.isEmpty()) {
                internalState.update { it.copy(snackbarEvent = QuizSnackbar("퀴즈 보기를 구성할 수 없습니다.")) }
                return@launch
            }

            internalState.update {
                it.copy(
                    phase = QuizPhase.PLAYING,
                    selectedScope = effectiveScope,
                    selectedType = quizType,
                    questionCount = prefs.quizQuestionCount,
                    autoAdvanceOnCorrect = prefs.quizAutoAdvanceOnCorrect,
                    questions = questions,
                    currentIndex = 0,
                    selectedOptionIndex = null,
                    correctCount = 0,
                    wrongWords = emptyList()
                )
            }
            if (quizType == QuizType.LISTENING_TO_MEANING) {
                speakCurrentPrompt()
            }
        }
    }

    fun speakCurrentPrompt(slow: Boolean = false) {
        val q = internalState.value.currentQuestion ?: return
        speakWord(q.word, slow = slow)
    }

    fun speakWord(word: WordWithState, slow: Boolean = false) {
        viewModelScope.launch {
            val baseSpeed = prefsRepo.getSnapshot().ttsSpeed
            val speed = if (slow) JapaneseTtsManager.slowSpeechRate(baseSpeed) else baseSpeed
            handleTtsResult(
                ttsManager.speak(
                    word.reading.ifBlank { word.expression },
                    speed,
                    onDeferredResult = ::handleTtsResult
                )
            )
        }
    }

    private fun handleTtsResult(result: TtsSpeakResult) {
        when (result) {
            TtsSpeakResult.MISSING_JAPANESE_VOICE -> {
                internalState.update {
                    it.copy(
                        snackbarEvent = QuizSnackbar(
                            message = "기기에 일본어 음성 데이터가 없습니다.",
                            openTtsSettings = true
                        )
                    )
                }
            }
            TtsSpeakResult.ENGINE_UNAVAILABLE -> {
                internalState.update {
                    it.copy(
                        snackbarEvent = QuizSnackbar(
                            message = "음성 합성(TTS) 엔진을 사용할 수 없습니다.",
                            openTtsSettings = true
                        )
                    )
                }
            }
            else -> Unit
        }
    }

    fun submitOption(optionIndex: Int) {
        val state = internalState.value
        if (state.selectedOptionIndex != null) return
        val q = state.currentQuestion ?: return
        val chosen = q.options.getOrNull(optionIndex) ?: return

        viewModelScope.launch {
            repository.recordQuizAnswer(q.word.id, chosen.isCorrect)
            if (state.selectedType != QuizType.LISTENING_TO_MEANING) {
                val prefs = prefsRepo.getSnapshot()
                if (prefs.autoPlayTts) {
                    handleTtsResult(
                        ttsManager.speak(
                            q.word.reading.ifBlank { q.word.expression },
                            prefs.ttsSpeed,
                            onDeferredResult = ::handleTtsResult
                        )
                    )
                }
            }
        }

        internalState.update {
            it.copy(
                selectedOptionIndex = optionIndex,
                correctCount = if (chosen.isCorrect) it.correctCount + 1 else it.correctCount,
                wrongWords = if (chosen.isCorrect) it.wrongWords else it.wrongWords + q.word
            )
        }

        if (chosen.isCorrect && state.autoAdvanceOnCorrect) {
            val submittedIndex = state.currentIndex
            cancelAutoAdvance()
            autoAdvanceJob = viewModelScope.launch {
                delay(750L)
                val curr = internalState.value
                if (curr.phase == QuizPhase.PLAYING &&
                    curr.currentIndex == submittedIndex &&
                    curr.selectedOptionIndex != null
                ) {
                    nextQuestion()
                }
            }
        }
    }

    fun nextQuestion() {
        cancelAutoAdvance()
        val state = internalState.value
        if (state.currentIndex + 1 >= state.questions.size) {
            internalState.update { it.copy(phase = QuizPhase.RESULT) }
        } else {
            internalState.update {
                it.copy(
                    currentIndex = it.currentIndex + 1,
                    selectedOptionIndex = null
                )
            }
            if (state.selectedType == QuizType.LISTENING_TO_MEANING) {
                speakCurrentPrompt()
            }
        }
    }

    fun markWrongWordsForReview() {
        val wrongIds = uiState.value.wrongWords.map { it.id }.distinct()
        if (wrongIds.isEmpty()) return
        viewModelScope.launch {
            repository.bulkRememorize(wrongIds)
            internalState.update { it.copy(snackbarEvent = QuizSnackbar("틀린 ${wrongIds.size}개 단어를 미암기·암기대상으로 전환했습니다.")) }
        }
    }

    fun retryWrongOnly() {
        val wrongs = uiState.value.wrongWords.distinctBy { it.id }
        if (wrongs.isNotEmpty()) {
            startQuiz(overrideWords = wrongs)
        }
    }

    fun backToSetup() {
        cancelAutoAdvance()
        internalState.update { it.copy(phase = QuizPhase.SETUP, selectedOptionIndex = null) }
    }

    fun prepareWrongDetailNavigation(wordId: Long): Long {
        val ids = uiState.value.wrongWords.distinctBy { it.id }.map { it.id }
        detailNavHolder.setWordSequence(ids)
        return wordId
    }

    fun prepareCurrentDetailNavigation(): Long? {
        cancelAutoAdvance()
        val q = internalState.value.currentQuestion ?: return null
        // 진행 중 아직 출제되지 않은 다음 문항이 상세 화면 이전/다음 바로 노출되지 않도록 현재 단어만 전달
        detailNavHolder.setWordSequence(listOf(q.word.id))
        return q.word.id
    }

    fun addWrongWordsToWordbook(wordbookId: Long, wordbookName: String) {
        val wrongIds = uiState.value.wrongWords.map { it.id }.distinct()
        if (wrongIds.isEmpty()) return
        viewModelScope.launch {
            val addedCount = repository.addWordsToWordbook(wordbookId, wrongIds)
            val message = if (addedCount > 0) {
                "'$wordbookName' 단어장에 오답 ${addedCount}개를 담았습니다."
            } else {
                "단어장에 담을 수 있는 오답 단어가 없습니다."
            }
            internalState.update { it.copy(snackbarEvent = QuizSnackbar(message)) }
        }
    }

    fun createWordbookAndAddWrongWords(name: String) {
        val trimmed = name.trim()
        val wrongIds = uiState.value.wrongWords.map { it.id }.distinct()
        if (trimmed.isEmpty() || wrongIds.isEmpty()) return
        viewModelScope.launch {
            val wbId = repository.createWordbook(trimmed)
            val addedCount = repository.addWordsToWordbook(wbId, wrongIds)
            val message = if (addedCount > 0) {
                "'$trimmed' 단어장을 만들고 오답 ${addedCount}개를 담았습니다."
            } else {
                "'$trimmed' 단어장을 만들었지만 담을 수 있는 오답 단어가 없습니다."
            }
            internalState.update { it.copy(snackbarEvent = QuizSnackbar(message)) }
        }
    }

    fun toggleWordbook(wordbookId: Long, add: Boolean) {
        val word = internalState.value.currentQuestion?.word ?: return
        viewModelScope.launch {
            repository.toggleWordInWordbook(wordbookId, word.id, add)
        }
    }

    fun createWordbookAndAdd(name: String) {
        val word = internalState.value.currentQuestion?.word ?: return
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val wbId = repository.createWordbook(trimmed)
            repository.toggleWordInWordbook(wbId, word.id, true)
            internalState.update { it.copy(snackbarEvent = QuizSnackbar("'$trimmed' 단어장에 담았습니다.")) }
        }
    }

    fun clearSnackbar() {
        internalState.update { it.copy(snackbarEvent = null) }
    }
}
