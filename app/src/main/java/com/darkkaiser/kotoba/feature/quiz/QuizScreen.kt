package com.darkkaiser.kotoba.feature.quiz

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.darkkaiser.kotoba.core.model.JlptLevel
import com.darkkaiser.kotoba.core.model.QuizType
import com.darkkaiser.kotoba.core.tts.JapaneseTtsManager
import com.darkkaiser.kotoba.ui.components.JlptBadge
import com.darkkaiser.kotoba.ui.components.SlowableTtsButton
import com.darkkaiser.kotoba.ui.components.WordbookPickerDialog
import com.darkkaiser.kotoba.ui.theme.LocalJapaneseFontFamily
import com.darkkaiser.kotoba.ui.theme.LocalKotobaColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuizScreen(
    onOpenDetail: (Long) -> Unit,
    onPlayingChanged: (Boolean) -> Unit = {},
    openWordbook: Pair<Long, String>? = null,
    onConsumeOpenWordbook: () -> Unit = {},
    viewModel: QuizViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }
    val jpFont = LocalJapaneseFontFamily.current
    val extendedColors = LocalKotobaColors.current
    val successColor = extendedColors.success
    val errorColor = extendedColors.error
    var showExitConfirmDialog by remember { mutableStateOf(false) }
    var showWordbookDialog by remember { mutableStateOf(false) }
    var showWrongWordbookDialog by remember { mutableStateOf(false) }

    LaunchedEffect(openWordbook) {
        if (openWordbook != null) {
            viewModel.backToSetup()
            viewModel.selectScope(QuizScope.Wordbook(openWordbook.first, openWordbook.second))
            onConsumeOpenWordbook()
        }
    }

    LaunchedEffect(state.phase) {
        onPlayingChanged(state.phase == QuizPhase.PLAYING)
    }
    DisposableEffect(Unit) {
        onDispose { onPlayingChanged(false) }
    }

    BackHandler(enabled = state.phase == QuizPhase.PLAYING) {
        viewModel.cancelAutoAdvance()
        showExitConfirmDialog = true
    }
    BackHandler(enabled = state.phase == QuizPhase.RESULT) {
        viewModel.backToSetup()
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

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            when (state.phase) {
                QuizPhase.SETUP -> {
                    val effectiveCount = state.availableWordCount.coerceAtMost(state.questionCount)
                    val infoText = when {
                        state.totalVisibleWordCount < 4 -> "퀴즈를 시작하려면 최소 4개 이상의 단어가 필요합니다."
                        state.availableWordCount == 0 -> "선택한 범위에 출제할 단어가 없습니다."
                        else -> "선택 범위 단어: ${state.availableWordCount}개 (실제 출제: ${effectiveCount}문제)"
                    }
                    Surface(tonalElevation = 2.dp) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = infoText,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.canStartQuiz) MaterialTheme.colorScheme.onSurfaceVariant else errorColor,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { viewModel.startQuiz() },
                                enabled = state.canStartQuiz,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                            ) {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("퀴즈 시작하기", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                QuizPhase.PLAYING -> {
                    if (state.currentQuestion != null) {
                        val answered = state.selectedOptionIndex != null
                        Surface(tonalElevation = 2.dp) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                                    .height(52.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (answered) {
                                    Button(
                                        onClick = viewModel::nextQuestion,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        Text(
                                            if (state.currentIndex + 1 >= state.questions.size) "결과 보기" else "다음 문제",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "알맞은 보기를 선택해 주세요",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                QuizPhase.RESULT -> {
                    Surface(tonalElevation = 2.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = viewModel::backToSetup,
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                            ) {
                                Text(
                                    "새 퀴즈 설정",
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = { viewModel.startQuiz() },
                                enabled = state.canStartQuiz,
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier
                                    .weight(1.25f)
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "다시 풀기",
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (state.phase == QuizPhase.RESULT) {
                        IconButton(onClick = viewModel::backToSetup) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "퀴즈 설정으로 돌아가기")
                        }
                    }
                },
                title = {
                    Column {
                        Text(
                            when (state.phase) {
                                QuizPhase.SETUP -> "단어 퀴즈"
                                QuizPhase.PLAYING -> "퀴즈 (${state.currentIndex + 1} / ${state.questions.size})"
                                QuizPhase.RESULT -> "퀴즈 결과"
                            },
                            fontWeight = FontWeight.Bold
                        )
                        if (state.phase == QuizPhase.PLAYING) {
                            Text(
                                text = "정답 ${state.correctCount} · 오답 ${state.wrongWords.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    if (state.phase == QuizPhase.PLAYING) {
                        IconButton(onClick = {
                            viewModel.cancelAutoAdvance()
                            showExitConfirmDialog = true
                        }) {
                            Icon(Icons.Outlined.Close, contentDescription = "종료")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        when (state.phase) {
            QuizPhase.SETUP -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        Text("출제 범위", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = state.selectedScope == QuizScope.AllTargets,
                                onClick = { viewModel.selectScope(QuizScope.AllTargets) },
                                label = { Text("전체 암기대상") }
                            )
                            FilterChip(
                                selected = state.selectedScope == QuizScope.SrsDue,
                                onClick = { viewModel.selectScope(QuizScope.SrsDue) },
                                label = { Text("오늘 복습 (${state.dueReviewCount})") }
                            )
                            FilterChip(
                                selected = state.selectedScope == QuizScope.Unmemorized,
                                onClick = { viewModel.selectScope(QuizScope.Unmemorized) },
                                label = { Text("미암기 단어") }
                            )
                            JlptLevel.graded.forEach { lv ->
                                FilterChip(
                                    selected = state.selectedScope == QuizScope.Jlpt(lv),
                                    onClick = { viewModel.selectScope(QuizScope.Jlpt(lv)) },
                                    label = { Text("JLPT ${lv.label}") }
                                )
                            }
                            state.wordbooks.forEach { wb ->
                                FilterChip(
                                    selected = (state.selectedScope as? QuizScope.Wordbook)?.id == wb.id,
                                    onClick = { viewModel.selectScope(QuizScope.Wordbook(wb.id, wb.name)) },
                                    label = { Text("${wb.name} (${wb.wordCount})") }
                                )
                            }
                        }

                        Text("퀴즈 유형", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            QuizType.entries.forEach { type ->
                                val selected = state.selectedType == type
                                OutlinedCard(
                                    onClick = { viewModel.selectType(type) },
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    colors = CardDefaults.outlinedCardColors(
                                        containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                        else MaterialTheme.colorScheme.surfaceContainerHigh
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Text(type.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text(type.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }

                        Text("문항 수", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(10, 20, 30, 50).forEach { cnt ->
                                FilterChip(
                                    selected = state.questionCount == cnt,
                                    onClick = { viewModel.selectCount(cnt) },
                                    label = { Text("${cnt}문제") }
                                )
                            }
                        }

                        Text("풀이 옵션", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilterChip(
                                selected = state.autoAdvanceOnCorrect,
                                onClick = { viewModel.setAutoAdvanceOnCorrect(!state.autoAdvanceOnCorrect) },
                                label = { Text("정답 시 자동 넘김") }
                            )
                            Text(
                                text = "정답을 맞히면 잠시 후 자동으로 다음 문제로 이동합니다. 오답은 직접 확인 후 넘어갑니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            QuizPhase.PLAYING -> {
                val q = state.currentQuestion ?: return@Scaffold
                val answered = state.selectedOptionIndex != null
                val playingScrollState = rememberScrollState()

                LaunchedEffect(state.currentIndex) {
                    playingScrollState.scrollTo(0)
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(playingScrollState),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        LinearProgressIndicator(
                            progress = { (state.currentIndex + 1).toFloat() / state.questions.size.coerceAtLeast(1) },
                            modifier = Modifier.fillMaxWidth()
                        )

                        ElevatedCard(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 176.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 176.dp)
                                    .padding(horizontal = 24.dp, vertical = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                JlptBadge(q.word.jlptLevel)
                                Spacer(Modifier.height(14.dp))
                                if (q.quizType == QuizType.LISTENING_TO_MEANING) {
                                    if (!answered) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            FilledTonalButton(onClick = { viewModel.speakCurrentPrompt() }) {
                                                Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = null)
                                                Spacer(Modifier.width(6.dp))
                                                Text("발음 다시 듣기")
                                            }
                                            OutlinedButton(onClick = { viewModel.speakCurrentPrompt(slow = true) }) {
                                                Text("느리게")
                                            }
                                        }
                                    } else {
                                        Text(
                                            text = if (q.word.reading != q.word.expression) {
                                                "${q.word.expression} (${q.word.reading})"
                                            } else {
                                                q.word.expression
                                            },
                                            fontSize = 24.sp,
                                            lineHeight = 31.sp,
                                            fontFamily = jpFont,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                } else {
                                    val promptFontSize = if (q.quizType == QuizType.MEANING_TO_EXPRESSION) {
                                        when {
                                            q.promptPrimary.length <= 14 -> 22f
                                            else -> 18f
                                        }
                                    } else {
                                        when {
                                            q.promptPrimary.length <= 5 -> 36f
                                            q.promptPrimary.length <= 8 -> 30f
                                            else -> 24f
                                        }
                                    }
                                    Text(
                                        text = q.promptPrimary,
                                        fontSize = promptFontSize.sp,
                                        lineHeight = (promptFontSize * 1.3f).sp,
                                        fontFamily = if (q.quizType == QuizType.MEANING_TO_EXPRESSION) MaterialTheme.typography.titleLarge.fontFamily else jpFont,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        textAlign = TextAlign.Center
                                    )
                                    if (answered) {
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            text = if (q.word.reading != q.word.expression) "${q.word.expression} · ${q.word.reading}" else q.word.expression,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontFamily = jpFont,
                                            color = MaterialTheme.colorScheme.secondary,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                                if (answered) {
                                    Spacer(Modifier.height(10.dp))
                                    val isInWordbook = state.currentWordWordbookIds.isNotEmpty()
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        SlowableTtsButton(
                                            onSpeak = {
                                                viewModel.cancelAutoAdvance()
                                                viewModel.speakCurrentPrompt()
                                            },
                                            onSpeakSlow = {
                                                viewModel.cancelAutoAdvance()
                                                viewModel.speakCurrentPrompt(slow = true)
                                            },
                                            contentDescription = "발음 듣기",
                                            tonal = true
                                        )
                                        FilledTonalIconButton(onClick = {
                                            viewModel.cancelAutoAdvance()
                                            showWordbookDialog = true
                                        }) {
                                            Icon(
                                                imageVector = if (isInWordbook) Icons.Filled.Bookmark else Icons.Outlined.BookmarkAdd,
                                                contentDescription = "단어장에 담기",
                                                tint = if (isInWordbook) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        FilledTonalIconButton(
                                            onClick = {
                                                viewModel.prepareCurrentDetailNavigation()?.let(onOpenDetail)
                                            }
                                        ) {
                                            Icon(
                                                Icons.Outlined.Info,
                                                contentDescription = "상세보기",
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 4지선다 보기
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            q.options.forEachIndexed { idx, opt ->
                                val isSelected = state.selectedOptionIndex == idx
                                val borderColor = when {
                                    !answered -> MaterialTheme.colorScheme.outlineVariant
                                    opt.isCorrect -> successColor
                                    isSelected -> errorColor
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                }
                                val bgColor = when {
                                    !answered -> MaterialTheme.colorScheme.surfaceContainerHigh
                                    opt.isCorrect -> successColor.copy(alpha = 0.14f)
                                    isSelected -> errorColor.copy(alpha = 0.14f)
                                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                                }
                                val cardContent: @Composable () -> Unit = {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = opt.label,
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontFamily = if (q.quizType == QuizType.MEANING_TO_EXPRESSION) jpFont else MaterialTheme.typography.bodyLarge.fontFamily,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            if (answered && opt.subLabel.isNotBlank()) {
                                                Text(
                                                    text = opt.subLabel,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontFamily = jpFont,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        if (answered && opt.isCorrect) {
                                            Icon(Icons.Outlined.CheckCircle, contentDescription = "정답", tint = successColor, modifier = Modifier.size(20.dp))
                                        } else if (answered && isSelected && !opt.isCorrect) {
                                            Icon(Icons.Outlined.Cancel, contentDescription = "오답", tint = errorColor, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                }
                                val cardBorder = BorderStroke(
                                    if (answered && (opt.isCorrect || isSelected)) 2.dp else 1.dp,
                                    borderColor
                                )
                                val cardColors = CardDefaults.outlinedCardColors(containerColor = bgColor)
                                if (answered) {
                                    OutlinedCard(
                                        shape = RoundedCornerShape(14.dp),
                                        border = cardBorder,
                                        colors = cardColors,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        cardContent()
                                    }
                                } else {
                                    OutlinedCard(
                                        onClick = {
                                            if (state.enableVibration) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            viewModel.submitOption(idx)
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        border = cardBorder,
                                        colors = cardColors,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        cardContent()
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }

            QuizPhase.RESULT -> {
                val total = state.questions.size.coerceAtLeast(1)
                val accuracy = (state.correctCount * 100) / total

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ElevatedCard(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("정답률", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    "$accuracy%",
                                    fontSize = 48.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    "${state.correctCount} / ${state.questions.size} 정답",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        if (state.wrongWords.isNotEmpty()) {
                            Text(
                                "틀린 단어 (${state.wrongWords.size}개)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = viewModel::markWrongWordsForReview,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("오답 미암기 전환", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Button(
                                    onClick = viewModel::retryWrongOnly,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("오답 다시 풀기", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            OutlinedButton(
                                onClick = { showWrongWordbookDialog = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Outlined.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("오답 단어장에 담기")
                            }

                            state.wrongWords.distinctBy { it.id }.forEach { w ->
                                Surface(
                                    onClick = { onOpenDetail(viewModel.prepareWrongDetailNavigation(w.id)) },
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (w.reading != w.expression) "${w.expression} (${w.reading})" else w.expression,
                                                fontFamily = jpFont,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(w.meaning, style = MaterialTheme.typography.bodyMedium)
                                        }
                                        JlptBadge(w.jlptLevel)
                                        SlowableTtsButton(
                                            onSpeak = { viewModel.speakWord(w) },
                                            onSpeakSlow = { viewModel.speakWord(w, slow = true) },
                                            contentDescription = "발음 듣기",
                                            tonal = false,
                                            iconSize = 20.dp,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showWordbookDialog) {
        WordbookPickerDialog(
            wordbooks = state.wordbooks,
            selectedIds = state.currentWordWordbookIds,
            onToggle = viewModel::toggleWordbook,
            onCreateWordbook = viewModel::createWordbookAndAdd,
            onDismiss = { showWordbookDialog = false }
        )
    }

    if (showWrongWordbookDialog) {
        val uniqueWrongCount = state.wrongWords.distinctBy { it.id }.size
        var newWordbookName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showWrongWordbookDialog = false },
            title = { Text("오답 (${uniqueWrongCount}개) 단어장에 담기") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (state.wordbooks.isEmpty()) {
                        Text(
                            "아직 만든 단어장이 없습니다. 아래에서 새 단어장을 만들어 바로 담아 보세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.wordbooks.forEach { wb ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            viewModel.addWrongWordsToWordbook(wb.id, wb.name)
                                            showWrongWordbookDialog = false
                                        }
                                ) {
                                    Text(
                                        "${wb.name} (${wb.wordCount}단어)",
                                        modifier = Modifier.padding(12.dp),
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = newWordbookName,
                            onValueChange = { newWordbookName = it },
                            placeholder = { Text("새 단어장 이름") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                if (newWordbookName.isNotBlank()) {
                                    viewModel.createWordbookAndAddWrongWords(newWordbookName)
                                    showWrongWordbookDialog = false
                                }
                            }),
                            modifier = Modifier.weight(1f)
                        )
                        val canCreate = newWordbookName.isNotBlank()
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (canCreate) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .size(48.dp)
                                .clickable(enabled = canCreate) {
                                    viewModel.createWordbookAndAddWrongWords(newWordbookName)
                                    showWrongWordbookDialog = false
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Outlined.Add,
                                    contentDescription = "생성 후 담기",
                                    tint = if (canCreate) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showWrongWordbookDialog = false }) { Text("닫기") }
            }
        )
    }

    if (showExitConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showExitConfirmDialog = false },
            title = { Text("퀴즈 종료") },
            text = { Text("진행 중인 퀴즈를 종료할까요? 현재 풀이 진행 상황은 초기화됩니다.") },
            confirmButton = {
                TextButton(onClick = {
                    showExitConfirmDialog = false
                    viewModel.backToSetup()
                }) { Text("종료") }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirmDialog = false }) { Text("계속 풀기") }
            }
        )
    }
}
