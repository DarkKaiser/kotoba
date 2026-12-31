package com.darkkaiser.kotoba.feature.quiz

import com.darkkaiser.kotoba.core.model.QuizType
import com.darkkaiser.kotoba.data.local.dao.WordWithState
import com.darkkaiser.kotoba.feature.stats.StreakCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

class QuizAndStreakTest {

    private fun word(id: Long, expr: String, read: String, mean: String, jlpt: String = "N5") = WordWithState(
        id = id, masterId = "N5_$id", source = "MASTER", expression = expr, reading = read,
        meaning = mean, jlptLevel = jlpt, posCodes = "NOUN", pitchHint = "", isActive = true,
        createdAt = 0, updatedAt = 0, isTarget = true, isMemorized = false, memorizedCount = 0,
        isHidden = false, personalMemo = "", srsRepetition = 0, srsIntervalDays = 0,
        srsEaseFactor = 2.5f, nextReviewAt = 0, lastStudiedAt = 0
    )

    @Test
    fun quizGeneratorProducesFourUniqueOptionsPerQuestion() {
        val pool = listOf(
            word(1, "今日", "きょう", "오늘"),
            word(2, "明日", "あした", "내일"),
            word(3, "昨日", "きのう", "어제"),
            word(4, "毎日", "まいにち", "매일"),
            word(5, "来年", "らいねん", "내년")
        )
        val questions = QuizGenerator.generate(pool, pool, QuizType.EXPRESSION_TO_MEANING, count = 4, random = Random(42))
        assertEquals(4, questions.size)
        for (q in questions) {
            assertEquals(4, q.options.size)
            assertEquals(1, q.options.count { it.isCorrect })
            assertEquals(4, q.options.map { it.label }.toSet().size)
        }
    }

    @Test
    fun streakCalculatorHandlesConsecutiveAndYesterdayDates() {
        val today = LocalDate.of(2026, 12, 31)
        assertEquals(3, StreakCalculator.computeStreak(listOf("2026-12-31", "2026-12-30", "2026-12-29", "2026-12-25"), today))
        assertEquals(2, StreakCalculator.computeStreak(listOf("2026-12-30", "2026-12-29"), today))
        assertEquals(0, StreakCalculator.computeStreak(listOf("2026-12-28"), today))
        assertTrue(StreakCalculator.computeStreak(emptyList(), today) == 0)
    }
}
