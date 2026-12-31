package com.darkkaiser.kotoba

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.darkkaiser.kotoba.data.preferences.UserPreferences
import com.darkkaiser.kotoba.data.preferences.UserPreferencesRepository
import com.darkkaiser.kotoba.ui.KotobaApp
import com.darkkaiser.kotoba.ui.theme.KotobaTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var preferencesRepository: UserPreferencesRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val prefs by preferencesRepository.preferencesFlow.collectAsState(initial = UserPreferences())
            KotobaTheme(
                themeMode = prefs.themeMode,
                fontStyle = prefs.fontStyle
            ) {
                KotobaApp()
            }
        }
    }
}
