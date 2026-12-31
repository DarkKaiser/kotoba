package com.darkkaiser.kotoba.core.srs

import com.darkkaiser.kotoba.core.model.SrsRating
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Sm2SchedulerTest {

    private val now = 1_700_000_000_000L

    @Test
    fun firstGoodRatingSchedulesOneDayAndMemorizes() {
        val next = Sm2Scheduler.calculateNext(SrsState(), SrsRating.GOOD, now)
        assertEquals(1, next.repetition)
        assertEquals(1, next.intervalDays)
        assertTrue(next.isMemorized)
        assertTrue(next.nextReviewAt > now)
    }

    @Test
    fun secondGoodRatingSchedulesSixDays() {
        val first = Sm2Scheduler.calculateNext(SrsState(), SrsRating.GOOD, now)
        val second = Sm2Scheduler.calculateNext(first, SrsRating.GOOD, now)
        assertEquals(2, second.repetition)
        assertEquals(6, second.intervalDays)
    }

    @Test
    fun againResetsRepetitionAndUnmemorizes() {
        val progressed = SrsState(repetition = 4, intervalDays = 20, easeFactor = 2.5f, isMemorized = true)
        val reset = Sm2Scheduler.calculateNext(progressed, SrsRating.AGAIN, now)
        assertEquals(0, reset.repetition)
        assertEquals(0, reset.intervalDays)
        assertFalse(reset.isMemorized)
        assertEquals(now + 10L * 60L * 1000L, reset.nextReviewAt)
    }

    @Test
    fun easeFactorNeverDropsBelowMinimum() {
        var state = SrsState(easeFactor = 1.35f)
        repeat(10) {
            state = Sm2Scheduler.calculateNext(state, SrsRating.AGAIN, now)
        }
        assertTrue(state.easeFactor >= 1.3f)
    }
}
