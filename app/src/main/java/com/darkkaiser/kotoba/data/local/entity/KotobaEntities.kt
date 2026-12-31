package com.darkkaiser.kotoba.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "words",
    indices = [
        Index(value = ["master_id"], unique = true),
        Index(value = ["jlpt_level"]),
        Index(value = ["source"]),
        Index(value = ["is_active"])
    ]
)
data class WordEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "master_id")
    val masterId: String? = null,
    @ColumnInfo(name = "source")
    val source: String = "MASTER", // MASTER | USER
    @ColumnInfo(name = "expression")
    val expression: String,
    @ColumnInfo(name = "reading")
    val reading: String,
    @ColumnInfo(name = "meaning")
    val meaning: String,
    @ColumnInfo(name = "jlpt_level")
    val jlptLevel: String = "NONE",
    @ColumnInfo(name = "pos_codes")
    val posCodes: String = "NOUN",
    @ColumnInfo(name = "pitch_hint")
    val pitchHint: String = "",
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "created_at")
    val createdAt: Long = 0L,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = 0L
)

@Entity(
    tableName = "word_examples",
    foreignKeys = [
        ForeignKey(
            entity = WordEntity::class,
            parentColumns = ["id"],
            childColumns = ["word_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["word_id"]),
        Index(value = ["master_example_id"], unique = true)
    ]
)
data class WordExampleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "word_id")
    val wordId: Long,
    @ColumnInfo(name = "master_example_id")
    val masterExampleId: String? = null,
    @ColumnInfo(name = "sentence_ruby")
    val sentenceRuby: String,
    @ColumnInfo(name = "translation")
    val translation: String,
    @ColumnInfo(name = "source")
    val source: String = "MASTER", // MASTER | USER
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int = 0
)

@Entity(
    tableName = "hanja",
    indices = [Index(value = ["jlpt_level"])]
)
data class HanjaEntity(
    @PrimaryKey
    @ColumnInfo(name = "character")
    val character: String,
    @ColumnInfo(name = "on_reading")
    val onReading: String = "",
    @ColumnInfo(name = "kun_reading")
    val kunReading: String = "",
    @ColumnInfo(name = "korean_meaning")
    val koreanMeaning: String = "",
    @ColumnInfo(name = "stroke_count")
    val strokeCount: Int = 0,
    @ColumnInfo(name = "jlpt_level")
    val jlptLevel: String = "NONE"
)

@Entity(
    tableName = "user_study_state",
    foreignKeys = [
        ForeignKey(
            entity = WordEntity::class,
            parentColumns = ["id"],
            childColumns = ["word_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["is_target"]),
        Index(value = ["is_memorized"]),
        Index(value = ["next_review_at"])
    ]
)
data class UserStudyStateEntity(
    @PrimaryKey
    @ColumnInfo(name = "word_id")
    val wordId: Long,
    @ColumnInfo(name = "is_target")
    val isTarget: Boolean = true,
    @ColumnInfo(name = "is_memorized")
    val isMemorized: Boolean = false,
    @ColumnInfo(name = "memorized_count")
    val memorizedCount: Int = 0,
    @ColumnInfo(name = "is_hidden")
    val isHidden: Boolean = false,
    @ColumnInfo(name = "personal_memo")
    val personalMemo: String = "",
    @ColumnInfo(name = "srs_repetition")
    val srsRepetition: Int = 0,
    @ColumnInfo(name = "srs_interval_days")
    val srsIntervalDays: Int = 0,
    @ColumnInfo(name = "srs_ease_factor")
    val srsEaseFactor: Float = 2.5f,
    @ColumnInfo(name = "next_review_at")
    val nextReviewAt: Long = 0L,
    @ColumnInfo(name = "last_studied_at")
    val lastStudiedAt: Long = 0L
)

@Entity(tableName = "wordbooks")
data class WordbookEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "description")
    val description: String = "",
    @ColumnInfo(name = "color_hex")
    val colorHex: Long = 0xFF2B4C7EL,
    @ColumnInfo(name = "created_at")
    val createdAt: Long = 0L
)

@Entity(
    tableName = "wordbook_items",
    primaryKeys = ["wordbook_id", "word_id"],
    foreignKeys = [
        ForeignKey(
            entity = WordbookEntity::class,
            parentColumns = ["id"],
            childColumns = ["wordbook_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = WordEntity::class,
            parentColumns = ["id"],
            childColumns = ["word_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["word_id"])]
)
data class WordbookItemEntity(
    @ColumnInfo(name = "wordbook_id")
    val wordbookId: Long,
    @ColumnInfo(name = "word_id")
    val wordId: Long,
    @ColumnInfo(name = "added_at")
    val addedAt: Long = 0L
)

@Entity(
    tableName = "study_logs",
    indices = [
        Index(value = ["study_date"]),
        Index(value = ["word_id"])
    ]
)
data class StudyLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "study_date")
    val studyDate: String, // YYYY-MM-DD
    @ColumnInfo(name = "word_id")
    val wordId: Long,
    @ColumnInfo(name = "mode")
    val mode: String, // FLASHCARD | QUIZ | SRS
    @ColumnInfo(name = "is_correct")
    val isCorrect: Boolean,
    @ColumnInfo(name = "studied_at")
    val studiedAt: Long
)
