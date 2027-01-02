package com.darkkaiser.kotoba.feature.vocabulary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.darkkaiser.kotoba.core.model.JlptLevel
import com.darkkaiser.kotoba.core.model.PartOfSpeech
import com.darkkaiser.kotoba.core.model.WordSort
import com.darkkaiser.kotoba.core.tts.JapaneseTtsManager
import com.darkkaiser.kotoba.core.tts.TtsSpeakResult
import com.darkkaiser.kotoba.data.local.dao.WordWithState
import com.darkkaiser.kotoba.data.local.dao.WordbookSummary
import com.darkkaiser.kotoba.data.preferences.UserPreferencesRepository
import com.darkkaiser.kotoba.data.repository.KotobaRepository
import com.darkkaiser.kotoba.feature.detail.DetailNavigationHolder
import com.darkkaiser.kotoba.ui.components.WordEditorPayload
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 히라가나·가타카나 상호 검색을 위해 가타카나(U+30A1..U+30F6)를 히라가나(U+3041..U+3096)로 정규화합니다.
 */
object KanaNormalizer {
    fun normalize(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            sb.append(
                if (ch in '\u30A1'..'\u30F6') (ch.code - 0x60).toChar()
                else ch.lowercaseChar()
            )
        }
        return sb.toString()
    }
}

private data class IndexedWord(
    val word: WordWithState,
    val normExpression: String,
    val normReading: String,
    val normMeaning: String,
    val normMemo: String
)

enum class TargetFilter(val label: String) { ALL("전체"), TARGET_ONLY("암기대상"), NON_TARGET_ONLY("비대상") }
enum class MemorizedFilter(val label: String) { ALL("전체"), MEMORIZED_ONLY("암기완료"), UNMEMORIZED_ONLY("미암기") }
enum class SourceFilter(val label: String) { ALL("전체"), MASTER_ONLY("기본 단어"), USER_ONLY("내 단어") }

data class VocabularyFilter(
    val query: String = "",
    val selectedJlpt: Set<JlptLevel> = JlptLevel.entries.toSet(),
    val selectedPos: PartOfSpeech? = null,
    val targetFilter: TargetFilter = TargetFilter.ALL,
    val memorizedFilter: MemorizedFilter = MemorizedFilter.ALL,
    val sourceFilter: SourceFilter = SourceFilter.ALL,
    val sort: WordSort = WordSort.EXPRESSION,
    val activeWordbookId: Long? = null
)

data class VocabularySnackbar(
    val message: String,
    val openTtsSettings: Boolean = false,
    val undoAction: (() -> Unit)? = null
)

data class VocabularyUiState(
    val filter: VocabularyFilter = VocabularyFilter(),
    val words: List<WordWithState> = emptyList(),
    val totalAllWords: Int = 0,
    val totalTargets: Int = 0,
    val totalMemorized: Int = 0,
    val wordbooks: List<WordbookSummary> = emptyList(),
    val wordbookWordIds: Set<Long> = emptySet(),
    val activeWordbookName: String? = null,
    val recentSearches: List<String> = emptyList(),
    val snackbarEvent: VocabularySnackbar? = null
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class VocabularyViewModel @Inject constructor(
    private val repository: KotobaRepository,
    private val prefsRepo: UserPreferencesRepository,
    private val ttsManager: JapaneseTtsManager,
    private val detailNavHolder: DetailNavigationHolder
) : ViewModel() {

    private val filterState = MutableStateFlow(VocabularyFilter())
    private val snackbarEvent = MutableStateFlow<VocabularySnackbar?>(null)
    private val pickerWordId = MutableStateFlow<Long?>(null)
    @Volatile
    private var latestIndexedWords: List<IndexedWord> = emptyList()
    @Volatile
    private var latestWordbookSet: Set<Long>? = null

    val pickerWordbookIds: StateFlow<Set<Long>> = pickerWordId
        .flatMapLatest { id ->
            if (id != null) repository.observeWordbookIdsForWord(id)
            else flowOf(emptyList())
        }
        .combine(pickerWordId) { ids, id ->
            if (id != null) ids.toSet() else emptySet()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private val activeWordbookIds = filterState
        .map { it.activeWordbookId }
        .distinctUntilChanged()
        .flatMapLatest { wbId ->
            if (wbId != null) repository.observeWordIdsInWordbook(wbId)
            else flowOf(null)
        }

    private val debouncedQueryFlow = filterState
        .map { it.query }
        .distinctUntilChanged()
        .debounce { q -> if (q.isBlank()) 0L else 150L }

    private val effectiveFilterFlow = combine(filterState, debouncedQueryFlow) { f, dq ->
        f.copy(query = dq)
    }.distinctUntilChanged()

    private val indexedWordsFlow = repository.observeAllVisibleWords()
        .map { list ->
            list.map { w ->
                IndexedWord(
                    word = w,
                    normExpression = KanaNormalizer.normalize(w.expression),
                    normReading = KanaNormalizer.normalize(w.reading),
                    normMeaning = KanaNormalizer.normalize(w.meaning),
                    normMemo = KanaNormalizer.normalize(w.personalMemo)
                )
            }
        }
        .flowOn(Dispatchers.Default)

    private val recentSearchesFlow = prefsRepo.preferencesFlow
        .map { it.recentSearches }
        .distinctUntilChanged()

    private val computedState: StateFlow<VocabularyUiState> = combine(
        indexedWordsFlow,
        repository.observeWordbookSummaries(),
        repository.observeAllWordIdsInAnyWordbook(),
        effectiveFilterFlow,
        activeWordbookIds
    ) { indexedWords, wordbooks, allWbWordIdsList, filter, wbIds ->
        val allWbWordIds = allWbWordIdsList.toSet()
        val activeWbName = filter.activeWordbookId?.let { id ->
            wordbooks.firstOrNull { it.id == id }?.name
        }
        // 단어장 삭제·덮어쓰기 복원으로 사라진 ID가 남아 있을 때 전체 목록이 0개로 고정되는 것을 방지
        val wbSet = if (filter.activeWordbookId != null && activeWbName != null) {
            wbIds?.toSet()
        } else {
            null
        }
        latestIndexedWords = indexedWords
        latestWordbookSet = wbSet

        val filtered = filterIndexedWords(indexedWords, filter, wbSet)

        val sorted = when (filter.sort) {
            WordSort.EXPRESSION -> filtered.sortedBy { it.expression }
            WordSort.READING -> filtered.sortedBy { it.reading }
            WordSort.MEANING -> filtered.sortedBy { it.meaning }
            WordSort.RECENT -> filtered.sortedByDescending { it.updatedAt }
        }

        VocabularyUiState(
            filter = filter,
            words = sorted,
            totalAllWords = indexedWords.size,
            totalTargets = indexedWords.count { it.word.isTarget },
            totalMemorized = indexedWords.count { it.word.isMemorized },
            wordbooks = wordbooks,
            wordbookWordIds = allWbWordIds,
            activeWordbookName = activeWbName
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), VocabularyUiState())

    val uiState: StateFlow<VocabularyUiState> = combine(
        computedState,
        filterState,
        recentSearchesFlow,
        snackbarEvent
    ) { computed, liveFilter, recentSearches, snack ->
        computed.copy(
            filter = liveFilter,
            recentSearches = recentSearches,
            snackbarEvent = snack
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), VocabularyUiState())

    fun countMatching(draft: VocabularyFilter): Int {
        val wbSet = if (draft.activeWordbookId != null) latestWordbookSet else null
        return filterIndexedWords(latestIndexedWords, draft, wbSet).size
    }

    fun updateQuery(query: String) {
        filterState.update { it.copy(query = query) }
    }

    fun saveRecentSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { prefsRepo.addRecentSearch(trimmed) }
    }

    fun removeRecentSearch(query: String) {
        viewModelScope.launch { prefsRepo.removeRecentSearch(query) }
    }

    fun clearRecentSearches() {
        viewModelScope.launch { prefsRepo.clearRecentSearches() }
    }

    fun updateFilter(transform: (VocabularyFilter) -> VocabularyFilter) {
        filterState.update(transform)
    }

    fun selectWordbookFilter(wordbookId: Long?) {
        filterState.update { it.copy(activeWordbookId = wordbookId) }
    }

    fun resetToWordbook(wordbookId: Long) {
        filterState.value = VocabularyFilter(activeWordbookId = wordbookId)
    }

    fun resetFilters(clearWordbook: Boolean = false) {
        // 단어장을 조회 중일 때는 기본적으로 현재 존재하는 단어장을 유지하고 나머지 검색·필터만 초기화
        val currentId = filterState.value.activeWordbookId
        val validWordbookId = if (clearWordbook || currentId == null) {
            null
        } else {
            currentId.takeIf { id -> uiState.value.wordbooks.any { it.id == id } }
        }
        filterState.value = VocabularyFilter(activeWordbookId = validWordbookId)
    }

    fun toggleTarget(word: WordWithState) {
        val nextTarget = !word.isTarget
        val willDisappear = when (filterState.value.targetFilter) {
            TargetFilter.TARGET_ONLY -> !nextTarget
            TargetFilter.NON_TARGET_ONLY -> nextTarget
            TargetFilter.ALL -> false
        }
        viewModelScope.launch {
            repository.setMemorizeTarget(word.id, nextTarget)
            if (willDisappear) {
                snackbarEvent.value = VocabularySnackbar(
                    message = "'${word.expression}' 암기대상 " + if (nextTarget) "설정됨" else "해제됨",
                    undoAction = {
                        viewModelScope.launch { repository.setMemorizeTarget(word.id, word.isTarget) }
                    }
                )
            }
        }
    }

    fun toggleMemorized(word: WordWithState) {
        val nextMemorized = !word.isMemorized
        val willDisappear = when (filterState.value.memorizedFilter) {
            MemorizedFilter.MEMORIZED_ONLY -> !nextMemorized
            MemorizedFilter.UNMEMORIZED_ONLY -> nextMemorized
            MemorizedFilter.ALL -> false
        }
        viewModelScope.launch {
            val prevState = repository.getStudyState(word.id)
            val createdLogId = repository.setMemorized(word.id, nextMemorized)
            if (willDisappear) {
                snackbarEvent.value = VocabularySnackbar(
                    message = "'${word.expression}' " + if (nextMemorized) "암기완료 처리됨" else "미암기 처리됨",
                    undoAction = {
                        viewModelScope.launch {
                            val fallbackState = prevState ?: com.darkkaiser.kotoba.data.local.entity.UserStudyStateEntity(
                                wordId = word.id,
                                isTarget = word.isTarget,
                                isMemorized = word.isMemorized
                            )
                            repository.restoreStudyState(fallbackState, createdLogId)
                        }
                    }
                )
            }
        }
    }

    fun speak(word: WordWithState, slow: Boolean = false) {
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
                snackbarEvent.value = VocabularySnackbar(
                    message = "기기에 일본어 음성 데이터가 없습니다.",
                    openTtsSettings = true
                )
            }
            TtsSpeakResult.ENGINE_UNAVAILABLE -> {
                snackbarEvent.value = VocabularySnackbar(
                    message = "음성 합성(TTS) 엔진을 사용할 수 없습니다.",
                    openTtsSettings = true
                )
            }
            else -> Unit
        }
    }

    fun addUserWord(payload: WordEditorPayload) {
        viewModelScope.launch {
            repository.addUserWord(
                expression = payload.expression,
                reading = payload.reading,
                meaning = payload.meaning,
                jlptLevel = payload.jlptLevel,
                posCodes = payload.posCodes,
                memo = payload.memo,
                exampleSentenceRuby = payload.exampleSentenceRuby,
                exampleTranslation = payload.exampleTranslation,
                wordbookId = payload.wordbookId
            )
            snackbarEvent.value = VocabularySnackbar("'${payload.expression}' 단어를 등록했습니다.")
        }
    }

    fun bulkRememorizeFiltered() {
        val ids = uiState.value.words.map { it.id }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repository.bulkRememorize(ids)
            snackbarEvent.value = VocabularySnackbar("${ids.size}개 단어를 재암기(미암기) 상태로 변경했습니다.")
        }
    }

    fun bulkMemorizeCompletedFiltered() {
        val ids = uiState.value.words.map { it.id }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repository.bulkMarkMemorized(ids)
            snackbarEvent.value = VocabularySnackbar("${ids.size}개 단어를 암기완료 처리했습니다.")
        }
    }

    fun bulkSetTargetFiltered(isTarget: Boolean, clearOthersFirst: Boolean = false) {
        val ids = uiState.value.words.map { it.id }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repository.bulkSetTarget(ids, isTarget, clearOthersFirst)
            snackbarEvent.value = VocabularySnackbar(
                if (isTarget) {
                    if (clearOthersFirst) "검색된 ${ids.size}개 단어만 암기대상으로 설정했습니다."
                    else "${ids.size}개 단어를 암기대상에 추가했습니다."
                } else {
                    "${ids.size}개 단어를 암기대상에서 해제했습니다."
                }
            )
        }
    }

    fun bulkAddFilteredToWordbook(wordbookId: Long, wordbookName: String) {
        val ids = uiState.value.words.map { it.id }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repository.addWordsToWordbook(wordbookId, ids)
            snackbarEvent.value = VocabularySnackbar("'$wordbookName' 단어장에 ${ids.size}개 단어를 담았습니다.")
        }
    }

    fun createWordbookAndAddFiltered(name: String) {
        val trimmed = name.trim()
        val ids = uiState.value.words.map { it.id }
        if (trimmed.isEmpty() || ids.isEmpty()) return
        viewModelScope.launch {
            val wbId = repository.createWordbook(trimmed)
            repository.addWordsToWordbook(wbId, ids)
            snackbarEvent.value = VocabularySnackbar("'$trimmed' 단어장을 만들고 ${ids.size}개 단어를 담았습니다.")
        }
    }

    fun createWordbook(name: String, description: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.createWordbook(name, description)
            snackbarEvent.value = VocabularySnackbar("'${name.trim()}' 단어장을 만들었습니다.")
        }
    }

    fun renameWordbook(wordbookId: Long, name: String, description: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.renameWordbook(wordbookId, name, description)
            snackbarEvent.value = VocabularySnackbar("단어장 정보를 수정했습니다.")
        }
    }

    fun deleteWordbook(wordbookId: Long) {
        viewModelScope.launch {
            if (filterState.value.activeWordbookId == wordbookId) {
                filterState.update { it.copy(activeWordbookId = null) }
            }
            repository.deleteWordbook(wordbookId)
            snackbarEvent.value = VocabularySnackbar("단어장을 삭제했습니다.")
        }
    }

    fun setPickerWordId(wordId: Long?) {
        pickerWordId.value = wordId
    }

    fun toggleWordInWordbook(wordbookId: Long, wordId: Long, add: Boolean) {
        viewModelScope.launch {
            repository.toggleWordInWordbook(wordbookId, wordId, add)
        }
    }

    fun createWordbookAndAddWord(name: String, wordId: Long) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val wbId = repository.createWordbook(trimmed)
            repository.toggleWordInWordbook(wbId, wordId, true)
            snackbarEvent.value = VocabularySnackbar("'$trimmed' 단어장에 담았습니다.")
        }
    }

    fun removeWordFromActiveWordbook(word: WordWithState) {
        val wbId = filterState.value.activeWordbookId ?: return
        val wbName = uiState.value.activeWordbookName ?: "단어장"
        viewModelScope.launch {
            repository.toggleWordInWordbook(wbId, word.id, add = false)
            snackbarEvent.value = VocabularySnackbar(
                message = "'$wbName'에서 '${word.expression}'을(를) 제거했습니다.",
                undoAction = {
                    viewModelScope.launch {
                        repository.toggleWordInWordbook(wbId, word.id, add = true)
                    }
                }
            )
        }
    }

    fun prepareDetailNavigation(wordId: Long): Long {
        detailNavHolder.setWordSequence(uiState.value.words.map { it.id })
        return wordId
    }

    fun clearSnackbar() {
        snackbarEvent.value = null
    }
}

internal fun filterVocabularyWords(
    allWords: List<WordWithState>,
    filter: VocabularyFilter,
    wbSet: Set<Long>?
): List<WordWithState> {
    val q = KanaNormalizer.normalize(filter.query.trim())
    val selectedJlptCodes = filter.selectedJlpt.map { it.code }.toSet()
    return allWords.asSequence()
        .filter { w -> wbSet == null || w.id in wbSet }
        .filter { w -> w.jlptLevel in selectedJlptCodes }
        .filter { w ->
            filter.selectedPos == null ||
                PartOfSpeech.parseList(w.posCodes).any { it == filter.selectedPos }
        }
        .filter { w ->
            when (filter.targetFilter) {
                TargetFilter.ALL -> true
                TargetFilter.TARGET_ONLY -> w.isTarget
                TargetFilter.NON_TARGET_ONLY -> !w.isTarget
            }
        }
        .filter { w ->
            when (filter.memorizedFilter) {
                MemorizedFilter.ALL -> true
                MemorizedFilter.MEMORIZED_ONLY -> w.isMemorized
                MemorizedFilter.UNMEMORIZED_ONLY -> !w.isMemorized
            }
        }
        .filter { w ->
            when (filter.sourceFilter) {
                SourceFilter.ALL -> true
                SourceFilter.MASTER_ONLY -> w.source == "MASTER"
                SourceFilter.USER_ONLY -> w.source == "USER"
            }
        }
        .filter { w ->
            if (q.isEmpty()) true
            else KanaNormalizer.normalize(w.expression).contains(q) ||
                KanaNormalizer.normalize(w.reading).contains(q) ||
                KanaNormalizer.normalize(w.meaning).contains(q) ||
                KanaNormalizer.normalize(w.personalMemo).contains(q)
        }
        .toList()
}

private fun filterIndexedWords(
    indexedWords: List<IndexedWord>,
    filter: VocabularyFilter,
    wbSet: Set<Long>?
): List<WordWithState> {
    val q = KanaNormalizer.normalize(filter.query.trim())
    val selectedJlptCodes = filter.selectedJlpt.map { it.code }.toSet()
    return indexedWords.asSequence()
        .filter { item ->
            val w = item.word
            (wbSet == null || w.id in wbSet) &&
                w.jlptLevel in selectedJlptCodes &&
                (filter.selectedPos == null ||
                    PartOfSpeech.parseList(w.posCodes).any { it == filter.selectedPos }) &&
                when (filter.targetFilter) {
                    TargetFilter.ALL -> true
                    TargetFilter.TARGET_ONLY -> w.isTarget
                    TargetFilter.NON_TARGET_ONLY -> !w.isTarget
                } &&
                when (filter.memorizedFilter) {
                    MemorizedFilter.ALL -> true
                    MemorizedFilter.MEMORIZED_ONLY -> w.isMemorized
                    MemorizedFilter.UNMEMORIZED_ONLY -> !w.isMemorized
                } &&
                when (filter.sourceFilter) {
                    SourceFilter.ALL -> true
                    SourceFilter.MASTER_ONLY -> w.source == "MASTER"
                    SourceFilter.USER_ONLY -> w.source == "USER"
                } &&
                (q.isEmpty() ||
                    item.normExpression.contains(q) ||
                    item.normReading.contains(q) ||
                    item.normMeaning.contains(q) ||
                    item.normMemo.contains(q))
        }
        .map { it.word }
        .toList()
}
