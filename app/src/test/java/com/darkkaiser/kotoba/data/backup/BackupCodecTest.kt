package com.darkkaiser.kotoba.data.backup

import org.junit.Assert.assertEquals
import org.junit.Test

class BackupCodecTest {

    @Test
    fun roundTripPreservesBackupPayload() {
        val original = KotobaBackupPayload(
            schemaVersion = 1,
            exportedAt = 123456789L,
            customWords = listOf(
                BackupCustomWord("USER:図書館|としょかん", "図書館", "としょかん", "도서관", "N5", "NOUN", "", 1L, 2L)
            ),
            studyStates = listOf(
                BackupStudyState("MASTER:N5_0001", true, true, 3, false, "중요 단어", 2, 6, 2.6f, 999L, 888L)
            ),
            wordbooks = listOf(
                BackupWordbook("시험 직전", "헷갈리는 단어", 0xFF2B4C7EL, 1L, listOf("MASTER:N5_0001", "USER:図書館|としょかん"))
            )
        )

        val encoded = BackupCodec.encode(original)
        val decoded = BackupCodec.decode(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun mergerKeepsExistingWhenIncomingIsUntouchedDefault() {
        val existing = com.darkkaiser.kotoba.data.local.entity.UserStudyStateEntity(
            wordId = 10L,
            isTarget = true,
            isMemorized = true,
            memorizedCount = 4,
            isHidden = false,
            personalMemo = "직접 작성 메모",
            srsRepetition = 3,
            srsIntervalDays = 10,
            srsEaseFactor = 2.6f,
            nextReviewAt = 2000L,
            lastStudiedAt = 1000L
        )
        val untouchedBackup = BackupStudyState(
            wordKey = "MASTER:N5_0010",
            isTarget = true,
            isMemorized = false,
            memorizedCount = 0,
            isHidden = false,
            personalMemo = "",
            srsRepetition = 0,
            srsIntervalDays = 0,
            srsEaseFactor = 2.5f,
            nextReviewAt = 0L,
            lastStudiedAt = 0L
        )

        val merged = BackupStudyStateMerger.merge(existing, untouchedBackup)
        assertEquals(existing, merged)
    }

    @Test
    fun mergerAppliesIncomingWhenExistingIsUntouchedDefault() {
        val untouchedExisting = com.darkkaiser.kotoba.data.local.entity.UserStudyStateEntity(wordId = 10L)
        val incoming = BackupStudyState(
            wordKey = "MASTER:N5_0010",
            isTarget = true,
            isMemorized = true,
            memorizedCount = 2,
            isHidden = false,
            personalMemo = "백업 메모",
            srsRepetition = 2,
            srsIntervalDays = 6,
            srsEaseFactor = 2.5f,
            nextReviewAt = 5000L,
            lastStudiedAt = 4000L
        )

        val merged = BackupStudyStateMerger.merge(untouchedExisting, incoming)
        assertEquals(BackupStudyStateMerger.toEntity(10L, incoming), merged)
    }

    @Test
    fun mergerPrefersNewerStudyStateWhilePreservingMemoAndMaxCount() {
        val existing = com.darkkaiser.kotoba.data.local.entity.UserStudyStateEntity(
            wordId = 10L,
            isTarget = true,
            isMemorized = true,
            memorizedCount = 5,
            isHidden = false,
            personalMemo = "현재 메모",
            srsRepetition = 2,
            srsIntervalDays = 6,
            srsEaseFactor = 2.5f,
            nextReviewAt = 6000L,
            lastStudiedAt = 3000L
        )
        val newerIncoming = BackupStudyState(
            wordKey = "MASTER:N5_0010",
            isTarget = false,
            isMemorized = false,
            memorizedCount = 3,
            isHidden = false,
            personalMemo = "이전 백업 메모",
            srsRepetition = 0,
            srsIntervalDays = 0,
            srsEaseFactor = 2.3f,
            nextReviewAt = 9000L,
            lastStudiedAt = 8000L
        )

        val merged = BackupStudyStateMerger.merge(existing, newerIncoming)
        assertEquals(false, merged.isTarget)
        assertEquals(false, merged.isMemorized)
        assertEquals(5, merged.memorizedCount)
        assertEquals("현재 메모", merged.personalMemo)
        assertEquals(8000L, merged.lastStudiedAt)
    }
}
