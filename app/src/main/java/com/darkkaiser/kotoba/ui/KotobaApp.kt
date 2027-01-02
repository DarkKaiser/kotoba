package com.darkkaiser.kotoba.ui

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.darkkaiser.kotoba.R
import com.darkkaiser.kotoba.core.model.JlptLevel
import com.darkkaiser.kotoba.data.local.sync.MasterDbSyncManager
import com.darkkaiser.kotoba.data.local.sync.MasterSyncResult
import com.darkkaiser.kotoba.data.local.sync.RemoteSyncResult
import com.darkkaiser.kotoba.feature.detail.WordDetailScreen
import com.darkkaiser.kotoba.feature.quiz.QuizScreen
import com.darkkaiser.kotoba.feature.settings.SettingsScreen
import com.darkkaiser.kotoba.feature.stats.StatsScreen
import com.darkkaiser.kotoba.feature.study.StudyScreen
import com.darkkaiser.kotoba.feature.vocabulary.VocabularyScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AppBootstrapState(
    val isReady: Boolean = false,
    val statusMessage: String = "일본어 단어장을 준비하고 있습니다...",
    val subMessage: String = "",
    val errorMessage: String? = null,
    val updateNotice: MasterSyncResult? = null
)

@HiltViewModel
class AppBootstrapViewModel @Inject constructor(
    private val syncManager: MasterDbSyncManager
) : ViewModel() {

    private val _state = MutableStateFlow(AppBootstrapState())
    val state: StateFlow<AppBootstrapState> = _state
    private var syncJob: Job? = null

    init {
        runSync()
    }

    fun runSync() {
        if (syncJob?.isActive == true) return
        syncJob = viewModelScope.launch {
            _state.value = AppBootstrapState(
                isReady = false,
                statusMessage = "일본어 단어장을 준비하고 있습니다...",
                subMessage = ""
            )

            val localResult = try {
                syncManager.syncIfNeeded()
            } catch (e: CancellationException) {
                throw e
            } catch (err: Exception) {
                _state.value = AppBootstrapState(
                    isReady = false,
                    errorMessage = err.message ?: "단어 DB 초기화 오류"
                )
                return@launch
            }

            var notice: MasterSyncResult? = if (
                localResult.synced &&
                !localResult.isInitialLoad &&
                (localResult.addedWords > 0 || localResult.updatedWords > 0)
            ) {
                localResult
            } else {
                null
            }

            // 하이브리드 스플래시: 온라인일 때만 짧은 타임아웃(2초)으로 원격 최신 DB 확인
            // 오프라인이거나 최신 버전/타임아웃이면 즉시 메인 화면으로 진입
            if (syncManager.isNetworkAvailable()) {
                _state.value = _state.value.copy(
                    statusMessage = "최신 단어장 확인 중...",
                    subMessage = ""
                )
                val remoteResult = try {
                    syncManager.syncFromRemoteIfNeeded(
                        metaTimeoutMs = MasterDbSyncManager.STARTUP_META_TIMEOUT_MS,
                        onDownloadStart = { meta ->
                            _state.value = _state.value.copy(
                                statusMessage = "최신 단어장 업데이트 중... (v${meta.version})",
                                subMessage = "잠시만 기다려 주세요."
                            )
                        }
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }

                if (remoteResult is RemoteSyncResult.Updated) {
                    val r = remoteResult.syncResult
                    if (r.addedWords > 0 || r.updatedWords > 0 || r.deactivatedWords > 0) {
                        notice = r
                    }
                }
            }

            _state.value = AppBootstrapState(isReady = true, updateNotice = notice)
        }
    }

    fun dismissUpdateNotice() {
        _state.value = _state.value.copy(updateNotice = null)
    }
}

private enum class MainTab(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    STUDY("study", "암기", Icons.Outlined.Style),
    VOCABULARY("vocabulary", "단어장", Icons.AutoMirrored.Outlined.MenuBook),
    QUIZ("quiz", "퀴즈", Icons.Outlined.Quiz),
    STATS("stats", "통계", Icons.Outlined.BarChart)
}

@Composable
fun KotobaApp(
    useDarkTheme: Boolean = false,
    openSrsDueSignal: Int = 0,
    bootstrapViewModel: AppBootstrapViewModel = hiltViewModel()
) {
    val bootState by bootstrapViewModel.state.collectAsStateWithLifecycle()

    if (!bootState.isReady) {
        KotobaSplashScreen(
            state = bootState,
            restoreDarkIcons = !useDarkTheme,
            onRetry = bootstrapViewModel::runSync
        )
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    var isQuizPlaying by remember { mutableStateOf(false) }
    val showBottomBar = MainTab.entries.any { it.route == currentRoute } &&
        !(currentRoute == MainTab.QUIZ.route && isQuizPlaying)
    var openSrsDueRequest by remember { mutableStateOf(false) }
    var lastHandledSrsSignal by rememberSaveable { mutableIntStateOf(0) }
    var openWordbookRequest by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var openQuizWordbookRequest by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var openJlptLevelRequest by remember { mutableStateOf<JlptLevel?>(null) }
    var openSearchQueryRequest by remember { mutableStateOf<String?>(null) }

    val navigateToDetail: (Long) -> Unit = { wordId ->
        navController.navigate("detail/$wordId") {
            launchSingleTop = true
        }
    }
    val navigateToSettings: () -> Unit = {
        navController.navigate("settings") {
            launchSingleTop = true
        }
    }
    val navigateToTab: (MainTab) -> Unit = { tab ->
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(openSrsDueSignal) {
        if (openSrsDueSignal > lastHandledSrsSignal) {
            lastHandledSrsSignal = openSrsDueSignal
            openSrsDueRequest = true
            navigateToTab(MainTab.STUDY)
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    MainTab.entries.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navigateToTab(tab) },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        val bottomPadding = innerPadding.calculateBottomPadding()
        NavHost(
            navController = navController,
            startDestination = MainTab.STUDY.route,
            modifier = Modifier
                .padding(bottom = bottomPadding)
                .consumeWindowInsets(PaddingValues(bottom = bottomPadding))
        ) {
            composable(MainTab.STUDY.route) {
                StudyScreen(
                    onOpenDetail = navigateToDetail,
                    onOpenSettings = navigateToSettings,
                    openSrsDue = openSrsDueRequest,
                    onConsumeOpenSrsDue = { openSrsDueRequest = false },
                    openWordbook = openWordbookRequest,
                    onConsumeOpenWordbook = { openWordbookRequest = null },
                    openJlptLevel = openJlptLevelRequest,
                    onConsumeOpenJlptLevel = { openJlptLevelRequest = null }
                )
            }
            composable(MainTab.VOCABULARY.route) {
                VocabularyScreen(
                    onOpenDetail = navigateToDetail,
                    onStartWordbookStudy = { id, name ->
                        openWordbookRequest = id to name
                        navigateToTab(MainTab.STUDY)
                    },
                    onStartWordbookQuiz = { id, name ->
                        openQuizWordbookRequest = id to name
                        navigateToTab(MainTab.QUIZ)
                    },
                    openSearchQuery = openSearchQueryRequest,
                    onConsumeOpenSearchQuery = { openSearchQueryRequest = null }
                )
            }
            composable(MainTab.QUIZ.route) {
                QuizScreen(
                    onOpenDetail = navigateToDetail,
                    onPlayingChanged = { isQuizPlaying = it },
                    openWordbook = openQuizWordbookRequest,
                    onConsumeOpenWordbook = { openQuizWordbookRequest = null }
                )
            }
            composable(MainTab.STATS.route) {
                StatsScreen(
                    onOpenSettings = navigateToSettings,
                    onStartSrsReview = {
                        openSrsDueRequest = true
                        navigateToTab(MainTab.STUDY)
                    },
                    onStartJlptStudy = { level ->
                        openJlptLevelRequest = level
                        navigateToTab(MainTab.STUDY)
                    }
                )
            }
            composable(
                route = "detail/{wordId}",
                arguments = listOf(navArgument("wordId") { type = NavType.LongType })
            ) { entry ->
                WordDetailScreen(
                    onBack = {
                        if (entry.lifecycle.currentState == Lifecycle.State.RESUMED &&
                            navController.currentBackStackEntry?.id == entry.id
                        ) {
                            navController.popBackStack()
                        }
                    },
                    onSearchHanja = { hanjaChar ->
                        openSearchQueryRequest = hanjaChar
                        // detail/{wordId}가 백스택에 남아 저장/복원되지 않도록 먼저 제거
                        if (navController.currentBackStackEntry?.id == entry.id) {
                            navController.popBackStack()
                        }
                        navigateToTab(MainTab.VOCABULARY)
                    }
                )
            }
            composable("settings") { entry ->
                SettingsScreen(
                    onBack = {
                        if (entry.lifecycle.currentState == Lifecycle.State.RESUMED &&
                            navController.currentBackStackEntry?.id == entry.id
                        ) {
                            navController.popBackStack()
                        }
                    }
                )
            }
        }
    }

    bootState.updateNotice?.let { notice ->
        AlertDialog(
            onDismissRequest = bootstrapViewModel::dismissUpdateNotice,
            title = { Text("단어 DB 업데이트 완료 (v${notice.version})") },
            text = {
                Text(
                    "신규 단어 ${notice.addedWords}개 추가, ${notice.updatedWords}개 갱신되었습니다.\n" +
                        "내가 등록한 단어와 암기 기록은 그대로 보존되었습니다."
                )
            },
            confirmButton = {
                TextButton(onClick = bootstrapViewModel::dismissUpdateNotice) { Text("확인") }
            }
        )
    }
}

@Composable
private fun KotobaSplashScreen(
    state: AppBootstrapState,
    restoreDarkIcons: Boolean,
    onRetry: () -> Unit
) {
    val activity = LocalContext.current as? ComponentActivity
    DisposableEffect(activity, restoreDarkIcons) {
        val darkStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        activity?.enableEdgeToEdge(statusBarStyle = darkStyle, navigationBarStyle = darkStyle)
        onDispose {
            val restoreStyle = if (restoreDarkIcons) {
                SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            }
            activity?.enableEdgeToEdge(statusBarStyle = restoreStyle, navigationBarStyle = restoreStyle)
        }
    }
    val backgroundBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF2B4C7E),
            Color(0xFF1B3358)
        )
    )
    val warmWhite = Color(0xFFFAF8F5)
    val softIce = Color(0xFFD9E6FA)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundBrush)
            .navigationBarsPadding()
            .padding(horizontal = 32.dp)
    ) {
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_launcher_foreground),
                contentDescription = "코토바 앱 아이콘",
                modifier = Modifier
                    .size(112.dp)
                    .shadow(elevation = 12.dp, shape = RoundedCornerShape(28.dp))
                    .clip(RoundedCornerShape(28.dp))
            )
            Spacer(Modifier.height(20.dp))
            Text(
                text = "일본어 단어 암기",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = warmWhite
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "코토바 · Kotoba",
                style = MaterialTheme.typography.bodyMedium,
                color = softIce
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (state.errorMessage == null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = warmWhite
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = state.statusMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = warmWhite
                    )
                }
                if (state.subMessage.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = state.subMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = softIce
                    )
                }
            } else {
                Text(
                    text = "DB 초기화 실패",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = warmWhite
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = state.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = softIce
                )
                Spacer(Modifier.height(14.dp))
                FilledTonalButton(
                    onClick = onRetry,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = warmWhite,
                        contentColor = Color(0xFF1B3358)
                    )
                ) {
                    Text("다시 시도", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
