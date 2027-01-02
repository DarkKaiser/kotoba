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
import com.darkkaiser.kotoba.core.tts.TtsSpeakResult
import com.darkkaiser.kotoba.data.backup.LocalBackupManager
import com.darkkaiser.kotoba.data.local.dao.WordWithState
import com.darkkaiser.kotoba.data.local.sync.MasterDbSyncManager
import com.darkkaiser.kotoba.data.local.sync.RemoteSyncResult
import com.darkkaiser.kotoba.data.preferences.UserPreferences
import com.darkkaiser.kotoba.data.preferences.UserPreferencesRepository
import com.darkkaiser.kotoba.data.repository.KotobaRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject

data class SettingsSnackbar(
    val message: String,
    val openTtsSettings: Boolean = false
)

data class SettingsUiState(
    val prefs: UserPreferences = UserPreferences(),
    val hiddenWords: List<WordWithState> = emptyList(),
    val activeMasterWordCount: Int = 0,
    val hanjaCount: Int = 0,
    val isCheckingDbUpdate: Boolean = false,
    val isBackupBusy: Boolean = false,
    val snackbarEvent: SettingsSnackbar? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val prefsRepo: UserPreferencesRepository,
    private val repository: KotobaRepository,
    private val ttsManager: JapaneseTtsManager,
    private val reminderScheduler: ReviewReminderScheduler,
    private val backupManager: LocalBackupManager,
    private val syncManager: MasterDbSyncManager
) : ViewModel() {

    private val snackbarEvent = MutableStateFlow<SettingsSnackbar?>(null)
    private val isCheckingDbUpdate = MutableStateFlow(false)
    private val isBackupBusy = MutableStateFlow(false)

    val uiState: StateFlow<SettingsUiState> = combine(
        prefsRepo.preferencesFlow,
        repository.observeHiddenWords(),
        repository.observeActiveMasterWordCount(),
        repository.observeHanjaCount(),
        isCheckingDbUpdate,
        isBackupBusy,
        snackbarEvent
    ) { arr ->
        val prefs = arr[0] as UserPreferences
        @Suppress("UNCHECKED_CAST")
        val hidden = arr[1] as List<WordWithState>
        val masterWordCount = arr[2] as Int
        val hanjaCount = arr[3] as Int
        val checking = arr[4] as Boolean
        val backupBusy = arr[5] as Boolean
        val snack = arr[6] as SettingsSnackbar?
        SettingsUiState(
            prefs = prefs,
            hiddenWords = hidden,
            activeMasterWordCount = masterWordCount,
            hanjaCount = hanjaCount,
            isCheckingDbUpdate = checking,
            isBackupBusy = backupBusy,
            snackbarEvent = snack
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsUiState())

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
        handleTtsResult(
            ttsManager.speak(
                "こんにちは。今日も日本語の単語を勉強しましょう。",
                uiState.value.prefs.ttsSpeed,
                onDeferredResult = ::handleTtsResult
            )
        )
    }

    private fun handleTtsResult(result: TtsSpeakResult) {
        when (result) {
            TtsSpeakResult.MISSING_JAPANESE_VOICE -> {
                snackbarEvent.value = SettingsSnackbar(
                    message = "기기에 일본어 음성 데이터가 없습니다.",
                    openTtsSettings = true
                )
            }
            TtsSpeakResult.ENGINE_UNAVAILABLE -> {
                snackbarEvent.value = SettingsSnackbar(
                    message = "음성 합성(TTS) 엔진을 사용할 수 없습니다.",
                    openTtsSettings = true
                )
            }
            else -> Unit
        }
    }

    fun updateReminder(enabled: Boolean, hour: Int, minute: Int) {
        viewModelScope.launch {
            prefsRepo.setReminder(enabled, hour, minute)
            if (enabled) {
                reminderScheduler.scheduleDaily(hour, minute)
                snackbarEvent.value = SettingsSnackbar(String.format("매일 %02d:%02d 복습 알림을 설정했습니다.", hour, minute))
            } else {
                reminderScheduler.cancel()
                snackbarEvent.value = SettingsSnackbar("일일 복습 알림을 해제했습니다.")
            }
        }
    }

    fun exportBackupToUri(uri: Uri) {
        if (isBackupBusy.value || isCheckingDbUpdate.value) return
        viewModelScope.launch {
            isBackupBusy.value = true
            try {
                val json = backupManager.exportToJson()
                withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                    val stream = runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
                        ?: context.contentResolver.openOutputStream(uri)
                        ?: error("출력 스트림을 열 수 없습니다.")
                    stream.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                }
                snackbarEvent.value = SettingsSnackbar("학습 데이터 백업 파일을 저장했습니다.")
            } catch (e: CancellationException) {
                throw e
            } catch (err: Exception) {
                snackbarEvent.value = SettingsSnackbar("백업 실패: ${err.message}")
            } finally {
                isBackupBusy.value = false
            }
        }
    }

    fun importBackupFromUri(uri: Uri, overwriteExisting: Boolean) {
        if (isBackupBusy.value || isCheckingDbUpdate.value) return
        viewModelScope.launch {
            isBackupBusy.value = true
            try {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0L
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            total += read
                            if (total > MAX_BACKUP_FILE_BYTES) {
                                error("백업 파일 크기가 허용 한도(10MB)를 초과했습니다.")
                            }
                            out.write(buf, 0, read)
                        }
                        out.toString(Charsets.UTF_8.name())
                    } ?: error("파일을 읽을 수 없습니다.")
                }
                val summary = backupManager.importFromJson(raw, overwriteExisting)
                snackbarEvent.value = SettingsSnackbar("복원 완료: 내 단어 ${summary.customWordsRestored}개, 학습기록 ${summary.studyStatesRestored}건, 단어장 ${summary.wordbooksRestored}개")
            } catch (e: CancellationException) {
                throw e
            } catch (err: Exception) {
                snackbarEvent.value = SettingsSnackbar("복원 실패: 올바른 코토바 백업 JSON 파일인지 확인해 주세요. (${err.message})")
            } finally {
                isBackupBusy.value = false
            }
        }
    }

    fun unhideWord(wordId: Long) {
        viewModelScope.launch { repository.unhideWord(wordId) }
    }

    fun unhideAllWords() {
        viewModelScope.launch {
            repository.unhideAllWords()
            snackbarEvent.value = SettingsSnackbar("숨긴 기본 단어를 모두 복원했습니다.")
        }
    }

    fun checkRemoteDbUpdate() {
        if (isCheckingDbUpdate.value || isBackupBusy.value) return
        viewModelScope.launch {
            isCheckingDbUpdate.value = true
            try {
                when (val result = syncManager.syncFromRemoteIfNeeded()) {
                    is RemoteSyncResult.Updated -> {
                        val r = result.syncResult
                        snackbarEvent.value = SettingsSnackbar("단어 DB v${r.version} 업데이트 완료 (추가 ${r.addedWords}, 수정 ${r.updatedWords})")
                    }
                    is RemoteSyncResult.AlreadyUpToDate -> {
                        snackbarEvent.value = SettingsSnackbar("이미 최신 단어 DB입니다. (v${result.currentVersion})")
                    }
                    is RemoteSyncResult.IncompatibleSchema -> {
                        snackbarEvent.value = SettingsSnackbar("새 단어 DB는 앱을 최신 버전으로 업데이트한 뒤 적용할 수 있습니다.")
                    }
                    is RemoteSyncResult.IntegrityMismatch -> {
                        snackbarEvent.value = SettingsSnackbar("다운로드한 DB 파일 검증에 실패했습니다. 잠시 후 다시 시도해 주세요.")
                    }
                    is RemoteSyncResult.NetworkError -> {
                        snackbarEvent.value = SettingsSnackbar("업데이트 서버에 연결할 수 없습니다. 네트워크 상태를 확인해 주세요.")
                    }
                }
            } finally {
                isCheckingDbUpdate.value = false
            }
        }
    }

    fun clearSnackbar() {
        snackbarEvent.value = null
    }

    companion object {
        private const val MAX_BACKUP_FILE_BYTES = 10L * 1024L * 1024L
    }
}
