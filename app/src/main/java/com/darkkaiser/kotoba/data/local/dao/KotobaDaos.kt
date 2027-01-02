package com.darkkaiser.kotoba.data.local.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.darkkaiser.kotoba.data.local.entity.HanjaEntity
import com.darkkaiser.kotoba.data.local.entity.StudyLogEntity
import com.darkkaiser.kotoba.data.local.entity.UserStudyStateEntity
import com.darkkaiser.kotoba.data.local.entity.WordEntity
import com.darkkaiser.kotoba.data.local.entity.WordExampleEntity
import com.darkkaiser.kotoba.data.local.entity.WordbookEntity
import com.darkkaiser.kotoba.data.local.entity.WordbookItemEntity
import kotlinx.coroutines.flow.Flow

data class WordWithState(
    val id: Long,
    @ColumnInfo(name = "master_id") val masterId: String?,
    val source: String,
    val expression: String,
    val reading: String,
    val meaning: String,
    @ColumnInfo(name = "jlpt_level") val jlptLevel: String,
    @ColumnInfo(name = "pos_codes") val posCodes: String,
    @ColumnInfo(name = "pitch_hint") val pitchHint: String,
    @ColumnInfo(name = "is_active") val isActive: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "is_target") val isTarget: Boolean,
    @ColumnInfo(name = "is_memorized") val isMemorized: Boolean,
    @ColumnInfo(name = "memorized_count") val memorizedCount: Int,
    @ColumnInfo(name = "is_hidden") val isHidden: Boolean,
    @ColumnInfo(name = "personal_memo") val personalMemo: String,
    @ColumnInfo(name = "srs_repetition") val srsRepetition: Int,
    @ColumnInfo(name = "srs_interval_days") val srsIntervalDays: Int,
    @ColumnInfo(name = "srs_ease_factor") val srsEaseFactor: Float,
    @ColumnInfo(name = "next_review_at") val nextReviewAt: Long,
    @ColumnInfo(name = "last_studied_at") val lastStudiedAt: Long
)

data class JlptProgressRow(
    @ColumnInfo(name = "jlpt_level") val jlptLevel: String,
    val totalCount: Int,
    val targetCount: Int,
    val memorizedCount: Int
)

data class WordbookSummary(
    val id: Long,
    val name: String,
    val description: String,
    @ColumnInfo(name = "color_hex") val colorHex: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    val wordCount: Int,
    val memorizedCount: Int = 0
)

data class DailyStudyCount(
    @ColumnInfo(name = "study_date") val studyDate: String,
    val count: Int
)

@Dao
interface WordDao {

    @Query(
        """
        SELECT w.id, w.master_id, w.source, w.expression, w.reading, w.meaning,
               w.jlpt_level, w.pos_codes, w.pitch_hint, w.is_active, w.created_at, w.updated_at,
               COALESCE(s.is_target, 1) AS is_target,
               COALESCE(s.is_memorized, 0) AS is_memorized,
               COALESCE(s.memorized_count, 0) AS memorized_count,
               COALESCE(s.is_hidden, 0) AS is_hidden,
               COALESCE(s.personal_memo, '') AS personal_memo,
               COALESCE(s.srs_repetition, 0) AS srs_repetition,
               COALESCE(s.srs_interval_days, 0) AS srs_interval_days,
               COALESCE(s.srs_ease_factor, 2.5) AS srs_ease_factor,
               COALESCE(s.next_review_at, 0) AS next_review_at,
               COALESCE(s.last_studied_at, 0) AS last_studied_at
        FROM words w
        LEFT JOIN user_study_state s ON s.word_id = w.id
        WHERE w.is_active = 1 AND COALESCE(s.is_hidden, 0) = 0
        """
    )
    fun observeAllVisibleWords(): Flow<List<WordWithState>>

    @Query(
        """
        SELECT w.id, w.master_id, w.source, w.expression, w.reading, w.meaning,
               w.jlpt_level, w.pos_codes, w.pitch_hint, w.is_active, w.created_at, w.updated_at,
               COALESCE(s.is_target, 1) AS is_target,
               COALESCE(s.is_memorized, 0) AS is_memorized,
               COALESCE(s.memorized_count, 0) AS memorized_count,
               COALESCE(s.is_hidden, 0) AS is_hidden,
               COALESCE(s.personal_memo, '') AS personal_memo,
               COALESCE(s.srs_repetition, 0) AS srs_repetition,
               COALESCE(s.srs_interval_days, 0) AS srs_interval_days,
               COALESCE(s.srs_ease_factor, 2.5) AS srs_ease_factor,
               COALESCE(s.next_review_at, 0) AS next_review_at,
               COALESCE(s.last_studied_at, 0) AS last_studied_at
        FROM words w
        LEFT JOIN user_study_state s ON s.word_id = w.id
        WHERE w.id = :wordId
        LIMIT 1
        """
    )
    fun observeWordWithState(wordId: Long): Flow<WordWithState?>

    @Query(
        """
        SELECT w.id, w.master_id, w.source, w.expression, w.reading, w.meaning,
               w.jlpt_level, w.pos_codes, w.pitch_hint, w.is_active, w.created_at, w.updated_at,
               COALESCE(s.is_target, 1) AS is_target,
               COALESCE(s.is_memorized, 0) AS is_memorized,
               COALESCE(s.memorized_count, 0) AS memorized_count,
               COALESCE(s.is_hidden, 0) AS is_hidden,
               COALESCE(s.personal_memo, '') AS personal_memo,
               COALESCE(s.srs_repetition, 0) AS srs_repetition,
               COALESCE(s.srs_interval_days, 0) AS srs_interval_days,
               COALESCE(s.srs_ease_factor, 2.5) AS srs_ease_factor,
               COALESCE(s.next_review_at, 0) AS next_review_at,
               COALESCE(s.last_studied_at, 0) AS last_studied_at
        FROM words w
        LEFT JOIN user_study_state s ON s.word_id = w.id
        WHERE w.is_active = 1 AND COALESCE(s.is_hidden, 0) = 0
        """
    )
    suspend fun getAllVisibleWordsOnce(): List<WordWithState>

    @Query("SELECT * FROM words WHERE id = :id LIMIT 1")
    suspend fun getWordById(id: Long): WordEntity?

    @Query("SELECT id FROM words WHERE id IN (:wordIds)")
    suspend fun getExistingWordIds(wordIds: List<Long>): List<Long>

    @Query("SELECT * FROM words WHERE master_id = :masterId LIMIT 1")
    suspend fun getByMasterId(masterId: String): WordEntity?

    @Query("SELECT * FROM words WHERE source = 'MASTER'")
    suspend fun getAllMasterWords(): List<WordEntity>

    @Query("SELECT * FROM words WHERE source = 'USER'")
    suspend fun getAllUserWords(): List<WordEntity>

    @Query("SELECT COUNT(*) FROM words WHERE source = 'MASTER' AND is_active = 1")
    suspend fun countActiveMasterWords(): Int

    @Query("SELECT COUNT(*) FROM words WHERE source = 'MASTER' AND is_active = 1")
    fun observeActiveMasterWordCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertWord(word: WordEntity): Long

    @Update
    suspend fun updateWord(word: WordEntity)

    @Query("UPDATE words SET is_active = 0, updated_at = :updatedAt WHERE master_id = :masterId")
    suspend fun deactivateMasterWord(masterId: String, updatedAt: Long)

    @Query("DELETE FROM words WHERE id = :id AND source = 'USER'")
    suspend fun deleteUserWord(id: Long)

    @Query("DELETE FROM words WHERE source = 'USER'")
    suspend fun deleteAllUserWords()

    @Query("SELECT * FROM word_examples WHERE word_id = :wordId ORDER BY source ASC, sort_order ASC, id ASC")
    fun observeExamplesForWord(wordId: Long): Flow<List<WordExampleEntity>>

    @Query("SELECT * FROM word_examples WHERE word_id = :wordId ORDER BY source ASC, sort_order ASC, id ASC")
    suspend fun getExamplesForWord(wordId: Long): List<WordExampleEntity>

    @Query("SELECT * FROM word_examples WHERE source = 'USER'")
    suspend fun getAllUserExamples(): List<WordExampleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExample(example: WordExampleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExamples(examples: List<WordExampleEntity>)

    @Query("DELETE FROM word_examples WHERE word_id = :wordId AND source = 'MASTER'")
    suspend fun deleteMasterExamplesForWord(wordId: Long)

    @Query("DELETE FROM word_examples WHERE source = 'MASTER'")
    suspend fun deleteAllMasterExamples()

    @Query("DELETE FROM word_examples WHERE source = 'USER'")
    suspend fun deleteAllUserExamples()

    @Query("DELETE FROM word_examples WHERE id = :exampleId AND source = 'USER'")
    suspend fun deleteUserExample(exampleId: Long)

    @Query(
        """
        SELECT w.jlpt_level,
               COUNT(*) AS totalCount,
               SUM(CASE WHEN COALESCE(s.is_target, 1) = 1 THEN 1 ELSE 0 END) AS targetCount,
               SUM(CASE WHEN COALESCE(s.is_memorized, 0) = 1 THEN 1 ELSE 0 END) AS memorizedCount
        FROM words w
        LEFT JOIN user_study_state s ON s.word_id = w.id
        WHERE w.is_active = 1 AND COALESCE(s.is_hidden, 0) = 0
        GROUP BY w.jlpt_level
        """
    )
    fun observeJlptProgress(): Flow<List<JlptProgressRow>>

    @Query(
        """
        SELECT w.id, w.master_id, w.source, w.expression, w.reading, w.meaning,
               w.jlpt_level, w.pos_codes, w.pitch_hint, w.is_active, w.created_at, w.updated_at,
               COALESCE(s.is_target, 1) AS is_target,
               COALESCE(s.is_memorized, 0) AS is_memorized,
               COALESCE(s.memorized_count, 0) AS memorized_count,
               COALESCE(s.is_hidden, 0) AS is_hidden,
               COALESCE(s.personal_memo, '') AS personal_memo,
               COALESCE(s.srs_repetition, 0) AS srs_repetition,
               COALESCE(s.srs_interval_days, 0) AS srs_interval_days,
               COALESCE(s.srs_ease_factor, 2.5) AS srs_ease_factor,
               COALESCE(s.next_review_at, 0) AS next_review_at,
               COALESCE(s.last_studied_at, 0) AS last_studied_at
        FROM words w
        INNER JOIN user_study_state s ON s.word_id = w.id
        WHERE w.is_active = 1 AND s.is_hidden = 1
        ORDER BY w.expression ASC
        """
    )
    fun observeHiddenWords(): Flow<List<WordWithState>>
}

@Dao
interface HanjaDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<HanjaEntity>)

    @Query("SELECT * FROM hanja WHERE character IN (:characters)")
    suspend fun getByCharacters(characters: List<String>): List<HanjaEntity>

    @Query("SELECT COUNT(*) FROM hanja")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM hanja")
    fun observeCount(): Flow<Int>
}

@Dao
interface StudyStateDao {
    @Query("SELECT * FROM user_study_state WHERE word_id = :wordId LIMIT 1")
    suspend fun getByWordId(wordId: Long): UserStudyStateEntity?

    @Query("SELECT * FROM user_study_state")
    suspend fun getAll(): List<UserStudyStateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: UserStudyStateEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(state: UserStudyStateEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreAll(states: List<UserStudyStateEntity>)

    @Query("UPDATE user_study_state SET is_memorized = 0 WHERE is_target = 1 AND is_hidden = 0")
    suspend fun resetAllTargetMemorized()

    @Query("UPDATE user_study_state SET is_hidden = 0 WHERE word_id = :wordId")
    suspend fun unhideWord(wordId: Long)

    @Query("UPDATE user_study_state SET is_hidden = 0")
    suspend fun unhideAllWords()

    @Query("UPDATE user_study_state SET is_target = 0 WHERE is_hidden = 0")
    suspend fun clearAllTargets()

    @Query("UPDATE user_study_state SET is_target = :isTarget WHERE word_id IN (:wordIds)")
    suspend fun bulkSetTarget(wordIds: List<Long>, isTarget: Boolean)

    @Query("UPDATE user_study_state SET is_memorized = 0, is_target = 1 WHERE word_id IN (:wordIds)")
    suspend fun bulkRememorize(wordIds: List<Long>)

    @Query(
        """
        UPDATE user_study_state
        SET memorized_count = CASE WHEN is_memorized = 0 THEN memorized_count + 1 ELSE memorized_count END,
            is_memorized = 1,
            last_studied_at = :now
        WHERE word_id IN (:wordIds)
        """
    )
    suspend fun bulkMarkMemorized(wordIds: List<Long>, now: Long)

    @Query(
        """
        SELECT COUNT(*) FROM user_study_state s
        INNER JOIN words w ON w.id = s.word_id
        WHERE w.is_active = 1 AND s.is_hidden = 0 AND s.is_target = 1
          AND s.next_review_at > 0 AND s.next_review_at <= :nowMillis
        """
    )
    suspend fun countDueReviews(nowMillis: Long): Int

    @Query(
        """
        SELECT COUNT(*) FROM user_study_state s
        INNER JOIN words w ON w.id = s.word_id
        WHERE w.is_active = 1 AND s.is_hidden = 0 AND s.is_target = 1 AND s.is_memorized = 0
        """
    )
    suspend fun countUnmemorizedTargets(): Int

    @Query("DELETE FROM user_study_state")
    suspend fun deleteAll()
}

@Dao
interface WordbookDao {
    @Query(
        """
        SELECT wb.id, wb.name, wb.description, wb.color_hex, wb.created_at,
               COUNT(CASE WHEN w.is_active = 1 AND COALESCE(s.is_hidden, 0) = 0 THEN 1 END) AS wordCount,
               COUNT(CASE WHEN w.is_active = 1 AND COALESCE(s.is_hidden, 0) = 0 AND COALESCE(s.is_memorized, 0) = 1 THEN 1 END) AS memorizedCount
        FROM wordbooks wb
        LEFT JOIN wordbook_items wi ON wi.wordbook_id = wb.id
        LEFT JOIN words w ON w.id = wi.word_id
        LEFT JOIN user_study_state s ON s.word_id = w.id
        GROUP BY wb.id
        ORDER BY wb.created_at ASC
        """
    )
    fun observeWordbookSummaries(): Flow<List<WordbookSummary>>

    @Query("SELECT * FROM wordbooks ORDER BY created_at ASC")
    suspend fun getAllWordbooks(): List<WordbookEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM wordbooks WHERE id = :wordbookId)")
    suspend fun existsWordbook(wordbookId: Long): Boolean

    @Query("SELECT * FROM wordbook_items")
    suspend fun getAllWordbookItems(): List<WordbookItemEntity>

    @Query("SELECT word_id FROM wordbook_items WHERE wordbook_id = :wordbookId")
    fun observeWordIdsInWordbook(wordbookId: Long): Flow<List<Long>>

    @Query("SELECT wordbook_id FROM wordbook_items WHERE word_id = :wordId")
    fun observeWordbookIdsForWord(wordId: Long): Flow<List<Long>>

    @Query("SELECT DISTINCT word_id FROM wordbook_items")
    fun observeAllWordIdsInAnyWordbook(): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWordbook(wordbook: WordbookEntity): Long

    @Update
    suspend fun updateWordbook(wordbook: WordbookEntity)

    @Query("DELETE FROM wordbooks WHERE id = :wordbookId")
    suspend fun deleteWordbook(wordbookId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addWordToWordbook(item: WordbookItemEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addWordsToWordbook(items: List<WordbookItemEntity>)

    @Query("DELETE FROM wordbook_items WHERE wordbook_id = :wordbookId AND word_id = :wordId")
    suspend fun removeWordFromWordbook(wordbookId: Long, wordId: Long)

    @Query("DELETE FROM wordbooks")
    suspend fun deleteAllWordbooks()
}

@Dao
interface StudyLogDao {
    @Insert
    suspend fun insert(log: StudyLogEntity): Long

    @Insert
    suspend fun insertAll(logs: List<StudyLogEntity>)

    @Query("DELETE FROM study_logs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM study_logs")
    suspend fun getAll(): List<StudyLogEntity>

    @Query("SELECT COUNT(*) FROM study_logs WHERE study_date = :date")
    fun observeCountForDate(date: String): Flow<Int>

    @Query("SELECT DISTINCT study_date FROM study_logs ORDER BY study_date DESC")
    fun observeDistinctStudyDates(): Flow<List<String>>

    @Query(
        """
        SELECT study_date, COUNT(*) AS count
        FROM study_logs
        WHERE study_date >= :fromDate
        GROUP BY study_date
        ORDER BY study_date ASC
        """
    )
    fun observeDailyCountsSince(fromDate: String): Flow<List<DailyStudyCount>>

    @Query("DELETE FROM study_logs")
    suspend fun deleteAll()
}
