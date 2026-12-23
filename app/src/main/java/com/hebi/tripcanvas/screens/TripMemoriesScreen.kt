package com.hebi.tripcanvas.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.hebi.tripcanvas.data.TravelJournalRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.backup.PhotoArchiveSourceException
import com.hebi.tripcanvas.data.backup.PortableMediaArchive
import com.hebi.tripcanvas.data.backup.TravelMediaArchivePolicy
import com.hebi.tripcanvas.data.backup.TravelMediaExportService
import com.hebi.tripcanvas.data.local.TravelMomentEntity
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripStatusTag
import com.hebi.tripcanvas.designsystem.components.TripStatusTone
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.icons.TripIcons
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.ui.TripPageFrame
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@Composable
fun TripMemoriesScreen(
    tripId: String,
    journal: TravelJournalRepository,
    trips: TripRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val palette = TripDesign.palette
    val scope = rememberCoroutineScope()
    val records = remember(trips, journal, tripId) {
        combine(trips.observeTrip(tripId), journal.visits(tripId), journal.moments(tripId)) { trip, visits, moments ->
            trip?.let { Triple(ZoneId.of(it.timeZoneId), visits, moments) }
        }
    }
    var caption by rememberSaveable(tripId) { mutableStateOf("") }
    var saving by remember(tripId) { mutableStateOf(false) }
    var selectedVisit by rememberSaveable(tripId) { mutableStateOf<String?>(null) }
    var photoUri by rememberSaveable(tripId) { mutableStateOf<String?>(null) }
    var error by remember(tripId) { mutableStateOf<String?>(null) }
    val mediaExport = remember(context) { TravelMediaExportService(context.applicationContext) }
    var exporting by remember { mutableStateOf(false) }
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var exportError by remember { mutableStateOf<String?>(null) }
    var relinkMomentId by rememberSaveable(tripId) { mutableStateOf<String?>(null) }
    var relinkError by remember(tripId) { mutableStateOf<Pair<String, String>?>(null) }
    var largePhotoSelected by rememberSaveable(tripId) { mutableStateOf(false) }
    // The picker has counted the actual bytes, even if the provider omits size metadata.
    val oversizedByUri = remember(tripId) { mutableStateMapOf<String, Boolean>() }
    val sizeWarning = "이 사진은 10MiB를 초과해 첨부 포함 백업을 할 수 없습니다. ZIP으로 따로 보관하거나 더 작은 사진을 선택하세요."
    var photoRefresh by remember(tripId) { mutableStateOf(0) }
    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null && !exporting) {
            exporting = true
            exportStatus = null
            exportError = null
            scope.launch {
                try {
                    val copied = mediaExport.export(tripId, uri, journal.moments(tripId).first())
                    exportStatus = "사진 원본 " + copied + "개 ZIP 내보내기 완료"
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failed: PhotoArchiveSourceException) {
                    exportError = failed.message + " 문제가 있는 기록의 사진을 다시 연결한 뒤 시도하세요."
                } catch (_: Exception) {
                    exportError = "사진 내보내기에 실패했습니다. 사진 개수·저장 공간을 확인하고 새 파일을 선택해 주세요."
                } finally {
                    exporting = false
                }
            }
        }
    }

    fun showPhotoError(momentId: String?, message: String) {
        if (momentId == null) error = message else relinkError = momentId to message
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val momentId = relinkMomentId
        relinkMomentId = null
        if (uri != null && !saving) {
            saving = true
            scope.launch {
                try {
                    val bytes = mediaExport.validatePhoto(uri)
                    withContext(Dispatchers.IO) {
                        context.contentResolver.takePersistableUriPermission(
                            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                    val exceedsBackupLimit = bytes > PortableMediaArchive.MAX_FILE_BYTES
                    if (momentId == null) {
                        photoUri = uri.toString()
                        largePhotoSelected = exceedsBackupLimit
                    } else {
                        check(journal.replaceMomentPhoto(tripId, momentId, uri.toString()))
                        oversizedByUri[uri.toString()] = exceedsBackupLimit
                        photoRefresh++
                        exportStatus = null
                        exportError = null
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failed: PhotoArchiveSourceException) {
                    showPhotoError(momentId, failed.message.orEmpty())
                } catch (_: Exception) {
                    showPhotoError(momentId, "사진을 연결하지 못했습니다. 원본과 접근 권한을 확인한 뒤 다시 선택하세요.")
                } finally {
                    saving = false
                }
            }
        }
    }
    val choosePhoto: (String?) -> Unit = { momentId ->
        if (momentId == null) error = null else relinkError = null
        relinkMomentId = momentId
        try {
            picker.launch(PortableMediaArchive.photoMimeTypes.toTypedArray())
        } catch (_: ActivityNotFoundException) {
            relinkMomentId = null
            showPhotoError(momentId, "기기의 파일 선택기를 열 수 없습니다.")
        }
    }
    TripPageFrame(title = "방문·사진 기록", onBack = onBack, contentSpacing = TripSpacing.sm) {
        ArchiveContent(records, "여행 기록") { snapshot ->
            if (snapshot == null) {
                TripEmptyState("여행을 찾을 수 없습니다.", "내 여행에서 다른 여행을 선택해 주세요.")
                return@ArchiveContent
            }
            val (zone, visits, moments) = snapshot
            val photoCount = moments.count { it.photoUri != null }
            val visitById = remember(visits) { visits.associateBy { it.id } }
            val reference = visits.firstOrNull()?.visitAtUtcMillis?.let(Instant::ofEpochMilli) ?: Instant.now()
            TripSectionHeading(title = "방문 기록", supportingText = "${visits.size}건의 실제 방문 · ${tripZoneLabel(reference.atZone(zone))}")
            if (visits.isEmpty()) {
                TripEmptyState("방문 완료한 일정이 없습니다.", "사진이나 메모는 방문과 연결하지 않고도 남길 수 있어요.")
            } else {
                TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        visits.forEachIndexed { index, visit ->
                            key(visit.id) {
                                if (index > 0) TripDivider()
                                val isLinked = selectedVisit == visit.id
                                Column(
                                    modifier = Modifier.fillMaxWidth()
                                        .background(if (isLinked) palette.primaryTint else palette.surface)
                                        .padding(TripSpacing.md),
                                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                                ) {
                                    Text(
                                        visit.titleSnapshot + " · " + formatMomentTime(visit.visitAtUtcMillis, zone),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = palette.textPrimary
                                    )
                                    if (visit.note.isNotBlank()) {
                                        Text(visit.note, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                                    }
                                    TripSecondaryButton(
                                        label = if (isLinked) "연결 선택됨" else "이 방문에 사진 연결",
                                        enabled = !saving,
                                        onClick = { selectedVisit = visit.id; error = null }
                                    )
                                }
                            }
                        }
                    }
                }
            }
            TripSectionHeading(
                title = "새 기록",
                supportingText = "사진이나 메모를 따로 저장하거나 방문과 연결할 수 있어요.",
                modifier = Modifier.padding(top = TripSpacing.sm)
            )
            TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(TripSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
                ) {
                    val linked = selectedVisit?.let { visitById[it] }
                    TripStatusTag(
                        if (selectedVisit == null) "방문 연결 없음" else "선택한 방문에 연결",
                        if (linked == null) TripStatusTone.Neutral else TripStatusTone.Accent
                    )
                    if (selectedVisit != null) {
                        Text(linked?.titleSnapshot ?: "연결 해제된 방문", style = MaterialTheme.typography.titleMedium)
                        TripSecondaryButton(label = "방문 연결 해제", enabled = !saving,
                            onClick = { selectedVisit = null })
                    }
                    TripSecondaryButton(
                        label = "사진 선택",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !saving && !exporting,
                        onClick = { choosePhoto(null) }
                    )
                    Text(
                        "원본 사진을 이동하거나 접근 권한이 만료되면 다시 연결해야 합니다. 첨부 포함 백업은 파일당 10MiB, 모든 여행 합계 20MiB까지입니다.",
                        style = MaterialTheme.typography.bodySmall, color = palette.textSecondary
                    )
                    photoUri?.let {
                        Text("사진이 선택되었습니다. 파일은 원본 위치에 보관됩니다.", color = palette.textSecondary)
                        TravelPhotoThumbnail(listOf(it))
                        TripSecondaryButton("선택한 사진 빼기", enabled = !saving, onClick = {
                            photoUri = null
                            largePhotoSelected = false
                        })
                    }
                    if (largePhotoSelected) {
                        Text(sizeWarning, color = palette.warning, style = MaterialTheme.typography.bodyMedium)
                    }
                    TripTextField(
                        value = caption,
                        onValueChange = { if (!saving) caption = it },
                        label = "사진 설명·메모",
                        supportingText = if (caption.length > 2000) "메모는 2,000자까지 입력할 수 있어요." else "${caption.length} / 2,000자",
                        isError = caption.length > 2000,
                        singleLine = false
                    )
                    TripPrimaryButton(
                        label = if (saving) "저장 중" else "기록 저장",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !saving && !exporting && caption.length <= 2000 &&
                            (photoUri != null || caption.isNotBlank()) && (selectedVisit == null || linked != null),
                        onClick = {
                            if (!saving) {
                                saving = true
                                error = null
                                val note = caption
                                val visitId = selectedVisit
                                val photo = photoUri
                                scope.launch {
                                    try {
                                        journal.addMoment(tripId, visitId, photo, note)
                                        if (photo != null) oversizedByUri[photo] = largePhotoSelected
                                        caption = ""
                                        photoUri = null
                                        largePhotoSelected = false
                                        selectedVisit = null
                                        exportStatus = null
                                        exportError = null
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        error = "기록을 저장하지 못했습니다. 방문 연결과 사진 권한을 확인해 주세요."
                                    } finally {
                                        saving = false
                                    }
                                }
                            }
                        }
                    )
                }
            }
            error?.let { TripErrorState(title = "여행 기록 오류", description = it) }
            TripSectionHeading(title = "저장된 기록", supportingText = "${moments.size}건의 사진·메모",
                modifier = Modifier.padding(top = TripSpacing.sm))
            if (moments.isEmpty()) {
                TripEmptyState("저장된 기록이 없습니다.", "새 사진이나 메모를 추가해 주세요.")
            }
            moments.forEach { moment ->
                TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(TripSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                    ) {
                        key(moment.id) {
                            MomentActions(
                                moment, zone, enabled = !saving && !exporting,
                                choosePhoto = { choosePhoto(moment.id) },
                                save = { change, text, close ->
                                    if (!saving && !exporting) {
                                        saving = true
                                        scope.launch {
                                            try {
                                                val changed = when (change) {
                                                    MomentAction.Delete -> journal.deleteMoment(moment)
                                                    else -> journal.editMoment(moment, text, change == MomentAction.Detach)
                                                }
                                                check(changed)
                                                exportStatus = null
                                                exportError = null
                                                close(null)
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                close("기록을 변경하지 못했어요. 최신 기록을 확인해 주세요.")
                                            } finally {
                                                saving = false
                                            }
                                        }
                                    }
                                }
                            )
                        }
                        Text(moment.caption.ifBlank { "사진 기록" }, style = MaterialTheme.typography.bodyLarge, color = palette.textPrimary)
                        Text(if (moment.visitId == null) "연결하지 않은 기록" else
                            visitById[moment.visitId]?.titleSnapshot ?: "연결 해제된 방문",
                            color = palette.textSecondary)
                        if (moment.photoUri != null) {
                            TravelPhotoThumbnail(listOf(moment.photoUri), photoRefresh) {
                                TripSecondaryButton(label = "사진 다시 연결", enabled = !saving && !exporting,
                                    onClick = { choosePhoto(moment.id) })
                            }
                            if (oversizedByUri[moment.photoUri] ?: photoExceedsBackupLimit(moment.photoUri)) {
                                Text(sizeWarning, color = palette.warning, style = MaterialTheme.typography.bodyMedium)
                            }
                            TripSecondaryButton(label = "사진 열기", onClick = {
                                try {
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(Uri.parse(moment.photoUri), "image/*")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(intent)
                                    relinkError = null
                                } catch (_: ActivityNotFoundException) {
                                    relinkError = moment.id to "사진을 열 수 있는 앱이 없습니다. 이미지 뷰어를 확인해 주세요."
                                } catch (_: SecurityException) {
                                    relinkError = moment.id to "권한이 만료됐습니다. 사진을 다시 선택해 주세요."
                                } catch (_: Exception) {
                                    relinkError = moment.id to "사진 파일에 접근할 수 없습니다. 원본 사진을 다시 연결해 주세요."
                                }
                            })
                        }
                        if (moment.photoUri == null) {
                            TripSecondaryButton(
                                label = "원본 사진 연결",
                                enabled = !saving && !exporting,
                                onClick = { choosePhoto(moment.id) }
                            )
                        }
                        relinkError?.takeIf { it.first == moment.id }?.let {
                            TripErrorState(title = "사진 연결 오류", description = it.second)
                        }
                    }
                }
            }
            TripSectionHeading(title = "사진 원본 ZIP 내보내기", modifier = Modifier.padding(top = TripSpacing.sm))
            TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(TripSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
                ) {
                    val maxPhotos = TravelMediaArchivePolicy.MAX_PHOTOS
                    TripStatusTag(
                        "이 여행의 사진 ${photoCount}개",
                        if (photoCount > maxPhotos) TripStatusTone.Warning else TripStatusTone.Neutral
                    )
                    Text(
                        "이 여행의 사진과 메모를 암호화하지 않은 ZIP 파일로 복사합니다. 앱에서 복원할 수 없습니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary
                    )
                    Text(
                        "사진 1~${maxPhotos}개 · 사진당 25MiB · 전체 200MiB까지",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                    TripSecondaryButton(
                        label = if (exporting) "사진 내보내는 중" else "사진 원본 ZIP 저장",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = photoCount in 1..maxPhotos && !exporting && !saving,
                        onClick = {
                            try {
                                exportPicker.launch("TripCanvas_photos_" + tripId.take(8) + ".zip")
                            } catch (_: ActivityNotFoundException) {
                                exportError = "기기의 파일 선택기를 열 수 없습니다."
                            }
                        }
                    )
                    exportError?.let { TripErrorState(title = "사진 내보내기 오류", description = it) }
                    exportStatus?.let { TripStatusTag(it, TripStatusTone.Success) }
                }
            }
        }
    }
}

private enum class MomentAction { Edit, Detach, Delete }

@Composable
private fun MomentActions(
    moment: TravelMomentEntity,
    zone: ZoneId,
    enabled: Boolean,
    choosePhoto: () -> Unit,
    save: (MomentAction, String, (String?) -> Unit) -> Unit
) {
    val palette = TripDesign.palette
    var expanded by remember { mutableStateOf(false) }
    var action by rememberSaveable(moment.id, moment.caption, moment.photoUri) { mutableStateOf<MomentAction?>(null) }
    var text by rememberSaveable(moment.id) { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    fun begin(next: MomentAction) {
        expanded = false
        problem = null
        text = moment.caption
        action = next
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(formatMomentTime(moment.createdAtUtcMillis, zone), modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
        Box {
            IconButton(
                onClick = { expanded = true }, enabled = enabled,
                modifier = Modifier.size(TripSizes.minimumTouchTarget)
            ) {
                Icon(TripIcons.MoreVert, "기록 관리: " + moment.caption.take(24).ifBlank { "사진 기록" },
                    tint = palette.textPrimary)
            }
            DropdownMenu(
                expanded = expanded && enabled,
                onDismissRequest = { expanded = false },
                containerColor = palette.surface, tonalElevation = 0.dp, shadowElevation = 0.dp,
                border = BorderStroke(1.dp, palette.outline)
            ) {
                DropdownMenuItem(text = { Text("메모 수정") }, onClick = { begin(MomentAction.Edit) })
                if (moment.photoUri != null) {
                    DropdownMenuItem(text = { Text("사진 바꾸기") }, onClick = {
                        expanded = false
                        choosePhoto()
                    })
                    DropdownMenuItem(text = { Text("사진 연결 해제") }, onClick = { begin(MomentAction.Detach) })
                }
                DropdownMenuItem(text = { Text("기록 삭제", color = palette.error) },
                    onClick = { begin(MomentAction.Delete) })
            }
        }
    }
    val active = action ?: return
    val dismiss = { if (enabled) action = null }
    val applyChange = {
        if (enabled) save(active, text) { failure ->
            problem = failure
            if (failure == null) action = null
        }
    }
    if (active == MomentAction.Delete) {
        TripConfirmDialog(
            title = "이 기록을 삭제할까요?",
            message = problem ?: "방문 이력과 기기의 원본 사진은 남습니다. 이미 저장한 ZIP과 백업 파일은 바뀌지 않습니다.",
            confirmLabel = "삭제", destructive = true, enabled = enabled,
            onDismiss = dismiss, onConfirm = applyChange
        )
        return
    }
    val detach = active == MomentAction.Detach
    val needsText = (detach || moment.photoUri == null) && text.isBlank()
    val valid = !needsText && text.length <= 2_000
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (detach) "사진 연결 해제" else "기록 메모 수정") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
                if (detach) Text("원본 사진은 기기에 남고 이 기록에는 메모만 남습니다.")
                TripTextField(
                    value = text, onValueChange = { text = it; problem = null },
                    label = "사진 설명·메모", enabled = enabled, singleLine = false,
                    supportingText = when {
                        needsText -> "메모를 입력하거나 더보기에서 기록 삭제를 선택하세요."
                        text.length > 2_000 -> "메모는 2,000자까지 입력할 수 있어요."
                        else -> "${text.length} / 2,000자"
                    },
                    isError = !valid
                )
                problem?.let { Text(it, color = palette.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = applyChange, enabled = valid && enabled) {
                Text(if (detach) "연결 해제" else "저장")
            }
        },
        dismissButton = { TextButton(onClick = dismiss, enabled = enabled) { Text("취소") } },
        shape = MaterialTheme.shapes.large, containerColor = palette.surface
    )
}

// Recheck existing records on entry without decoding or reading the whole photo again.
@Composable
private fun photoExceedsBackupLimit(source: String): Boolean {
    val resolver = LocalContext.current.contentResolver
    val oversized by key(source) {
        produceState(initialValue = false, key1 = resolver) {
            value = withContext(Dispatchers.IO) {
                try {
                    resolver.query(Uri.parse(source), arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                        val column = cursor.getColumnIndex(OpenableColumns.SIZE)
                        column >= 0 && cursor.moveToFirst() && !cursor.isNull(column) &&
                            cursor.getLong(column) > PortableMediaArchive.MAX_FILE_BYTES
                    } == true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The thumbnail already provides recovery for an unavailable original.
                    false
                }
            }
        }
    }
    return oversized
}

internal fun formatMomentTime(timestamp: Long, zone: ZoneId): String =
    DateTimeFormatter.ofPattern("yyyy.MM.dd (E) HH:mm", java.util.Locale.KOREAN)
        .withZone(zone).format(Instant.ofEpochMilli(timestamp))

private sealed interface TravelPhotoPreview {
    data object Loading : TravelPhotoPreview
    data object Unavailable : TravelPhotoPreview
    data class Ready(val image: ImageBitmap) : TravelPhotoPreview
}

@Composable
internal fun TravelPhotoThumbnail(
    uris: List<String>,
    refresh: Int = 0,
    onUnavailable: (@Composable () -> Unit)? = null
) {
    val context = LocalContext.current
    val preview by key(uris, refresh) {
        produceState<TravelPhotoPreview>(TravelPhotoPreview.Loading, context) {
            val image = withContext(Dispatchers.IO) {
                uris.firstNotNullOfOrNull { source ->
                    ensureActive()
                    try {
                        context.contentResolver.openInputStream(Uri.parse(source))?.use { stream ->
                            BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply {
                                inSampleSize = 8
                            })?.asImageBitmap()
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            value = image?.let { TravelPhotoPreview.Ready(it) } ?: TravelPhotoPreview.Unavailable
        }
    }
    when (val result = preview) {
        TravelPhotoPreview.Loading -> Text("사진을 불러오는 중입니다.")
        TravelPhotoPreview.Unavailable -> {
            Text(if (onUnavailable == null) "사진을 열 수 없습니다. 방문·사진 기록에서 원본을 다시 연결해 주세요."
                else "사진을 열 수 없습니다. 원본과 접근 권한을 확인해 주세요.")
            onUnavailable?.invoke()
        }
        is TravelPhotoPreview.Ready -> Image(
            bitmap = result.image, contentDescription = "여행 기록 사진",
            modifier = Modifier.fillMaxWidth().height(180.dp).clip(MaterialTheme.shapes.small)
                .background(TripDesign.palette.surfaceSubtle),
            contentScale = ContentScale.Fit
        )
    }
}
