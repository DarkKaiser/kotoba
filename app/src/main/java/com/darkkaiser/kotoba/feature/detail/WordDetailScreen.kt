package com.darkkaiser.kotoba.feature.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.darkkaiser.kotoba.core.furigana.FuriganaParser
import com.darkkaiser.kotoba.core.model.PartOfSpeech
import com.darkkaiser.kotoba.core.tts.JapaneseTtsManager
import com.darkkaiser.kotoba.ui.components.DiscardChangesDialog
import com.darkkaiser.kotoba.ui.components.EmptyStateView
import com.darkkaiser.kotoba.ui.components.FuriganaText
import com.darkkaiser.kotoba.ui.components.JlptBadge
import com.darkkaiser.kotoba.ui.components.SlowableTtsButton
import com.darkkaiser.kotoba.ui.components.SourceBadge
import com.darkkaiser.kotoba.ui.components.WordEditorDialog
import com.darkkaiser.kotoba.ui.components.WordbookPickerDialog
import com.darkkaiser.kotoba.ui.theme.LocalJapaneseFontFamily
import com.darkkaiser.kotoba.ui.theme.LocalKotobaColors
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WordDetailScreen(
    onBack: () -> Unit,
    onSearchHanja: (String) -> Unit = {},
    viewModel: WordDetailViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val jpFont = LocalJapaneseFontFamily.current
    val successColor = LocalKotobaColors.current.success
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val bodyScrollState = rememberScrollState()

    var showEditDialog by rememberSaveable { mutableStateOf(false) }
    var showWordbookDialog by rememberSaveable { mutableStateOf(false) }
    var showAddExampleDialog by rememberSaveable { mutableStateOf(false) }
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    var pendingDeleteExampleId by rememberSaveable { mutableStateOf<Long?>(null) }

    fun copyToClipboard(text: String, label: String) {
        clipboardManager.setText(AnnotatedString(text))
        coroutineScope.launch {
            snackbarHostState.showSnackbar("$label 복사되었습니다.")
        }
    }

    LaunchedEffect(state.deletedOrHidden) {
        if (state.deletedOrHidden) onBack()
    }

    LaunchedEffect(state.word?.id) {
        bodyScrollState.scrollTo(0)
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

    val word = state.word

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "단어 상세",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (state.sequencePosition >= 0 && state.sequenceTotal > 1) {
                            Text(
                                text = "${state.sequencePosition + 1} / ${state.sequenceTotal}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "뒤로")
                    }
                },
                actions = {
                    if (word != null) {
                        val isInWordbook = state.belongingWordbookIds.isNotEmpty()
                        IconButton(onClick = { showWordbookDialog = true }) {
                            Icon(
                                imageVector = if (isInWordbook) Icons.Filled.Bookmark else Icons.Outlined.BookmarkAdd,
                                contentDescription = "단어장",
                                tint = if (isInWordbook) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(onClick = { showEditDialog = true }) {
                            Icon(Icons.Outlined.Edit, contentDescription = "편집")
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(
                                imageVector = if (word.source == "USER") Icons.Outlined.DeleteOutline else Icons.Outlined.VisibilityOff,
                                contentDescription = if (word.source == "USER") "삭제" else "숨기기"
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (state.sequenceTotal > 1 && state.sequencePosition >= 0) {
                Surface(tonalElevation = 2.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = viewModel::movePrev,
                            enabled = state.canMovePrev,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("이전 단어")
                        }
                        FilledTonalButton(
                            onClick = viewModel::moveNext,
                            enabled = state.canMoveNext,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("다음 단어")
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        if (word == null) {
            if (!state.isLoaded) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
                    Spacer(Modifier.height(12.dp))
                    Text("단어 정보를 불러오는 중입니다...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                EmptyStateView(
                    title = "단어를 찾을 수 없습니다",
                    subtitle = "삭제되었거나 존재하지 않는 단어입니다.",
                    actionLabel = "돌아가기",
                    onAction = onBack,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                )
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(bodyScrollState)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. 메인 단어 카드
            ElevatedCard(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FlowRow(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            JlptBadge(word.jlptLevel)
                            SourceBadge(word.source)
                            PartOfSpeech.parseList(word.posCodes).forEach { pos ->
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        pos.labelKo,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            FilledTonalIconButton(onClick = { copyToClipboard(word.expression, "'${word.expression}' 표기가") }) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = "단어 복사", modifier = Modifier.size(20.dp))
                            }
                            SlowableTtsButton(
                                onSpeak = { viewModel.speakWord() },
                                onSpeakSlow = { viewModel.speakWord(slow = true) },
                                contentDescription = "발음 듣기",
                                tonal = true
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    val exprSize = when {
                        word.expression.length <= 6 -> 36f
                        word.expression.length <= 10 -> 30f
                        else -> 26f
                    }
                    Text(
                        text = word.expression,
                        fontSize = exprSize.sp,
                        lineHeight = (exprSize * 1.25f).sp,
                        fontFamily = jpFont,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (word.reading != word.expression) {
                        Text(
                            text = word.reading,
                            fontSize = 18.sp,
                            lineHeight = 24.sp,
                            fontFamily = jpFont,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = word.meaning,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    Spacer(Modifier.height(14.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = word.isTarget,
                            onClick = viewModel::toggleTarget,
                            label = { Text(if (word.isTarget) "암기대상 ✓" else "암기 비대상") }
                        )
                        FilterChip(
                            selected = word.isMemorized,
                            onClick = viewModel::toggleMemorized,
                            leadingIcon = if (word.isMemorized) {
                                { Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp), tint = successColor) }
                            } else null,
                            label = { Text(if (word.isMemorized) "암기완료 (${word.memorizedCount}회)" else "미암기 (${word.memorizedCount}회)") }
                        )
                    }

                    if (word.nextReviewAt > 0L) {
                        val fmtDate = remember(word.nextReviewAt) {
                            Instant.ofEpochMilli(word.nextReviewAt)
                                .atZone(ZoneId.systemDefault())
                                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "SRS 복습 예정: $fmtDate (간격 ${word.srsIntervalDays}일)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 2. 개인 메모 카드
            OutlinedCard(
                onClick = { showEditDialog = true },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("개인 암기 메모", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = word.personalMemo.ifBlank { "메모가 없습니다. 탭해서 나만의 암기 팁을 남겨보세요." },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (word.personalMemo.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    TextButton(onClick = { showEditDialog = true }) {
                        Text("편집")
                    }
                }
            }

            // 3. 한자 글자별 분해 풀이 카드 (탭 시 해당 한자 포함 단어 검색)
            if (state.hanjaList.isNotEmpty()) {
                Text("한자 분해 풀이", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    state.hanjaList.forEach { hanja ->
                        ElevatedCard(
                            onClick = { onSearchHanja(hanja.character) },
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(52.dp)
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            text = hanja.character,
                                            fontSize = 26.sp,
                                            fontFamily = jpFont,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(hanja.koreanMeaning.ifBlank { "-" }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        if (hanja.jlptLevel != "NONE") JlptBadge(hanja.jlptLevel)
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "음독: ${hanja.onReading.ifBlank { "-" }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "훈독: ${hanja.kunReading.ifBlank { "-" }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    Icons.Outlined.Search,
                                    contentDescription = "${hanja.character} 포함 단어 검색",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 4. 후리가나 예문 섹션
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    "예문 (${state.examples.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = state.prefs.showFuriganaInExamples,
                        onClick = viewModel::toggleFurigana,
                        label = { Text("후리가나") }
                    )
                    TextButton(onClick = { showAddExampleDialog = true }) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(2.dp))
                        Text("추가")
                    }
                }
            }

            if (state.examples.isEmpty()) {
                OutlinedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "등록된 예문이 없습니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                state.examples.forEach { ex ->
                    ElevatedCard(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 6.dp)) {
                            FuriganaText(
                                sentenceRuby = ex.sentenceRuby,
                                showFurigana = state.prefs.showFuriganaInExamples,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = ex.translation,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = {
                                        copyToClipboard(
                                            FuriganaParser.toPlainJapanese(ex.sentenceRuby),
                                            "예문이"
                                        )
                                    }
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "예문 복사", modifier = Modifier.size(18.dp))
                                }
                                SlowableTtsButton(
                                    onSpeak = { viewModel.speakExample(ex.sentenceRuby) },
                                    onSpeakSlow = { viewModel.speakExample(ex.sentenceRuby, slow = true) },
                                    contentDescription = "예문 듣기",
                                    tonal = false,
                                    iconSize = 18.dp,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (ex.source == "USER") {
                                    IconButton(
                                        onClick = { pendingDeleteExampleId = ex.id }
                                    ) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "예문 삭제", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    if (showEditDialog && word != null) {
        WordEditorDialog(
            editingWord = word,
            wordbooks = state.wordbooks,
            onDismiss = { showEditDialog = false },
            onSave = { payload ->
                viewModel.saveWordEdits(payload)
                showEditDialog = false
            }
        )
    }

    if (showWordbookDialog) {
        WordbookPickerDialog(
            wordbooks = state.wordbooks,
            selectedIds = state.belongingWordbookIds,
            onToggle = viewModel::toggleWordbook,
            onCreateWordbook = viewModel::createWordbookAndAdd,
            onDismiss = { showWordbookDialog = false }
        )
    }

    if (showAddExampleDialog) {
        var exJa by rememberSaveable { mutableStateOf("") }
        var exKo by rememberSaveable { mutableStateOf("") }
        var showDiscardConfirm by remember { mutableStateOf(false) }
        val hasChanges = exJa.isNotBlank() || exKo.isNotBlank()
        val requestDismiss = {
            if (hasChanges) showDiscardConfirm = true else showAddExampleDialog = false
        }
        AlertDialog(
            onDismissRequest = requestDismiss,
            properties = DialogProperties(dismissOnClickOutside = !hasChanges),
            title = { Text("나만의 예문 추가") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = exJa,
                        onValueChange = { exJa = it.replace('\n', ' ').replace('\r', ' ') },
                        label = { Text("일본어 예문 ({한자|가나} 지원)") },
                        placeholder = { Text("예: {図書館|としょかん}で{勉強|べんきょう}します。") },
                        maxLines = 3,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (exJa.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Text(
                                    text = "후리가나 미리보기",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(4.dp))
                                FuriganaText(
                                    sentenceRuby = exJa,
                                    showFurigana = true,
                                    baseFontSize = 15.sp,
                                    rubyFontSize = 10.sp
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = exKo,
                        onValueChange = { exKo = it.replace('\n', ' ').replace('\r', ' ') },
                        label = { Text("한국어 해석") },
                        placeholder = { Text("예: 도서관에서 공부합니다.") },
                        maxLines = 3,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (exJa.isNotBlank() && exKo.isNotBlank()) {
                                    viewModel.addUserExample(exJa, exKo)
                                    showAddExampleDialog = false
                                }
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (exJa.isNotBlank() xor exKo.isNotBlank()) {
                        Text(
                            text = "일본어 예문과 한국어 해석을 모두 입력해 주세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = exJa.isNotBlank() && exKo.isNotBlank(),
                    onClick = {
                        viewModel.addUserExample(exJa, exKo)
                        showAddExampleDialog = false
                    }
                ) { Text("추가") }
            },
            dismissButton = {
                TextButton(onClick = requestDismiss) { Text("취소") }
            }
        )
        if (showDiscardConfirm) {
            DiscardChangesDialog(
                onKeepEditing = { showDiscardConfirm = false },
                onDiscard = {
                    showDiscardConfirm = false
                    showAddExampleDialog = false
                }
            )
        }
    }

    pendingDeleteExampleId?.let { exId ->
        AlertDialog(
            onDismissRequest = { pendingDeleteExampleId = null },
            title = { Text("예문 삭제") },
            text = { Text("추가한 나만의 예문을 삭제할까요?") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDeleteExampleId = null
                    viewModel.deleteUserExample(exId)
                }) { Text("삭제", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteExampleId = null }) { Text("취소") }
            }
        )
    }

    if (showDeleteConfirm && word != null) {
        val isUser = word.source == "USER"
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(if (isUser) "내 단어 삭제" else "기본 단어 숨기기") },
            text = {
                Text(
                    if (isUser) "'${word.expression}' 단어를 완전히 삭제할까요?"
                    else "'${word.expression}' 단어를 학습 목록에서 숨길까요? 설정에서 언제든 다시 복원할 수 있습니다."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    viewModel.deleteOrHideWord()
                }) { Text(if (isUser) "삭제" else "숨기기") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("취소") }
            }
        )
    }
}
