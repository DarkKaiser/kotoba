package com.darkkaiser.kotoba.feature.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.darkkaiser.kotoba.core.model.FontStyle
import com.darkkaiser.kotoba.core.model.MemorizeOrder
import com.darkkaiser.kotoba.core.model.MemorizeTarget
import com.darkkaiser.kotoba.core.model.ThemeMode
import com.darkkaiser.kotoba.core.notification.ReviewReminderScheduler
import com.darkkaiser.kotoba.core.tts.JapaneseTtsManager
import com.darkkaiser.kotoba.data.backup.LocalBackupManager
import com.darkkaiser.kotoba.data.local.dao.WordWithState
import com.darkkaiser.kotoba.data.local.sync.MasterDbSyncManager
import com.darkkaiser.kotoba.data.local.sync.MasterMetaInfo
import com.darkkaiser.kotoba.data.preferences.UserPreferences
import com.darkkaiser.kotoba.data.preferences.UserPreferencesRepository
import com.darkkaiser.kotoba.data.repository.KotobaRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class SettingsUiState(
    val prefs: UserPreferences = UserPreferences(),
    val hiddenWords: List<WordWithState> = emptyList(),
    val masterMeta: MasterMetaInfo = MasterMetaInfo(),
    val snackbarMessage: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val prefsRepo: UserPreferencesRepository,
    private val repository: KotobaRepository,
    private val ttsManager: JapaneseTtsManager,
    private val reminderScheduler: ReviewReminderScheduler,
    private val backupManager: LocalBackupManager,
    syncManager: MasterDbSyncManager
) : ViewModel() {

    private val snackbarMessage = MutableStateFlow<String?>(null)
    private val bundledMeta = runCatching { syncManager.readBundledMeta() }.getOrDefault(MasterMetaInfo())

    val uiState: StateFlow<SettingsUiState> = combine(
        prefsRepo.preferencesFlow,
        repository.observeHiddenWords(),
        snackbarMessage
    ) { prefs, hidden, snack ->
        SettingsUiState(
            prefs = prefs,
            hiddenWords = hidden,
            masterMeta = bundledMeta,
            snackbarMessage = snack
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsUiState(masterMeta = bundledMeta))

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    fun setFontStyle(style: FontStyle) = viewModelScope.launch { prefsRepo.setFontStyle(style) }
    fun setMemorizeTarget(target: MemorizeTarget) = viewModelScope.launch { prefsRepo.setMemorizeTarget(target) }
    fun setMemorizeOrder(order: MemorizeOrder) = viewModelScope.launch { prefsRepo.setMemorizeOrder(order) }
    fun setShowMeaning(enabled: Boolean) = viewModelScope.launch { prefsRepo.setShowMeaningByDefault(enabled) }
    fun setShowFurigana(enabled: Boolean) = viewModelScope.launch { prefsRepo.setShowFuriganaInExamples(enabled) }
    fun setFadeAnimation(enabled: Boolean) = viewModelScope.launch { prefsRepo.setEnableFadeAnimation(enabled) }
    fun setVibration(enabled: Boolean) = viewModelScope.launch { prefsRepo.setEnableVibration(enabled) }
    fun setAutoPlayTts(enabled: Boolean) = viewModelScope.launch { prefsRepo.setAutoPlayTts(enabled) }
    fun setUseSrsButtons(enabled: Boolean) = viewModelScope.launch { prefsRepo.setUseSrsButtons(enabled) }
    fun setTtsSpeed(speed: Float) = viewModelScope.launch { prefsRepo.setTtsSpeed(speed) }
    fun setCardFontScale(scale: Float) = viewModelScope.launch { prefsRepo.setCardFontScale(scale) }
    fun setDailyGoal(goal: Int) = viewModelScope.launch { prefsRepo.setDailyGoal(goal) }

    fun testTts() {
        ttsManager.speak("こんにちは。今日も日本語の単語を勉強しましょう。", uiState.value.prefs.ttsSpeed)
    }

    fun updateReminder(enabled: Boolean, hour: Int, minute: Int) {
        viewModelScope.launch {
            prefsRepo.setReminder(enabled, hour, minute)
            if (enabled) {
                reminderScheduler.scheduleDaily(hour, minute)
                snackbarMessage.value = String.format("매일 %02d:%02d 복습 알림을 설정했습니다.", hour, minute)
            } else {
                reminderScheduler.cancel()
                snackbarMessage.value = "일일 복습 알림을 해제했습니다."
            }
        }
    }

    fun exportBackupToUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val json = backupManager.exportToJson()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("출력 스트림을 열 수 없습니다.")
                }
            }.onSuccess {
                snackbarMessage.value = "학습 데이터 백업 파일을 저장했습니다."
            }.onFailure { err ->
                snackbarMessage.value = "백업 실패: ${err.message}"
            }
        }
    }

    fun importBackupFromUri(uri: Uri, overwriteExisting: Boolean) {
        viewModelScope.launch {
            runCatching {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("파일을 읽을 수 없습니다.")
                }
                backupManager.importFromJson(raw, overwriteExisting)
            }.onSuccess { summary ->
                snackbarMessage.value = "복원 완료: 내 단어 ${summary.customWordsRestored}개, 학습기록 ${summary.studyStatesRestored}건, 단어장 ${summary.wordbooksRestored}개"
            }.onFailure { err ->
                snackbarMessage.value = "복원 실패: 올바른 코토바 백업 JSON 파일인지 확인해 주세요. (${err.message})"
            }
        }
    }

    fun unhideWord(wordId: Long) {
        viewModelScope.launch { repository.unhideWord(wordId) }
    }

    fun unhideAllWords() {
        viewModelScope.launch {
            repository.unhideAllWords()
            snackbarMessage.value = "숨긴 기본 단어를 모두 복원했습니다."
        }
    }

    fun clearSnackbar() {
        snackbarMessage.value = null
    }
}
