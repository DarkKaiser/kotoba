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
}
