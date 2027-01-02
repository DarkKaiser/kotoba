package com.darkkaiser.kotoba.feature.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.darkkaiser.kotoba.BuildConfig
import com.darkkaiser.kotoba.R
import com.darkkaiser.kotoba.core.model.FontStyle
import com.darkkaiser.kotoba.core.model.MemorizeOrder
import com.darkkaiser.kotoba.core.model.MemorizeTarget
import com.darkkaiser.kotoba.core.model.ThemeMode
import com.darkkaiser.kotoba.core.tts.JapaneseTtsManager
import com.darkkaiser.kotoba.ui.theme.LocalJapaneseFontFamily
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val jpFont = LocalJapaneseFontFamily.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingOverwriteUri by remember { mutableStateOf<Uri?>(null) }
    var showHiddenDialog by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }
    var showTimePickerDialog by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.exportBackupToUri(uri)
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingImportUri = uri
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.updateReminder(true, state.prefs.reminderHour, state.prefs.reminderMinute)
        } else {
            coroutineScope.launch {
                val result = snackbarHostState.showSnackbar(
                    message = "알림 권한이 필요합니다. 앱 설정에서 허용해 주세요.",
                    actionLabel = "설정 열기"
                )
                if (result == SnackbarResult.ActionPerformed) {
                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    }
                    runCatching { context.startActivity(intent) }
                }
            }
        }
    }

    LaunchedEffect(state.snackbarEvent) {
        state.snackbarEvent?.let { event ->
            val result = snackbarHostState.showSnackbar(
                message = event.message,
                actionLabel = if (event.openTtsSettings) "설정 열기" else null,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed && event.openTtsSettings) {
                JapaneseTtsManager.openTtsInstallOrSettings(context)
            }
            viewModel.clearSnackbar()
        }
    }

    val isDataTaskBusy = state.isBackupBusy || state.isCheckingDbUpdate
    BackHandler(enabled = isDataTaskBusy) {}

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("환경설정", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !isDataTaskBusy) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "뒤로")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. 암기 설정
            SettingsSectionCard(title = "단어 암기 설정") {
                Text("암기 표시 문자", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MemorizeTarget.entries.forEach { t ->
                        FilterChip(
                            selected = state.prefs.memorizeTarget == t,
                            onClick = { viewModel.setMemorizeTarget(t) },
                            label = { Text(t.label) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text("기본 암기 순서", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MemorizeOrder.entries.forEach { o ->
                        FilterChip(
                            selected = state.prefs.memorizeOrder == o,
                            onClick = { viewModel.setMemorizeOrder(o) },
                            label = { Text(o.label) }
                        )
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SwitchSettingRow("뜻 상시 보이기", "카드를 탭하지 않아도 뜻을 바로 표시합니다.", state.prefs.showMeaningByDefault, viewModel::setShowMeaning)
                SwitchSettingRow("SRS 4단계 평가 버튼 사용", "망각 곡선 간격 반복(다시/어려움/알아요/완벽해요) 버튼을 표시합니다.", state.prefs.useSrsButtons, viewModel::setUseSrsButtons)
                SwitchSettingRow("예문 후리가나 표시", "예문의 한자 위에 히라가나 읽기를 표시합니다.", state.prefs.showFuriganaInExamples, viewModel::setShowFurigana)
                SwitchSettingRow("카드 전환 페이드 효과", "다음 단어로 넘어갈 때 부드러운 전환 효과를 적용합니다.", state.prefs.enableFadeAnimation, viewModel::setFadeAnimation)
                SwitchSettingRow("전환 시 진동 피드백", "이전/다음 전환 및 암기완료 시 가벼운 진동을 울립니다.", state.prefs.enableVibration, viewModel::setVibration)

                Spacer(Modifier.height(6.dp))
                var sliderDailyGoal by remember(state.prefs.dailyGoal) { mutableIntStateOf(state.prefs.dailyGoal) }
                Text("일일 학습 목표: ${sliderDailyGoal}단어", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = sliderDailyGoal.toFloat(),
                    onValueChange = { sliderDailyGoal = ((it.toInt() + 2) / 5) * 5 },
                    onValueChangeFinished = { viewModel.setDailyGoal(sliderDailyGoal) },
                    valueRange = 10f..100f,
                    steps = 17
                )
            }

            // 2. 발음(TTS) 설정
            SettingsSectionCard(title = "일본어 발음 (TTS)") {
                SwitchSettingRow("단어 전환 시 자동 발음 재생", "카드가 바뀔 때 일본어 발음을 자동으로 들려줍니다.", state.prefs.autoPlayTts, viewModel::setAutoPlayTts)
                Spacer(Modifier.height(6.dp))
                var sliderTtsSpeed by remember(state.prefs.ttsSpeed) { mutableFloatStateOf(state.prefs.ttsSpeed) }
                Text(String.format("재생 속도: %.1fx", sliderTtsSpeed), style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = sliderTtsSpeed,
                    onValueChange = { sliderTtsSpeed = it },
                    onValueChangeFinished = { viewModel.setTtsSpeed(sliderTtsSpeed) },
                    valueRange = 0.6f..1.4f
                )
                FilledTonalButton(onClick = viewModel::testTts) {
                    Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("일본어 음성 테스트")
                }
                Text(
                    text = "팁: 단어·예문의 발음 버튼을 길게 누르면 느린 속도(0.65배)로 들을 수 있습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 3. 화면 및 글꼴
            SettingsSectionCard(title = "화면 · 글꼴") {
                Text("화면 테마", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { m ->
                        FilterChip(
                            selected = state.prefs.themeMode == m,
                            onClick = { viewModel.setThemeMode(m) },
                            label = { Text(m.label) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("일본어 글꼴", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FontStyle.entries.forEach { f ->
                        FilterChip(
                            selected = state.prefs.fontStyle == f,
                            onClick = { viewModel.setFontStyle(f) },
                            label = { Text(f.label) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                var sliderFontScale by remember(state.prefs.cardFontScale) { mutableFloatStateOf(state.prefs.cardFontScale) }
                Text(String.format("플래시카드 글자 크기: %.0f%%", sliderFontScale * 100), style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = sliderFontScale,
                    onValueChange = { sliderFontScale = it },
                    onValueChangeFinished = { viewModel.setCardFontScale(sliderFontScale) },
                    valueRange = 0.8f..1.3f
                )
                Spacer(Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp, horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "미리보기",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "図書館",
                            fontSize = (32f * sliderFontScale).sp,
                            fontFamily = jpFont,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "としょかん · 도서관",
                            fontSize = (15f * sliderFontScale).sp,
                            fontFamily = jpFont,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // 4. SRS 일일 복습 알림
            SettingsSectionCard(title = "SRS 일일 복습 알림") {
                SwitchSettingRow(
                    title = "매일 복습 리마인더 받기",
                    subtitle = String.format("매일 %02d:%02d에 복습 예정 단어가 있으면 알려드립니다.", state.prefs.reminderHour, state.prefs.reminderMinute),
                    checked = state.prefs.reminderEnabled,
                    onCheckedChange = { enable ->
                        if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.updateReminder(enable, state.prefs.reminderHour, state.prefs.reminderMinute)
                        }
                    }
                )
                if (state.prefs.reminderEnabled) {
                    Spacer(Modifier.height(6.dp))
                    Text("알림 시각 선택", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val presets = listOf(8 to 0, 12 to 30, 19 to 0, 21 to 0, 22 to 30)
                        val isCustomTime = presets.none { (h, m) ->
                            state.prefs.reminderHour == h && state.prefs.reminderMinute == m
                        }
                        presets.forEach { (h, m) ->
                            FilterChip(
                                selected = state.prefs.reminderHour == h && state.prefs.reminderMinute == m,
                                onClick = { viewModel.updateReminder(true, h, m) },
                                label = { Text(String.format("%02d:%02d", h, m)) }
                            )
                        }
                        FilterChip(
                            selected = isCustomTime,
                            onClick = { showTimePickerDialog = true },
                            label = {
                                Text(
                                    if (isCustomTime) {
                                        String.format("직접 (%02d:%02d)", state.prefs.reminderHour, state.prefs.reminderMinute)
                                    } else {
                                        "직접 선택"
                                    }
                                )
                            }
                        )
                    }
                }
            }

            // 5. 로컬 데이터 백업 · 복원 · 숨김 단어
            SettingsSectionCard(title = "데이터 백업 · 관리") {
                Text(
                    "내 등록 단어, 암기 기록(SRS), 개인 메모, 나만의 단어장을 JSON 파일로 백업하거나 복원합니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = {
                            val stamp = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
                            exportLauncher.launch("kotoba_backup_$stamp.json")
                        },
                        enabled = !isDataTaskBusy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (state.isBackupBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("JSON 백업", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                        enabled = !isDataTaskBusy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (state.isBackupBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("JSON 복원", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { showHiddenDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("숨긴 기본 단어 관리 (${state.hiddenWords.size}개)")
                }
            }

            // 6. 앱 및 마스터 DB 정보
            SettingsSectionCard(title = "앱 · 데이터 정보") {
                Text("앱 버전: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "마스터 단어 DB: v${state.prefs.appliedMasterVersion} (${state.activeMasterWordCount}단어 · 한자 ${state.hanjaCount}자)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                FilledTonalButton(
                    onClick = viewModel::checkRemoteDbUpdate,
                    enabled = !isDataTaskBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (state.isCheckingDbUpdate) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("단어 DB 업데이트 확인 중...")
                    } else {
                        Icon(Icons.Outlined.Sync, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("단어 DB 업데이트 확인")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showLicenseDialog = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("데이터 라이선스", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = {
                            val email = context.getString(R.string.developer_email)
                            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")).apply {
                                putExtra(Intent.EXTRA_SUBJECT, "[코토바] 문의 및 의견")
                            }
                            val launched = runCatching { context.startActivity(intent) }.isSuccess
                            if (!launched) {
                                clipboardManager.setText(AnnotatedString(email))
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar("메일 앱을 열 수 없어 이메일($email)을 복사했습니다.")
                                }
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("개발자 문의", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    pendingImportUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImportUri = null },
            title = { Text("백업 복원 방식 선택") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "선택한 JSON 백업을 어떻게 복원할까요?"
                    )
                    Button(
                        onClick = {
                            pendingImportUri = null
                            viewModel.importBackupFromUri(uri, overwriteExisting = false)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("병합 복원 (기존 기록 유지)")
                    }
                    OutlinedButton(
                        onClick = {
                            pendingImportUri = null
                            pendingOverwriteUri = uri
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("덮어쓰기 (기존 데이터 초기화)")
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { pendingImportUri = null }) { Text("취소") }
            }
        )
    }

    pendingOverwriteUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingOverwriteUri = null },
            title = { Text("기존 데이터 덮어쓰기 확인") },
            text = {
                Text(
                    "현재 기기에 저장된 내 단어, 암기 기록(SRS), 개인 메모, 나만의 단어장이 모두 삭제되고 백업 파일로 교체됩니다.\n계속할까요?"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingOverwriteUri = null
                    viewModel.importBackupFromUri(uri, overwriteExisting = true)
                }) {
                    Text("덮어쓰기", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingOverwriteUri = null }) { Text("취소") }
            }
        )
    }

    if (showTimePickerDialog) {
        val timePickerState = rememberTimePickerState(
            initialHour = state.prefs.reminderHour,
            initialMinute = state.prefs.reminderMinute,
            is24Hour = true
        )
        var useKeyboardInput by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showTimePickerDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 560.dp),
            title = { Text("알림 시각 직접 선택") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (useKeyboardInput) {
                        TimeInput(state = timePickerState)
                    } else {
                        TimePicker(state = timePickerState)
                    }
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        onClick = { useKeyboardInput = !useKeyboardInput },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text(if (useKeyboardInput) "시계로 입력" else "키보드로 직접 입력")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showTimePickerDialog = false
                    viewModel.updateReminder(true, timePickerState.hour, timePickerState.minute)
                }) { Text("설정") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePickerDialog = false }) { Text("취소") }
            }
        )
    }

    if (showHiddenDialog) {
        AlertDialog(
            onDismissRequest = { showHiddenDialog = false },
            title = { Text("숨긴 기본 단어 (${state.hiddenWords.size}개)") },
            text = {
                if (state.hiddenWords.isEmpty()) {
                    Text("숨긴 기본 단어가 없습니다.")
                } else {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        state.hiddenWords.forEach { w ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { viewModel.unhideWord(w.id) }
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${w.expression} (${w.reading}) - ${w.meaning}",
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(12.dp))
                                Text("복원", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (state.hiddenWords.isNotEmpty()) {
                    TextButton(onClick = {
                        viewModel.unhideAllWords()
                        showHiddenDialog = false
                    }) { Text("모두 복원") }
                }
            },
            dismissButton = {
                TextButton(onClick = { showHiddenDialog = false }) { Text("닫기") }
            }
        )
    }

    if (showLicenseDialog) {
        AlertDialog(
            onDismissRequest = { showLicenseDialog = false },
            title = { Text("사전 데이터 및 오픈소스 라이선스") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "1. JLPT 한자 사전 데이터 (orme-jp/jlpt-kanji)\n" +
                            "- 원천: KANJIDIC2 & JMdict (EDRDG), Jonathan Waller's JLPT Lists (tanos.co.uk)\n" +
                            "- 라이선스: CC BY-SA 4.0",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "2. JLPT 어휘 목록 (jamsinclair/open-anki-jlpt-decks)\n" +
                            "- 원천: Jonathan Waller's JLPT Vocabulary Lists (tanos.co.uk)\n" +
                            "- 라이선스: MIT / CC BY",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "3. 한국어 뜻 · 품사 · 후리가나 예문\n" +
                            "- Kotoba 프로젝트 자체 정제 및 작성 데이터",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicenseDialog = false }) { Text("확인") }
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(2.dp))
            content()
        }
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
