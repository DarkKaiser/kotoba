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
            assertTrue(q.options.all { it.subLabel.isNotBlank() })
        }
        val kanaWord = word(6, "テレビ", "テレビ", "텔레비전")
        val listeningQuestions = QuizGenerator.generate(
            pool + kanaWord,
            pool + kanaWord,
            QuizType.LISTENING_TO_MEANING,
            count = 5,
            random = Random(7)
        )
        assertTrue(listeningQuestions.all { q -> q.options.all { it.subLabel.isNotBlank() } })
    }

    @Test
    fun kanaNormalizerMatchesHiraganaAndKatakana() {
        assertEquals(
            com.darkkaiser.kotoba.feature.vocabulary.KanaNormalizer.normalize("コーヒー"),
            com.darkkaiser.kotoba.feature.vocabulary.KanaNormalizer.normalize("こーひー")
        )
        assertEquals(
            com.darkkaiser.kotoba.feature.vocabulary.KanaNormalizer.normalize("テレビ"),
            com.darkkaiser.kotoba.feature.vocabulary.KanaNormalizer.normalize("てれび")
        )
        assertEquals(
            "abc",
            com.darkkaiser.kotoba.feature.vocabulary.KanaNormalizer.normalize("ABC")
        )
    }

    @Test
    fun streakCalculatorHandlesConsecutiveAndYesterdayDates() {
        val today = LocalDate.of(2026, 12, 31)
        assertEquals(3, StreakCalculator.computeStreak(listOf("2026-12-31", "2026-12-30", "2026-12-29", "2026-12-25"), today))
        assertEquals(2, StreakCalculator.computeStreak(listOf("2026-12-30", "2026-12-29"), today))
        assertEquals(0, StreakCalculator.computeStreak(listOf("2026-12-28"), today))
        assertTrue(StreakCalculator.computeStreak(emptyList(), today) == 0)
    }

    @Test
    fun quizGeneratorFallsBackAcrossLevelsAndHandlesLargePools() {
        val mixedPool = (1..60).map { i ->
            val level = when (i % 3) {
                0 -> "N5"
                1 -> "N4"
                else -> "N3"
            }
            word(i.toLong(), "単語$i", "たんご$i", "뜻$i", jlpt = level)
        }
        val questions = QuizGenerator.generate(
            targetPool = mixedPool,
            distractorPool = mixedPool,
            quizType = QuizType.MEANING_TO_EXPRESSION,
            count = 50,
            random = Random(123)
        )
        assertEquals(50, questions.size)
        for (q in questions) {
            assertEquals(4, q.options.size)
            assertEquals(1, q.options.count { it.isCorrect })
            assertEquals(4, q.options.map { it.label }.toSet().size)
        }

        // 동일 급수 후보가 부족해도 타 급수 단어로 보충해 4지선다를 완성해야 함
        val sparsePool = listOf(
            word(1, "一", "いち", "하나", jlpt = "N5"),
            word(2, "二", "に", "둘", jlpt = "N4"),
            word(3, "三", "さん", "셋", jlpt = "N3"),
            word(4, "四", "よん", "넷", jlpt = "N2")
        )
        val fallbackQuestions = QuizGenerator.generate(
            targetPool = listOf(sparsePool.first()),
            distractorPool = sparsePool,
            quizType = QuizType.EXPRESSION_TO_MEANING,
            count = 1,
            random = Random(7)
        )
        assertEquals(1, fallbackQuestions.size)
        assertEquals(4, fallbackQuestions.first().options.map { it.label }.toSet().size)
    }
}
