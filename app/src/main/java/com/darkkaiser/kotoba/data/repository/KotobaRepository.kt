package com.darkkaiser.kotoba.data.repository

import androidx.room.withTransaction
import com.darkkaiser.kotoba.core.model.JlptLevel
import com.darkkaiser.kotoba.core.model.SrsRating
import com.darkkaiser.kotoba.core.srs.Sm2Scheduler
import com.darkkaiser.kotoba.core.srs.SrsState
import com.darkkaiser.kotoba.data.local.KotobaDatabase
import com.darkkaiser.kotoba.data.local.dao.DailyStudyCount
import com.darkkaiser.kotoba.data.local.dao.HanjaDao
import com.darkkaiser.kotoba.data.local.dao.JlptProgressRow
import com.darkkaiser.kotoba.data.local.dao.StudyLogDao
import com.darkkaiser.kotoba.data.local.dao.StudyStateDao
import com.darkkaiser.kotoba.data.local.dao.WordDao
import com.darkkaiser.kotoba.data.local.dao.WordWithState
import com.darkkaiser.kotoba.data.local.dao.WordbookDao
import com.darkkaiser.kotoba.data.local.dao.WordbookSummary
import com.darkkaiser.kotoba.data.local.entity.HanjaEntity
import com.darkkaiser.kotoba.data.local.entity.StudyLogEntity
import com.darkkaiser.kotoba.data.local.entity.UserStudyStateEntity
import com.darkkaiser.kotoba.data.local.entity.WordEntity
import com.darkkaiser.kotoba.data.local.entity.WordExampleEntity
import com.darkkaiser.kotoba.data.local.entity.WordbookEntity
import com.darkkaiser.kotoba.data.local.entity.WordbookItemEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class KotobaRepository @Inject constructor(
    private val database: KotobaDatabase,
    private val wordDao: WordDao,
    private val hanjaDao: HanjaDao,
    private val studyStateDao: StudyStateDao,
    private val wordbookDao: WordbookDao,
    private val studyLogDao: StudyLogDao
) {
    private val dateFmt = DateTimeFormatter.ISO_LOCAL_DATE
    private val currentDateFlow = MutableStateFlow(LocalDate.now())
    private val reviewClockFlow = MutableStateFlow(System.currentTimeMillis())

    private val activeDateFlow: Flow<LocalDate> = combine(
        currentDateFlow,
        studyLogDao.observeDistinctStudyDates().onStart { emit(emptyList()) }
    ) { _, _ -> LocalDate.now() }.distinctUntilChanged()

    /** SRS 복습 예정 시각 비교를 위한 기준 시각(epoch ms) 스트림입니다. 활성 구독 중 60초마다 자동 갱신됩니다. */
    fun observeReviewClock(): Flow<Long> = merge(
        reviewClockFlow,
        flow {
            while (true) {
                delay(REVIEW_CLOCK_TICK_MS)
                emit(System.currentTimeMillis())
            }
        }
    )

    /** SRS 복습 범위 재진입 시 기준 시각을 즉시 현재 시각으로 갱신합니다. */
    fun refreshReviewClock() {
        reviewClockFlow.value = System.currentTimeMillis()
    }

    /** 자정 경과 후 화면 복귀 시 오늘 학습량·최근 7일 통계와 SRS 복습 기준 시각을 즉시 갱신합니다. */
    fun refreshTodayDate() {
        currentDateFlow.value = LocalDate.now()
        reviewClockFlow.value = System.currentTimeMillis()
    }

    fun observeAllVisibleWords(): Flow<List<WordWithState>> = wordDao.observeAllVisibleWords()

    fun observeWord(wordId: Long): Flow<WordWithState?> = wordDao.observeWordWithState(wordId)

    fun observeExamples(wordId: Long): Flow<List<WordExampleEntity>> = wordDao.observeExamplesForWord(wordId)

    fun observeWordbookSummaries(): Flow<List<WordbookSummary>> = wordbookDao.observeWordbookSummaries()

    fun observeWordIdsInWordbook(wordbookId: Long): Flow<List<Long>> = wordbookDao.observeWordIdsInWordbook(wordbookId)

    fun observeWordbookIdsForWord(wordId: Long): Flow<List<Long>> = wordbookDao.observeWordbookIdsForWord(wordId)

    fun observeAllWordIdsInAnyWordbook(): Flow<List<Long>> = wordbookDao.observeAllWordIdsInAnyWordbook()

    fun observeJlptProgress(): Flow<List<JlptProgressRow>> = wordDao.observeJlptProgress()

    fun observeHiddenWords(): Flow<List<WordWithState>> = wordDao.observeHiddenWords()

    fun observeActiveMasterWordCount(): Flow<Int> = wordDao.observeActiveMasterWordCount()

    fun observeHanjaCount(): Flow<Int> = hanjaDao.observeCount()

    fun observeTodayStudyCount(): Flow<Int> = activeDateFlow.flatMapLatest { today ->
        studyLogDao.observeCountForDate(today.format(dateFmt))
    }

    fun observeDistinctStudyDates(): Flow<List<String>> = studyLogDao.observeDistinctStudyDates()

    fun observeLast7DaysCounts(): Flow<List<DailyStudyCount>> = activeDateFlow.flatMapLatest { today ->
        val from = today.minusDays(6).format(dateFmt)
        studyLogDao.observeDailyCountsSince(from)
    }

    suspend fun getAllVisibleWordsOnce(): List<WordWithState> = wordDao.getAllVisibleWordsOnce()

    suspend fun lookupHanjaForExpression(expression: String): List<HanjaEntity> {
        val chars = expression
            .map { it.toString() }
            .filter { ch ->
                val cp = ch.codePointAt(0)
                (cp in 0x4E00..0x9FAF) || (cp in 0x3400..0x4DBF)
            }
            .distinct()
        if (chars.isEmpty()) return emptyList()
        val map = hanjaDao.getByCharacters(chars).associateBy { it.character }
        return chars.mapNotNull { map[it] }
    }

    suspend fun setMemorizeTarget(wordId: Long, isTarget: Boolean) {
        database.withTransaction {
            if (wordDao.getWordById(wordId) == null) return@withTransaction
            val current = studyStateDao.getByWordId(wordId) ?: UserStudyStateEntity(wordId = wordId)
            studyStateDao.upsert(current.copy(isTarget = isTarget))
        }
    }

    suspend fun setMemorized(wordId: Long, isMemorized: Boolean, mode: String = "FLASHCARD"): Long? {
        val now = System.currentTimeMillis()
        return database.withTransaction {
            if (wordDao.getWordById(wordId) == null) return@withTransaction null
            val current = studyStateDao.getByWordId(wordId) ?: UserStudyStateEntity(wordId = wordId)
            val nextCount = if (isMemorized && !current.isMemorized) current.memorizedCount + 1 else current.memorizedCount
            studyStateDao.upsert(
                current.copy(
                    isMemorized = isMemorized,
                    memorizedCount = nextCount,
                    lastStudiedAt = now
                )
            )
            if (isMemorized) {
                recordStudyLog(wordId, mode, isCorrect = true, now = now)
            } else {
                null
            }
        }
    }

    suspend fun getStudyState(wordId: Long): UserStudyStateEntity? = studyStateDao.getByWordId(wordId)

    suspend fun restoreStudyState(state: UserStudyStateEntity, undoLogId: Long? = null) {
        database.withTransaction {
            if (wordDao.getWordById(state.wordId) != null) {
                studyStateDao.upsert(state)
            }
            if (undoLogId != null) {
                studyLogDao.deleteById(undoLogId)
            }
        }
    }

    suspend fun applySrsRating(wordId: Long, rating: SrsRating): Long? {
        val now = System.currentTimeMillis()
        return database.withTransaction {
            if (wordDao.getWordById(wordId) == null) return@withTransaction null
            val current = studyStateDao.getByWordId(wordId) ?: UserStudyStateEntity(wordId = wordId)
            val nextSrs = Sm2Scheduler.calculateNext(
                current = SrsState(
                    repetition = current.srsRepetition,
                    intervalDays = current.srsIntervalDays,
                    easeFactor = current.srsEaseFactor,
                    nextReviewAt = current.nextReviewAt,
                    isMemorized = current.isMemorized
                ),
                rating = rating,
                nowMillis = now
            )
            val nextCount = if (nextSrs.isMemorized && !current.isMemorized) current.memorizedCount + 1 else current.memorizedCount
            studyStateDao.upsert(
                current.copy(
                    isMemorized = nextSrs.isMemorized,
                    memorizedCount = nextCount,
                    srsRepetition = nextSrs.repetition,
                    srsIntervalDays = nextSrs.intervalDays,
                    srsEaseFactor = nextSrs.easeFactor,
                    nextReviewAt = nextSrs.nextReviewAt,
                    lastStudiedAt = now
                )
            )
            recordStudyLog(wordId, "SRS", isCorrect = rating != SrsRating.AGAIN, now = now)
        }
    }

    suspend fun recordQuizAnswer(wordId: Long, isCorrect: Boolean) {
        val now = System.currentTimeMillis()
        recordStudyLog(wordId, "QUIZ", isCorrect = isCorrect, now = now)
    }

    private suspend fun recordStudyLog(wordId: Long, mode: String, isCorrect: Boolean, now: Long): Long {
        return studyLogDao.insert(
            StudyLogEntity(
                studyDate = LocalDate.now().format(dateFmt),
                wordId = wordId,
                mode = mode,
                isCorrect = isCorrect,
                studiedAt = now
            )
        )
    }

    suspend fun rememorizeAllTargets() {
        studyStateDao.resetAllTargetMemorized()
    }

    suspend fun bulkRememorize(wordIds: List<Long>) {
        database.withTransaction {
            wordIds.chunked(500).forEach { studyStateDao.bulkRememorize(it) }
        }
    }

    suspend fun bulkMarkMemorized(wordIds: List<Long>) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            wordIds.chunked(500).forEach { studyStateDao.bulkMarkMemorized(it, now) }
        }
    }

    suspend fun bulkSetTarget(wordIds: List<Long>, isTarget: Boolean, clearOthersFirst: Boolean = false) {
        database.withTransaction {
            if (clearOthersFirst && isTarget) {
                studyStateDao.clearAllTargets()
            }
            wordIds.chunked(500).forEach { studyStateDao.bulkSetTarget(it, isTarget) }
        }
    }

    suspend fun updatePersonalMemo(wordId: Long, memo: String) {
        database.withTransaction {
            if (wordDao.getWordById(wordId) == null) return@withTransaction
            val current = studyStateDao.getByWordId(wordId) ?: UserStudyStateEntity(wordId = wordId)
            studyStateDao.upsert(current.copy(personalMemo = memo.trim()))
        }
    }

    suspend fun hideWord(wordId: Long) {
        database.withTransaction {
            if (wordDao.getWordById(wordId) == null) return@withTransaction
            val current = studyStateDao.getByWordId(wordId) ?: UserStudyStateEntity(wordId = wordId)
            studyStateDao.upsert(current.copy(isHidden = true))
        }
    }

    suspend fun unhideWord(wordId: Long) = studyStateDao.unhideWord(wordId)

    suspend fun unhideAllWords() = studyStateDao.unhideAllWords()

    // --- 사용자 단어 CRUD ---
    suspend fun addUserWord(
        expression: String,
        reading: String,
        meaning: String,
        jlptLevel: JlptLevel,
        posCodes: String,
        memo: String,
        exampleSentenceRuby: String = "",
        exampleTranslation: String = "",
        wordbookId: Long? = null
    ): Long = database.withTransaction {
        val now = System.currentTimeMillis()
        val id = wordDao.insertWord(
            WordEntity(
                masterId = null,
                source = "USER",
                expression = expression.trim(),
                reading = reading.trim(),
                meaning = meaning.trim(),
                jlptLevel = jlptLevel.code,
                posCodes = posCodes.ifBlank { "NOUN" },
                isActive = true,
                createdAt = now,
                updatedAt = now
            )
        )
        studyStateDao.upsert(
            UserStudyStateEntity(
                wordId = id,
                isTarget = true,
                personalMemo = memo.trim()
            )
        )
        if (exampleSentenceRuby.isNotBlank() && exampleTranslation.isNotBlank()) {
            wordDao.insertExample(
                WordExampleEntity(
                    wordId = id,
                    masterExampleId = null,
                    sentenceRuby = exampleSentenceRuby.trim(),
                    translation = exampleTranslation.trim(),
                    source = "USER",
                    sortOrder = 0
                )
            )
        }
        if (wordbookId != null && wordbookDao.existsWordbook(wordbookId)) {
            wordbookDao.addWordToWordbook(WordbookItemEntity(wordbookId = wordbookId, wordId = id, addedAt = now))
        }
        id
    }

    suspend fun updateUserWord(
        wordId: Long,
        expression: String,
        reading: String,
        meaning: String,
        jlptLevel: JlptLevel,
        posCodes: String,
        memo: String
    ) = database.withTransaction {
        val existing = wordDao.getWordById(wordId) ?: return@withTransaction
        if (existing.source == "USER") {
            wordDao.updateWord(
                existing.copy(
                    expression = expression.trim(),
                    reading = reading.trim(),
                    meaning = meaning.trim(),
                    jlptLevel = jlptLevel.code,
                    posCodes = posCodes.ifBlank { "NOUN" },
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        updatePersonalMemo(wordId, memo)
    }

    suspend fun deleteUserWord(wordId: Long) {
        wordDao.deleteUserWord(wordId)
    }

    suspend fun addUserExample(wordId: Long, sentenceRuby: String, translation: String) {
        database.withTransaction {
            if (wordDao.getWordById(wordId) == null) return@withTransaction
            wordDao.insertExample(
                WordExampleEntity(
                    wordId = wordId,
                    masterExampleId = null,
                    sentenceRuby = sentenceRuby.trim(),
                    translation = translation.trim(),
                    source = "USER",
                    sortOrder = 100
                )
            )
        }
    }

    suspend fun deleteUserExample(exampleId: Long) {
        wordDao.deleteUserExample(exampleId)
    }

    // --- 나만의 단어장 CRUD ---
    suspend fun createWordbook(name: String, description: String = "", colorHex: Long = 0xFF2B4C7EL): Long {
        return wordbookDao.insertWordbook(
            WordbookEntity(
                name = name.trim(),
                description = description.trim(),
                colorHex = colorHex,
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun renameWordbook(wordbookId: Long, name: String, description: String = "") {
        val existing = wordbookDao.getAllWordbooks().firstOrNull { it.id == wordbookId } ?: return
        wordbookDao.updateWordbook(existing.copy(name = name.trim(), description = description.trim()))
    }

    suspend fun deleteWordbook(wordbookId: Long) {
        wordbookDao.deleteWordbook(wordbookId)
    }

    suspend fun toggleWordInWordbook(wordbookId: Long, wordId: Long, add: Boolean) {
        if (add) {
            database.withTransaction {
                if (wordbookDao.existsWordbook(wordbookId) && wordDao.getWordById(wordId) != null) {
                    wordbookDao.addWordToWordbook(WordbookItemEntity(wordbookId, wordId, System.currentTimeMillis()))
                }
            }
        } else {
            wordbookDao.removeWordFromWordbook(wordbookId, wordId)
        }
    }

    suspend fun addWordsToWordbook(wordbookId: Long, wordIds: List<Long>): Int = database.withTransaction {
        val uniqueIds = wordIds.distinct()
        if (uniqueIds.isEmpty() || !wordbookDao.existsWordbook(wordbookId)) {
            return@withTransaction 0
        }
        val existingIds = uniqueIds.chunked(500).flatMap { wordDao.getExistingWordIds(it) }
        if (existingIds.isEmpty()) {
            return@withTransaction 0
        }
        val now = System.currentTimeMillis()
        val items = existingIds.map { WordbookItemEntity(wordbookId, it, now) }
        items.chunked(500).forEach { wordbookDao.addWordsToWordbook(it) }
        existingIds.size
    }

    companion object {
        private const val REVIEW_CLOCK_TICK_MS = 60_000L
    }
}
