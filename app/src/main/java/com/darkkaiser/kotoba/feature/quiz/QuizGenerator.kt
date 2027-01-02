package com.darkkaiser.kotoba.feature.quiz

import com.darkkaiser.kotoba.core.model.QuizType
import com.darkkaiser.kotoba.data.local.dao.WordWithState
import kotlin.random.Random

data class QuizOption(
    val wordId: Long,
    val label: String,
    val subLabel: String = "",
    val isCorrect: Boolean
)

data class QuizQuestion(
    val word: WordWithState,
    val promptPrimary: String,
    val promptSecondary: String,
    val quizType: QuizType,
    val options: List<QuizOption>
)

object QuizGenerator {

    fun generate(
        targetPool: List<WordWithState>,
        distractorPool: List<WordWithState>,
        quizType: QuizType,
        count: Int,
        random: Random = Random.Default
    ): List<QuizQuestion> {
        if (targetPool.isEmpty()) return emptyList()
        val chosenWords = targetPool.shuffled(random).take(count.coerceAtMost(targetPool.size))
        val allPool = if (distractorPool.size >= 4) distractorPool else targetPool

        return chosenWords.mapNotNull { answer ->
            val correctLabel = optionLabel(answer, quizType)
            val sameLevelCandidates = allPool.filter {
                it.id != answer.id && it.jlptLevel == answer.jlptLevel && optionLabel(it, quizType) != correctLabel
            }.shuffled(random)
            val otherCandidates = allPool.filter {
                it.id != answer.id && it.jlptLevel != answer.jlptLevel && optionLabel(it, quizType) != correctLabel
            }.shuffled(random)

            val distractors = mutableListOf<WordWithState>()
            val usedLabels = hashSetOf(correctLabel)
            for (cand in sameLevelCandidates + otherCandidates) {
                val lbl = optionLabel(cand, quizType)
                if (lbl !in usedLabels) {
                    usedLabels += lbl
                    distractors += cand
                    if (distractors.size == 3) break
                }
            }
            if (distractors.size < 3) return@mapNotNull null

            val options = (listOf(answer) + distractors).map { w ->
                val subLabel = when (quizType) {
                    QuizType.MEANING_TO_EXPRESSION -> if (w.reading != w.expression) w.reading else ""
                    QuizType.EXPRESSION_TO_MEANING,
                    QuizType.READING_TO_MEANING,
                    QuizType.LISTENING_TO_MEANING -> if (w.reading != w.expression) "${w.expression} (${w.reading})" else w.expression
                }
                QuizOption(
                    wordId = w.id,
                    label = optionLabel(w, quizType),
                    subLabel = subLabel,
                    isCorrect = w.id == answer.id
                )
            }.shuffled(random)

            val (promptPrimary, promptSecondary) = when (quizType) {
                QuizType.EXPRESSION_TO_MEANING -> answer.expression to ""
                QuizType.MEANING_TO_EXPRESSION -> answer.meaning to ""
                QuizType.READING_TO_MEANING -> answer.reading to ""
                QuizType.LISTENING_TO_MEANING -> "발음을 듣고 뜻을 고르세요" to ""
            }

            QuizQuestion(
                word = answer,
                promptPrimary = promptPrimary,
                promptSecondary = promptSecondary,
                quizType = quizType,
                options = options
            )
        }
    }

    private fun optionLabel(word: WordWithState, type: QuizType): String = when (type) {
        QuizType.EXPRESSION_TO_MEANING,
        QuizType.READING_TO_MEANING,
        QuizType.LISTENING_TO_MEANING -> word.meaning
        QuizType.MEANING_TO_EXPRESSION -> word.expression
    }
}
