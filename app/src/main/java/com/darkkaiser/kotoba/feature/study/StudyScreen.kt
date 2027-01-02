package com.darkkaiser.kotoba.feature.study

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.darkkaiser.kotoba.core.model.JlptLevel
import com.darkkaiser.kotoba.core.model.MemorizeOrder
import com.darkkaiser.kotoba.core.model.MemorizeTarget
import com.darkkaiser.kotoba.core.model.PartOfSpeech
import com.darkkaiser.kotoba.core.model.SrsRating
import com.darkkaiser.kotoba.core.srs.Sm2Scheduler
import com.darkkaiser.kotoba.core.srs.SrsState
import com.darkkaiser.kotoba.core.tts.JapaneseTtsManager
import com.darkkaiser.kotoba.ui.components.EmptyStateView
import com.darkkaiser.kotoba.ui.components.FuriganaText
import com.darkkaiser.kotoba.ui.components.JlptBadge
import com.darkkaiser.kotoba.ui.components.SlowableTtsButton
import com.darkkaiser.kotoba.ui.components.SourceBadge
import com.darkkaiser.kotoba.ui.components.WordbookPickerDialog
import com.darkkaiser.kotoba.ui.theme.LocalJapaneseFontFamily
import com.darkkaiser.kotoba.ui.theme.LocalKotobaColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun StudyScreen(
    onOpenDetail: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    openSrsDue: Boolean = false,
    onConsumeOpenSrsDue: () -> Unit = {},
    openWordbook: Pair<Long, String>? = null,
    onConsumeOpenWordbook: () -> Unit = {},
    openJlptLevel: JlptLevel? = null,
    onConsumeOpenJlptLevel: () -> Unit = {},
    viewModel: StudyViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }
    val jpFont = LocalJapaneseFontFamily.current
    val successColor = LocalKotobaColors.current.success

    var menuExpanded by remember { mutableStateOf(false) }
    var scopeMenuExpanded by remember { mutableStateOf(false) }
    var showLongPressDialog by remember { mutableStateOf(false) }
    var showRememorizeDialog by remember { mutableStateOf(false) }
    var showWordbookDialog by remember { mutableStateOf(false) }
    val scopeListState = rememberLazyListState()

    LaunchedEffect(openSrsDue) {
        if (openSrsDue) {
            viewModel.selectScope(StudyScope.SrsDue)
            onConsumeOpenSrsDue()
        }
    }

    LaunchedEffect(openWordbook) {
        if (openWordbook != null) {
            viewModel.selectScope(StudyScope.Wordbook(openWordbook.first, openWordbook.second))
            onConsumeOpenWordbook()
        }
    }

    LaunchedEffect(openJlptLevel) {
        if (openJlptLevel != null) {
            viewModel.selectScope(StudyScope.Jlpt(openJlptLevel))
            onConsumeOpenJlptLevel()
        }
    }

    LaunchedEffect(state.scope, state.wordbooks) {
        val targetIndex = when (val s = state.scope) {
            StudyScope.AllTargets -> 0
            StudyScope.SrsDue -> 1
            is StudyScope.Jlpt -> {
                val idx = JlptLevel.graded.indexOf(s.level)
                if (idx >= 0) 2 + idx else 0
            }
            is StudyScope.Wordbook -> {
                val idx = state.wordbooks.indexOfFirst { it.id == s.id }
                if (idx >= 0) 2 + JlptLevel.graded.size + idx else 0
            }
        }
        scopeListState.animateScrollToItem(targetIndex)
    }

    LaunchedEffect(state.snackbarEvent) {
        state.snackbarEvent?.let { event ->
            val actionLabel = when {
                event.canUndo -> "실행 취소"
                event.openTtsSettings -> "설정 열기"
                else -> null
            }
            val result = snackbarHostState.showSnackbar(
                message = event.message,
                actionLabel = actionLabel,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                when {
                    event.canUndo -> viewModel.undoLastAction()
                    event.openTtsSettings -> JapaneseTtsManager.openTtsInstallOrSettings(context)
                }
            }
            viewModel.clearSnackbar(event.id)
        }
    }

    fun vibrateIfEnabled() {
        if (state.prefs.enableVibration) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isCompactHeight = maxHeight < 544.dp
        val useSrsGrid2x2 = isCompactHeight || LocalDensity.current.fontScale >= 1.2f || maxWidth < 340.dp
        val activeWord = state.currentWord
        val showSrsButtons = state.prefs.useSrsButtons || state.scope is StudyScope.SrsDue

        val srsSection: @Composable (Boolean) -> Unit = { useGrid2x2 ->
            if (activeWord != null) {
                AnimatedVisibility(
                    visible = showSrsButtons && state.isAnswerRevealed,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    val currentSrs = remember(activeWord.id, activeWord.srsRepetition, activeWord.srsIntervalDays, activeWord.srsEaseFactor, activeWord.nextReviewAt, activeWord.isMemorized) {
                        SrsState(
                            repetition = activeWord.srsRepetition,
                            intervalDays = activeWord.srsIntervalDays,
                            easeFactor = activeWord.srsEaseFactor,
                            nextReviewAt = activeWord.nextReviewAt,
                            isMemorized = activeWord.isMemorized
                        )
                    }
                    val srsButtonItem: @Composable (SrsRating, Modifier) -> Unit = { rating, itemModifier ->
                        val previewInterval = remember(currentSrs, rating) {
                            val next = Sm2Scheduler.calculateNext(currentSrs, rating, nowMillis = 0L)
                            if (rating == SrsRating.AGAIN || next.intervalDays <= 0) "10분"
                            else "${next.intervalDays}일"
                        }
                        val containerColor = when (rating) {
                            SrsRating.AGAIN -> MaterialTheme.colorScheme.errorContainer
                            SrsRating.HARD -> MaterialTheme.colorScheme.secondaryContainer
                            SrsRating.GOOD -> MaterialTheme.colorScheme.primaryContainer
                            SrsRating.EASY -> MaterialTheme.colorScheme.tertiaryContainer
                        }
                        val contentColor = when (rating) {
                            SrsRating.AGAIN -> MaterialTheme.colorScheme.error
                            SrsRating.HARD -> MaterialTheme.colorScheme.onSecondaryContainer
                            SrsRating.GOOD -> MaterialTheme.colorScheme.onPrimaryContainer
                            SrsRating.EASY -> MaterialTheme.colorScheme.onTertiaryContainer
                        }
                        FilledTonalButton(
                            onClick = {
                                vibrateIfEnabled()
                                viewModel.rateSrs(rating)
                            },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = containerColor,
                                contentColor = contentColor
                            ),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                            shape = RoundedCornerShape(12.dp),
                            modifier = itemModifier.heightIn(min = 52.dp)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    rating.label,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    previewInterval,
                                    fontSize = 10.sp,
                                    color = contentColor.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (useGrid2x2) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = if (isCompactHeight) 0.dp else 16.dp,
                                    vertical = if (isCompactHeight) 0.dp else 4.dp
                                ),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SrsRating.entries.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Min),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    pair.forEach { rating ->
                                        srsButtonItem(
                                            rating,
                                            Modifier
                                                .weight(1f)
                                                .fillMaxHeight()
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SrsRating.entries.forEach { rating ->
                                srsButtonItem(
                                    rating,
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                        }
                    }
                }
            }
        }

        val navigationControls: @Composable (Modifier) -> Unit = { navModifier ->
            if (activeWord != null) {
                if (showSrsButtons && state.isAnswerRevealed) {
                    Row(
                        modifier = navModifier,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                vibrateIfEnabled()
                                viewModel.previousWord()
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 38.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("이전 단어", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(
                            onClick = {
                                vibrateIfEnabled()
                                viewModel.nextWord()
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 38.dp)
                        ) {
                            Text("건너뛰기", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                } else {
                    Row(
                        modifier = navModifier,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                vibrateIfEnabled()
                                viewModel.previousWord()
                            },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            modifier = Modifier.height(50.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "이전")
                        }

                        if (showSrsButtons) {
                            Button(
                                onClick = {
                                    vibrateIfEnabled()
                                    viewModel.toggleReveal()
                                },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("뜻과 읽기 확인", fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = {
                                    vibrateIfEnabled()
                                    viewModel.nextWord()
                                },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp),
                                modifier = Modifier.height(50.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = "건너뛰기")
                            }
                        } else {
                            FilledTonalButton(
                                onClick = {
                                    vibrateIfEnabled()
                                    viewModel.toggleMemorizedCurrent(!activeWord.isMemorized)
                                },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (activeWord.isMemorized) "암기 해제" else "암기완료", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Button(
                                onClick = {
                                    vibrateIfEnabled()
                                    viewModel.nextWord()
                                },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier
                                    .weight(1.3f)
                                    .height(50.dp)
                            ) {
                                Text("다음 단어", fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.width(6.dp))
                                Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (!isCompactHeight && activeWord != null) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    srsSection(useSrsGrid2x2)
                    navigationControls(
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = 16.dp,
                                vertical = if (showSrsButtons && state.isAnswerRevealed) 4.dp else 10.dp
                            )
                    )
                }
            }
        },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "코토바 암기",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val dailyProgressText = "오늘 ${state.todayStudyCount}/${state.prefs.dailyGoal}"
                        val subtitleText = if (state.scope is StudyScope.SrsDue) {
                            "${state.scope.label} · 남은 ${state.totalInScope} · $dailyProgressText"
                        } else {
                            "${state.scope.label} · ${state.memorizedInScope}/${state.totalInScope} · $dailyProgressText"
                        }
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    if (isCompactHeight) {
                        Box {
                            FilledTonalButton(
                                onClick = { scopeMenuExpanded = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .heightIn(min = 34.dp)
                                    .padding(end = 4.dp)
                            ) {
                                Text(
                                    text = state.scope.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            DropdownMenu(
                                expanded = scopeMenuExpanded,
                                onDismissRequest = { scopeMenuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "전체 암기대상" + if (state.scope is StudyScope.AllTargets) " ✓" else ""
                                        )
                                    },
                                    onClick = {
                                        scopeMenuExpanded = false
                                        viewModel.selectScope(StudyScope.AllTargets)
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "오늘 복습 (${state.dueReviewCount})" + if (state.scope is StudyScope.SrsDue) " ✓" else ""
                                        )
                                    },
                                    onClick = {
                                        scopeMenuExpanded = false
                                        viewModel.selectScope(StudyScope.SrsDue)
                                    }
                                )
                                JlptLevel.graded.forEach { lv ->
                                    val selected = state.scope == StudyScope.Jlpt(lv)
                                    DropdownMenuItem(
                                        text = { Text("JLPT ${lv.label}" + if (selected) " ✓" else "") },
                                        onClick = {
                                            scopeMenuExpanded = false
                                            viewModel.selectScope(StudyScope.Jlpt(lv))
                                        }
                                    )
                                }
                                state.wordbooks.forEach { wb ->
                                    val selected = (state.scope as? StudyScope.Wordbook)?.id == wb.id
                                    DropdownMenuItem(
                                        text = { Text("${wb.name} (${wb.wordCount})" + if (selected) " ✓" else "") },
                                        onClick = {
                                            scopeMenuExpanded = false
                                            viewModel.selectScope(StudyScope.Wordbook(wb.id, wb.name))
                                        }
                                    )
                                }
                            }
                        }
                    }
                    IconButton(onClick = { viewModel.toggleShowMeaning() }) {
                        val alwaysShow = state.prefs.showMeaningByDefault
                        Icon(
                            imageVector = if (alwaysShow) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                            contentDescription = if (alwaysShow) "뜻 상시 표시 켜짐" else "뜻 상시 표시 꺼짐",
                            tint = if (alwaysShow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "설정")
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "더보기")
                        }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (state.prefs.memorizeTarget == MemorizeTarget.EXPRESSION)
                                            "표시 전환: 히라가나/가타카나로"
                                        else
                                            "표시 전환: 한자(표기)로"
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    viewModel.setMemorizeTarget(
                                        if (state.prefs.memorizeTarget == MemorizeTarget.EXPRESSION)
                                            MemorizeTarget.READING else MemorizeTarget.EXPRESSION
                                    )
                                }
                            )
                            MemorizeOrder.entries.forEach { order ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "순서: ${order.label}" + if (state.prefs.memorizeOrder == order) " ✓" else ""
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        viewModel.setMemorizeOrder(order)
                                    }
                                )
                            }
                            DropdownMenuItem(
                                leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                                text = {
                                    Text(
                                        if (state.scope is StudyScope.AllTargets) {
                                            "암기대상 단어 모두 재암기"
                                        } else {
                                            "현재 범위 / 전체 재암기..."
                                        }
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    showRememorizeDialog = true
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val dailyGoal = state.prefs.dailyGoal.coerceAtLeast(1)
            val dailyProgress = (state.todayStudyCount.toFloat() / dailyGoal).coerceIn(0f, 1f)
            val dailyGoalReached = state.todayStudyCount >= dailyGoal
            LinearProgressIndicator(
                progress = { dailyProgress },
                color = if (dailyGoalReached) successColor else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
            )
            val seekSliderSection: @Composable (Modifier) -> Unit = { sliderModifier ->
                if (state.canSeek) {
                    var isDraggingSlider by remember { mutableStateOf(false) }
                    var sliderPosition by remember { mutableFloatStateOf(state.currentIndex.toFloat()) }
                    LaunchedEffect(state.currentIndex, state.deck.size) {
                        if (!isDraggingSlider) {
                            sliderPosition = state.currentIndex.toFloat()
                        }
                    }
                    val displayIndex = sliderPosition.toInt().coerceIn(0, state.deck.lastIndex.coerceAtLeast(0))
                    Row(
                        modifier = sliderModifier,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Slider(
                            value = sliderPosition.coerceIn(0f, state.deck.lastIndex.coerceAtLeast(1).toFloat()),
                            onValueChange = {
                                isDraggingSlider = true
                                sliderPosition = it
                            },
                            onValueChangeFinished = {
                                isDraggingSlider = false
                                viewModel.seekTo(sliderPosition.toInt())
                            },
                            valueRange = 0f..(state.deck.lastIndex.coerceAtLeast(1)).toFloat(),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${displayIndex + 1} / ${state.deck.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 학습 범위 선택 칩 바 (컴팩트 높이에서는 TopAppBar 드롭다운으로 접어 카드 영역 확보)
            if (!isCompactHeight) {
                LazyRow(
                    state = scopeListState,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        FilterChip(
                            selected = state.scope is StudyScope.AllTargets,
                            onClick = { viewModel.selectScope(StudyScope.AllTargets) },
                            label = { Text("전체 암기대상") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.scope is StudyScope.SrsDue,
                            onClick = { viewModel.selectScope(StudyScope.SrsDue) },
                            label = { Text("오늘 복습 (${state.dueReviewCount})") }
                        )
                    }
                    items(JlptLevel.graded) { lv ->
                        FilterChip(
                            selected = state.scope == StudyScope.Jlpt(lv),
                            onClick = { viewModel.selectScope(StudyScope.Jlpt(lv)) },
                            label = { Text(lv.label) }
                        )
                    }
                    items(state.wordbooks) { wb ->
                        FilterChip(
                            selected = (state.scope as? StudyScope.Wordbook)?.id == wb.id,
                            onClick = { viewModel.selectScope(StudyScope.Wordbook(wb.id, wb.name)) },
                            label = { Text("${wb.name} (${wb.wordCount})") }
                        )
                    }
                }

                // 순차 암기 시 SeekBar 탐색 (드래그 완료 시에만 이동하여 히스토리 오염 및 과도한 저장 방지)
                seekSliderSection(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                )
            }

            val word = state.currentWord
            if (word == null) {
                val jlptScope = state.scope as? StudyScope.Jlpt
                val hasNonTargetInJlpt = jlptScope != null && state.nonTargetCountInScope > 0
                val hasNonTargetInAll = state.scope is StudyScope.AllTargets && state.nonTargetCountInScope > 0
                EmptyStateView(
                    title = when {
                        state.scope is StudyScope.SrsDue -> "오늘 복습할 단어가 없습니다!"
                        hasNonTargetInJlpt -> "${jlptScope.label} 암기대상 단어가 없습니다"
                        hasNonTargetInAll -> "암기대상으로 설정된 단어가 없습니다"
                        else -> "암기할 단어가 없습니다"
                    },
                    subtitle = when {
                        state.scope is StudyScope.SrsDue ->
                            "모든 SRS 복습을 마쳤습니다. 전체 암기대상이나 급수별 학습을 진행해 보세요."
                        hasNonTargetInJlpt ->
                            "${jlptScope.label} 단어 ${state.nonTargetCountInScope}개가 현재 모두 '암기 비대상'으로 설정되어 있습니다."
                        hasNonTargetInAll ->
                            "전체 단어 ${state.nonTargetCountInScope}개가 현재 모두 '암기 비대상'으로 설정되어 있습니다."
                        else ->
                            "단어장 탭에서 암기 대상 단어를 설정하거나 새 단어를 추가해 보세요."
                    },
                    actionLabel = when {
                        hasNonTargetInJlpt -> "${jlptScope.level.label} 단어 암기대상으로 설정"
                        hasNonTargetInAll -> "모든 단어 암기대상으로 설정"
                        state.scope !is StudyScope.AllTargets -> "전체 암기대상으로 전환"
                        else -> null
                    },
                    onAction = {
                        when {
                            hasNonTargetInJlpt -> viewModel.enableAllTargetsForCurrentJlpt()
                            hasNonTargetInAll -> viewModel.enableAllTargets()
                            else -> viewModel.selectScope(StudyScope.AllTargets)
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            } else {
                val density = LocalDensity.current
                val swipeThresholdPx = remember(density) { with(density) { 64.dp.toPx() } }
                val maxDragOffsetPx = remember(density) { with(density) { 48.dp.toPx() } }
                var dragAccum by remember { mutableFloatStateOf(0f) }
                var isDraggingCard by remember { mutableStateOf(false) }
                val animatedOffsetX by animateFloatAsState(
                    targetValue = if (isDraggingCard) (dragAccum * 0.35f).coerceIn(-maxDragOffsetPx, maxDragOffsetPx) else 0f,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "cardSwipeOffset"
                )

                // 중앙 플래시카드
                val flashcardSection: @Composable (Modifier) -> Unit = { cardModifier ->
                    Box(
                        modifier = cardModifier
                            .graphicsLayer {
                                translationX = animatedOffsetX
                            }
                            .pointerInput(word.id, swipeThresholdPx) {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    dragAccum = 0f
                                    isDraggingCard = true
                                },
                                onHorizontalDrag = { _, dragAmount -> dragAccum += dragAmount },
                                onDragEnd = {
                                    isDraggingCard = false
                                    if (dragAccum < -swipeThresholdPx) {
                                        vibrateIfEnabled()
                                        viewModel.nextWord()
                                    } else if (dragAccum > swipeThresholdPx) {
                                        vibrateIfEnabled()
                                        viewModel.previousWord()
                                    }
                                    dragAccum = 0f
                                },
                                onDragCancel = {
                                    isDraggingCard = false
                                    dragAccum = 0f
                                }
                            )
                        }
                ) {
                    AnimatedContent(
                        targetState = word,
                        contentKey = { it.id },
                        transitionSpec = {
                            if (state.prefs.enableFadeAnimation) {
                                fadeIn() togetherWith fadeOut()
                            } else {
                                fadeIn(androidx.compose.animation.core.tween(0)) togetherWith
                                    fadeOut(androidx.compose.animation.core.tween(0))
                            }
                        },
                        label = "flashcard"
                    ) { targetWord ->
                        ElevatedCard(
                            shape = RoundedCornerShape(24.dp),
                            elevation = CardDefaults.elevatedCardElevation(defaultElevation = 3.dp),
                            colors = CardDefaults.elevatedCardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            ),
                            modifier = Modifier
                                .fillMaxSize()
                                .combinedClickable(
                                    onClick = { viewModel.toggleReveal() },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        showLongPressDialog = true
                                    }
                                )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(if (isCompactHeight) 12.dp else 20.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                // 카드 상단 메타 바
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
                                        JlptBadge(targetWord.jlptLevel)
                                        SourceBadge(targetWord.source)
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = if (targetWord.isMemorized) successColor.copy(alpha = 0.14f)
                                            else MaterialTheme.colorScheme.surfaceVariant
                                        ) {
                                            Text(
                                                text = if (targetWord.isMemorized) "암기완료 (${targetWord.memorizedCount}회)" else "미암기",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (targetWord.isMemorized) successColor
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        val isInWordbook = state.currentWordWordbookIds.isNotEmpty()
                                        FilledTonalIconButton(
                                            onClick = { showWordbookDialog = true }
                                        ) {
                                            Icon(
                                                imageVector = if (isInWordbook) Icons.Filled.Bookmark else Icons.Outlined.BookmarkAdd,
                                                contentDescription = "단어장에 담기",
                                                tint = if (isInWordbook) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        SlowableTtsButton(
                                            onSpeak = { viewModel.speakCurrent() },
                                            onSpeakSlow = { viewModel.speakCurrent(slow = true) },
                                            contentDescription = "발음 듣기",
                                            tonal = true
                                        )
                                        FilledTonalIconButton(
                                            onClick = {
                                                viewModel.prepareDetailNavigation()?.let(onOpenDetail)
                                            }
                                        ) {
                                            Icon(Icons.Outlined.Info, contentDescription = "상세보기", modifier = Modifier.size(20.dp))
                                        }
                                    }
                                }

                                // 카드 중앙 단어/뜻 영역
                                val cardScrollState = rememberScrollState()
                                val cardScope = rememberCoroutineScope()
                                var exampleFuriganaOverride by remember(targetWord.id, state.prefs.showFuriganaInExamples) {
                                    mutableStateOf<Boolean?>(null)
                                }
                                val effectiveShowFurigana = exampleFuriganaOverride ?: state.prefs.showFuriganaInExamples

                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .verticalScroll(cardScrollState),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    val mainText = if (state.prefs.memorizeTarget == MemorizeTarget.EXPRESSION) {
                                        targetWord.expression
                                    } else {
                                        targetWord.reading
                                    }
                                    val subReading = if (state.prefs.memorizeTarget == MemorizeTarget.EXPRESSION) {
                                        targetWord.reading
                                    } else {
                                        targetWord.expression
                                    }
                                    val baseSize = when {
                                        mainText.length <= 3 -> 56f
                                        mainText.length <= 5 -> 44f
                                        mainText.length <= 8 -> 34f
                                        else -> 28f
                                    } * state.prefs.cardFontScale

                                    Text(
                                        text = mainText,
                                        fontSize = baseSize.sp,
                                        fontFamily = jpFont,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        textAlign = TextAlign.Center,
                                        lineHeight = (baseSize * 1.25f).sp
                                    )

                                    Spacer(Modifier.height(14.dp))

                                    if (state.isAnswerRevealed) {
                                        if (subReading != mainText) {
                                            val subReadingSize = 20f * state.prefs.cardFontScale
                                            Text(
                                                text = subReading,
                                                fontSize = subReadingSize.sp,
                                                lineHeight = (subReadingSize * 1.3f).sp,
                                                fontFamily = jpFont,
                                                color = MaterialTheme.colorScheme.secondary,
                                                fontWeight = FontWeight.Medium,
                                                textAlign = TextAlign.Center
                                            )
                                            Spacer(Modifier.height(8.dp))
                                        }
                                        val meaningSize = 20f * state.prefs.cardFontScale
                                        Text(
                                            text = targetWord.meaning,
                                            fontSize = meaningSize.sp,
                                            lineHeight = (meaningSize * 1.3f).sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            textAlign = TextAlign.Center
                                        )
                                        val posText = PartOfSpeech.parseList(targetWord.posCodes)
                                            .joinToString(" · ") { it.labelKo }
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            text = posText,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (targetWord.personalMemo.isNotBlank()) {
                                            Spacer(Modifier.height(10.dp))
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainer
                                            ) {
                                                Text(
                                                    text = "메모: ${targetWord.personalMemo}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                        val firstExample = if (targetWord.id == word.id) {
                                            state.currentWordExamples.firstOrNull()
                                        } else null
                                        if (firstExample != null) {
                                            Spacer(Modifier.height(12.dp))
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainer,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        exampleFuriganaOverride = !effectiveShowFurigana
                                                    }
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        verticalAlignment = Alignment.Top,
                                                        horizontalArrangement = Arrangement.SpaceBetween
                                                    ) {
                                                        FuriganaText(
                                                            sentenceRuby = firstExample.sentenceRuby,
                                                            showFurigana = effectiveShowFurigana,
                                                            baseFontSize = 14.sp,
                                                            rubyFontSize = 9.sp,
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .padding(top = 6.dp)
                                                        )
                                                        SlowableTtsButton(
                                                            onSpeak = { viewModel.speakExample(firstExample.sentenceRuby) },
                                                            onSpeakSlow = { viewModel.speakExample(firstExample.sentenceRuby, slow = true) },
                                                            contentDescription = "예문 듣기",
                                                            tonal = false
                                                        )
                                                    }
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(
                                                        text = firstExample.translation,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.padding(end = 8.dp)
                                                    )
                                                    Spacer(Modifier.height(4.dp))
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(end = 8.dp),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            text = if (effectiveShowFurigana) "탭: 후리가나 숨기기" else "탭: 후리가나 보기",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                                        )
                                                        if (state.currentWordExamples.size > 1) {
                                                            TextButton(
                                                                onClick = { viewModel.prepareDetailNavigation()?.let(onOpenDetail) },
                                                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                                            ) {
                                                                Text(
                                                                    "예문 ${state.currentWordExamples.size - 1}개 더보기",
                                                                    style = MaterialTheme.typography.labelSmall
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainer
                                        ) {
                                            Text(
                                                text = "카드를 탭하여 뜻과 읽기 보기",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                            )
                                        }
                                    }
                                }

                                // 카드 내부 스크롤 힌트 (내용이 가려질 때만 표시)
                                if (state.isAnswerRevealed && cardScrollState.canScrollForward) {
                                    Text(
                                        text = "↓ 아래로 스크롤하여 더 보기",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                cardScope.launch {
                                                    cardScrollState.animateScrollTo(cardScrollState.maxValue)
                                                }
                                            }
                                            .padding(vertical = 2.dp)
                                    )
                                } else if (!isCompactHeight) {
                                    Text(
                                        text = if (targetWord.isMemorized) "길게 누르면 암기 해제 · 좌우 스와이프로 이동"
                                        else "길게 누르면 암기완료 · 좌우 스와이프로 이동",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
                }

                if (isCompactHeight) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        flashcardSection(
                            Modifier
                                .weight(1.35f)
                                .fillMaxHeight()
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
                        ) {
                            seekSliderSection(Modifier.fillMaxWidth())
                            srsSection(true)
                            navigationControls(Modifier.fillMaxWidth())
                        }
                    }
                } else {
                    flashcardSection(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
    }

    if (showLongPressDialog) {
        val current = state.currentWord
        val markCompleted = current?.isMemorized != true
        AlertDialog(
            onDismissRequest = { showLongPressDialog = false },
            title = { Text(if (markCompleted) "암기완료" else "암기 해제") },
            text = {
                Text(
                    if (markCompleted) "'${current?.expression.orEmpty()}' 단어를 암기완료 처리하시겠습니까?"
                    else "'${current?.expression.orEmpty()}' 단어를 미암기 상태로 되돌리시겠습니까?"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showLongPressDialog = false
                    vibrateIfEnabled()
                    viewModel.toggleMemorizedCurrent(markCompleted)
                }) { Text("예") }
            },
            dismissButton = {
                TextButton(onClick = { showLongPressDialog = false }) { Text("아니오") }
            }
        )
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

    if (showRememorizeDialog) {
        val isAllScope = state.scope is StudyScope.AllTargets
        if (isAllScope || state.deck.isEmpty()) {
            AlertDialog(
                onDismissRequest = { showRememorizeDialog = false },
                title = { Text("모두 재암기") },
                text = { Text("모든 암기대상 단어를 미암기 상태로 되돌리시겠습니까? (누적 암기 횟수는 유지됩니다)") },
                confirmButton = {
                    TextButton(onClick = {
                        showRememorizeDialog = false
                        viewModel.rememorizeAll()
                    }) { Text("초기화", color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = {
                    TextButton(onClick = { showRememorizeDialog = false }) { Text("취소") }
                }
            )
        } else {
            AlertDialog(
                onDismissRequest = { showRememorizeDialog = false },
                title = { Text("재암기 범위 선택") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "현재 '${state.scope.label}' 범위를 학습 중입니다. 어느 범위를 미암기 상태로 초기화할까요?\n(누적 암기 횟수는 유지됩니다)"
                        )
                        Button(
                            onClick = {
                                showRememorizeDialog = false
                                viewModel.rememorizeCurrentScope()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "현재 범위만 재암기 (${state.deck.size}개)",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                showRememorizeDialog = false
                                viewModel.rememorizeAll()
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "전체 암기대상 모두 재암기",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showRememorizeDialog = false }) { Text("취소") }
                }
            )
        }
    }
}
