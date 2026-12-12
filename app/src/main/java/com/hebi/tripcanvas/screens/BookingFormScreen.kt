package com.hebi.tripcanvas.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import com.hebi.tripcanvas.data.BookingInput
import com.hebi.tripcanvas.data.BookingRepository
import com.hebi.tripcanvas.data.BookingType
import com.hebi.tripcanvas.data.backup.PortableMediaArchive
import com.hebi.tripcanvas.data.toInput
import com.hebi.tripcanvas.designsystem.components.TripChoiceChip
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val BookingInputSaver = listSaver<BookingInput, String>(
    save = { listOf(it.type.name, it.title, it.startAtLocal, it.referenceNumber, it.note) },
    restore = { BookingInput(BookingType.valueOf(it[0]), it[1], it[2], it[3], it[4]) }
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
    val palette = TripDesign.palette
    val scope = rememberCoroutineScope()
    val stored = if (bookingId == null) null else {
        val selected by remember(repository, tripId, bookingId) {
            repository.observeItem(tripId, bookingId)
        }.collectAsState(initial = null)
        selected
    }
    val documents = if (bookingId == null) emptyList() else {
        val attached by remember(repository, bookingId) {
            repository.attachments(bookingId)
        }.collectAsState(initial = emptyList())
        attached
    }
    var input by rememberSaveable(tripId, bookingId, stateSaver = BookingInputSaver) {
        mutableStateOf(BookingInput())
    }
    var datePendingTime by rememberSaveable(tripId, bookingId) { mutableStateOf<String?>(null) }
    var hydrated by rememberSaveable(tripId, bookingId) { mutableStateOf(bookingId == null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showDiscard by remember { mutableStateOf(false) }
    var removingId by remember { mutableStateOf<String?>(null) }
    var showReference by remember(bookingId) { mutableStateOf(false) }
    LaunchedEffect(stored?.id) {
        if (!hydrated && stored != null) {
            input = stored.toInput()
            hydrated = true
        }
    }
    val dirty = hydrated && if (bookingId == null) {
        input != BookingInput()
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
        if (uri != null && bookingId != null && !saving) {
            error = null
            saving = true
            scope.launch {
                try {
                    val resolver = context.contentResolver
                    val (mime, display) = withContext(Dispatchers.IO) {
                        val type = resolver.getType(uri).orEmpty()
                        val name = resolver.query(
                            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
                        )?.use { cursor ->
                            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                        }
                        type to (name ?: "예약 문서")
                    }
                    repository.attachDocument(
                        tripId, bookingId, uri.toString(), display, mime,
                        retainReadPermission = {
                            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    ) { resolver.openInputStream(uri) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: SecurityException) {
                    error = "파일 접근 권한을 유지할 수 없습니다. 다른 파일을 선택해 주세요."
                } catch (failed: IllegalArgumentException) {
                    error = "파일을 연결할 수 없습니다. 비어 있지 않은 10MB 이하의 지원 파일을 선택해 주세요."
                } catch (_: Exception) {
                    error = "파일을 읽거나 연결하지 못했습니다. 원본을 확인한 뒤 다시 선택해 주세요."
                } finally {
                    saving = false
                }
            }
        }
    }

    TripPageFrame(
        title = if (bookingId == null) "예약 추가" else "예약 편집",
        onBack = requestBack,
        contentSpacing = TripSpacing.md
    ) {
        if (!hydrated) {
            TripLoadingState("예약 정보를 불러오는 중")
        } else {
            TripSectionHeading(
                title = "예약 정보",
                supportingText = "예약·결제를 대행하지 않고 기기에만 저장합니다."
            )
            TripTextField(
                value = input.title,
                onValueChange = { input = input.copy(title = it); error = null },
                label = "예약명 *",
                supportingText = "1~100자"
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
                        onClick = { input = input.copy(type = type) }
                    )
                }
            }
            TripSectionHeading(title = "예약 일정")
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
                        onClick = { datePendingTime = local.toLocalDate().toString() }
                    )
                    androidx.compose.material3.TextButton(onClick = {
                        input = input.copy(startAtLocal = "")
                        error = null
                    }) { Text("예약 일시 지우기", color = palette.textPrimary) }
                }
            }
            if (local == null) {
                Text("선택 사항입니다. 날짜 선택 후 여행지 시각을 지정하세요.", color = palette.textSecondary)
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
            TripSectionHeading(title = "확인번호·메모")
            TripTextField(
                value = input.referenceNumber,
                onValueChange = { input = input.copy(referenceNumber = it); error = null },
                label = "예약 확인번호",
                supportingText = "선택 사항 · 목록에서는 표시하지 않습니다.",
                visualTransformation = if (showReference) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                }
            )
            TripSecondaryButton(
                label = if (showReference) "확인번호 숨기기" else "확인번호 보기",
                modifier = Modifier.fillMaxWidth(),
                onClick = { showReference = !showReference }
            )
            Text(
                "확인번호는 이 편집 화면에서만 선택하여 볼 수 있습니다. " +
                    "JSON 백업에는 예약 확인번호가 포함될 수 있으므로 공유에 주의하세요.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )
            TripTextField(
                value = input.note,
                onValueChange = { input = input.copy(note = it); error = null },
                label = "메모",
                singleLine = false,
                supportingText = "최대 2,000자"
            )
            TripSectionHeading(
                title = "예약 첨부",
                supportingText = "PDF·JPEG·PNG·WebP·GIF·HEIC·HEIF·AVIF · 파일당 최대 10MB"
            )
            Text(
                "문서 원본과 접근 URI는 JSON 백업에 포함되지 않습니다. 파일 이동·삭제 또는 " +
                    "접근 권한 만료 시 다시 연결해야 합니다.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )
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
                                document.displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                color = palette.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (document.mimeType == "application/pdf") "PDF 문서" else "이미지",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                            if (runCatching { PortableMediaArchive.extension(document.mimeType, photo = false) }.isFailure) {
                                Text(
                                    "첨부 포함 백업에서 지원하지 않는 형식입니다. 지원 파일을 다시 첨부하고 이 연결을 제거하세요.",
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
                                    onClick = {
                                        error = openBookingFile(context, document)
                                    }
                                )
                                TripSecondaryButton(
                                    label = "파일 연결 제거",
                                    enabled = !saving,
                                    onClick = { removingId = document.id }
                                )
                            }
                        }
                    }
                }
                TripSecondaryButton(
                    label = "PDF·이미지 첨부",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving,
                    onClick = {
                        error = null
                        try {
                            documentPicker.launch(PortableMediaArchive.bookingMimeTypes.toTypedArray())
                        } catch (failed: ActivityNotFoundException) {
                            error = "기기의 파일 선택기를 열 수 없습니다. 파일 관리 앱을 확인해 주세요."
                        }
                    }
                )
            } else {
                Text(
                    "예약 정보를 저장한 뒤 파일을 첨부할 수 있습니다.",
                    color = palette.textSecondary
                )
            }
            if (error != null) {
                TripErrorState(
                    title = "예약 작업 오류", description = requireNotNull(error),
                    onRetry = { error = null }
                )
            }
            TripPrimaryButton(
                label = if (saving) "저장 중" else "예약 정보 저장",
                modifier = Modifier.fillMaxWidth(),
                enabled = !saving,
                onClick = {
                    if (!saving) {
                        saving = true; error = null
                        scope.launch {
                            try {
                                val id = repository.save(tripId, input, bookingId)
                                onSaved(id)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failed: Exception) {
                                error = failed.message ?: "예약 정보를 저장할 수 없습니다."
                            } finally { saving = false }
                        }
                    }
                }
            )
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
                            error = "파일 연결을 제거하지 못했습니다."
                        } finally { saving = false }
                    }
                }
            }
        )
    }
}

internal fun openBookingFile(
    context: android.content.Context,
    document: com.hebi.tripcanvas.data.local.BookingAttachmentEntity
): String? = try {
    val uri = Uri.parse(document.uriString)
    require(uri.scheme == "content" && !uri.authority.isNullOrBlank())
    context.startActivity(Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, document.mimeType)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    })
    null
} catch (_: ActivityNotFoundException) {
    "파일을 열 수 있는 앱이 없습니다. PDF 또는 이미지 뷰어를 확인해 주세요."
} catch (_: SecurityException) {
    "파일 접근 권한이 만료됐습니다. 예약 편집에서 파일을 다시 첨부해 주세요."
} catch (_: Exception) {
    "원본 파일을 열지 못했습니다. 예약 편집에서 파일을 다시 첨부해 주세요."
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
        shape = androidx.compose.ui.graphics.RectangleShape,
        text = { androidx.compose.material3.TimeInput(state = state) },
        confirmButton = {
            androidx.compose.material3.TextButton(
                onClick = { onPicked(bookingLocalMinute(date, state.hour, state.minute)) }
            ) { Text("확인") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("취소") } }
    )
}
