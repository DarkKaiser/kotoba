package com.darkkaiser.kotoba.feature.vocabulary

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.darkkaiser.kotoba.core.model.JlptLevel
import com.darkkaiser.kotoba.core.model.PartOfSpeech
import com.darkkaiser.kotoba.core.model.WordSort
import com.darkkaiser.kotoba.core.tts.JapaneseTtsManager
import com.darkkaiser.kotoba.data.local.dao.WordWithState
import com.darkkaiser.kotoba.data.local.dao.WordbookSummary
import com.darkkaiser.kotoba.ui.components.DiscardChangesDialog
import com.darkkaiser.kotoba.ui.components.EmptyStateView
import com.darkkaiser.kotoba.ui.components.JlptBadge
import com.darkkaiser.kotoba.ui.components.SlowableTtsButton
import com.darkkaiser.kotoba.ui.components.SourceBadge
import com.darkkaiser.kotoba.ui.components.WordEditorDialog
import com.darkkaiser.kotoba.ui.components.WordbookPickerDialog
import com.darkkaiser.kotoba.ui.theme.LocalJapaneseFontFamily
import com.darkkaiser.kotoba.ui.theme.LocalKotobaColors
import kotlinx.coroutines.launch

private enum class BulkAction(val title: String, val confirmLabel: String) {
    REMEMORIZE("검색 결과 모두 재암기", "재암기"),
    MARK_MEMORIZED("검색 결과 모두 암기완료", "완료 처리"),
    UNSET_TARGET("검색 결과 암기대상 해제", "해제")
}

private enum class ListMaskMode(val label: String) {
    NONE("모두 보기"),
    HIDE_MEANING("뜻 가리기"),
    HIDE_JAPANESE("일본어 가리기")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VocabularyScreen(
    onOpenDetail: (Long) -> Unit,
    onStartWordbookStudy: (Long, String) -> Unit = { _, _ -> },
    onStartWordbookQuiz: (Long, String) -> Unit = { _, _ -> },
    openSearchQuery: String? = null,
    onConsumeOpenSearchQuery: () -> Unit = {},
    viewModel: VocabularyViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pickerWordbookIds by viewModel.pickerWordbookIds.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val showScrollToTop by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 10 }
    }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0: 전체 검색, 1: 나만의 단어장
    var showFilterDialog by remember { mutableStateOf(false) }
    var showBulkMenu by remember { mutableStateOf(false) }
    var showTargetChoiceDialog by remember { mutableStateOf(false) }
    var showBulkWordbookDialog by remember { mutableStateOf(false) }
    var showAddWordDialog by rememberSaveable { mutableStateOf(false) }
    var addWordPrefillQuery by rememberSaveable { mutableStateOf("") }
    var editingWordbookId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletingWordbookId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingBulkAction by remember { mutableStateOf<BulkAction?>(null) }
    var showCreateWordbookDialog by rememberSaveable { mutableStateOf(false) }
    var pickerWordId by rememberSaveable { mutableStateOf<Long?>(null) }
    var isSearchFocused by remember { mutableStateOf(false) }
    var maskMode by rememberSaveable { mutableStateOf(ListMaskMode.NONE) }
    var revealedWordIds by remember { mutableStateOf(setOf<Long>()) }

    val editingWordbook = editingWordbookId?.let { id -> state.wordbooks.firstOrNull { it.id == id } }
    val deletingWordbook = deletingWordbookId?.let { id -> state.wordbooks.firstOrNull { it.id == id } }

    LaunchedEffect(pickerWordId) {
        viewModel.setPickerWordId(pickerWordId)
    }

    BackHandler(enabled = selectedTab == 0 && state.filter.activeWordbookId != null) {
        viewModel.selectWordbookFilter(null)
        selectedTab = 1
    }

    LaunchedEffect(openSearchQuery) {
        if (!openSearchQuery.isNullOrBlank()) {
            selectedTab = 0
            viewModel.resetFilters(clearWordbook = true)
            viewModel.updateQuery(openSearchQuery)
            listState.scrollToItem(0)
            onConsumeOpenSearchQuery()
        }
    }

    val isImeVisible = WindowInsets.isImeVisible
    var lastFilterKey by rememberSaveable { mutableStateOf<Int?>(null) }
    val currentFilterKey = state.filter.hashCode()
    LaunchedEffect(currentFilterKey) {
        if (lastFilterKey != null && lastFilterKey != currentFilterKey) {
            listState.scrollToItem(0)
        }
        lastFilterKey = currentFilterKey
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }

    val isSingleGradedJlpt = state.filter.selectedJlpt.size == 1 &&
        state.filter.selectedJlpt.first() in JlptLevel.graded
    val hasNonQuickJlptFilter = state.filter.selectedJlpt.size < JlptLevel.entries.size && !isSingleGradedJlpt
    val hasOtherActiveFilters = state.activeWordbookName != null ||
        state.filter.selectedPos != null ||
        state.filter.targetFilter != TargetFilter.ALL ||
        state.filter.memorizedFilter != MemorizedFilter.ALL ||
        state.filter.sourceFilter != SourceFilter.ALL ||
        state.filter.sort != WordSort.EXPRESSION
    val hasActiveFilters = state.filter.selectedJlpt.size < JlptLevel.entries.size || hasOtherActiveFilters
    // 단일 JLPT 급수는 상단 퀵 필터 바에 이미 강조되므로 요약 행을 중복 노출하지 않음
    val showFilterSummaryRow = hasNonQuickJlptFilter || hasOtherActiveFilters

    LaunchedEffect(state.snackbarEvent) {
        state.snackbarEvent?.let { event ->
            val actionLabel = when {
                event.undoAction != null -> "실행 취소"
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
                    event.undoAction != null -> event.undoAction.invoke()
                    event.openTtsSettings -> JapaneseTtsManager.openTtsInstallOrSettings(context)
                }
            }
            viewModel.clearSnackbar()
        }
    }

    Scaffold(
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.imePadding()
            )
        },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "단어장 · 검색",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "전체 ${state.totalAllWords} · 완료 ${state.totalMemorized} · 대상 ${state.totalTargets}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    if (selectedTab == 0) {
                        IconButton(
                            onClick = {
                                val next = when (maskMode) {
                                    ListMaskMode.NONE -> ListMaskMode.HIDE_MEANING
                                    ListMaskMode.HIDE_MEANING -> ListMaskMode.HIDE_JAPANESE
                                    ListMaskMode.HIDE_JAPANESE -> ListMaskMode.NONE
                                }
                                maskMode = next
                                revealedWordIds = emptySet()
                                coroutineScope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(
                                        message = "목록 표시: ${next.label}",
                                        duration = SnackbarDuration.Short
                                    )
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (maskMode == ListMaskMode.NONE) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                contentDescription = "목록 가리기 (${maskMode.label})",
                                tint = if (maskMode == ListMaskMode.NONE) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { showFilterDialog = true }) {
                            BadgedBox(
                                badge = {
                                    if (hasActiveFilters) {
                                        Badge()
                                    }
                                }
                            ) {
                                Icon(Icons.Outlined.FilterList, contentDescription = "필터 및 정렬")
                            }
                        }
                        Box {
                            IconButton(onClick = { showBulkMenu = true }) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = "일괄 작업")
                            }
                            DropdownMenu(expanded = showBulkMenu, onDismissRequest = { showBulkMenu = false }) {
                                val hasResults = state.words.isNotEmpty()
                                DropdownMenuItem(
                                    text = { Text("검색 결과 모두 재암기") },
                                    enabled = hasResults,
                                    onClick = {
                                        showBulkMenu = false
                                        pendingBulkAction = BulkAction.REMEMORIZE
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("검색 결과 모두 암기완료") },
                                    enabled = hasResults,
                                    onClick = {
                                        showBulkMenu = false
                                        pendingBulkAction = BulkAction.MARK_MEMORIZED
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("검색 결과 암기대상 설정") },
                                    enabled = hasResults,
                                    onClick = {
                                        showBulkMenu = false
                                        showTargetChoiceDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("검색 결과 암기대상 해제") },
                                    enabled = hasResults,
                                    onClick = {
                                        showBulkMenu = false
                                        pendingBulkAction = BulkAction.UNSET_TARGET
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("검색 결과 단어장에 담기") },
                                    enabled = hasResults,
                                    onClick = {
                                        showBulkMenu = false
                                        showBulkWordbookDialog = true
                                    }
                                )
                            }
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (selectedTab == 0 && showScrollToTop) {
                    SmallFloatingActionButton(
                        onClick = {
                            coroutineScope.launch {
                                listState.animateScrollToItem(0)
                            }
                        },
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ) {
                        Icon(Icons.Outlined.ArrowUpward, contentDescription = "맨 위로")
                    }
                }
                FloatingActionButton(
                    onClick = {
                        if (selectedTab == 0) {
                            addWordPrefillQuery = ""
                            showAddWordDialog = true
                        } else {
                            showCreateWordbookDialog = true
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = if (selectedTab == 0) "단어 등록" else "단어장 생성")
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (!(selectedTab == 0 && isImeVisible)) {
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    SegmentedButton(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        label = {
                            Text(
                                "전체 단어 (${state.words.size})",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                    SegmentedButton(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        label = {
                            Text(
                                "나만의 단어장 (${state.wordbooks.size})",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }

            if (selectedTab == 0) {
                // 검색 입력창
                val searchPlaceholder = when {
                    state.activeWordbookName != null -> "'${state.activeWordbookName}' 안에서 검색..."
                    hasActiveFilters -> "필터 적용 중 · 단어 검색..."
                    else -> "한자, 히라가나, 한국어 뜻, 메모 검색..."
                }
                OutlinedTextField(
                    value = state.filter.query,
                    onValueChange = viewModel::updateQuery,
                    placeholder = {
                        Text(
                            text = searchPlaceholder,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.filter.query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.updateQuery("") }) {
                                Icon(Icons.Outlined.Clear, contentDescription = "지우기")
                            }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            viewModel.saveRecentSearch(state.filter.query)
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .onFocusChanged { isSearchFocused = it.isFocused }
                )

                // 최근 검색어 칩 (검색창 포커스 + 빈 검색어일 때 노출)
                if (isSearchFocused && state.filter.query.isBlank() && state.recentSearches.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        items(state.recentSearches, key = { it }) { recent ->
                            InputChip(
                                selected = false,
                                onClick = {
                                    viewModel.updateQuery(recent)
                                    viewModel.saveRecentSearch(recent)
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                },
                                label = { Text(recent, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                trailingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .clickable { viewModel.removeRecentSearch(recent) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Close,
                                            contentDescription = "최근 검색어 삭제",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            )
                        }
                        item {
                            TextButton(onClick = viewModel::clearRecentSearches) {
                                Text("전체 삭제", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                // 원탭 JLPT 급수 퀵 필터 바 (키보드 열림 시 접되, 활성 필터가 있으면 1줄 요약 유지)
                if (isImeVisible) {
                    if (hasActiveFilters) {
                        val activeSummary = buildList {
                            state.activeWordbookName?.let { add("단어장: $it") }
                            if (state.filter.selectedJlpt.size < JlptLevel.entries.size) {
                                add(state.filter.selectedJlpt.sortedBy { it.ordinal }.joinToString("·") { it.label })
                            }
                            state.filter.selectedPos?.let { add(it.labelKo) }
                            if (state.filter.targetFilter != TargetFilter.ALL) add(state.filter.targetFilter.label)
                            if (state.filter.memorizedFilter != MemorizedFilter.ALL) add(state.filter.memorizedFilter.label)
                            if (state.filter.sourceFilter != SourceFilter.ALL) add(state.filter.sourceFilter.label)
                            if (state.filter.sort != WordSort.EXPRESSION) add("정렬: ${state.filter.sort.label}")
                        }.joinToString(" · ")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "적용 필터: $activeSummary",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = viewModel::resetFilters,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text("초기화", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val isAllJlptSelected = state.filter.selectedJlpt.size == JlptLevel.entries.size
                        item {
                            FilterChip(
                                selected = isAllJlptSelected,
                                onClick = {
                                    viewModel.updateFilter { it.copy(selectedJlpt = JlptLevel.entries.toSet()) }
                                    coroutineScope.launch { listState.scrollToItem(0) }
                                },
                                label = { Text("전체") }
                            )
                        }
                        items(JlptLevel.graded) { lv ->
                            val isOnlyThis = state.filter.selectedJlpt.size == 1 && lv in state.filter.selectedJlpt
                            FilterChip(
                                selected = isOnlyThis,
                                onClick = {
                                    viewModel.updateFilter {
                                        it.copy(
                                            selectedJlpt = if (isOnlyThis) JlptLevel.entries.toSet() else setOf(lv)
                                        )
                                    }
                                    coroutineScope.launch { listState.scrollToItem(0) }
                                },
                                label = { Text(lv.label) }
                            )
                        }
                    }

                    // 활성 필터 요약 칩
                    if (showFilterSummaryRow) {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            state.activeWordbookName?.let { wbName ->
                                val wbId = state.filter.activeWordbookId
                                FilterChip(
                                    selected = true,
                                    onClick = { viewModel.selectWordbookFilter(null) },
                                    label = { Text("단어장: $wbName ✕") }
                                )
                                if (wbId != null && state.words.isNotEmpty()) {
                                    FilterChip(
                                        selected = false,
                                        onClick = { onStartWordbookStudy(wbId, wbName) },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Outlined.PlayArrow,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        label = { Text("이 단어장 암기") }
                                    )
                                    FilterChip(
                                        selected = false,
                                        onClick = { onStartWordbookQuiz(wbId, wbName) },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Outlined.Quiz,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        label = { Text("이 단어장 퀴즈") }
                                    )
                                }
                            }
                            if (hasNonQuickJlptFilter) {
                                val jlptLabel = state.filter.selectedJlpt
                                    .sortedBy { it.ordinal }
                                    .joinToString("·") { it.label }
                                FilterChip(
                                    selected = true,
                                    onClick = {
                                        viewModel.updateFilter { it.copy(selectedJlpt = JlptLevel.entries.toSet()) }
                                    },
                                    label = { Text("$jlptLabel ✕") }
                                )
                            }
                            state.filter.selectedPos?.let { pos ->
                                FilterChip(
                                    selected = true,
                                    onClick = { viewModel.updateFilter { it.copy(selectedPos = null) } },
                                    label = { Text("${pos.labelKo} ✕") }
                                )
                            }
                            if (state.filter.targetFilter != TargetFilter.ALL) {
                                FilterChip(
                                    selected = true,
                                    onClick = { viewModel.updateFilter { it.copy(targetFilter = TargetFilter.ALL) } },
                                    label = { Text("${state.filter.targetFilter.label} ✕") }
                                )
                            }
                            if (state.filter.memorizedFilter != MemorizedFilter.ALL) {
                                FilterChip(
                                    selected = true,
                                    onClick = { viewModel.updateFilter { it.copy(memorizedFilter = MemorizedFilter.ALL) } },
                                    label = { Text("${state.filter.memorizedFilter.label} ✕") }
                                )
                            }
                            if (state.filter.sourceFilter != SourceFilter.ALL) {
                                FilterChip(
                                    selected = true,
                                    onClick = { viewModel.updateFilter { it.copy(sourceFilter = SourceFilter.ALL) } },
                                    label = { Text("${state.filter.sourceFilter.label} ✕") }
                                )
                            }
                            if (state.filter.sort != WordSort.EXPRESSION) {
                                FilterChip(
                                    selected = true,
                                    onClick = { viewModel.updateFilter { it.copy(sort = WordSort.EXPRESSION) } },
                                    label = { Text("정렬: ${state.filter.sort.label} ✕") }
                                )
                            }
                            TextButton(onClick = viewModel::resetFilters) {
                                Text("필터 초기화")
                            }
                        }
                    }
                }

                // 목록 가리기 활성 상태 바
                if (maskMode != ListMaskMode.NONE) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .padding(end = 6.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.VisibilityOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = maskMode.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                            TextButton(
                                onClick = {
                                    maskMode = if (maskMode == ListMaskMode.HIDE_MEANING) {
                                        ListMaskMode.HIDE_JAPANESE
                                    } else {
                                        ListMaskMode.HIDE_MEANING
                                    }
                                    revealedWordIds = emptySet()
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.heightIn(min = 32.dp)
                            ) {
                                Text(
                                    text = if (maskMode == ListMaskMode.HIDE_MEANING) "일본어 가리기" else "뜻 가리기",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (revealedWordIds.isNotEmpty()) {
                                TextButton(
                                    onClick = { revealedWordIds = emptySet() },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.heightIn(min = 32.dp)
                                ) {
                                    Text(
                                        text = "다시 가리기 (${revealedWordIds.size})",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                            TextButton(
                                onClick = {
                                    maskMode = ListMaskMode.NONE
                                    revealedWordIds = emptySet()
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.heightIn(min = 32.dp)
                            ) {
                                Text("해제", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                if (state.words.isEmpty()) {
                    val activeWbName = state.activeWordbookName
                    val trimmedQuery = state.filter.query.trim()
                    val hasOtherThanWordbookFilter = trimmedQuery.isNotEmpty() ||
                        state.filter.selectedJlpt.size < JlptLevel.entries.size ||
                        state.filter.selectedPos != null ||
                        state.filter.targetFilter != TargetFilter.ALL ||
                        state.filter.memorizedFilter != MemorizedFilter.ALL ||
                        state.filter.sourceFilter != SourceFilter.ALL
                    val isEmptyWordbook = activeWbName != null && !hasOtherThanWordbookFilter
                    val isQueryOnlyEmpty = activeWbName == null && trimmedQuery.isNotEmpty() && !hasActiveFilters
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .imePadding()
                            .verticalScroll(rememberScrollState()),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyStateView(
                            title = when {
                                isEmptyWordbook -> "'${activeWbName}' 단어장이 비어 있습니다"
                                isQueryOnlyEmpty -> "'${trimmedQuery}' 검색 결과가 없습니다"
                                else -> "조건에 맞는 단어가 없습니다"
                            },
                            subtitle = when {
                                isEmptyWordbook -> "새 단어를 등록해 이 단어장에 담거나 전체 검색에서 단어를 추가해 보세요."
                                isQueryOnlyEmpty -> "사전에 없는 단어라면 나만의 단어로 바로 등록할 수 있습니다."
                                else -> "검색어나 필터를 완화하거나 우측 하단 + 버튼으로 새 단어를 등록해 보세요."
                            },
                            actionLabel = when {
                                isEmptyWordbook -> "이 단어장에 새 단어 등록"
                                isQueryOnlyEmpty -> "'${trimmedQuery}' 내 단어로 등록"
                                else -> "필터 초기화"
                            },
                            onAction = {
                                when {
                                    isEmptyWordbook -> {
                                        addWordPrefillQuery = ""
                                        showAddWordDialog = true
                                    }
                                    isQueryOnlyEmpty -> {
                                        addWordPrefillQuery = trimmedQuery
                                        showAddWordDialog = true
                                    }
                                    else -> viewModel.resetFilters()
                                }
                            }
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 140.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .imePadding()
                    ) {
                        items(state.words, key = { it.id }) { word ->
                            val inWordbookFilter = state.filter.activeWordbookId != null
                            val isInAnyWordbook = word.id in state.wordbookWordIds
                            WordListRow(
                                word = word,
                                isInWordbookFilter = inWordbookFilter,
                                isInAnyWordbook = isInAnyWordbook,
                                maskMode = maskMode,
                                isRevealed = word.id in revealedWordIds,
                                onToggleReveal = {
                                    revealedWordIds = if (word.id in revealedWordIds) {
                                        revealedWordIds - word.id
                                    } else {
                                        revealedWordIds + word.id
                                    }
                                },
                                onClick = {
                                    if (state.filter.query.isNotBlank()) {
                                        viewModel.saveRecentSearch(state.filter.query)
                                    }
                                    onOpenDetail(viewModel.prepareDetailNavigation(word.id))
                                },
                                onSpeak = { viewModel.speak(word) },
                                onSpeakSlow = { viewModel.speak(word, slow = true) },
                                onWordbookAction = {
                                    if (inWordbookFilter) {
                                        viewModel.removeWordFromActiveWordbook(word)
                                    } else {
                                        pickerWordId = word.id
                                    }
                                },
                                onToggleTarget = { viewModel.toggleTarget(word) },
                                onToggleMemorized = { viewModel.toggleMemorized(word) }
                            )
                        }
                    }
                }
            } else {
                // 나만의 단어장 탭
                if (state.wordbooks.isEmpty()) {
                    EmptyStateView(
                        title = "나만의 단어장이 아직 없습니다",
                        subtitle = "우측 하단 + 버튼을 눌러 '시험 직전 복습', '여행 회화' 같은 주제별 단어장을 만들어 보세요.",
                        actionLabel = "첫 단어장 만들기",
                        onAction = { showCreateWordbookDialog = true },
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(state.wordbooks, key = { it.id }) { wb ->
                            ElevatedCard(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.resetToWordbook(wb.id)
                                        selectedTab = 0
                                        coroutineScope.launch { listState.scrollToItem(0) }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Icons.Outlined.Book, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = wb.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (wb.description.isNotBlank()) {
                                            Text(
                                                text = wb.description,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        val wbPct = if (wb.wordCount > 0) (wb.memorizedCount * 100) / wb.wordCount else 0
                                        Text(
                                            text = if (wb.wordCount > 0) {
                                                "${wb.wordCount}단어 · 암기 ${wb.memorizedCount} ($wbPct%)"
                                            } else {
                                                "0단어"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        if (wb.wordCount > 0) {
                                            Spacer(Modifier.height(6.dp))
                                            LinearProgressIndicator(
                                                progress = { (wb.memorizedCount.toFloat() / wb.wordCount).coerceIn(0f, 1f) },
                                                color = if (wb.memorizedCount >= wb.wordCount) {
                                                    LocalKotobaColors.current.success
                                                } else {
                                                    MaterialTheme.colorScheme.primary
                                                },
                                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(6.dp)
                                                    .clip(RoundedCornerShape(999.dp))
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { onStartWordbookStudy(wb.id, wb.name) },
                                        enabled = wb.wordCount > 0
                                    ) {
                                        Icon(
                                            Icons.Outlined.PlayArrow,
                                            contentDescription = "바로 암기 시작",
                                            tint = if (wb.wordCount > 0) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                        )
                                    }
                                    var wbMenuExpanded by remember(wb.id) { mutableStateOf(false) }
                                    Box {
                                        IconButton(onClick = { wbMenuExpanded = true }) {
                                            Icon(Icons.Outlined.MoreVert, contentDescription = "단어장 메뉴")
                                        }
                                        DropdownMenu(
                                            expanded = wbMenuExpanded,
                                            onDismissRequest = { wbMenuExpanded = false }
                                        ) {
                                            DropdownMenuItem(
                                                leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                                                text = { Text("단어장 수정") },
                                                onClick = {
                                                    wbMenuExpanded = false
                                                    editingWordbookId = wb.id
                                                }
                                            )
                                            DropdownMenuItem(
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Outlined.DeleteOutline,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.error
                                                    )
                                                },
                                                text = { Text("단어장 삭제", color = MaterialTheme.colorScheme.error) },
                                                onClick = {
                                                    wbMenuExpanded = false
                                                    deletingWordbookId = wb.id
                                                }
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
    }

    pendingBulkAction?.let { action ->
        val description = when (action) {
            BulkAction.REMEMORIZE -> "현재 표시된 ${state.words.size}개 단어를 모두 미암기(재암기) 상태로 되돌릴까요?\n누적 암기 횟수는 유지됩니다."
            BulkAction.MARK_MEMORIZED -> "현재 표시된 ${state.words.size}개 단어를 모두 암기완료 처리할까요?"
            BulkAction.UNSET_TARGET -> "현재 표시된 ${state.words.size}개 단어를 암기대상에서 해제할까요?"
        }
        AlertDialog(
            onDismissRequest = { pendingBulkAction = null },
            title = { Text(action.title) },
            text = { Text(description) },
            confirmButton = {
                TextButton(onClick = {
                    pendingBulkAction = null
                    when (action) {
                        BulkAction.REMEMORIZE -> viewModel.bulkRememorizeFiltered()
                        BulkAction.MARK_MEMORIZED -> viewModel.bulkMemorizeCompletedFiltered()
                        BulkAction.UNSET_TARGET -> viewModel.bulkSetTargetFiltered(isTarget = false)
                    }
                }) { Text(action.confirmLabel) }
            },
            dismissButton = {
                TextButton(onClick = { pendingBulkAction = null }) { Text("취소") }
            }
        )
    }

    deletingWordbook?.let { wb ->
        AlertDialog(
            onDismissRequest = { deletingWordbookId = null },
            title = { Text("단어장 삭제") },
            text = {
                Text("'${wb.name}' 단어장(${wb.wordCount}단어)을 삭제할까요?\n단어장에 담긴 단어 자체와 암기 기록은 유지됩니다.")
            },
            confirmButton = {
                TextButton(onClick = {
                    deletingWordbookId = null
                    viewModel.deleteWordbook(wb.id)
                }) { Text("삭제", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deletingWordbookId = null }) { Text("취소") }
            }
        )
    }

    if (showFilterDialog) {
        VocabularyFilterBottomSheet(
            filter = state.filter,
            countMatching = viewModel::countMatching,
            onDismiss = { showFilterDialog = false },
            onApply = { newFilter ->
                viewModel.updateFilter { newFilter }
                showFilterDialog = false
            }
        )
    }

    if (showTargetChoiceDialog) {
        AlertDialog(
            onDismissRequest = { showTargetChoiceDialog = false },
            title = { Text("검색 결과 암기대상 설정") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "검색 결과에 포함되지 않은 나머지 단어들의 암기대상을 해제할까요?"
                    )
                    Button(
                        onClick = {
                            showTargetChoiceDialog = false
                            viewModel.bulkSetTargetFiltered(isTarget = true, clearOthersFirst = true)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("나머지 해제 후 ${state.words.size}개만 설정")
                    }
                    OutlinedButton(
                        onClick = {
                            showTargetChoiceDialog = false
                            viewModel.bulkSetTargetFiltered(isTarget = true, clearOthersFirst = false)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("기존 유지하고 ${state.words.size}개 추가")
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showTargetChoiceDialog = false }) { Text("취소") }
            }
        )
    }

    if (showBulkWordbookDialog) {
        var newWordbookName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBulkWordbookDialog = false },
            title = { Text("검색 결과 (${state.words.size}개) 단어장에 담기") },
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
                                            viewModel.bulkAddFilteredToWordbook(wb.id, wb.name)
                                            showBulkWordbookDialog = false
                                        }
                                ) {
                                    Text("${wb.name} (${wb.wordCount}단어)", modifier = Modifier.padding(12.dp), fontWeight = FontWeight.Medium)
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
                                    viewModel.createWordbookAndAddFiltered(newWordbookName)
                                    showBulkWordbookDialog = false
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
                                    viewModel.createWordbookAndAddFiltered(newWordbookName)
                                    showBulkWordbookDialog = false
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
                TextButton(onClick = { showBulkWordbookDialog = false }) { Text("닫기") }
            }
        )
    }

    if (showAddWordDialog) {
        val prefill = addWordPrefillQuery.trim()
        val isJpPrefill = prefill.isNotEmpty() && containsJapaneseChar(prefill)
        WordEditorDialog(
            editingWord = null,
            wordbooks = state.wordbooks,
            initialWordbookId = state.filter.activeWordbookId,
            initialExpression = if (isJpPrefill) prefill else "",
            initialMeaning = if (!isJpPrefill && prefill.isNotEmpty()) prefill else "",
            onDismiss = {
                showAddWordDialog = false
                addWordPrefillQuery = ""
            },
            onSave = { payload ->
                viewModel.addUserWord(payload)
                showAddWordDialog = false
                addWordPrefillQuery = ""
            }
        )
    }

    pickerWordId?.let { wordId ->
        WordbookPickerDialog(
            wordbooks = state.wordbooks,
            selectedIds = pickerWordbookIds,
            onToggle = { wbId, add -> viewModel.toggleWordInWordbook(wbId, wordId, add) },
            onCreateWordbook = { name -> viewModel.createWordbookAndAddWord(name, wordId) },
            onDismiss = { pickerWordId = null }
        )
    }

    if (showCreateWordbookDialog || editingWordbook != null) {
        val target = editingWordbook
        val dialogKey = target?.id
        var name by rememberSaveable(dialogKey) { mutableStateOf(target?.name.orEmpty()) }
        var desc by rememberSaveable(dialogKey) { mutableStateOf(target?.description.orEmpty()) }
        var showDiscardConfirm by remember { mutableStateOf(false) }
        val hasChanges = if (target == null) {
            name.isNotBlank() || desc.isNotBlank()
        } else {
            name != target.name || desc != target.description
        }
        val requestDismiss = {
            if (hasChanges) {
                showDiscardConfirm = true
            } else {
                showCreateWordbookDialog = false
                editingWordbookId = null
            }
        }

        AlertDialog(
            onDismissRequest = requestDismiss,
            properties = DialogProperties(dismissOnClickOutside = !hasChanges),
            title = { Text(if (target == null) "새 단어장 만들기" else "단어장 수정") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("단어장 이름 *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = desc,
                        onValueChange = { desc = it },
                        label = { Text("설명 (선택)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (name.isNotBlank()) {
                                    if (target == null) viewModel.createWordbook(name, desc)
                                    else viewModel.renameWordbook(target.id, name, desc)
                                    showCreateWordbookDialog = false
                                    editingWordbookId = null
                                }
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        if (target == null) viewModel.createWordbook(name, desc)
                        else viewModel.renameWordbook(target.id, name, desc)
                        showCreateWordbookDialog = false
                        editingWordbookId = null
                    }
                ) { Text("저장") }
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
                    showCreateWordbookDialog = false
                    editingWordbookId = null
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordListRow(
    word: WordWithState,
    isInWordbookFilter: Boolean,
    isInAnyWordbook: Boolean,
    maskMode: ListMaskMode,
    isRevealed: Boolean,
    onToggleReveal: () -> Unit,
    onClick: () -> Unit,
    onSpeak: () -> Unit,
    onSpeakSlow: () -> Unit,
    onWordbookAction: () -> Unit,
    onToggleTarget: () -> Unit,
    onToggleMemorized: () -> Unit
) {
    val jpFont = LocalJapaneseFontFamily.current
    val successColor = LocalKotobaColors.current.success
    val hideJapanese = maskMode == ListMaskMode.HIDE_JAPANESE && !isRevealed
    val hideMeaning = maskMode == ListMaskMode.HIDE_MEANING && !isRevealed

    val isHidden = hideJapanese || hideMeaning

    ElevatedCard(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = if (isHidden) onToggleReveal else onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (hideJapanese) {
                    Surface(
                        onClick = onToggleReveal,
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 36.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "일본어 · 탭하여 확인",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = if (maskMode == ListMaskMode.HIDE_JAPANESE) {
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onToggleReveal)
                        } else Modifier
                    ) {
                        Text(
                            text = word.expression,
                            fontSize = 18.sp,
                            fontFamily = jpFont,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        if (word.reading != word.expression) {
                            Text(
                                text = word.reading,
                                fontSize = 13.sp,
                                fontFamily = jpFont,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(3.dp))
                if (hideMeaning) {
                    Surface(
                        onClick = onToggleReveal,
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 36.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "뜻 · 탭하여 확인",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Text(
                        text = word.meaning,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (maskMode == ListMaskMode.HIDE_MEANING) {
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onToggleReveal)
                        } else Modifier
                    )
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    JlptBadge(word.jlptLevel, modifier = Modifier.align(Alignment.CenterVertically))
                    SourceBadge(word.source, modifier = Modifier.align(Alignment.CenterVertically))
                    Surface(
                        onClick = onToggleTarget,
                        shape = RoundedCornerShape(999.dp),
                        color = if (word.isTarget) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .heightIn(min = 36.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (word.isTarget) "대상" else "비대상",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (word.isTarget) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Surface(
                        onClick = onToggleMemorized,
                        shape = RoundedCornerShape(999.dp),
                        color = if (word.isMemorized) successColor.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .heightIn(min = 36.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            if (word.isMemorized) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = successColor, modifier = Modifier.size(12.dp))
                                Spacer(Modifier.width(3.dp))
                            }
                            Text(
                                text = if (word.isMemorized) "완료 ${word.memorizedCount}" else "미암기",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (word.isMemorized) successColor else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onWordbookAction) {
                    Icon(
                        imageVector = when {
                            isInWordbookFilter -> Icons.Outlined.BookmarkRemove
                            isInAnyWordbook -> Icons.Filled.Bookmark
                            else -> Icons.Outlined.BookmarkAdd
                        },
                        contentDescription = when {
                            isInWordbookFilter -> "단어장에서 제거"
                            isInAnyWordbook -> "단어장 관리"
                            else -> "단어장에 담기"
                        },
                        tint = when {
                            isInWordbookFilter -> MaterialTheme.colorScheme.error
                            isInAnyWordbook -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
                SlowableTtsButton(
                    onSpeak = onSpeak,
                    onSpeakSlow = onSpeakSlow,
                    contentDescription = "발음 듣기",
                    tonal = false,
                    iconSize = 24.dp,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun VocabularyFilterBottomSheet(
    filter: VocabularyFilter,
    countMatching: (VocabularyFilter) -> Int,
    onDismiss: () -> Unit,
    onApply: (VocabularyFilter) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var jlptSet by remember { mutableStateOf(filter.selectedJlpt) }
    var pos by remember { mutableStateOf(filter.selectedPos) }
    var target by remember { mutableStateOf(filter.targetFilter) }
    var mem by remember { mutableStateOf(filter.memorizedFilter) }
    var src by remember { mutableStateOf(filter.sourceFilter) }
    var sort by remember { mutableStateOf(filter.sort) }

    val draftFilter = filter.copy(
        selectedJlpt = jlptSet,
        selectedPos = pos,
        targetFilter = target,
        memorizedFilter = mem,
        sourceFilter = src,
        sort = sort
    )
    val previewCount = remember(draftFilter) { countMatching(draftFilter) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "검색 필터 및 정렬",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "닫기")
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("JLPT 급수", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val isAllJlpt = jlptSet.size == JlptLevel.entries.size
                    FilterChip(
                        selected = isAllJlpt,
                        onClick = { jlptSet = JlptLevel.entries.toSet() },
                        label = { Text("전체") }
                    )
                    JlptLevel.entries.forEach { lv ->
                        val selected = !isAllJlpt && lv in jlptSet
                        FilterChip(
                            selected = selected,
                            onClick = {
                                jlptSet = when {
                                    isAllJlpt -> setOf(lv)
                                    selected -> (jlptSet - lv).ifEmpty { JlptLevel.entries.toSet() }
                                    else -> jlptSet + lv
                                }
                            },
                            label = { Text(lv.label) }
                        )
                    }
                }

                Text("암기대상 여부", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TargetFilter.entries.forEach { t ->
                        FilterChip(selected = target == t, onClick = { target = t }, label = { Text(t.label) })
                    }
                }

                Text("암기완료 여부", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MemorizedFilter.entries.forEach { m ->
                        FilterChip(selected = mem == m, onClick = { mem = m }, label = { Text(m.label) })
                    }
                }

                Text("단어 출처", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SourceFilter.entries.forEach { s ->
                        FilterChip(selected = src == s, onClick = { src = s }, label = { Text(s.label) })
                    }
                }

                Text("품사", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(selected = pos == null, onClick = { pos = null }, label = { Text("전체") })
                    listOf(
                        PartOfSpeech.NOUN, PartOfSpeech.VERB, PartOfSpeech.ADJ_I,
                        PartOfSpeech.ADJ_NA, PartOfSpeech.ADV, PartOfSpeech.EXPR, PartOfSpeech.OTHER
                    ).forEach { p ->
                        FilterChip(selected = pos == p, onClick = { pos = p }, label = { Text(p.labelKo) })
                    }
                }

                Text("정렬", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    WordSort.entries.forEach { s ->
                        FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(s.label) })
                    }
                }
            }

            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        jlptSet = JlptLevel.entries.toSet()
                        pos = null
                        target = TargetFilter.ALL
                        mem = MemorizedFilter.ALL
                        src = SourceFilter.ALL
                        sort = WordSort.EXPRESSION
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.height(50.dp)
                ) {
                    Text("초기화")
                }
                Button(
                    onClick = { onApply(draftFilter) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Text(
                        text = if (previewCount > 0) "${previewCount}개 단어 보기" else "조건에 맞는 단어 없음 (0개)",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun containsJapaneseChar(text: String): Boolean = text.any { ch ->
    val code = ch.code
    ch in '\u3040'..'\u309F' || // 히라가나
        ch in '\u30A0'..'\u30FF' || // 가타카나
        code in 0x4E00..0x9FAF || // CJK 통합 한자
        code in 0x3400..0x4DBF || // CJK 확장 A 한자
        ch == '\u3005' || ch == '\u30FC' // 반복 부호(々), 장음 부호(ー)
}
