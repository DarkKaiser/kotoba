package com.darkkaiser.kotoba.data.backup

import androidx.room.withTransaction
import com.darkkaiser.kotoba.data.local.KotobaDatabase
import com.darkkaiser.kotoba.data.local.entity.StudyLogEntity
import com.darkkaiser.kotoba.data.local.entity.UserStudyStateEntity
import com.darkkaiser.kotoba.data.local.entity.WordEntity
import com.darkkaiser.kotoba.data.local.entity.WordExampleEntity
import com.darkkaiser.kotoba.data.local.entity.WordbookEntity
import com.darkkaiser.kotoba.data.local.entity.WordbookItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class KotobaBackupPayload(
    val schemaVersion: Int = 1,
    val exportedAt: Long,
    val customWords: List<BackupCustomWord> = emptyList(),
    val studyStates: List<BackupStudyState> = emptyList(),
    val userExamples: List<BackupUserExample> = emptyList(),
    val wordbooks: List<BackupWordbook> = emptyList(),
    val studyLogs: List<BackupStudyLog> = emptyList()
)

@Serializable
data class BackupCustomWord(
    val key: String, // "USER:<expression>|<reading>"
    val expression: String,
    val reading: String,
    val meaning: String,
    val jlptLevel: String,
    val posCodes: String,
    val pitchHint: String = "",
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
data class BackupStudyState(
    val wordKey: String, // "MASTER:<master_id>" or "USER:<expression>|<reading>"
    val isTarget: Boolean,
    val isMemorized: Boolean,
    val memorizedCount: Int,
    val isHidden: Boolean,
    val personalMemo: String,
    val srsRepetition: Int,
    val srsIntervalDays: Int,
    val srsEaseFactor: Float,
    val nextReviewAt: Long,
    val lastStudiedAt: Long
)

@Serializable
data class BackupUserExample(
    val wordKey: String,
    val sentenceRuby: String,
    val translation: String,
    val sortOrder: Int
)

@Serializable
data class BackupWordbook(
    val name: String,
    val description: String,
    val colorHex: Long,
    val createdAt: Long,
    val wordKeys: List<String>
)

@Serializable
data class BackupStudyLog(
    val studyDate: String,
    val wordKey: String,
    val mode: String,
    val isCorrect: Boolean,
    val studiedAt: Long
)

data class BackupRestoreSummary(
    val customWordsRestored: Int,
    val studyStatesRestored: Int,
    val wordbooksRestored: Int,
    val logsRestored: Int
)

object BackupCodec {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(payload: KotobaBackupPayload): String =
        json.encodeToString(KotobaBackupPayload.serializer(), payload)

    fun decode(raw: String): KotobaBackupPayload =
        json.decodeFromString(KotobaBackupPayload.serializer(), raw)

    fun makeWordKey(word: WordEntity): String =
        if (word.source == "MASTER" && !word.masterId.isNullOrBlank()) {
            "MASTER:${word.masterId}"
        } else {
            "USER:${word.expression}|${word.reading}"
        }

    fun makeDetailedUserKey(word: WordEntity): String =
        "USER:${word.expression}|${word.reading}|${word.meaning}"

    /**
     * 전체 단어 목록에 대해 고유한 백업 키 매핑(wordId -> key)을 생성합니다.
     * 동음이의어 사용자 단어가 없으면 기존 v1 형식(USER:expr|read)을 그대로 유지하고,
     * 동일 expr|read가 2개 이상인 경우에만 meaning과 순번을 덧붙여 데이터 유실을 방지합니다.
     */
    fun buildWordKeyMap(words: List<WordEntity>): Map<Long, String> {
        val result = HashMap<Long, String>(words.size)
        val userBaseCounts = HashMap<String, Int>()
        for (w in words) {
            if (w.source != "MASTER" || w.masterId.isNullOrBlank()) {
                val baseKey = makeWordKey(w)
                userBaseCounts[baseKey] = (userBaseCounts[baseKey] ?: 0) + 1
            }
        }
        val usedKeys = HashSet<String>(words.size)
        for (w in words.sortedBy { it.id }) {
            val baseKey = makeWordKey(w)
            val candidate = if ((w.source == "MASTER" && !w.masterId.isNullOrBlank()) ||
                (userBaseCounts[baseKey] ?: 0) <= 1
            ) {
                baseKey
            } else {
                makeDetailedUserKey(w)
            }
            var uniqueKey = candidate
            var suffix = 2
            while (!usedKeys.add(uniqueKey)) {
                uniqueKey = "$candidate#$suffix"
                suffix++
            }
            result[w.id] = uniqueKey
        }
        return result
    }
}

/**
 * 백업 "병합 복원" 시 기존 학습 기록·SRS·개인 메모가 과거/기본값으로 덮어써지지 않도록 병합합니다.
 */
object BackupStudyStateMerger {
    fun toEntity(wordId: Long, incoming: BackupStudyState): UserStudyStateEntity =
        UserStudyStateEntity(
            wordId = wordId,
            isTarget = incoming.isTarget,
            isMemorized = incoming.isMemorized,
            memorizedCount = incoming.memorizedCount,
            isHidden = incoming.isHidden,
            personalMemo = incoming.personalMemo,
            srsRepetition = incoming.srsRepetition,
            srsIntervalDays = incoming.srsIntervalDays,
            srsEaseFactor = incoming.srsEaseFactor,
            nextReviewAt = incoming.nextReviewAt,
            lastStudiedAt = incoming.lastStudiedAt
        )

    fun merge(existing: UserStudyStateEntity, incoming: BackupStudyState): UserStudyStateEntity {
        if (isUntouched(incoming)) return existing
        if (isUntouched(existing)) return toEntity(existing.wordId, incoming)

        val useIncoming = incoming.lastStudiedAt > existing.lastStudiedAt
        val primary = if (useIncoming) toEntity(existing.wordId, incoming) else existing
        val mergedMemo = existing.personalMemo.ifBlank { incoming.personalMemo }
        val mergedCount = maxOf(existing.memorizedCount, incoming.memorizedCount)

        return primary.copy(
            memorizedCount = mergedCount,
            personalMemo = mergedMemo
        )
    }

    private fun isUntouched(state: UserStudyStateEntity): Boolean =
        state.isTarget &&
            !state.isMemorized &&
            state.memorizedCount == 0 &&
            !state.isHidden &&
            state.personalMemo.isBlank() &&
            state.srsRepetition == 0 &&
            state.srsIntervalDays == 0 &&
            state.nextReviewAt == 0L &&
            state.lastStudiedAt == 0L

    private fun isUntouched(state: BackupStudyState): Boolean =
        state.isTarget &&
            !state.isMemorized &&
            state.memorizedCount == 0 &&
            !state.isHidden &&
            state.personalMemo.isBlank() &&
            state.srsRepetition == 0 &&
            state.srsIntervalDays == 0 &&
            state.nextReviewAt == 0L &&
            state.lastStudiedAt == 0L
}

@Singleton
class LocalBackupManager @Inject constructor(
    private val database: KotobaDatabase
) {
    suspend fun exportToJson(): String = withContext(Dispatchers.IO) {
        val payload = database.withTransaction {
            val wordDao = database.wordDao()
            val stateDao = database.studyStateDao()
            val wordbookDao = database.wordbookDao()
            val logDao = database.studyLogDao()

            val allMasters = wordDao.getAllMasterWords()
            val allUsers = wordDao.getAllUserWords()
            val allWords = allMasters + allUsers
            val wordById = allWords.associateBy { it.id }
            val keyById = BackupCodec.buildWordKeyMap(allWords)

            val customWords = allUsers.map { w ->
                BackupCustomWord(
                    key = keyById[w.id] ?: BackupCodec.makeWordKey(w),
                    expression = w.expression,
                    reading = w.reading,
                    meaning = w.meaning,
                    jlptLevel = w.jlptLevel,
                    posCodes = w.posCodes,
                    pitchHint = w.pitchHint,
                    createdAt = w.createdAt,
                    updatedAt = w.updatedAt
                )
            }

            val studyStates = stateDao.getAll().mapNotNull { s ->
                val word = wordById[s.wordId] ?: return@mapNotNull null
                BackupStudyState(
                    wordKey = keyById[word.id] ?: BackupCodec.makeWordKey(word),
                    isTarget = s.isTarget,
                    isMemorized = s.isMemorized,
                    memorizedCount = s.memorizedCount,
                    isHidden = s.isHidden,
                    personalMemo = s.personalMemo,
                    srsRepetition = s.srsRepetition,
                    srsIntervalDays = s.srsIntervalDays,
                    srsEaseFactor = s.srsEaseFactor,
                    nextReviewAt = s.nextReviewAt,
                    lastStudiedAt = s.lastStudiedAt
                )
            }

            val userExamples = wordDao.getAllUserExamples().mapNotNull { ex ->
                val word = wordById[ex.wordId] ?: return@mapNotNull null
                BackupUserExample(
                    wordKey = keyById[word.id] ?: BackupCodec.makeWordKey(word),
                    sentenceRuby = ex.sentenceRuby,
                    translation = ex.translation,
                    sortOrder = ex.sortOrder
                )
            }

            val itemsByWb = wordbookDao.getAllWordbookItems().groupBy { it.wordbookId }
            val wordbooks = wordbookDao.getAllWordbooks().map { wb ->
                val keys = itemsByWb[wb.id].orEmpty().mapNotNull { item ->
                    wordById[item.wordId]?.let { keyById[it.id] ?: BackupCodec.makeWordKey(it) }
                }
                BackupWordbook(
                    name = wb.name,
                    description = wb.description,
                    colorHex = wb.colorHex,
                    createdAt = wb.createdAt,
                    wordKeys = keys
                )
            }

            val logs = logDao.getAll().mapNotNull { log ->
                val word = wordById[log.wordId] ?: return@mapNotNull null
                BackupStudyLog(
                    studyDate = log.studyDate,
                    wordKey = keyById[word.id] ?: BackupCodec.makeWordKey(word),
                    mode = log.mode,
                    isCorrect = log.isCorrect,
                    studiedAt = log.studiedAt
                )
            }

            KotobaBackupPayload(
                schemaVersion = 1,
                exportedAt = System.currentTimeMillis(),
                customWords = customWords,
                studyStates = studyStates,
                userExamples = userExamples,
                wordbooks = wordbooks,
                studyLogs = logs
            )
        }

        BackupCodec.encode(payload)
    }

    suspend fun importFromJson(rawJson: String, overwriteExisting: Boolean): BackupRestoreSummary =
        withContext(Dispatchers.IO) {
            val payload = BackupCodec.decode(rawJson)
            require(payload.schemaVersion <= SUPPORTED_SCHEMA_VERSION) {
                "지원하지 않는 백업 파일 버전(v${payload.schemaVersion})입니다. 앱을 업데이트한 뒤 복원해 주세요."
            }
            var customRestored = 0
            var statesRestored = 0
            var wordbooksRestored = 0
            var logsRestored = 0

            database.withTransaction {
                val wordDao = database.wordDao()
                val stateDao = database.studyStateDao()
                val wordbookDao = database.wordbookDao()
                val logDao = database.studyLogDao()

                if (overwriteExisting) {
                    wordbookDao.deleteAllWordbooks()
                    logDao.deleteAll()
                    wordDao.deleteAllUserExamples()
                    wordDao.deleteAllUserWords()
                    stateDao.deleteAll()
                }

                // 기존 key -> wordId 맵 구성 (동음이의어 분리 + 구 v1 키 호환)
                val existingAllWords = wordDao.getAllMasterWords() + wordDao.getAllUserWords()
                val existingKeyById = BackupCodec.buildWordKeyMap(existingAllWords)
                val keyToId = HashMap<String, Long>(existingAllWords.size)
                val detailedUserKeyToId = HashMap<String, Long>()
                val ambiguousDetailedKeys = HashSet<String>()
                existingAllWords.forEach { w ->
                    val primaryKey = existingKeyById[w.id] ?: BackupCodec.makeWordKey(w)
                    keyToId[primaryKey] = w.id
                    if (w.source == "USER") {
                        val detailed = BackupCodec.makeDetailedUserKey(w)
                        if (detailed in detailedUserKeyToId) {
                            ambiguousDetailedKeys += detailed
                        } else {
                            detailedUserKeyToId[detailed] = w.id
                        }
                    }
                }
                ambiguousDetailedKeys.forEach { detailedUserKeyToId.remove(it) }

                // 1. 사용자 단어 복원
                for (cw in payload.customWords) {
                    val detailedKey = "USER:${cw.expression}|${cw.reading}|${cw.meaning}"
                    val existingId = keyToId[cw.key]
                        ?: if (!overwriteExisting) detailedUserKeyToId[detailedKey] else null
                    if (existingId != null) {
                        keyToId[cw.key] = existingId
                    } else {
                        val id = wordDao.insertWord(
                            WordEntity(
                                masterId = null,
                                source = "USER",
                                expression = cw.expression,
                                reading = cw.reading,
                                meaning = cw.meaning,
                                jlptLevel = cw.jlptLevel,
                                posCodes = cw.posCodes,
                                pitchHint = cw.pitchHint,
                                isActive = true,
                                createdAt = cw.createdAt,
                                updatedAt = cw.updatedAt
                            )
                        )
                        keyToId[cw.key] = id
                        customRestored++
                    }
                }

                // 2. 학습 상태 복원 (병합 시 기존 최신 기록·메모 보존)
                val existingStates = if (overwriteExisting) {
                    emptyMap()
                } else {
                    stateDao.getAll().associateBy { it.wordId }
                }
                for (st in payload.studyStates) {
                    val wordId = keyToId[st.wordKey] ?: continue
                    val existing = existingStates[wordId]
                    val merged = if (existing == null || overwriteExisting) {
                        BackupStudyStateMerger.toEntity(wordId, st)
                    } else {
                        BackupStudyStateMerger.merge(existing, st)
                    }
                    if (merged != existing) {
                        stateDao.upsert(merged)
                        statesRestored++
                    }
                }

                // 누락된 마스터/사용자 단어의 기본 학습상태 보장
                val allWordEntities = wordDao.getAllMasterWords() + wordDao.getAllUserWords()
                val defaultStates = allWordEntities.map { UserStudyStateEntity(wordId = it.id, isTarget = true) }
                defaultStates.chunked(500).forEach { stateDao.insertIgnoreAll(it) }

                // 3. 사용자 예문 복원 (병합 시 중복 방지)
                val existingExamples = if (overwriteExisting) {
                    mutableSetOf()
                } else {
                    wordDao.getAllUserExamples()
                        .mapTo(mutableSetOf()) { Triple(it.wordId, it.sentenceRuby, it.translation) }
                }
                for (ex in payload.userExamples) {
                    val wordId = keyToId[ex.wordKey] ?: continue
                    val sig = Triple(wordId, ex.sentenceRuby, ex.translation)
                    if (existingExamples.add(sig)) {
                        wordDao.insertExample(
                            WordExampleEntity(
                                wordId = wordId,
                                masterExampleId = null,
                                sentenceRuby = ex.sentenceRuby,
                                translation = ex.translation,
                                source = "USER",
                                sortOrder = ex.sortOrder
                            )
                        )
                    }
                }

                // 4. 나만의 단어장 복원
                val existingWbByName = wordbookDao.getAllWordbooks().associateBy { it.name }
                for (wb in payload.wordbooks) {
                    val wbId = existingWbByName[wb.name]?.id ?: wordbookDao.insertWordbook(
                        WordbookEntity(
                            name = wb.name,
                            description = wb.description,
                            colorHex = wb.colorHex,
                            createdAt = wb.createdAt
                        )
                    )
                    val items = wb.wordKeys.mapNotNull { k ->
                        keyToId[k]?.let { wid -> WordbookItemEntity(wordbookId = wbId, wordId = wid, addedAt = wb.createdAt) }
                    }
                    if (items.isNotEmpty()) wordbookDao.addWordsToWordbook(items)
                    wordbooksRestored++
                }

                // 5. 학습 로그 복원 (병합 시 중복 방지)
                val existingLogKeys = if (overwriteExisting) {
                    mutableSetOf()
                } else {
                    logDao.getAll()
                        .mapTo(mutableSetOf()) { "${it.studyDate}|${it.wordId}|${it.mode}|${it.isCorrect}|${it.studiedAt}" }
                }
                val logEntities = payload.studyLogs.mapNotNull { l ->
                    keyToId[l.wordKey]?.let { wid ->
                        val sig = "${l.studyDate}|$wid|${l.mode}|${l.isCorrect}|${l.studiedAt}"
                        if (existingLogKeys.add(sig)) {
                            StudyLogEntity(
                                studyDate = l.studyDate,
                                wordId = wid,
                                mode = l.mode,
                                isCorrect = l.isCorrect,
                                studiedAt = l.studiedAt
                            )
                        } else null
                    }
                }
                if (logEntities.isNotEmpty()) {
                    logEntities.chunked(500).forEach { logDao.insertAll(it) }
                    logsRestored = logEntities.size
                }
            }

            BackupRestoreSummary(customRestored, statesRestored, wordbooksRestored, logsRestored)
        }

    companion object {
        const val SUPPORTED_SCHEMA_VERSION = 1
    }
}
