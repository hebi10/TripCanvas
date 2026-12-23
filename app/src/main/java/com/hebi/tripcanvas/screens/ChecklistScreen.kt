package com.hebi.tripcanvas.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.hebi.tripcanvas.data.ChecklistRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.ChecklistItemEntity
import com.hebi.tripcanvas.designsystem.components.TripChoiceChip
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripProgressIndicator
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.icons.TripIcons
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.checklistCompletionFraction
import com.hebi.tripcanvas.domain.checklistCompletionPercent
import com.hebi.tripcanvas.ui.TripPageFrame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal fun checklistFocusIndex(
    itemId: String,
    previousIndex: Int,
    visibleIds: List<String>,
    moved: Boolean = false
): Int? {
    if (moved) return visibleIds.indexOf(itemId).takeUnless { it == previousIndex }
    return if (itemId in visibleIds) null else previousIndex.coerceAtMost(visibleIds.lastIndex)
}

private sealed interface ChecklistState {
    data object Loading : ChecklistState
    data object Failed : ChecklistState
    data class Ready(val items: List<ChecklistItemEntity>) : ChecklistState
}

@Composable
fun ChecklistScreen(
    tripId: String,
    repository: ChecklistRepository,
    tripRepository: TripRepository,
    onBack: () -> Unit
) {
    val p = TripDesign.palette
    val scope = rememberCoroutineScope()
    var filter by rememberSaveable(tripId) { mutableStateOf("all") }
    var editingId by rememberSaveable(tripId) { mutableStateOf<String?>(null) }
    var showEditor by rememberSaveable(tripId) { mutableStateOf(false) }
    var draft by rememberSaveable(tripId) { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<ChecklistItemEntity?>(null) }
    var lastDeleted by remember { mutableStateOf<ChecklistItemEntity?>(null) }
    var saving by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var pendingFocus by remember(tripId, filter) { mutableStateOf<Pair<String, Int>?>(null) }
    val focus = remember { FocusRequester() }

    val flow = remember(repository, tripId, refresh) {
        repository.observe(tripId)
            .map<List<ChecklistItemEntity>, ChecklistState> { ChecklistState.Ready(it) }
            .catch { emit(ChecklistState.Failed) }
    }
    val state by flow.collectAsState(initial = ChecklistState.Loading)
    val trip by remember(tripRepository, tripId) {
        tripRepository.observeTrip(tripId)
    }.collectAsState(initial = null)

    fun edit(item: ChecklistItemEntity?) {
        editingId = item?.id
        draft = item?.title.orEmpty()
        formError = null
        showEditor = true
    }

    fun applyOperation(block: suspend () -> Unit) {
        if (saving) return
        saving = true
        actionError = null
        scope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (showEditor) formError = "저장하지 못했습니다. 다시 시도해 주세요."
                else {
                    deleteTarget = null
                    actionError = "변경 내용을 저장하지 못했습니다. 다시 시도해 주세요."
                }
            } finally {
                saving = false
            }
        }
    }

    TripPageFrame(
        title = "준비물",
        tripName = trip?.title,
        onBack = onBack,
        contentSpacing = TripSpacing.sm,
        bottomAction = {
            TripPrimaryButton(label = "준비물 추가", modifier = Modifier.fillMaxWidth(),
                enabled = !saving && trip != null && state is ChecklistState.Ready, onClick = { edit(null) })
        }
    ) {
        when (val result = state) {
            ChecklistState.Loading -> TripLoadingState("준비물을 불러오는 중")
            ChecklistState.Failed -> TripErrorState(
                title = "준비물을 불러오지 못했습니다",
                description = "기기 저장소를 확인해 주세요.",
                onRetry = { refresh++ }
            )
            is ChecklistState.Ready -> {
                val total = result.items.size
                val completed = result.items.count { it.checked }
                if (total > 0) {
                    TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(TripSpacing.md),
                            verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
                        ) {
                            Text(
                                "준비 완료 $completed / $total",
                                style = MaterialTheme.typography.titleLarge,
                                color = p.textPrimary
                            )
                            TripProgressIndicator(
                                progress = checklistCompletionFraction(completed, total),
                                description = "준비 완료 ${completed}개 / 전체 ${total}개"
                            )
                            Text(
                                "남은 준비물 ${total - completed}개 · 완료율 ${checklistCompletionPercent(completed, total)}%",
                                style = MaterialTheme.typography.bodyMedium,
                                color = p.textSecondary
                            )
                        }
                    }
                }
                val filtered = when (filter) {
                    "remaining" -> result.items.filterNot { it.checked }
                    "completed" -> result.items.filter { it.checked }
                    else -> result.items
                }
                // Wait for Room to reflect the move or the filtered item's disappearance.
                val targetIndex = pendingFocus?.takeUnless { saving }?.let { (id, index) ->
                    checklistFocusIndex(id, index, filtered.map { it.id }, moved = filter == "all")
                }
                val filters = listOf("all" to "전체", "remaining" to "미완료", "completed" to "완료")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    filters.forEach { (value, label) ->
                        TripChoiceChip(
                            label = label,
                            selected = filter == value,
                            onClick = { filter = value },
                            modifier = if (targetIndex == -1 && filter == value) Modifier.focusRequester(focus) else Modifier
                        )
                    }
                }
                // The menu popup can still hold window focus while its exit animation finishes.
                val windowFocused = LocalWindowInfo.current.isWindowFocused
                LaunchedEffect(targetIndex, windowFocused) {
                    if (targetIndex != null && windowFocused) {
                        focus.requestFocus()
                        pendingFocus = null
                    }
                }
                if (total >= 2) {
                    Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xxxs)) {
                        Text(
                            "전체에서 항목 메뉴로 순서를 바꿀 수 있어요",
                            style = MaterialTheme.typography.bodyMedium,
                            color = p.textPrimary
                        )
                        Text(
                            "체크 상태와 순서는 이 기기에 저장돼요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.textSecondary
                        )
                    }
                }
                if (filtered.isEmpty()) {
                    TripEmptyState(
                        title = when {
                            total == 0 -> "준비물이 없습니다"
                            filter == "completed" -> "완료된 준비물이 없습니다"
                            else -> "남은 준비물이 없습니다"
                        },
                        description = if (total == 0) "새 준비물을 추가해 주세요."
                            else "필터를 변경하거나 새 준비물을 추가할 수 있습니다."
                    )
                } else {
                    TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                        Column {
                            filtered.forEachIndexed { index, item ->
                                key(item.id) {
                                    if (index > 0) TripDivider()
                                    ChecklistItemRow(
                                        item = item,
                                        disabled = saving,
                                        canMoveUp = filter == "all" && index > 0,
                                        canMoveDown = filter == "all" && index < filtered.lastIndex,
                                        focus = focus.takeIf { index == targetIndex },
                                        focusMenu = filter == "all",
                                        onCheckedChange = { checked ->
                                            applyOperation {
                                                repository.setChecked(tripId, item.id, checked)
                                                if (filter != "all") pendingFocus = item.id to index
                                            }
                                        },
                                        onEdit = { edit(item) },
                                        onMove = { offset ->
                                            applyOperation {
                                                if (repository.move(tripId, item.id, offset)) {
                                                    pendingFocus = item.id to index
                                                }
                                            }
                                        },
                                        onDelete = { deleteTarget = item }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        lastDeleted?.let { deleted ->
            TripSecondaryButton(
                label = "방금 삭제한 준비물 복구",
                enabled = !saving,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    applyOperation {
                        repository.undoDelete(deleted)
                        lastDeleted = null
                    }
                }
            )
        }
        if (actionError != null) {
            TripErrorState(
                title = "준비물 저장 오류",
                description = requireNotNull(actionError),
                onRetry = { actionError = null }, actionLabel = "닫기"
            )
        }
    }

    if (showEditor) {
        AlertDialog(
            onDismissRequest = { if (!saving) showEditor = false },
            title = { Text(if (editingId == null) "준비물 추가" else "준비물 수정") },
            text = {
                TripTextField(
                    value = draft,
                    onValueChange = { draft = it; formError = null },
                    label = "준비물 이름 *",
                    supportingText = formError ?: "1~100자",
                    isError = formError != null
                )
            },
            confirmButton = {
                TextButton(enabled = !saving, onClick = {
                    if (draft.trim().length !in 1..100) {
                        formError = "이름은 1~100자로 입력해 주세요."
                    } else {
                        applyOperation {
                            val current = editingId
                            if (current == null) repository.create(tripId, draft)
                            else repository.rename(tripId, current, draft)
                            showEditor = false
                        }
                    }
                }) { Text(if (saving) "저장 중" else "저장", color = p.primaryAction) }
            },
            dismissButton = {
                TextButton(enabled = !saving, onClick = { showEditor = false }) {
                    Text("취소", color = p.textSecondary)
                }
            },
            shape = MaterialTheme.shapes.medium,
            containerColor = p.surface
        )
    }

    deleteTarget?.let { item ->
        TripConfirmDialog(
            title = "준비물 삭제",
            message = item.title + " 항목을 삭제하시겠습니까? 삭제 직후 이 화면에서 복구할 수 있습니다.",
            confirmLabel = "삭제",
            destructive = true,
            onConfirm = {
                applyOperation {
                    lastDeleted = repository.delete(tripId, item.id)
                    deleteTarget = null
                }
            },
            onDismiss = { if (!saving) deleteTarget = null }
        )
    }
}

@Composable
private fun ChecklistItemRow(
    item: ChecklistItemEntity,
    disabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    focus: FocusRequester?,
    focusMenu: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onMove: (Int) -> Unit,
    onDelete: () -> Unit
) {
    val p = TripDesign.palette
    var showMenu by remember(item.id) { mutableStateOf(false) }
    val focusModifier = if (focus != null) Modifier.focusRequester(focus) else Modifier

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = TripSpacing.xs, vertical = TripSpacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)
    ) {
        Checkbox(
            checked = item.checked,
            onCheckedChange = onCheckedChange,
            enabled = !disabled,
            modifier = (if (focusMenu) Modifier else focusModifier)
                .size(TripSizes.minimumTouchTarget)
                .semantics { contentDescription = "${item.title} 준비 여부" },
            colors = CheckboxDefaults.colors(
                checkedColor = p.primaryAction,
                uncheckedColor = p.fieldOutline,
                checkmarkColor = p.onPrimaryAction
            )
        )
        Text(
            text = item.title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = if (item.checked) p.textSecondary else p.textPrimary,
            textDecoration = if (item.checked) TextDecoration.LineThrough else null
        )
        Box {
            IconButton(
                onClick = { showMenu = true },
                enabled = !disabled,
                modifier = (if (focusMenu) focusModifier else Modifier)
                    .size(TripSizes.minimumTouchTarget)
                    .semantics { contentDescription = "${item.title} 준비물 메뉴" }
            ) {
                Icon(
                    imageVector = TripIcons.MoreVert,
                    contentDescription = null,
                    tint = p.textPrimary
                )
            }
            DropdownMenu(
                expanded = showMenu && !disabled,
                onDismissRequest = { showMenu = false },
                containerColor = p.surface,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                border = BorderStroke(1.dp, p.outline)
            ) {
                DropdownMenuItem(
                    text = { Text("수정") },
                    onClick = { showMenu = false; onEdit() }
                )
                DropdownMenuItem(
                    text = { Text("위로") },
                    enabled = canMoveUp,
                    onClick = { showMenu = false; onMove(-1) }
                )
                DropdownMenuItem(
                    text = { Text("아래로") },
                    enabled = canMoveDown,
                    onClick = { showMenu = false; onMove(1) }
                )
                DropdownMenuItem(
                    text = { Text("삭제", color = p.error) },
                    onClick = { showMenu = false; onDelete() }
                )
            }
        }
    }
}
