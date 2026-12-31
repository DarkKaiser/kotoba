package com.darkkaiser.kotoba.core.srs

import com.darkkaiser.kotoba.core.model.SrsRating
import kotlin.math.max
import kotlin.math.roundToInt

data class SrsState(
    val repetition: Int = 0,
    val intervalDays: Int = 0,
    val easeFactor: Float = 2.5f,
    val nextReviewAt: Long = 0L,
    val isMemorized: Boolean = false
)

/**
 * SM-2 기반 간격 반복(Spaced Repetition) 순수 계산기.
 */
object Sm2Scheduler {
    private const val DAY_MS = 24L * 60L * 60L * 1000L
    private const val MIN_EASE_FACTOR = 1.3f

    fun calculateNext(
        current: SrsState,
        rating: SrsRating,
        nowMillis: Long
    ): SrsState {
        val q = rating.quality

        val newEase = max(
            MIN_EASE_FACTOR,
            current.easeFactor + (0.1f - (5 - q) * (0.08f + (5 - q) * 0.02f))
        )

        return if (q < 3) {
            // 다시(오답): 복습 간격 초기화 (10분 후 재출제, 미암기 전환)
            SrsState(
                repetition = 0,
                intervalDays = 0,
                easeFactor = newEase,
                nextReviewAt = nowMillis + 10L * 60L * 1000L,
                isMemorized = false
            )
        } else {
            val nextRep = current.repetition + 1
            val baseInterval = when (nextRep) {
                1 -> if (rating == SrsRating.EASY) 4 else 1
                2 -> if (rating == SrsRating.EASY) 7 else 6
                else -> (current.intervalDays.coerceAtLeast(1) * newEase).roundToInt().coerceAtLeast(1)
            }
            val adjustedInterval = when (rating) {
                SrsRating.HARD -> max(1, (baseInterval * 0.8f).roundToInt())
                SrsRating.EASY -> max(baseInterval + 1, (baseInterval * 1.3f).roundToInt())
                else -> baseInterval
            }

            SrsState(
                repetition = nextRep,
                intervalDays = adjustedInterval,
                easeFactor = newEase,
                nextReviewAt = nowMillis + adjustedInterval * DAY_MS,
                isMemorized = true
            )
        }
    }
}
