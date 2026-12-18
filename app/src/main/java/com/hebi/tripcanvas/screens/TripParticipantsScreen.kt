package com.hebi.tripcanvas.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.hebi.tripcanvas.data.TripFinanceRepository
import com.hebi.tripcanvas.data.local.TripParticipantEntity
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.collaboration.TripSharingBoundary
import com.hebi.tripcanvas.domain.participantLabels
import com.hebi.tripcanvas.ui.TripPageFrame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun TripParticipantsScreen(
    tripId: String,
    repository: TripFinanceRepository,
    onBack: () -> Unit
) {
    val palette = TripDesign.palette
    val scope = rememberCoroutineScope()
    val people by remember(tripId, repository) {
        repository.participants(tripId)
    }.collectAsState(initial = null)
    val shares by remember(tripId, repository) { repository.shares(tripId) }
        .collectAsState(initial = null)
    val shareCounts = remember(shares) { shares.orEmpty().groupingBy { it.participantId }.eachCount() }
    val participants = people.orEmpty()
    val labels = remember(participants) { participantLabels(participants) }
    var editorId by rememberSaveable(tripId) { mutableStateOf<String?>(null) }
    var showEditor by rememberSaveable(tripId) { mutableStateOf(false) }
    var draft by rememberSaveable(tripId) { mutableStateOf("") }
    var editorError by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf<TripParticipantEntity?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showSharingReview by rememberSaveable(tripId) { mutableStateOf(false) }

    TripPageFrame(
        title = "동행자 관리",
        onBack = onBack,
        contentSpacing = TripSpacing.sm,
        bottomAction = {
            TripPrimaryButton(
                label = "동행자 추가",
                enabled = !busy && people != null,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    editorId = null
                    draft = ""
                    error = null
                    editorError = null
                    showEditor = true
                }
            )
        }
    ) {
        if (people == null) {
            TripLoadingState("동행자를 불러오는 중")
            return@TripPageFrame
        }
        TripSectionHeading(
            title = "로컬 동행자 " + participants.size + "명",
            supportingText = "이 기기에서 결제자와 분담 대상을 구분해요. 같은 이름도 따로 등록할 수 있어요."
        )
        if (participants.isEmpty()) {
            TripEmptyState(
                title = "등록된 동행자가 없습니다",
                description = "지출 결제자와 분담 대상을 등록해 주세요."
            )
        } else {
            TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = TripSpacing.md)) {
                    participants.forEachIndexed { index, person ->
                        if (index > 0) TripDivider()
                        val label = labels.getValue(person.id)
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = TripSpacing.sm),
                            verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                        ) {
                            Text(label, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            shareCounts[person.id]?.let { count ->
                                Text("분담 지출 ${count}건", style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textSecondary)
                            }
                            val touch = Modifier.heightIn(min = TripSizes.minimumTouchTarget)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                            ) {
                                TextButton(
                                    enabled = !busy,
                                    modifier = touch.semantics { contentDescription = "이름 변경: $label" },
                                    onClick = {
                                        editorId = person.id
                                        draft = person.displayName
                                        error = null
                                        editorError = null
                                        showEditor = true
                                    }
                                ) {
                                    Text("이름 변경")
                                }
                                TextButton(
                                    enabled = !busy,
                                    modifier = touch.semantics { contentDescription = "참가자 삭제: $label" },
                                    onClick = { target = person; error = null }
                                ) {
                                    Text("참가자 삭제", color = palette.error)
                                }
                            }
                        }
                    }
                }
            }
            Text(
                "결제자나 분담 대상인 동행자를 삭제하려면 먼저 해당 지출의 환율·분담 설정에서 연결을 바꿔 주세요.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary
            )
        }
        if (error != null) {
            TripErrorState(
                title = "동행자 작업 오류",
                description = requireNotNull(error),
                onRetry = { error = null }
            )
        }
        TripSectionHeading(
            title = "공동 여행",
            supportingText = "서버 미연결 · 현재 여행은 이 기기에만 저장됩니다."
        )
        TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(TripSpacing.md),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
            ) {
                Text(
                    "계정 없이 여행과 정산을 계속 이용할 수 있어요. 미리보기에서는 초대나 데이터 전송이 이뤄지지 않아요.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
                TripSecondaryButton(
                    label = "공유 범위 미리보기",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    onClick = { showSharingReview = true }
                )
            }
        }
    }
    if (showSharingReview) {
        TripSharingReviewDialog(onDismiss = { showSharingReview = false })
    }
    if (showEditor) {
        AlertDialog(
            onDismissRequest = { if (!busy) showEditor = false },
            title = { Text(if (editorId == null) "동행자 추가" else "동행자 이름 변경") },
            text = {
                TripTextField(
                    value = draft,
                    onValueChange = { draft = it; editorError = null },
                    label = "동행자 이름 *",
                    supportingText = editorError ?: "1~80자 · 같은 이름은 표시할 때 구분합니다.",
                    isError = editorError != null
                )
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    if (draft.trim().length !in 1..80) {
                        editorError = "이름은 1~80자로 입력해 주세요."
                    } else {
                        busy = true
                        scope.launch {
                            try {
                                val current = editorId
                                if (current == null) repository.addParticipant(tripId, draft)
                                else repository.renameParticipant(tripId, current, draft)
                                showEditor = false
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failed: Exception) {
                                editorError = "동행자 정보를 저장하지 못했습니다."
                            } finally {
                                busy = false
                            }
                        }
                    }
                }) { Text(if (busy) "저장 중" else "저장", color = palette.primaryAction) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { showEditor = false }) {
                    Text("취소", color = palette.textSecondary)
                }
            },
            shape = MaterialTheme.shapes.medium,
            containerColor = palette.surface
        )
    }
    target?.let { person ->
        TripConfirmDialog(
            title = "동행자 삭제",
            message = (labels[person.id] ?: person.displayName) + "님을 삭제하시겠습니까? " +
                "기존 지출의 결제자 또는 분담 대상이면 삭제할 수 없습니다.",
            confirmLabel = "삭제",
            destructive = true,
            enabled = !busy,
            onDismiss = { if (!busy) target = null },
            onConfirm = {
                if (!busy) {
                    busy = true
                    scope.launch {
                        try {
                            repository.deleteParticipant(tripId, person.id)
                            target = null
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failed: Exception) {
                            error = "참가자를 삭제할 수 없습니다. 기존 지출의 결제자 또는 분담 대상인지 확인해 주세요."
                            target = null
                        } finally { busy = false }
                    }
                }
            }
        )
    }
}


@Composable
private fun TripSharingReviewDialog(onDismiss: () -> Unit) {
    val palette = TripDesign.palette
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("공동 여행 공유 범위 미리보기") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
            ) {
                Text("현재 서버는 연결되지 않았습니다. 아래는 공동 여행 연결 전 검토할 공유 항목입니다. 이 화면에서는 데이터가 전송되지 않습니다.")
                TripSharingBoundary.reviewSections.forEach { section ->
                    Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                        Text(section.label, style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                        Text(section.description, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                    }
                }
                Text(TripSharingBoundary.excludedDescription, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                Text("예정된 권한", style = MaterialTheme.typography.titleSmall)
                Text("소유자: 초대·역할 관리 및 여행 편집", style = MaterialTheme.typography.bodyMedium)
                Text("편집자: 허용된 공동 데이터 편집", style = MaterialTheme.typography.bodyMedium)
                Text("열람자: 허용된 공동 데이터 조회", style = MaterialTheme.typography.bodyMedium)
                Text("실제 공유 전 별도의 범위 확인과 사용자 승인이 필요합니다. 로컬 동행자와 기존 정산 기록은 유지됩니다.",
                    style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기", color = palette.primaryAction) } },
        shape = MaterialTheme.shapes.medium,
        containerColor = palette.surface
    )
}
