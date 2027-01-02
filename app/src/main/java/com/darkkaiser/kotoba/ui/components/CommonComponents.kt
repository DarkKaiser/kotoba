package com.darkkaiser.kotoba.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.darkkaiser.kotoba.core.furigana.FuriganaParser
import com.darkkaiser.kotoba.core.furigana.FuriganaToken
import com.darkkaiser.kotoba.core.model.JlptLevel
import com.darkkaiser.kotoba.core.model.PartOfSpeech
import com.darkkaiser.kotoba.data.local.dao.WordWithState
import com.darkkaiser.kotoba.data.local.dao.WordbookSummary
import com.darkkaiser.kotoba.ui.theme.LocalJapaneseFontFamily
import com.darkkaiser.kotoba.ui.theme.LocalKotobaColors

@Composable
fun jlptColor(level: JlptLevel): Color {
    val colors = LocalKotobaColors.current
    return when (level) {
        JlptLevel.N5 -> colors.jlptN5
        JlptLevel.N4 -> colors.jlptN4
        JlptLevel.N3 -> colors.jlptN3
        JlptLevel.N2 -> colors.jlptN2
        JlptLevel.N1 -> colors.jlptN1
        JlptLevel.NONE -> colors.jlptNone
    }
}

@Composable
fun JlptBadge(
    levelCode: String,
    modifier: Modifier = Modifier
) {
    val level = JlptLevel.fromCode(levelCode)
    val tint = jlptColor(level)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = tint.copy(alpha = 0.14f)
    ) {
        Text(
            text = level.label,
            color = tint,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun SourceBadge(
    source: String,
    modifier: Modifier = Modifier
) {
    if (source != "USER") return
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Text(
            text = "내 단어",
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FuriganaText(
    sentenceRuby: String,
    showFurigana: Boolean = true,
    baseFontSize: TextUnit = 16.sp,
    rubyFontSize: TextUnit = 10.sp,
    modifier: Modifier = Modifier
) {
    val tokens = remember(sentenceRuby) { FuriganaParser.parse(sentenceRuby) }
    val jpFont = LocalJapaneseFontFamily.current

    if (!showFurigana) {
        Text(
            text = remember(sentenceRuby) { FuriganaParser.toPlainJapanese(sentenceRuby) },
            fontSize = baseFontSize,
            fontFamily = jpFont,
            color = MaterialTheme.colorScheme.onSurface,
            lineHeight = (baseFontSize.value * 1.6f).sp,
            modifier = modifier
        )
        return
    }

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.Start,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (token in tokens) {
            when (token) {
                is FuriganaToken.Plain -> {
                    // 글자/청크 단위로 배치해 자연스러운 줄바꿈 지원
                    token.text.forEach { ch ->
                        if (ch == '\n' || ch == '\r') return@forEach
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = " ",
                                fontSize = rubyFontSize,
                                lineHeight = (rubyFontSize.value * 1.15f).sp
                            )
                            Text(
                                text = ch.toString(),
                                fontSize = baseFontSize,
                                fontFamily = jpFont,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                is FuriganaToken.Ruby -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 0.5.dp)
                    ) {
                        Text(
                            text = token.reading,
                            fontSize = rubyFontSize,
                            lineHeight = (rubyFontSize.value * 1.15f).sp,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                        Text(
                            text = token.base,
                            fontSize = baseFontSize,
                            fontFamily = jpFont,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyStateView(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

data class WordEditorPayload(
    val expression: String,
    val reading: String,
    val meaning: String,
    val jlptLevel: JlptLevel,
    val posCodes: String,
    val memo: String,
    val exampleSentenceRuby: String = "",
    val exampleTranslation: String = "",
    val wordbookId: Long? = null
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WordEditorDialog(
    editingWord: WordWithState? = null,
    wordbooks: List<WordbookSummary> = emptyList(),
    initialWordbookId: Long? = null,
    initialExpression: String = "",
    initialMeaning: String = "",
    onDismiss: () -> Unit,
    onSave: (WordEditorPayload) -> Unit
) {
    val isEditing = editingWord != null
    val isMasterWord = editingWord?.source == "MASTER"
    val focusManager = LocalFocusManager.current
    val dialogKey = editingWord?.id

    var expression by rememberSaveable(dialogKey, initialExpression) {
        mutableStateOf(editingWord?.expression ?: initialExpression)
    }
    var reading by rememberSaveable(dialogKey) { mutableStateOf(editingWord?.reading.orEmpty()) }
    var meaning by rememberSaveable(dialogKey, initialMeaning) {
        mutableStateOf(editingWord?.meaning ?: initialMeaning)
    }
    var selectedJlptCode by rememberSaveable(dialogKey) {
        mutableStateOf(editingWord?.jlptLevel ?: JlptLevel.NONE.code)
    }
    var selectedPosCsv by rememberSaveable(dialogKey) {
        mutableStateOf(
            if (editingWord != null) PartOfSpeech.parseList(editingWord.posCodes).joinToString(",") { it.code }
            else PartOfSpeech.NOUN.code
        )
    }
    var memo by rememberSaveable(dialogKey) { mutableStateOf(editingWord?.personalMemo.orEmpty()) }
    var exJa by rememberSaveable(dialogKey) { mutableStateOf("") }
    var exKo by rememberSaveable(dialogKey) { mutableStateOf("") }
    var selectedWordbookId by rememberSaveable(dialogKey, initialWordbookId) {
        mutableStateOf(
            initialWordbookId?.takeIf { id -> wordbooks.any { it.id == id } }
        )
    }

    val initialPosCsv = remember(dialogKey) {
        if (editingWord != null) PartOfSpeech.parseList(editingWord.posCodes).joinToString(",") { it.code }
        else PartOfSpeech.NOUN.code
    }
    var showDiscardConfirm by remember { mutableStateOf(false) }

    val selectedJlpt = JlptLevel.fromCode(selectedJlptCode)
    val selectedPos = PartOfSpeech.parseList(selectedPosCsv).toSet()
    val isExprKanaOnly = !isMasterWord && isKanaOnly(expression)
    val effectiveReading = if (reading.isBlank() && isExprKanaOnly) expression.trim() else reading.trim()
    val hasPartialExample = !isEditing && (exJa.isNotBlank() xor exKo.isNotBlank())
    val missingRequiredFields = if (isMasterWord) {
        emptyList()
    } else {
        buildList {
            if (expression.isBlank()) add("표기")
            if (effectiveReading.isBlank()) add("읽기")
            if (meaning.isBlank()) add("한국어 뜻")
        }
    }
    val canSave = missingRequiredFields.isEmpty() && !hasPartialExample
    val hasChanges = if (!isEditing) {
        expression != initialExpression || reading.isNotBlank() || meaning != initialMeaning ||
            memo.isNotBlank() || exJa.isNotBlank() || exKo.isNotBlank()
    } else {
        expression != editingWord?.expression.orEmpty() ||
            reading != editingWord?.reading.orEmpty() ||
            meaning != editingWord?.meaning.orEmpty() ||
            memo != editingWord?.personalMemo.orEmpty() ||
            (!isMasterWord && selectedJlptCode != (editingWord?.jlptLevel ?: JlptLevel.NONE.code)) ||
            (!isMasterWord && selectedPosCsv != initialPosCsv)
    }

    val requestDismiss = {
        if (hasChanges) showDiscardConfirm = true else onDismiss()
    }

    AlertDialog(
        onDismissRequest = requestDismiss,
        properties = DialogProperties(dismissOnClickOutside = !hasChanges),
        title = {
            Text(
                text = when {
                    !isEditing -> "나만의 단어 등록"
                    isMasterWord -> "개인 메모 편집"
                    else -> "내 단어 수정"
                },
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!isMasterWord) {
                    OutlinedTextField(
                        value = expression,
                        onValueChange = { expression = it },
                        label = { Text("단어 표기 (한자/가나) *") },
                        placeholder = { Text("예: 図書館") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = reading,
                        onValueChange = { reading = it },
                        label = {
                            Text(if (isExprKanaOnly) "읽기 (가나 단어는 생략 가능)" else "읽기 (히라가나/가타카나) *")
                        },
                        placeholder = { Text("예: としょかん") },
                        supportingText = if (isExprKanaOnly && reading.isBlank()) {
                            { Text("비워두면 표기('${expression.trim()}')와 동일하게 저장됩니다.") }
                        } else null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = meaning,
                        onValueChange = { meaning = it },
                        label = { Text("한국어 뜻 *") },
                        placeholder = { Text("예: 도서관") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("JLPT 급수 (선택)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        JlptLevel.entries.forEach { lv ->
                            FilterChip(
                                selected = selectedJlpt == lv,
                                onClick = { selectedJlptCode = lv.code },
                                label = { Text(lv.label) }
                            )
                        }
                    }

                    Text("품사 (선택)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            PartOfSpeech.NOUN, PartOfSpeech.VERB, PartOfSpeech.ADJ_I,
                            PartOfSpeech.ADJ_NA, PartOfSpeech.ADV, PartOfSpeech.EXPR, PartOfSpeech.OTHER
                        ).forEach { pos ->
                            val isSel = pos in selectedPos
                            FilterChip(
                                selected = isSel,
                                onClick = {
                                    val next = if (isSel && selectedPos.size > 1) selectedPos - pos else selectedPos + pos
                                    selectedPosCsv = next.joinToString(",") { it.code }
                                },
                                label = { Text(pos.labelKo) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = memo,
                    onValueChange = { memo = it },
                    label = { Text("개인 암기 메모 (선택)") },
                    placeholder = { Text("헷갈리는 포인트나 나만의 연상 팁") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )

                if (!isEditing) {
                    val missingExJa = hasPartialExample && exJa.isBlank()
                    val missingExKo = hasPartialExample && exKo.isBlank()
                    OutlinedTextField(
                        value = exJa,
                        onValueChange = { exJa = it.replace('\n', ' ').replace('\r', ' ') },
                        label = { Text("예문 일본어 (선택 · {한자|가나} 지원)") },
                        placeholder = { Text("예: {図書館|としょかん}で{勉強|べんきょう}します。") },
                        singleLine = true,
                        isError = missingExJa,
                        supportingText = if (missingExJa) {
                            { Text("예문을 저장하려면 일본어와 한국어 뜻을 모두 입력해 주세요.") }
                        } else null,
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
                        label = { Text("예문 한국어 뜻 (선택)") },
                        placeholder = { Text("예: 도서관에서 공부합니다.") },
                        singleLine = true,
                        isError = missingExKo,
                        supportingText = if (missingExKo) {
                            { Text("예문을 저장하려면 일본어와 한국어 뜻을 모두 입력해 주세요.") }
                        } else null,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (wordbooks.isNotEmpty()) {
                        Text("담을 단어장 (선택)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = selectedWordbookId == null,
                                onClick = { selectedWordbookId = null },
                                label = { Text("선택 안 함") }
                            )
                            wordbooks.forEach { wb ->
                                FilterChip(
                                    selected = selectedWordbookId == wb.id,
                                    onClick = { selectedWordbookId = wb.id },
                                    label = { Text(wb.name) }
                                )
                            }
                        }
                    }
                }

                if (missingRequiredFields.isNotEmpty()) {
                    Text(
                        text = "필수 항목(${missingRequiredFields.joinToString("·")})을 입력하면 저장할 수 있습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    onSave(
                        WordEditorPayload(
                            expression = expression.trim(),
                            reading = effectiveReading,
                            meaning = meaning.trim(),
                            jlptLevel = selectedJlpt,
                            posCodes = selectedPos.joinToString(",") { it.code },
                            memo = memo.trim(),
                            exampleSentenceRuby = exJa.trim(),
                            exampleTranslation = exKo.trim(),
                            wordbookId = selectedWordbookId
                        )
                    )
                }
            ) {
                Text("저장")
            }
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
                onDismiss()
            }
        )
    }
}

@Composable
fun DiscardChangesDialog(
    onKeepEditing: () -> Unit,
    onDiscard: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onKeepEditing,
        title = { Text("작성 중인 내용을 버릴까요?") },
        text = { Text("저장하지 않은 변경사항은 사라집니다.") },
        confirmButton = {
            TextButton(onClick = onDiscard) {
                Text("버리기", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onKeepEditing) { Text("계속 작성") }
        }
    )
}

@Composable
fun WordbookPickerDialog(
    wordbooks: List<WordbookSummary>,
    selectedIds: Set<Long>,
    onToggle: (Long, Boolean) -> Unit,
    onCreateWordbook: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("나만의 단어장에 담기", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (wordbooks.isEmpty()) {
                    Text(
                        "아직 만든 단어장이 없습니다. 아래에서 바로 새 단어장을 만들어 보세요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        wordbooks.forEach { wb ->
                            val checked = wb.id in selectedIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onToggle(wb.id, !checked) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = checked, onCheckedChange = { onToggle(wb.id, it) })
                                Spacer(Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(wb.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    Text("${wb.wordCount}단어", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = { Text("새 단어장 이름") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            if (newName.isNotBlank()) {
                                onCreateWordbook(newName.trim())
                                newName = ""
                            }
                        }),
                        modifier = Modifier.weight(1f)
                    )
                    val canCreate = newName.isNotBlank()
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (canCreate) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .size(48.dp)
                            .clickable(enabled = canCreate) {
                                onCreateWordbook(newName.trim())
                                newName = ""
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Outlined.Add,
                                contentDescription = "생성",
                                tint = if (canCreate) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("완료") }
        }
    )
}

private fun isKanaOnly(text: String): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return false
    var hasKana = false
    for (ch in trimmed) {
        when {
            ch in '\u3040'..'\u309F' || ch in '\u30A0'..'\u30FF' || ch == '\u30FC' -> hasKana = true
            ch == ' ' || ch == '\u3000' || ch == '\u30FB' || ch == '・' -> Unit
            else -> return false
        }
    }
    return hasKana
}

/**
 * 탭하면 일반 속도, 길게 누르면 느린 배속(0.65x)으로 발음을 재생하는 버튼입니다.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SlowableTtsButton(
    onSpeak: () -> Unit,
    onSpeakSlow: () -> Unit,
    contentDescription: String = "발음 듣기",
    tonal: Boolean = true,
    iconSize: Dp = 20.dp,
    tint: Color = if (tonal) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val containerColor = if (tonal) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = contentDescription,
                onLongClickLabel = "느리게 듣기",
                onClick = onSpeak,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onSpeakSlow()
                }
            )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(containerColor)
        ) {
            CompositionLocalProvider(LocalContentColor provides tint) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                    contentDescription = "$contentDescription (길게 누르면 느리게)",
                    modifier = Modifier.size(iconSize)
                )
            }
        }
    }
}


