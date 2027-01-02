package com.darkkaiser.kotoba.feature.study

import com.darkkaiser.kotoba.core.model.JlptLevel
import com.darkkaiser.kotoba.data.local.dao.WordbookSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StudyScopePersistenceTest {

    private val wordbooks = listOf(
        WordbookSummary(
            id = 10L,
            name = "여행 회화",
            description = "",
            colorHex = 0L,
            createdAt = 1L,
            wordCount = 12,
            memorizedCount = 3
        )
    )

    @Test
    fun `toPreferenceKey encodes persistent scopes and skips SrsDue`() {
        assertEquals("ALL", StudyScope.AllTargets.toPreferenceKey())
        assertEquals("JLPT:N3", StudyScope.Jlpt(JlptLevel.N3).toPreferenceKey())
        assertEquals("WORDBOOK:10", StudyScope.Wordbook(10L, "여행 회화").toPreferenceKey())
        assertNull(StudyScope.SrsDue.toPreferenceKey())
    }

    @Test
    fun `decodeStudyScope restores valid scopes and falls back safely`() {
        assertEquals(StudyScope.AllTargets, decodeStudyScope("ALL", wordbooks))
        assertEquals(StudyScope.Jlpt(JlptLevel.N5), decodeStudyScope("JLPT:N5", wordbooks))
        assertEquals(StudyScope.AllTargets, decodeStudyScope("JLPT:NONE", wordbooks))
        assertEquals(StudyScope.Wordbook(10L, "여행 회화"), decodeStudyScope("WORDBOOK:10", wordbooks))
        assertEquals(StudyScope.AllTargets, decodeStudyScope("WORDBOOK:999", wordbooks))
        assertEquals(StudyScope.AllTargets, decodeStudyScope("UNKNOWN", wordbooks))
    }
}
