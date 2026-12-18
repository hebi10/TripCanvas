package com.hebi.tripcanvas.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.rememberSaveable
import com.hebi.tripcanvas.designsystem.components.TripChoiceChip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.unit.dp
import com.hebi.tripcanvas.data.BookingRepository
import com.hebi.tripcanvas.data.BookingType
import com.hebi.tripcanvas.data.local.BookingEntity
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.components.TripStatusTag
import com.hebi.tripcanvas.designsystem.components.TripStatusTone
import com.hebi.tripcanvas.designsystem.icons.TripIcons
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.ui.TripPageFrame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Composable
fun TripBookingsScreen(
    tripId: String,
    repository: BookingRepository,
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onEdit: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val reservations = remember(repository, tripId) { repository.observe(tripId) }
    var deleteTarget by remember { mutableStateOf<BookingEntity?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var filter by rememberSaveable(tripId) { mutableStateOf("all") }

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
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
            ) {
                TripChoiceChip("전체", filter == "all", onClick = { filter = "all" })
                BookingType.entries.forEach { type ->
                    TripChoiceChip(type.label, filter == type.name, onClick = { filter = type.name })
                }
            }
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
    deleteTarget?.let { target ->
        TripConfirmDialog(
            title = "예약 자료 삭제",
            message = target.title + " 예약과 연결한 파일 참조를 삭제하시겠습니까? " +
                "기기에 있거나 외부에 저장된 원본 파일은 삭제되지 않습니다.",
            confirmLabel = "예약 삭제",
            destructive = true,
            onDismiss = { if (!busy) deleteTarget = null },
            onConfirm = {
                if (!busy) {
                    busy = true
                    scope.launch {
                        try {
                            repository.delete(tripId, target.id)
                            deleteTarget = null
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failed: Exception) {
                            deleteTarget = null
                            error = "예약 정보를 삭제할 수 없습니다."
                        } finally { busy = false }
                    }
                }
            }
        )
    }
}

@Composable
private fun BookingListCard(
    booking: BookingEntity,
    repository: BookingRepository,
    busy: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = TripDesign.palette
    val attachmentSummary by remember(repository, booking.id) {
        repository.attachments(booking.id)
            .map { bookingAttachmentLabel(it.size) }
            .catch { emit("첨부 수 확인 불가") }
    }.collectAsState(initial = "첨부 확인 중")
    var menuExpanded by remember(booking.id) { mutableStateOf(false) }

    TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(TripSpacing.md),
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
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        enabled = !busy,
                        modifier = Modifier
                            .size(TripSizes.minimumTouchTarget)
                            .semantics { contentDescription = "예약 관리: ${booking.title}" }
                    ) {
                        Icon(
                            imageVector = TripIcons.MoreVert,
                            contentDescription = null,
                            tint = palette.textPrimary
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded && !busy,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = palette.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        border = BorderStroke(1.dp, palette.outline)
                    ) {
                        DropdownMenuItem(
                            text = { Text("예약 삭제", color = palette.error) },
                            onClick = { menuExpanded = false; onDelete() }
                        )
                    }
                }
            }
            Text(booking.title, style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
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
            TripDivider()
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
            ) {
                Text(
                    attachmentSummary,
                    modifier = Modifier.align(Alignment.CenterVertically),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
                TextButton(onClick = onEdit, enabled = !busy,
                    modifier = Modifier.sizeIn(minHeight = TripSizes.minimumTouchTarget)) {
                    Text("예약 상세·편집", color = palette.primaryAction)
                }
            }
        }
    }
}
