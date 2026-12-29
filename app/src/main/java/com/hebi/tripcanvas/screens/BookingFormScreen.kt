package com.hebi.tripcanvas.screens

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hebi.tripcanvas.data.BookingInput
import com.hebi.tripcanvas.data.BookingRepository
import com.hebi.tripcanvas.data.BookingType
import com.hebi.tripcanvas.data.backup.PortableMediaArchive
import com.hebi.tripcanvas.data.local.BookingAttachmentEntity
import com.hebi.tripcanvas.data.local.BookingEntity
import com.hebi.tripcanvas.data.toInput
import com.hebi.tripcanvas.designsystem.components.TripChoiceChip
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.ui.TripPageFrame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class BookingFieldErrors(val title: Boolean, val reference: Boolean, val note: Boolean)

internal fun bookingFieldErrors(input: BookingInput) = BookingFieldErrors(
    title = input.title.trim().length !in 1..100,
    reference = input.referenceNumber.trim().length > 180,
    note = input.note.trim().length > 2000
)

private data class BookingFormData(
    val booking: BookingEntity?,
    val documents: List<BookingAttachmentEntity>
)

private val BookingInputSaver = listSaver<BookingInput, String>(
    save = { listOf(it.type.name, it.title, it.startAtLocal, it.referenceNumber, it.note) },
    restore = { BookingInput(BookingType.valueOf(it[0]), it[1], it[2], it[3], it[4]) }
)

private data class PendingDocument(val uri: String, val name: String)

private val PendingDocumentsSaver = listSaver<List<PendingDocument>, String>(
    save = { files -> files.flatMap { listOf(it.uri, it.name) } },
    restore = { values -> values.chunked(2).map { PendingDocument(it[0], it[1]) } }
)

@Composable
fun BookingFormScreen(
    tripId: String,
    bookingId: String?,
    repository: BookingRepository,
    onBack: () -> Unit,
    onSaved: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val palette = TripDesign.palette
    val scope = rememberCoroutineScope()
    var retry by remember(tripId, bookingId) { mutableStateOf(0) }
    val snapshot by remember(repository, tripId, bookingId, retry) {
        if (bookingId == null) {
            flowOf(Result.success(BookingFormData(null, emptyList())))
        } else {
            combine(
                repository.observeItem(tripId, bookingId),
                repository.attachments(bookingId)
            ) { item, files -> Result.success(BookingFormData(item, files)) }
                .catch { emit(Result.failure(it)) }
        }
    }.collectAsState(initial = null)
    val data = snapshot?.getOrNull()
    val stored = data?.booking
    val documents = data?.documents.orEmpty()
    var input by rememberSaveable(tripId, bookingId, stateSaver = BookingInputSaver) {
        mutableStateOf(BookingInput())
    }
    var datePendingTime by rememberSaveable(tripId, bookingId) { mutableStateOf<String?>(null) }
    var hydrated by rememberSaveable(tripId, bookingId) { mutableStateOf(bookingId == null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saveFailed by remember { mutableStateOf(false) }
    var showDiscard by remember { mutableStateOf(false) }
    var removingId by remember { mutableStateOf<String?>(null) }
    var reconnectId by rememberSaveable(tripId, bookingId) { mutableStateOf<String?>(null) }
    var reconnectUri by rememberSaveable(tripId, bookingId) { mutableStateOf<String?>(null) }
    var pending by rememberSaveable(tripId, bookingId, stateSaver = PendingDocumentsSaver) {
        mutableStateOf(emptyList<PendingDocument>())
    }
    var opening by remember { mutableStateOf(false) }
    var showReference by remember(bookingId) { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { showReference = false }
    val titleFocus = remember { FocusRequester() }
    val referenceFocus = remember { FocusRequester() }
    val noteFocus = remember { FocusRequester() }
    var submitted by rememberSaveable(tripId, bookingId) { mutableStateOf(false) }
    val (invalidTitle, invalidReference, invalidNote) = bookingFieldErrors(input)
    LaunchedEffect(stored?.id) {
        if (!hydrated && stored != null) {
            input = stored.toInput()
            hydrated = true
        }
    }
    val dirty = hydrated && if (bookingId == null) {
        input != BookingInput() || pending.isNotEmpty()
    } else {
        stored != null && input != stored.toInput()
    }
    val requestBack = {
        if (!saving) {
            if (dirty) showDiscard = true else onBack()
        }
    }
    BackHandler(enabled = dirty || saving) { requestBack() }

    val documentPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val previousId = reconnectId
        val previousUri = reconnectUri
        reconnectId = null
        reconnectUri = null
        if (uri != null && !saving) {
            error = null
            saving = true
            scope.launch {
                try {
                    val source = bookingFileSource(context, uri)
                    if (bookingId == null) {
                        if (pending.any { it.uri == source.uri }) {
                            error = "이미 선택한 파일입니다."
                            return@launch
                        }
                        withContext(Dispatchers.IO) {
                            PortableMediaArchive.extension(source.mimeType.lowercase(java.util.Locale.ROOT), photo = false)
                            requireNotNull(source.openInputStream()).use { PortableMediaArchive.validateAttachmentSize(it) }
                        }
                        pending = pending + PendingDocument(source.uri, source.displayName)
                    } else {
                        val previous = previousId?.let { id ->
                            repository.attachments(bookingId).first().single { it.id == id && it.uriString == previousUri }
                        }
                        repository.linkDocument(tripId, bookingId, source, previous)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: SecurityException) {
                    error = "파일 접근 권한을 유지할 수 없습니다. 다른 파일을 선택해 주세요."
                } catch (failed: IllegalArgumentException) {
                    error = "파일을 연결할 수 없습니다. 비어 있지 않은 10MiB 이하의 지원 파일을 선택해 주세요."
                } catch (_: Exception) {
                    error = "파일을 읽거나 연결하지 못했습니다. 원본을 확인한 뒤 다시 선택해 주세요."
                } finally {
                    saving = false
                }
            }
        }
    }

    fun pickDocument(replace: BookingAttachmentEntity? = null) {
        if (saving || opening) return
        reconnectId = replace?.id
        reconnectUri = replace?.uriString
        error = null
        try {
            documentPicker.launch(PortableMediaArchive.bookingMimeTypes.toTypedArray())
        } catch (_: ActivityNotFoundException) {
            reconnectId = null
            reconnectUri = null
            error = "기기의 파일 선택기를 열 수 없습니다. 파일 관리 앱을 확인해 주세요."
        }
    }

    TripPageFrame(
        title = if (bookingId == null) "예약 추가" else "예약 편집",
        onBack = requestBack,
        contentSpacing = TripSpacing.sm,
        bottomAction = {
            if (hydrated && data != null && (bookingId == null || stored != null)) {
                if (saveFailed) {
                    Text(
                        if (pending.isEmpty()) "예약 정보를 저장하지 못했습니다. 입력 내용을 확인하고 다시 시도해 주세요."
                        else "저장하지 못했습니다. 선택한 파일의 형식·크기·권한을 확인하거나 다시 선택해 주세요.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.error
                    )
                }
                TripPrimaryButton(
                    label = if (saving) "저장 중" else "예약 정보 저장",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving && !opening,
                    onClick = {
                        submitted = true
                        saveFailed = false
                        when {
                            invalidTitle -> titleFocus.requestFocus()
                            invalidReference -> referenceFocus.requestFocus()
                            invalidNote -> noteFocus.requestFocus()
                            saving -> Unit
                            else -> {
                                saving = true
                                error = null
                                val draft = input
                                scope.launch {
                                    try {
                                        val files = pending.map { bookingFileSource(context, Uri.parse(it.uri)) }
                                        val id = repository.save(tripId, draft, bookingId, files)
                                        onSaved(id)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        saveFailed = true
                                    } finally {
                                        saving = false
                                    }
                                }
                            }
                        }
                    }
                )
            }
        }
    ) {
        if (snapshot != null && (data == null || (bookingId != null && stored == null))) {
            TripErrorState(
                title = "예약 정보를 불러오지 못했습니다",
                description = "여행과 예약을 다시 확인해 주세요.",
                onRetry = { retry++ }
            )
        } else if (!hydrated || snapshot == null) {
            TripLoadingState("예약 정보를 불러오는 중")
        } else {
            TripSectionHeading(
                title = "예약 정보",
                supportingText = "이미 예약한 일정과 자료를 이 기기에 기록해요."
            )
            TripTextField(
                value = input.title,
                enabled = !saving,
                onValueChange = { input = input.copy(title = it); error = null },
                label = "예약명 *",
                modifier = Modifier.focusRequester(titleFocus),
                isError = submitted && invalidTitle,
                supportingText = if (submitted && invalidTitle) "예약명을 1~100자로 입력해 주세요." else "1~100자"
            )
            Text("예약 유형", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
            ) {
                BookingType.entries.forEach { type ->
                    TripChoiceChip(
                        label = type.label,
                        selected = input.type == type,
                        enabled = !saving,
                        onClick = { input = input.copy(type = type) }
                    )
                }
            }
            TripDivider()
            TripSectionHeading(title = "예약 일정", supportingText = "여행지 현지 시각")
            val local = input.startAtLocal.takeIf { it.isNotBlank() }?.let {
                runCatching { java.time.LocalDateTime.parse(it) }.getOrNull()
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
            ) {
                TripDateField(
                    label = "예약 날짜",
                    enabled = !saving,
                    date = local?.toLocalDate()?.toString() ?: "선택",
                    error = null,
                    buttonModifier = if (local == null) Modifier.fillMaxWidth() else Modifier,
                    onDateSelected = { date ->
                        if (local == null) datePendingTime = date
                        else {
                            input = input.copy(startAtLocal = bookingLocalMinute(date, local.hour, local.minute))
                            error = null
                        }
                    }
                )
                if (local != null) {
                    TripSecondaryButton(
                        label = "현지 시각  " + input.startAtLocal.substringAfter("T").take(5),
                        enabled = !saving,
                        onClick = { datePendingTime = local.toLocalDate().toString() }
                    )
                    androidx.compose.material3.TextButton(enabled = !saving, onClick = {
                        input = input.copy(startAtLocal = "")
                        error = null
                    }) { Text("예약 일시 지우기", color = palette.textPrimary) }
                }
            }
            if (local == null) {
                Text("일시 미정 · 날짜를 고르면 현지 시각을 지정할 수 있어요.",
                    style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            } else {
                Text("일정 표시 · " + bookingDateLabel(input.startAtLocal),
                    style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            }
            datePendingTime?.let { date ->
                BookingTimePicker(
                    date = date, hour = local?.hour ?: 12, minute = local?.minute ?: 0,
                    onDismiss = { datePendingTime = null },
                    onPicked = { value ->
                        input = input.copy(startAtLocal = value)
                        error = null
                        datePendingTime = null
                    }
                )
            }
            TripDivider()
            TripSectionHeading(title = "확인번호·메모")
            TripTextField(
                value = input.referenceNumber,
                enabled = !saving,
                onValueChange = { input = input.copy(referenceNumber = it); error = null },
                label = "예약 확인번호",
                modifier = Modifier.focusRequester(referenceFocus),
                isError = invalidReference,
                supportingText = if (invalidReference) "확인번호는 180자까지 입력할 수 있어요."
                    else "선택 사항",
                visualTransformation = if (showReference) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                }
            )
            TripSecondaryButton(
                label = if (showReference) "확인번호 숨기기" else "확인번호 보기",
                enabled = !saving,
                modifier = Modifier.fillMaxWidth(),
                onClick = { showReference = !showReference }
            )
            Text(
                "확인번호는 편집 화면에서 볼 수 있어요. 평문 JSON 백업을 공유할 때는 번호 노출에 주의하세요.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )
            TripTextField(
                value = input.note,
                enabled = !saving,
                onValueChange = { input = input.copy(note = it); error = null },
                label = "메모",
                singleLine = false,
                modifier = Modifier.focusRequester(noteFocus),
                isError = invalidNote,
                supportingText = if (invalidNote) "메모는 2,000자까지 입력할 수 있어요." else "최대 2,000자"
            )
            TripDivider()
            TripSectionHeading(title = "예약 첨부")
            if (bookingId != null) {
                Text(
                    bookingAttachmentLabel(documents.size),
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary
                )
                if (documents.isEmpty()) {
                    Text(
                        "연결된 파일이 없습니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                }
                documents.forEach { document ->
                    TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(TripSpacing.md),
                            verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                        ) {
                            Text(
                                if (showReference) document.displayName
                                else bookingListLabel(document.displayName, stored?.referenceNumber.orEmpty()),
                                style = MaterialTheme.typography.bodyLarge,
                                color = palette.textPrimary
                            )
                            Text(
                                if (document.mimeType == "application/pdf") "PDF 문서" else "이미지",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                            if (runCatching { PortableMediaArchive.extension(document.mimeType, photo = false) }.isFailure) {
                                Text(
                                    "첨부 포함 백업에서 지원하지 않는 형식입니다. 지원되는 파일로 다시 연결해 주세요.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary
                                )
                            }
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                            ) {
                                TripSecondaryButton(
                                    label = "파일 열기",
                                    enabled = !saving && !opening,
                                    onClick = {
                                        if (!opening) {
                                            opening = true
                                            scope.launch {
                                                try {
                                                    error = openBookingFile(context, document, lifecycle)
                                                } finally {
                                                    opening = false
                                                }
                                            }
                                        }
                                    }
                                )
                                TripSecondaryButton(
                                    label = "파일 다시 연결",
                                    enabled = !saving && !opening,
                                    onClick = { pickDocument(document) }
                                )
                                TripSecondaryButton(
                                    label = "파일 연결 제거",
                                    enabled = !saving && !opening,
                                    onClick = { removingId = document.id }
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    if (pending.isEmpty()) "선택한 파일은 예약 정보와 함께 저장됩니다."
                    else "파일 ${pending.size}개 선택 · 아직 저장되지 않았습니다.",
                    color = palette.textSecondary
                )
                pending.forEach { file ->
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(bookingListLabel(file.name, input.referenceNumber.trim()),
                            color = palette.textPrimary, modifier = Modifier.align(androidx.compose.ui.Alignment.CenterVertically))
                        androidx.compose.material3.TextButton(
                            enabled = !saving,
                            onClick = { pending = pending - file; saveFailed = false }
                        ) { Text("선택 해제") }
                    }
                }
            }
            TripSecondaryButton(
                label = "PDF·이미지 첨부",
                modifier = Modifier.fillMaxWidth(),
                enabled = !saving && !opening,
                onClick = { pickDocument() }
            )
            Text(
                "PDF·JPEG·PNG·WebP·GIF·HEIC·HEIF·AVIF · 파일당 최대 10MiB",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )
            Text(
                "원본을 보관하려면 첨부 포함 백업을 사용하세요. " +
                    "파일 위치나 접근 권한이 바뀌면 다시 연결해 주세요.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )
            if (error != null) {
                TripErrorState(
                    title = "예약 작업 오류", description = requireNotNull(error),
                    onRetry = { error = null }, actionLabel = "닫기"
                )
            }
        }
    }
    if (showDiscard) {
        TripConfirmDialog(
            title = "예약 변경 사항 폐기",
            message = "저장하지 않은 예약 정보 변경을 버리시겠습니까?",
            confirmLabel = "폐기", destructive = true,
            onDismiss = { showDiscard = false },
            onConfirm = { showDiscard = false; onBack() }
        )
    }
    if (bookingId != null && removingId != null) {
        val id = requireNotNull(removingId)
        TripConfirmDialog(
            title = "문서 연결 제거",
            message = "첨부 연결만 제거합니다. 원본 파일은 삭제되지 않습니다.",
            confirmLabel = "연결 제거", destructive = true,
            onDismiss = { if (!saving) removingId = null },
            onConfirm = {
                if (!saving) {
                    saving = true
                    scope.launch {
                        try {
                            repository.detachDocument(tripId, bookingId, id)
                            removingId = null
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failed: Exception) {
                            removingId = null
                            error = "파일 연결을 제거하지 못했습니다."
                        } finally { saving = false }
                    }
                }
            }
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun BookingTimePicker(
    date: String,
    hour: Int,
    minute: Int,
    onDismiss: () -> Unit,
    onPicked: (String) -> Unit
) {
    val state = androidx.compose.material3.rememberTimePickerState(
        initialHour = hour, initialMinute = minute, is24Hour = true
    )
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(date + " 현지 시각") },
        shape = MaterialTheme.shapes.medium,
        text = { androidx.compose.material3.TimeInput(state = state) },
        confirmButton = {
            androidx.compose.material3.TextButton(
                onClick = { onPicked(bookingLocalMinute(date, state.hour, state.minute)) }
            ) { Text("확인") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("취소") } }
    )
}
