package com.darkkaiser.kotoba.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.darkkaiser.kotoba.core.model.FontStyle
import com.darkkaiser.kotoba.core.model.MemorizeOrder
import com.darkkaiser.kotoba.core.model.MemorizeTarget
import com.darkkaiser.kotoba.core.model.QuizType
import com.darkkaiser.kotoba.core.model.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "kotoba_prefs")

data class UserPreferences(
    val memorizeTarget: MemorizeTarget = MemorizeTarget.EXPRESSION,
    val memorizeOrder: MemorizeOrder = MemorizeOrder.RANDOM,
    val showMeaningByDefault: Boolean = false,
    val showFuriganaInExamples: Boolean = true,
    val enableFadeAnimation: Boolean = true,
    val enableVibration: Boolean = true,
    val autoPlayTts: Boolean = false,
    val ttsSpeed: Float = 1.0f,
    val cardFontScale: Float = 1.0f,
    val fontStyle: FontStyle = FontStyle.SANS,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dailyGoal: Int = 20,
    val useSrsButtons: Boolean = true,
    val reminderEnabled: Boolean = false,
    val reminderHour: Int = 21,
    val reminderMinute: Int = 0,
    val lastStudyScopeKey: String = "ALL",
    val lastStudyPosition: Int = 0,
    val lastStudyOrder: MemorizeOrder = MemorizeOrder.RANDOM,
    val appliedMasterVersion: Int = 0,
    val recentSearches: List<String> = emptyList(),
    val quizType: QuizType = QuizType.EXPRESSION_TO_MEANING,
    val quizQuestionCount: Int = 10,
    val quizAutoAdvanceOnCorrect: Boolean = false
)

@Singleton
class UserPreferencesRepository @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private object Keys {
        val MEMORIZE_TARGET = stringPreferencesKey("memorize_target")
        val MEMORIZE_ORDER = stringPreferencesKey("memorize_order")
        val SHOW_MEANING = booleanPreferencesKey("show_meaning")
        val SHOW_FURIGANA = booleanPreferencesKey("show_furigana")
        val FADE_ANIMATION = booleanPreferencesKey("fade_animation")
        val VIBRATION = booleanPreferencesKey("vibration")
        val AUTO_PLAY_TTS = booleanPreferencesKey("auto_play_tts")
        val TTS_SPEED = floatPreferencesKey("tts_speed")
        val CARD_FONT_SCALE = floatPreferencesKey("card_font_scale")
        val FONT_STYLE = stringPreferencesKey("font_style")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DAILY_GOAL = intPreferencesKey("daily_goal")
        val USE_SRS_BUTTONS = booleanPreferencesKey("use_srs_buttons")
        val REMINDER_ENABLED = booleanPreferencesKey("reminder_enabled")
        val REMINDER_HOUR = intPreferencesKey("reminder_hour")
        val REMINDER_MINUTE = intPreferencesKey("reminder_minute")
        val LAST_STUDY_SCOPE = stringPreferencesKey("last_study_scope")
        val LAST_STUDY_POS = intPreferencesKey("last_study_pos")
        val LAST_STUDY_ORDER = stringPreferencesKey("last_study_order")
        val APPLIED_MASTER_VERSION = intPreferencesKey("applied_master_version")
        val RECENT_SEARCHES = stringPreferencesKey("recent_searches")
        val QUIZ_TYPE = stringPreferencesKey("quiz_type")
        val QUIZ_QUESTION_COUNT = intPreferencesKey("quiz_question_count")
        val QUIZ_AUTO_ADVANCE = booleanPreferencesKey("quiz_auto_advance")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data
        .catch { err ->
            if (err is IOException) emit(emptyPreferences()) else throw err
        }
        .map { p ->
        UserPreferences(
            memorizeTarget = p[Keys.MEMORIZE_TARGET]?.let { runCatching { MemorizeTarget.valueOf(it) }.getOrNull() } ?: MemorizeTarget.EXPRESSION,
            memorizeOrder = p[Keys.MEMORIZE_ORDER]?.let { runCatching { MemorizeOrder.valueOf(it) }.getOrNull() } ?: MemorizeOrder.RANDOM,
            showMeaningByDefault = p[Keys.SHOW_MEANING] ?: false,
            showFuriganaInExamples = p[Keys.SHOW_FURIGANA] ?: true,
            enableFadeAnimation = p[Keys.FADE_ANIMATION] ?: true,
            enableVibration = p[Keys.VIBRATION] ?: true,
            autoPlayTts = p[Keys.AUTO_PLAY_TTS] ?: false,
            ttsSpeed = p[Keys.TTS_SPEED] ?: 1.0f,
            cardFontScale = p[Keys.CARD_FONT_SCALE] ?: 1.0f,
            fontStyle = p[Keys.FONT_STYLE]?.let { runCatching { FontStyle.valueOf(it) }.getOrNull() } ?: FontStyle.SANS,
            themeMode = p[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            dailyGoal = p[Keys.DAILY_GOAL] ?: 20,
            useSrsButtons = p[Keys.USE_SRS_BUTTONS] ?: true,
            reminderEnabled = p[Keys.REMINDER_ENABLED] ?: false,
            reminderHour = p[Keys.REMINDER_HOUR] ?: 21,
            reminderMinute = p[Keys.REMINDER_MINUTE] ?: 0,
            lastStudyScopeKey = p[Keys.LAST_STUDY_SCOPE] ?: "ALL",
            lastStudyPosition = p[Keys.LAST_STUDY_POS] ?: 0,
            lastStudyOrder = p[Keys.LAST_STUDY_ORDER]?.let { runCatching { MemorizeOrder.valueOf(it) }.getOrNull() } ?: MemorizeOrder.RANDOM,
            appliedMasterVersion = p[Keys.APPLIED_MASTER_VERSION] ?: 0,
            recentSearches = decodeRecentSearches(p[Keys.RECENT_SEARCHES]),
            quizType = p[Keys.QUIZ_TYPE]?.let { runCatching { QuizType.valueOf(it) }.getOrNull() } ?: QuizType.EXPRESSION_TO_MEANING,
            quizQuestionCount = (p[Keys.QUIZ_QUESTION_COUNT] ?: 10).takeIf { it in setOf(10, 20, 30, 50) } ?: 10,
            quizAutoAdvanceOnCorrect = p[Keys.QUIZ_AUTO_ADVANCE] ?: false
        )
    }

    suspend fun getSnapshot(): UserPreferences = preferencesFlow.first()

    suspend fun setMemorizeTarget(target: MemorizeTarget) {
        context.dataStore.edit { it[Keys.MEMORIZE_TARGET] = target.name }
    }

    suspend fun setMemorizeOrder(order: MemorizeOrder) {
        context.dataStore.edit { it[Keys.MEMORIZE_ORDER] = order.name }
    }

    suspend fun setShowMeaningByDefault(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_MEANING] = enabled }
    }

    suspend fun setShowFuriganaInExamples(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_FURIGANA] = enabled }
    }

    suspend fun setEnableFadeAnimation(enabled: Boolean) {
        context.dataStore.edit { it[Keys.FADE_ANIMATION] = enabled }
    }

    suspend fun setEnableVibration(enabled: Boolean) {
        context.dataStore.edit { it[Keys.VIBRATION] = enabled }
    }

    suspend fun setAutoPlayTts(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_PLAY_TTS] = enabled }
    }

    suspend fun setTtsSpeed(speed: Float) {
        context.dataStore.edit { it[Keys.TTS_SPEED] = speed.coerceIn(0.5f, 1.6f) }
    }

    suspend fun setCardFontScale(scale: Float) {
        context.dataStore.edit { it[Keys.CARD_FONT_SCALE] = scale.coerceIn(0.8f, 1.4f) }
    }

    suspend fun setFontStyle(style: FontStyle) {
        context.dataStore.edit { it[Keys.FONT_STYLE] = style.name }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDailyGoal(goal: Int) {
        context.dataStore.edit { it[Keys.DAILY_GOAL] = goal.coerceIn(5, 200) }
    }

    suspend fun setUseSrsButtons(enabled: Boolean) {
        context.dataStore.edit { it[Keys.USE_SRS_BUTTONS] = enabled }
    }

    suspend fun setReminder(enabled: Boolean, hour: Int, minute: Int) {
        context.dataStore.edit {
            it[Keys.REMINDER_ENABLED] = enabled
            it[Keys.REMINDER_HOUR] = hour.coerceIn(0, 23)
            it[Keys.REMINDER_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun saveLastStudyScope(scopeKey: String) {
        context.dataStore.edit {
            it[Keys.LAST_STUDY_SCOPE] = scopeKey
            it[Keys.LAST_STUDY_POS] = 0
        }
    }

    suspend fun saveLastStudyPosition(scopeKey: String, order: MemorizeOrder, position: Int) {
        context.dataStore.edit {
            it[Keys.LAST_STUDY_SCOPE] = scopeKey
            it[Keys.LAST_STUDY_ORDER] = order.name
            it[Keys.LAST_STUDY_POS] = position.coerceAtLeast(0)
        }
    }

    suspend fun setAppliedMasterVersion(version: Int) {
        context.dataStore.edit { it[Keys.APPLIED_MASTER_VERSION] = version }
    }

    suspend fun addRecentSearch(query: String, maxItems: Int = 8) {
        val cleaned = query.replace('\n', ' ').replace('\r', ' ').trim()
        if (cleaned.isEmpty()) return
        context.dataStore.edit { p ->
            val current = decodeRecentSearches(p[Keys.RECENT_SEARCHES])
            val next = (listOf(cleaned) + current.filterNot { it.equals(cleaned, ignoreCase = true) })
                .take(maxItems)
            p[Keys.RECENT_SEARCHES] = next.joinToString("\n")
        }
    }

    suspend fun removeRecentSearch(query: String) {
        context.dataStore.edit { p ->
            val next = decodeRecentSearches(p[Keys.RECENT_SEARCHES])
                .filterNot { it == query }
            p[Keys.RECENT_SEARCHES] = next.joinToString("\n")
        }
    }

    suspend fun clearRecentSearches() {
        context.dataStore.edit { it.remove(Keys.RECENT_SEARCHES) }
    }

    suspend fun setQuizType(type: QuizType) {
        context.dataStore.edit { it[Keys.QUIZ_TYPE] = type.name }
    }

    suspend fun setQuizQuestionCount(count: Int) {
        context.dataStore.edit { it[Keys.QUIZ_QUESTION_COUNT] = count }
    }

    suspend fun setQuizAutoAdvanceOnCorrect(enabled: Boolean) {
        context.dataStore.edit { it[Keys.QUIZ_AUTO_ADVANCE] = enabled }
    }

    private fun decodeRecentSearches(raw: String?): List<String> =
        raw?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
}
