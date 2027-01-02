package com.darkkaiser.kotoba.feature.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.darkkaiser.kotoba.core.model.JlptLevel
import com.darkkaiser.kotoba.data.local.dao.DailyStudyCount
import com.darkkaiser.kotoba.data.local.dao.JlptProgressRow
import com.darkkaiser.kotoba.data.local.dao.WordWithState
import com.darkkaiser.kotoba.data.preferences.UserPreferencesRepository
import com.darkkaiser.kotoba.data.repository.KotobaRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject

data class DayBarPoint(
    val dateLabel: String,
    val count: Int
)

data class StatsUiState(
    val streakDays: Int = 0,
    val todayCount: Int = 0,
    val dailyGoal: Int = 20,
    val totalWords: Int = 0,
    val totalMemorized: Int = 0,
    val userCustomWords: Int = 0,
    val dueTodayCount: Int = 0,
    val dueTomorrowCount: Int = 0,
    val dueThisWeekCount: Int = 0,
    val jlptProgress: List<JlptProgressRow> = emptyList(),
    val last7Days: List<DayBarPoint> = emptyList()
)

object StreakCalculator {
    fun computeStreak(distinctDatesDesc: List<String>, today: LocalDate = LocalDate.now()): Int {
        if (distinctDatesDesc.isEmpty()) return 0
        val parsed = distinctDatesDesc.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.toSet()
        var cursor = when {
            today in parsed -> today
            today.minusDays(1) in parsed -> today.minusDays(1)
            else -> return 0
        }
        var streak = 0
        while (cursor in parsed) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return streak
    }
}

@HiltViewModel
class StatsViewModel @Inject constructor(
    repository: KotobaRepository,
    prefsRepo: UserPreferencesRepository
) : ViewModel() {

    private val isoFmt = DateTimeFormatter.ISO_LOCAL_DATE
    private val shortFmt = DateTimeFormatter.ofPattern("M/d")
    private val dailyGoalFlow = prefsRepo.preferencesFlow
        .map { it.dailyGoal }
        .distinctUntilChanged()

    val uiState: StateFlow<StatsUiState> = combine(
        repository.observeAllVisibleWords(),
        repository.observeJlptProgress(),
        repository.observeTodayStudyCount(),
        repository.observeDistinctStudyDates(),
        repository.observeLast7DaysCounts(),
        dailyGoalFlow,
        repository.observeReviewClock()
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val words = arr[0] as List<WordWithState>
        @Suppress("UNCHECKED_CAST")
        val jlptRows = arr[1] as List<JlptProgressRow>
        val todayCount = arr[2] as Int
        @Suppress("UNCHECKED_CAST")
        val studyDates = arr[3] as List<String>
        @Suppress("UNCHECKED_CAST")
        val dailyCounts = arr[4] as List<DailyStudyCount>
        val dailyGoal = arr[5] as Int
        val now = arr[6] as Long

        val dayMs = 24L * 60L * 60L * 1000L
        val dueToday = words.count { it.isTarget && it.nextReviewAt in 1L..now }
        val dueTomorrow = words.count { it.isTarget && it.nextReviewAt in (now + 1)..(now + dayMs) }
        val dueWeek = words.count { it.isTarget && it.nextReviewAt in (now + 1)..(now + 7 * dayMs) }

        val byLevel = jlptRows.associateBy { it.jlptLevel }
        val orderedJlpt = JlptLevel.graded.map { lv ->
            byLevel[lv.code] ?: JlptProgressRow(lv.code, 0, 0, 0)
        }

        val countMap = dailyCounts.associate { it.studyDate to it.count }
        val today = LocalDate.now()
        val last7 = (6 downTo 0).map { offset ->
            val d = today.minusDays(offset.toLong())
            DayBarPoint(dateLabel = d.format(shortFmt), count = countMap[d.format(isoFmt)] ?: 0)
        }

        StatsUiState(
            streakDays = StreakCalculator.computeStreak(studyDates, today),
            todayCount = todayCount,
            dailyGoal = dailyGoal,
            totalWords = words.size,
            totalMemorized = words.count { it.isMemorized },
            userCustomWords = words.count { it.source == "USER" },
            dueTodayCount = dueToday,
            dueTomorrowCount = dueTomorrow,
            dueThisWeekCount = dueWeek,
            jlptProgress = orderedJlpt,
            last7Days = last7
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StatsUiState())
}
