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
        val byLevel = allPool.groupBy { it.jlptLevel }

        return chosenWords.mapNotNull { answer ->
            val correctLabel = optionLabel(answer, quizType)
            val distractors = ArrayList<WordWithState>(3)
            val usedLabels = hashSetOf(correctLabel)

            fun collectDistractors(candidates: List<WordWithState>) {
                if (candidates.isEmpty() || distractors.size >= 3) return
                val size = candidates.size
                val startIdx = random.nextInt(size)
                // 최대 3개 고유 라벨을 찾을 때까지만 랜덤 시작점부터 순회해 불필요한 전체 셔플을 방지
                val step = if (size <= 4) 1 else generateSequence(1 + random.nextInt(size - 1)) {
                    1 + random.nextInt(size - 1)
                }.first { gcd(it, size) == 1 }
                var idx = startIdx
                for (i in 0 until size) {
                    val cand = candidates[idx]
                    if (cand.id != answer.id) {
                        val lbl = optionLabel(cand, quizType)
                        if (usedLabels.add(lbl)) {
                            distractors += cand
                            if (distractors.size == 3) return
                        }
                    }
                    idx = (idx + step) % size
                }
            }

            collectDistractors(byLevel[answer.jlptLevel].orEmpty())
            if (distractors.size < 3) {
                collectDistractors(allPool)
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

    private fun gcd(a: Int, b: Int): Int {
        var x = a
        var y = b
        while (y != 0) {
            val t = x % y
            x = y
            y = t
        }
        return x
    }
}
