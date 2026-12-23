package com.hebi.tripcanvas.screens

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hebi.tripcanvas.data.BookingRepository
import com.hebi.tripcanvas.data.BookingType
import com.hebi.tripcanvas.data.local.BookingAttachmentEntity
import com.hebi.tripcanvas.data.local.BookingEntity
import com.hebi.tripcanvas.designsystem.components.TripChoiceChip
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripStatusTag
import com.hebi.tripcanvas.designsystem.components.TripStatusTone
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.icons.TripIcons
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.ui.TripPageFrame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface BookingFileState {
    data class Loading(val bookingId: String) : BookingFileState
    data class Picking(val booking: BookingEntity, val files: List<BookingAttachmentEntity>) : BookingFileState
    data object Viewing : BookingFileState
    data class Failed(val bookingId: String, val message: String) : BookingFileState
}

@Composable
fun TripBookingsScreen(
    tripId: String,
    repository: BookingRepository,
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onEdit: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val reservations = remember(repository, tripId) { repository.observe(tripId) }
    var deleteTarget by remember { mutableStateOf<BookingEntity?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var fileState by remember(tripId) { mutableStateOf<BookingFileState?>(null) }
    val busy = deleting || fileState != null
    var error by remember { mutableStateOf<String?>(null) }
    var filter by rememberSaveable(tripId) { mutableStateOf("all") }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (fileState == BookingFileState.Viewing) fileState = null
    }

    fun openAttachment(booking: BookingEntity, selectedId: String? = null) {
        if (deleting) return
        when (val current = fileState) {
            null -> if (selectedId != null) return
            is BookingFileState.Picking -> if (selectedId == null || current.booking.id != booking.id) return
            else -> return
        }
        fileState = BookingFileState.Loading(booking.id)
        scope.launch {
            fun failure(message: String) = BookingFileState.Failed(booking.id, message)
            fileState = try {
                val latest = repository.attachments(booking.id).first()
                when (val choice = bookingFileChoice(latest, selectedId)) {
                    BookingFileChoice.Missing -> failure("파일 연결이 변경됐습니다. 예약 편집에서 첨부를 확인해 주세요.")
                    BookingFileChoice.Choose -> BookingFileState.Picking(booking, latest)
                    is BookingFileChoice.Open -> {
                        val file = choice.document
                        // A viewer can launch even if our persisted read grant has expired.
                        withContext(Dispatchers.IO) {
                            val uri = Uri.parse(file.uriString)
                            require(uri.scheme == "content" && !uri.authority.isNullOrBlank())
                            requireNotNull(context.contentResolver.openInputStream(uri)).close()
                        }
                        if (lifecycle.currentState != Lifecycle.State.RESUMED) {
                            null
                        } else {
                            val problem = openBookingFile(context, file)
                            if (problem == null) BookingFileState.Viewing else failure(problem)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SecurityException) {
                failure("파일 접근 권한이 만료됐습니다. 예약 편집에서 파일을 다시 첨부해 주세요.")
            } catch (_: Exception) {
                failure("원본 파일을 열지 못했습니다. 예약 편집에서 파일을 다시 첨부해 주세요.")
            }
        }
    }

    TripPageFrame(
        title = "예약 자료",
        contentSpacing = TripSpacing.sm,
        onBack = onBack,
        bottomAction = {
            TripPrimaryButton(label = "예약 추가", modifier = Modifier.fillMaxWidth(),
                enabled = !busy, onClick = onCreate)
        }
    ) {
        ArchiveContent(reservations, "예약 자료") { bookings ->
            val filtered = bookings.filter { filter == "all" || it.type == filter }
            TripSectionHeading(
                title = "예약 " + bookings.size + "건",
                supportingText = "예약 일시는 여행지의 현지 시각입니다."
            )
            BookingFilters(filter, enabled = !busy, onSelect = { filter = it })
            if (filtered.isEmpty()) {
                TripEmptyState(
                    if (bookings.isEmpty()) "등록된 예약이 없습니다" else "선택한 유형의 예약이 없습니다",
                    if (bookings.isEmpty()) "예약을 저장하면 PDF나 이미지를 첨부할 수 있어요."
                    else "다른 유형을 선택하거나 새 예약을 추가해 주세요."
                )
            }
            filtered.forEach { booking ->
                key(booking.id) {
                    BookingListCard(
                        booking = booking,
                        repository = repository,
                        busy = busy,
                        loading = (fileState as? BookingFileState.Loading)?.bookingId == booking.id,
                        onAttachment = { openAttachment(booking) },
                        onEdit = { onEdit(booking.id) },
                        onDelete = { deleteTarget = booking }
                    )
                }
            }
        }
        if (error != null) {
            TripErrorState("예약 작업 오류", requireNotNull(error), onRetry = { error = null }, actionLabel = "닫기")
        }
    }
    when (val state = fileState) {
        is BookingFileState.Picking -> BookingFilePicker(
            state, onPick = { openAttachment(state.booking, it) }, onDismiss = { fileState = null }
        )
        is BookingFileState.Failed -> TripConfirmDialog(
            title = "첨부파일을 열 수 없습니다",
            message = state.message,
            confirmLabel = "예약 편집",
            onConfirm = {
                fileState = null
                onEdit(state.bookingId)
            },
            onDismiss = { fileState = null }
        )
        else -> Unit
    }
    deleteTarget?.let { target ->
        TripConfirmDialog(
            title = "예약 자료 삭제",
            message = bookingListLabel(target.title, target.referenceNumber) + " 예약과 연결한 파일 참조를 삭제하시겠습니까? " +
                "기기에 있거나 외부에 저장된 원본 파일은 삭제되지 않습니다.",
            confirmLabel = "예약 삭제",
            destructive = true,
            onDismiss = { if (!busy) deleteTarget = null },
            onConfirm = {
                if (!deleting && fileState == null) {
                    deleting = true
                    scope.launch {
                        try {
                            repository.delete(tripId, target.id)
                            deleteTarget = null
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failed: Exception) {
                            deleteTarget = null
                            error = "예약 정보를 삭제할 수 없습니다."
                        } finally { deleting = false }
                    }
                }
            }
        )
    }
}

@Composable
private fun BookingFilters(selected: String, enabled: Boolean, onSelect: (String) -> Unit) {
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            TripChoiceChip("전체", selected == "all", onClick = { onSelect("all") }, enabled = enabled)
            BookingType.entries.forEach { type ->
                TripChoiceChip(type.label, selected == type.name, onClick = { onSelect(type.name) }, enabled = enabled)
            }
        }
    ) { chips, constraints ->
        val gap = TripSpacing.xs.roundToPx()
        val widths = bookingFilterColumnWidths(
            chips.map { it.maxIntrinsicWidth(Constraints.Infinity).coerceAtLeast(TripSizes.minimumTouchTarget.roundToPx()) },
            constraints.maxWidth,
            gap
        )
        val rows = chips.mapIndexed { index, chip ->
            chip.measure(Constraints.fixedWidth(widths[index % widths.size]))
        }.chunked(widths.size)
        val heights = rows.map { row -> row.maxOf { it.height } }
        layout(constraints.maxWidth, heights.sum() + gap * (rows.size - 1)) {
            var y = 0
            rows.forEachIndexed { index, row ->
                var x = 0
                row.forEach { chip ->
                    chip.placeRelative(x, y + (heights[index] - chip.height) / 2)
                    x += chip.width + gap
                }
                y += heights[index] + gap
            }
        }
    }
}

@Composable
private fun BookingFilePicker(
    selection: BookingFileState.Picking,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val p = TripDesign.palette
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("첨부파일 선택", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                selection.files.forEachIndexed { index, file ->
                    val name = bookingListLabel(file.displayName, selection.booking.referenceNumber)
                    TextButton(
                        onClick = { onPick(file.id) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = TripSizes.minimumTouchTarget)
                    ) {
                        Text("${index + 1}. $name", Modifier.fillMaxWidth(), color = p.primaryAction)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = TripSizes.minimumTouchTarget)) {
                Text("취소", color = p.textSecondary)
            }
        },
        shape = MaterialTheme.shapes.large,
        containerColor = p.surface
    )
}

@Composable
private fun BookingListCard(
    booking: BookingEntity,
    repository: BookingRepository,
    busy: Boolean,
    loading: Boolean,
    onAttachment: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = TripDesign.palette
    val title = bookingListLabel(booking.title, booking.referenceNumber)
    val attachmentCount by remember(repository, booking.id) {
        repository.attachments(booking.id)
            .map { it.size }
            .catch { emit(-1) }
    }.collectAsState(initial = null)
    TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
        Column {
            Column(
                modifier = Modifier.fillMaxWidth().clickable(
                    enabled = !busy, role = Role.Button, onClickLabel = "예약 상세·편집", onClick = onEdit
                ).padding(TripSpacing.md),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    Box(Modifier.weight(1f)) {
                        TripStatusTag(BookingType.valueOf(booking.type).label, TripStatusTone.Accent)
                    }
                    BookingMenu(title, enabled = !busy, onDelete = onDelete)
                }
                Text(title, style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                Text(
                    if (booking.startAtLocal.isNullOrBlank()) "일시 미정"
                    else "예약 일정 · " + bookingDateLabel(booking.startAtLocal),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
                if (booking.referenceNumber.isNotBlank()) {
                    Text(
                        "확인번호 등록됨 · 목록에서 비공개",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            }
            TripDivider(Modifier.padding(horizontal = TripSpacing.md))
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = TripSpacing.md, vertical = TripSpacing.xs),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
            ) {
                val count = attachmentCount
                Text(
                    when {
                        count == null || loading -> "첨부 확인 중"
                        count < 0 -> "첨부 수 확인 불가"
                        else -> bookingAttachmentLabel(count)
                    },
                    modifier = Modifier.align(Alignment.CenterVertically),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
                if (count != null && count > 0) {
                    TextButton(
                        onClick = onAttachment,
                        enabled = !busy,
                        modifier = Modifier.heightIn(min = TripSizes.minimumTouchTarget)
                    ) {
                        Text(if (count == 1) "첨부 열기" else "첨부 선택", color = palette.primaryAction)
                    }
                }
            }
        }
    }
}

@Composable
private fun BookingMenu(title: String, enabled: Boolean, onDelete: () -> Unit) {
    val palette = TripDesign.palette
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.size(TripSizes.minimumTouchTarget)
                .semantics { contentDescription = "예약 관리: $title" }
        ) {
            Icon(TripIcons.MoreVert, contentDescription = null, tint = palette.textPrimary)
        }
        DropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false },
            containerColor = palette.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(1.dp, palette.outline)
        ) {
            DropdownMenuItem(
                text = { Text("예약 삭제", color = palette.error) },
                onClick = {
                    expanded = false
                    onDelete()
                }
            )
        }
    }
}
