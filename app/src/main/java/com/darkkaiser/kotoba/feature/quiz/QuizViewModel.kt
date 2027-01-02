package com.darkkaiser.kotoba.feature.quiz

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.darkkaiser.kotoba.core.model.JlptLevel
import com.darkkaiser.kotoba.core.model.QuizType
import com.darkkaiser.kotoba.core.tts.JapaneseTtsManager
import com.darkkaiser.kotoba.data.local.dao.WordWithState
import com.darkkaiser.kotoba.data.local.dao.WordbookSummary
import com.darkkaiser.kotoba.data.preferences.UserPreferencesRepository
import com.darkkaiser.kotoba.data.repository.KotobaRepository
import com.darkkaiser.kotoba.feature.detail.DetailNavigationHolder
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface QuizScope {
    val label: String
    data object AllTargets : QuizScope { override val label = "전체 암기대상" }
    data object Unmemorized : QuizScope { override val label = "미암기 단어" }
    data class Jlpt(val level: JlptLevel) : QuizScope { override val label = "JLPT ${level.label}" }
    data class Wordbook(val id: Long, val name: String) : QuizScope { override val label = name }
}

enum class QuizPhase { SETUP, PLAYING, RESULT }

data class QuizUiState(
    val phase: QuizPhase = QuizPhase.SETUP,
    val selectedScope: QuizScope = QuizScope.AllTargets,
    val selectedType: QuizType = QuizType.EXPRESSION_TO_MEANING,
    val questionCount: Int = 10,
    val wordbooks: List<WordbookSummary> = emptyList(),
    val questions: List<QuizQuestion> = emptyList(),
    val currentIndex: Int = 0,
    val selectedOptionIndex: Int? = null,
    val correctCount: Int = 0,
    val wrongWords: List<WordWithState> = emptyList(),
    val snackbarMessage: String? = null
) {
    val currentQuestion: QuizQuestion? get() = questions.getOrNull(currentIndex)
}

@HiltViewModel
class QuizViewModel @Inject constructor(
    private val repository: KotobaRepository,
    private val prefsRepo: UserPreferencesRepository,
    private val ttsManager: JapaneseTtsManager,
    private val detailNavHolder: DetailNavigationHolder
) : ViewModel() {

    private val internalState = MutableStateFlow(QuizUiState())

    val uiState: StateFlow<QuizUiState> = combine(
        internalState,
        repository.observeWordbookSummaries()
    ) { state, wordbooks ->
        state.copy(wordbooks = wordbooks)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), QuizUiState())

    fun selectScope(scope: QuizScope) {
        internalState.update { it.copy(selectedScope = scope) }
    }

    fun selectType(type: QuizType) {
        internalState.update { it.copy(selectedType = type) }
    }

    fun selectCount(count: Int) {
        internalState.update { it.copy(questionCount = count) }
    }

    fun startQuiz(overrideWords: List<WordWithState>? = null) {
        viewModelScope.launch {
            val allWords = repository.getAllVisibleWordsOnce()
            val s = internalState.value
            val targetPool = overrideWords ?: when (val scope = s.selectedScope) {
                QuizScope.AllTargets -> allWords.filter { it.isTarget }
                QuizScope.Unmemorized -> allWords.filter { it.isTarget && !it.isMemorized }
                is QuizScope.Jlpt -> allWords.filter { it.jlptLevel == scope.level.code }
                is QuizScope.Wordbook -> {
                    val ids = repository.observeWordIdsInWordbook(scope.id).first().toSet()
                    allWords.filter { it.id in ids }
                }
            }

            if (targetPool.size < 4 && allWords.size < 4) {
                internalState.update { it.copy(snackbarMessage = "퀴즈를 시작하려면 최소 4개 이상의 단어가 필요합니다.") }
                return@launch
            }
            if (targetPool.isEmpty()) {
                internalState.update { it.copy(snackbarMessage = "선택한 범위에 출제할 단어가 없습니다.") }
                return@launch
            }

            val questions = QuizGenerator.generate(
                targetPool = targetPool,
                distractorPool = allWords,
                quizType = s.selectedType,
                count = if (overrideWords != null) overrideWords.size else s.questionCount
            )
            if (questions.isEmpty()) {
                internalState.update { it.copy(snackbarMessage = "퀴즈 보기를 구성할 수 없습니다.") }
                return@launch
            }

            internalState.update {
                it.copy(
                    phase = QuizPhase.PLAYING,
                    questions = questions,
                    currentIndex = 0,
                    selectedOptionIndex = null,
                    correctCount = 0,
                    wrongWords = emptyList()
                )
            }
            if (s.selectedType == QuizType.LISTENING_TO_MEANING) {
                speakCurrentPrompt()
            }
        }
    }

    fun speakCurrentPrompt() {
        val q = internalState.value.currentQuestion ?: return
        viewModelScope.launch {
            val speed = prefsRepo.getSnapshot().ttsSpeed
            ttsManager.speak(q.word.reading.ifBlank { q.word.expression }, speed)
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
                    ttsManager.speak(q.word.reading.ifBlank { q.word.expression }, prefs.ttsSpeed)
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
    }

    fun nextQuestion() {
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
        val wrongIds = internalState.value.wrongWords.map { it.id }.distinct()
        if (wrongIds.isEmpty()) return
        viewModelScope.launch {
            repository.bulkRememorize(wrongIds)
            internalState.update { it.copy(snackbarMessage = "틀린 ${wrongIds.size}개 단어를 미암기·암기대상으로 전환했습니다.") }
        }
    }

    fun retryWrongOnly() {
        val wrongs = internalState.value.wrongWords.distinctBy { it.id }
        if (wrongs.isNotEmpty()) {
            startQuiz(overrideWords = wrongs)
        }
    }

    fun backToSetup() {
        internalState.update { it.copy(phase = QuizPhase.SETUP, selectedOptionIndex = null) }
    }

    fun prepareWrongDetailNavigation(wordId: Long): Long {
        val ids = internalState.value.wrongWords.distinctBy { it.id }.map { it.id }
        detailNavHolder.setWordSequence(ids)
        return wordId
    }

    fun clearSnackbar() {
        internalState.update { it.copy(snackbarMessage = null) }
    }
}
