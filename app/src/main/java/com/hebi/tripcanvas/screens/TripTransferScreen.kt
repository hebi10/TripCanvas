package com.hebi.tripcanvas.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.hebi.tripcanvas.data.backup.PortableAttachmentBackupService
import com.hebi.tripcanvas.data.backup.PortableAttachmentSourceException
import com.hebi.tripcanvas.data.backup.TransferPlan
import com.hebi.tripcanvas.data.backup.TransferSelection
import com.hebi.tripcanvas.data.backup.TripArrival
import com.hebi.tripcanvas.data.backup.formatTransferSize
import com.hebi.tripcanvas.data.local.TripBackupSnapshot
import com.hebi.tripcanvas.data.local.TripEntity
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.ui.TripPageFrame
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class IncomingTrip(val uri: Uri, val preview: TripArrival, val password: CharArray)
private data class OutgoingTrip(val selection: TransferSelection, val password: CharArray)

@Composable
internal fun TripTransferScreen(
    trips: List<TripEntity>?,
    service: PortableAttachmentBackupService,
    onOpenTrip: (String) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var plan by remember { mutableStateOf<TransferPlan?>(null) }
    var excluded by remember { mutableStateOf(emptySet<String>()) }
    var replacements by remember { mutableStateOf(emptyMap<String, Uri>()) }
    var replacing by remember { mutableStateOf<String?>(null) }
    var outgoing by remember { mutableStateOf<OutgoingTrip?>(null) }
    var incoming by remember { mutableStateOf<IncomingTrip?>(null) }
    var importUri by remember { mutableStateOf<Uri?>(null) }
    var confirmSelection by remember { mutableStateOf(false) }
    var exportPassword by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    val selected = remember(plan, excluded) { plan?.select(excluded) }
    val request = incoming
    val busy = working != null

    // Neither passwords nor previews of personal data belong in a saved state bundle.
    DisposableEffect(Unit) {
        onDispose {
            incoming?.password?.fill('\u0000')
            outgoing?.password?.fill('\u0000')
        }
    }
    fun reset() {
        incoming?.password?.fill('\u0000')
        incoming = null
        outgoing?.password?.fill('\u0000')
        outgoing = null
        error = null
        result = null
        plan = null
        replacements = emptyMap()
        excluded = emptySet()
        scope.launch { scroll.scrollTo(0) }
    }
    fun back() {
        if (working == null) {
            if (plan != null || incoming != null || result != null) reset() else onBack()
        }
    }
    BackHandler { back() }

    fun runTask(label: String, fallback: String, action: suspend () -> Unit) {
        if (working != null) return
        working = label
        error = null
        result = null
        scope.launch {
            try {
                scroll.scrollTo(0)
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (changed: PortableAttachmentSourceException) {
                error = changed.message ?: fallback
            } catch (_: Exception) {
                error = fallback
            } finally {
                working = null
            }
        }
    }

    fun inspect(id: String, links: Map<String, Uri> = emptyMap(), relinked: String? = null) {
        runTask("원본을 확인하고 있어요", "여행 정보를 확인할 수 없습니다. 다시 선택해 주세요.") {
            val checked = service.prepareTrip(id, links)
            plan = checked
            val keys = checked.originals.map { it.key }.toSet()
            replacements = links.filterKeys { it in keys }
            excluded = excluded.intersect(keys).filterNot { it == relinked }.toSet()
        }
    }
    val replacementPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = replacing
        val id = plan?.trip?.id
        replacing = null
        if (uri != null && id != null && target != null) {
            inspect(id, replacements + (target to uri), target)
        }
    }
    val savePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val pending = outgoing
        if (uri == null || pending == null) {
            pending?.password?.fill('\u0000')
            outgoing = null
            if (uri != null) error = "저장할 여행과 비밀번호를 다시 확인해 주세요."
        } else {
            runTask("여행 파일을 저장하고 있어요", "저장에 실패했습니다. 저장 공간과 원본을 확인한 뒤 새 파일로 다시 시도하세요.") {
                try {
                    val selection = pending.selection
                    val saved = service.exportTrip(uri, pending.password, selection,
                        dataOnlyConfirmed = selection.included.isEmpty())
                    val summary = sourceSummary(saved.files, selection.omitted.size)
                    reset()
                    result = selection.plan.trip.title + " 1건 저장\n" + summary
                } finally {
                    pending.password.fill('\u0000')
                    outgoing = null
                }
            }
        }
    }
    val openPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        importUri = uri
    }

    TripPageFrame(
        title = "여행 한 건 옮기기", onBack = { back() }, contentScrollState = scroll,
        contentSpacing = TripSpacing.md,
        bottomAction = if (selected != null && !busy) {
            {
                TripPrimaryButton(
                    label = "파일 만들기",
                    enabled = selected.problem == null && outgoing == null,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (selected.omitted.isNotEmpty() || selected.included.isEmpty()) confirmSelection = true
                        else exportPassword = true
                    }
                )
            }
        } else null
    ) {
        error?.let { TripErrorState("파일 확인 필요", it, onRetry = { error = null }, actionLabel = "닫기") }
        when {
            busy -> TripLoadingState(working.orEmpty())
            result != null -> {
                TripSectionHeading("완료", result)
                TripPrimaryButton("다른 여행 옮기기", { reset() }, Modifier.fillMaxWidth())
            }
            request != null -> TransferPreview(
                preview = request.preview,
                onCancel = { reset() },
                onOpenTrip = { reset(); onOpenTrip(request.preview.trip.id) },
                onConfirm = {
                    runTask("여행을 추가하고 있어요", "추가하지 못했습니다. 파일 변경, 중복 또는 저장 공간을 확인하세요. 기존 여행은 그대로입니다.") {
                        try {
                            service.importTrip(request.uri, request.password, request.preview)
                            val summary = request.preview.archive.summary()
                            reset()
                            result = request.preview.trip.title + " 1건 추가\n" + summary
                        } finally {
                            request.password.fill('\u0000')
                            incoming = null
                        }
                    }
                }
            )
            selected != null -> TransferReview(
                selection = selected,
                replacements = replacements.keys,
                onToggle = { id -> excluded = if (id in excluded) excluded - id else excluded + id },
                onReconnect = { id ->
                    replacing = id
                    replacementPicker.launch(
                        if (id.startsWith("photo:")) arrayOf("image/*") else arrayOf("image/*", "application/pdf")
                    )
                },
                onRefresh = { inspect(selected.plan.trip.id, replacements) }
            )
            else -> {
                TripSectionHeading("이 기기에 여행 추가", "다른 기기에서 만든 여행 파일(.tct)을 선택하세요. 기존 여행은 유지됩니다.")
                TripPrimaryButton("여행 파일 가져오기", {
                    openPicker.launch(arrayOf("*/*"))
                }, Modifier.fillMaxWidth())
                TripDivider()
                TripSectionHeading("파일로 만들 여행", "한 여행의 일정, 경비, 기록과 첨부를 암호화해 저장합니다.")
                when {
                    trips == null -> TripLoadingState()
                    trips.isEmpty() -> TransferNote("저장한 여행이 없습니다.")
                    else -> trips.forEach { trip ->
                        TripSurfacePanel(Modifier.fillMaxWidth()) {
                            Column(
                                Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "원본 확인") {
                                    inspect(trip.id)
                                }.padding(TripSpacing.md),
                                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                            ) {
                                Text(trip.title, style = MaterialTheme.typography.titleMedium,
                                    color = TripDesign.palette.textPrimary)
                                TransferNote(trip.details())
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmSelection && selected != null) {
        TripConfirmDialog(
            title = if (selected.included.isEmpty()) "이 여행의 데이터만 저장할까요?" else "선택한 원본을 제외할까요?",
            message = sourceSummary(selected.included.size, selected.omitted.size) +
                "\n예약 내용과 메모는 남습니다. 선택에서 뺀 원본은 이 파일로 옮길 수 없습니다.",
            confirmLabel = if (selected.included.isEmpty()) "데이터만 저장" else "제외하고 계속",
            onDismiss = { confirmSelection = false },
            onConfirm = { confirmSelection = false; exportPassword = true }
        )
    }
    if (exportPassword && selected != null) {
        BackupPasswordDialog(
            exporting = true,
            onDismiss = { exportPassword = false },
            onConfirm = { password ->
                exportPassword = false
                outgoing = OutgoingTrip(selected, password)
                savePicker.launch("TripCanvas_trip_" + LocalDate.now() + ".tct")
            }
        )
    }
    importUri?.let { uri ->
        BackupPasswordDialog(
            exporting = false,
            onDismiss = { importUri = null },
            onConfirm = { password ->
                importUri = null
                runTask("여행 파일을 확인하고 있어요", "여행 한 건용 파일(.tct)과 비밀번호를 확인하세요. 전체 백업은 백업·복원 화면에서 여세요.") {
                    try {
                        val preview = service.previewTrip(uri, password)
                        incoming = IncomingTrip(uri, preview, password.copyOf())
                    } finally {
                        password.fill('\u0000')
                    }
                }
            }
        )
    }
}

@Composable
private fun TransferReview(
    selection: TransferSelection, replacements: Set<String>,
    onToggle: (String) -> Unit, onReconnect: (String) -> Unit, onRefresh: () -> Unit
) {
    val plan = selection.plan
    val palette = TripDesign.palette
    val included = selection.included.size
    val omitted = selection.omitted.size
    val unreadable = selection.included.count { it.problem != null }
    val excluded = remember(selection) { selection.omitted.map { it.key }.toSet() }
    val sorted = remember(plan) {
        plan.originals.sortedWith(compareByDescending<com.hebi.tripcanvas.data.backup.TransferCheck> { it.problem != null }
            .thenByDescending { it.size })
    }
    var limit by remember(plan) { mutableIntStateOf(12) }
    TransferTripCard(plan.snapshot)
    TripSectionHeading(
        title = "원본 확인",
        supportingText = "사진과 예약 첨부 최대 100개 · 파일당 10MiB"
    )
    Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
        Text(
            when {
                unreadable > 0 -> "원본 $included/${included + omitted}개 선택 · ${unreadable}개 확인 필요"
                selection.problem != null -> "원본 $included/${included + omitted}개 선택 · ${omitted}개 제외"
                else -> sourceSummary(included, omitted)
            },
            style = MaterialTheme.typography.titleMedium,
            color = if (selection.problem == null) palette.primaryAction else palette.warning
        )
        val sizeLabel = if (unreadable > 0) "확인된 용량 " else "선택 용량 "
        TransferNote(sizeLabel + formatTransferSize(selection.bytes) + " / 20MiB")
        selection.problem?.let {
            Text(it, color = palette.warning, style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (sorted.isNotEmpty()) {
        TransferNote("다시 연결하거나 제외해도 이 기기의 원본과 여행 기록은 바뀌지 않습니다.")
        sorted.take(limit).forEach { file ->
            key(file.key) {
                val skipped = file.key in excluded
                TripDivider()
                Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
                    Text(file.label, color = palette.textPrimary, style = MaterialTheme.typography.titleSmall)
                    val state = when {
                        skipped -> "제외됨"
                        file.problem != null -> "확인 필요"
                        file.key in replacements -> "다시 연결됨"
                        else -> "포함"
                    }
                    Text(
                        state + " · " + (file.problem ?: formatTransferSize(file.size)),
                        color = if (file.problem != null && !skipped) palette.warning else palette.textSecondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { onReconnect(file.key) }, modifier = Modifier.weight(1f)) {
                            Text("다시 연결")
                        }
                        TextButton(onClick = { onToggle(file.key) }, modifier = Modifier.weight(1f)) {
                            Text(if (skipped) "포함하기" else "원본 제외")
                        }
                    }
                }
            }
        }
        if (limit < sorted.size) {
            TripSecondaryButton("원본 더 보기", { limit += 12 }, Modifier.fillMaxWidth())
        }
    }
    TripSecondaryButton("원본 다시 확인", onRefresh, Modifier.fillMaxWidth())
    TransferNote("파일에는 예약 확인번호와 개인 메모가 포함될 수 있습니다. 비밀번호를 잊으면 파일을 열 수 없습니다.")
}

@Composable
private fun TransferPreview(
    preview: TripArrival, onCancel: () -> Unit, onOpenTrip: () -> Unit, onConfirm: () -> Unit
) {
    val palette = TripDesign.palette
    val file = preview.archive
    TripSectionHeading("가져올 여행 확인", "이 기기에 있는 여행은 덮어쓰지 않습니다.")
    TransferTripCard(file.snapshot)
    TripSectionHeading("원본 포함 범위", file.summary())
    file.excludedOriginals.orEmpty().forEach { label -> TransferNote("제외 · " + label) }
    if (preview.duplicate) {
        Text("이미 이 기기에 있는 여행입니다. 중복으로 추가하지 않습니다.",
            color = palette.warning, style = MaterialTheme.typography.bodyMedium)
        TripSecondaryButton("기존 여행 보기", onOpenTrip, Modifier.fillMaxWidth())
    } else {
        if (preview.similar.isNotEmpty()) {
            Text("이름과 기간이 같은 다른 여행이 있습니다. 별도 여행으로 추가됩니다.",
                color = palette.warning, style = MaterialTheme.typography.bodyMedium)
            preview.similar.forEach { TransferNote("기존 여행 · " + it.title + "\n" + it.details()) }
        }
        Text("기존 여행 " + preview.existing.size + "건 유지 · 여행 1건 추가",
            color = palette.textPrimary, style = MaterialTheme.typography.titleSmall)
        TripPrimaryButton("이 여행 추가", onConfirm, Modifier.fillMaxWidth())
    }
    TripSecondaryButton("취소", onCancel, Modifier.fillMaxWidth())
}

@Composable
private fun TransferTripCard(snapshot: TripBackupSnapshot) {
    val trip = snapshot.trips.single()
    TripSurfacePanel(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(TripSpacing.md),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
        ) {
            Text(trip.title, color = TripDesign.palette.textPrimary, style = MaterialTheme.typography.titleLarge)
            TransferNote(trip.details())
            TripDivider()
            TransferNote("일정 " + snapshot.itineraries.size + "건 · 지출 " + snapshot.expenses.size +
                "건 · 예약 " + snapshot.bookings.size + "건 · 기록 " + snapshot.moments.size + "건")
        }
    }
}

@Composable
private fun TransferNote(text: String) {
    Text(text, color = TripDesign.palette.textSecondary, style = MaterialTheme.typography.bodyMedium)
}

private fun TripEntity.details() = buildList {
    add(startDate.replace('-', '.') + " ~ " + endDate.replace('-', '.'))
    if (city.isNotBlank()) add(city) else if (country.isNotBlank()) add(country)
}.joinToString(" · ")

private fun com.hebi.tripcanvas.data.backup.PortableAttachmentPreview.summary() =
    sourceSummary(media.size, excludedOriginals.orEmpty().size)

private fun sourceSummary(count: Int, excluded: Int): String =
    if (count + excluded == 0) "원본 없음 · 여행 데이터만"
    else "원본 $count/" + (count + excluded) + "개 포함 · " + excluded + "개 제외"
