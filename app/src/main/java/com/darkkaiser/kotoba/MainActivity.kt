package com.darkkaiser.kotoba

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.darkkaiser.kotoba.core.model.ThemeMode
import com.darkkaiser.kotoba.core.notification.ReviewReminderWorker
import com.darkkaiser.kotoba.data.preferences.UserPreferences
import com.darkkaiser.kotoba.data.preferences.UserPreferencesRepository
import com.darkkaiser.kotoba.data.repository.KotobaRepository
import com.darkkaiser.kotoba.ui.KotobaApp
import com.darkkaiser.kotoba.ui.theme.KotobaTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var preferencesRepository: UserPreferencesRepository

    @Inject
    lateinit var kotobaRepository: KotobaRepository

    private var pendingOpenSrsDue by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        pendingOpenSrsDue = savedInstanceState?.getBoolean(KEY_PENDING_OPEN_SRS_DUE, false) ?: false
        handleReminderIntent(intent)
        enableEdgeToEdge()

        setContent {
            val prefs by preferencesRepository.preferencesFlow.collectAsStateWithLifecycle(initialValue = UserPreferences())
            val useDarkTheme = when (prefs.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            DisposableEffect(useDarkTheme) {
                val style = if (useDarkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }

            KotobaTheme(
                themeMode = prefs.themeMode,
                fontStyle = prefs.fontStyle
            ) {
                KotobaApp(
                    useDarkTheme = useDarkTheme,
                    pendingOpenSrsDue = pendingOpenSrsDue,
                    onConsumeOpenSrsDue = { pendingOpenSrsDue = false }
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_PENDING_OPEN_SRS_DUE, pendingOpenSrsDue)
    }

    override fun onResume() {
        super.onResume()
        kotobaRepository.refreshTodayDate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleReminderIntent(intent)
    }

    private fun handleReminderIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(ReviewReminderWorker.EXTRA_OPEN_SRS_DUE, false) == true) {
            // 구성 변경 시 중복 트리거 방지
            intent.removeExtra(ReviewReminderWorker.EXTRA_OPEN_SRS_DUE)
            pendingOpenSrsDue = true
        }
    }

    companion object {
        private const val KEY_PENDING_OPEN_SRS_DUE = "pending_open_srs_due"
    }
}
