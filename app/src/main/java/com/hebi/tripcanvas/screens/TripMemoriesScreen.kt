package com.hebi.tripcanvas.screens

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.hebi.tripcanvas.data.TravelJournalRepository
import com.hebi.tripcanvas.data.backup.PhotoArchiveSourceException
import com.hebi.tripcanvas.data.backup.PortableMediaArchive
import com.hebi.tripcanvas.data.backup.TravelMediaExportService
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripStatusTag
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.ui.TripPageFrame
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
fun TripMemoriesScreen(
    tripId: String,
    journal: TravelJournalRepository,
    trips: com.hebi.tripcanvas.data.TripRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val palette = TripDesign.palette
    val scope = rememberCoroutineScope()
    val trip by remember(trips, tripId) { trips.observeTrip(tripId) }.collectAsState(initial = null)
    val visits by remember(tripId) { journal.visits(tripId) }.collectAsState(initial = emptyList())
    val moments by remember(tripId) { journal.moments(tripId) }.collectAsState(initial = emptyList())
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
    var sizeWarning by rememberSaveable(tripId) { mutableStateOf<String?>(null) }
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
                    val copied = mediaExport.export(tripId, uri, moments)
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
                    sizeWarning = if (bytes > PortableMediaArchive.MAX_FILE_BYTES) {
                        "이 사진은 10MiB를 초과해 첨부 포함 백업을 할 수 없습니다. ZIP으로 따로 보관하거나 더 작은 사진을 선택하세요."
                    } else null
                    if (momentId == null) {
                        photoUri = uri.toString()
                    } else {
                        check(journal.replaceMomentPhoto(tripId, momentId, uri.toString()))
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
        } catch (_: android.content.ActivityNotFoundException) {
            relinkMomentId = null
            showPhotoError(momentId, "기기의 파일 선택기를 열 수 없습니다.")
        }
    }
    TripPageFrame(title = "방문·사진 기록", onBack = onBack, contentSpacing = TripSpacing.md) {
        val zone = trip?.let { ZoneId.of(it.timeZoneId) }
        if (zone == null) {
            Text("여행 시간대를 확인하는 중입니다.")
            return@TripPageFrame
        }
        sizeWarning?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        TripSectionHeading(title = "방문 기록", supportingText = "${visits.size}건의 실제 방문 · ${zone.id}")
        if (visits.isEmpty()) {
            TripEmptyState("방문 완료한 일정이 없습니다.", "사진은 방문과 연결하지 않고도 기록할 수 있습니다.")
        }
        visits.forEach { visit ->
            TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(TripSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    Text(visit.titleSnapshot + " · " + formatMomentTime(visit.visitAtUtcMillis, zone),
                        style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    if (visit.note.isNotBlank()) {
                        Text(visit.note, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                    }
                    TripSecondaryButton(
                        label = if (selectedVisit == visit.id) "연결 선택됨" else "이 방문에 사진 연결",
                        enabled = !saving,
                        onClick = { selectedVisit = visit.id; error = null }
                    )
                }
            }
        }
        TripSectionHeading(title = "새 기록", supportingText = "사진 또는 메모를 저장할 수 있습니다.")
        TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(TripSpacing.md),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
            ) {
                val linked = visits.firstOrNull { it.id == selectedVisit }
                Text(if (selectedVisit == null) "방문 연결 없음" else "선택한 방문에 연결",
                    color = palette.textSecondary)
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
                    "ZIP은 사진당 25MiB, 여행당 200MiB까지입니다. 첨부 포함 백업은 파일당 10MiB, 모든 여행 합계 20MiB까지입니다.",
                    style = MaterialTheme.typography.bodySmall, color = palette.textSecondary
                )
                photoUri?.let {
                    Text("사진이 선택되었습니다. 파일은 원본 위치에 보관됩니다.", color = palette.textSecondary)
                    TravelPhotoThumbnail(listOf(it))
                }
                TripTextField(
                    value = caption,
                    onValueChange = { if (it.length <= 2000) caption = it },
                    label = "사진 설명·메모",
                    supportingText = "최대 2,000자",
                    singleLine = false
                )
                TripPrimaryButton(
                    label = if (saving) "저장 중" else "기록 저장",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving && (photoUri != null || caption.isNotBlank()),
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
                                    caption = ""
                                    photoUri = null
                                    selectedVisit = null
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    error = "기록 저장에 실패했습니다."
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
        TripSectionHeading(title = "저장된 기록", supportingText = "${moments.size}건의 사진·메모")
        if (moments.isEmpty()) {
            TripEmptyState("저장된 기록이 없습니다.", "새 사진이나 메모를 추가해 주세요.")
        }
        moments.forEach { moment ->
            TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(TripSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    Text(formatMomentTime(moment.createdAtUtcMillis, zone), color = palette.textSecondary)
                    Text(moment.caption.ifBlank { "사진 기록" }, style = MaterialTheme.typography.titleMedium)
                    Text(if (moment.visitId == null) "연결하지 않은 기록" else
                        visits.firstOrNull { it.id == moment.visitId }?.titleSnapshot ?: "연결 해제된 방문",
                        color = palette.textSecondary)
                    if (moment.photoUri != null) {
                        TravelPhotoThumbnail(listOf(moment.photoUri), photoRefresh)
                        TripSecondaryButton(label = "사진 열기", onClick = {
                            try {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(Uri.parse(moment.photoUri), "image/*")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(intent)
                                error = null
                            } catch (_: Exception) {
                                relinkError = moment.id to "사진 파일에 접근할 수 없습니다. 원본 사진을 다시 연결해 주세요."
                            }
                        })
                    }
                    TripSecondaryButton(
                        label = if (moment.photoUri == null) "원본 사진 연결" else "사진 다시 연결",
                        enabled = !saving && !exporting,
                        onClick = { choosePhoto(moment.id) }
                    )
                    relinkError?.takeIf { it.first == moment.id }?.let {
                        TripErrorState(title = "사진 연결 오류", description = it.second)
                    }
                }
            }
        }
        TripSectionHeading(title = "사진 원본 ZIP 내보내기")
        TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(TripSpacing.md),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
            ) {
                Text("현재 여행에서 선택해 저장한 사진만 ZIP으로 복사합니다. 메모가 포함되고 암호화되지 않으므로 안전하게 보관해 주세요. 다른 기기에서 ZIP을 앱으로 복원하는 기능은 아직 지원하지 않습니다.",
                    style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                TripSecondaryButton(
                    label = if (exporting) "사진 내보내는 중" else "사진 원본 ZIP 저장",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = moments.any { it.photoUri != null } && !exporting && !saving,
                    onClick = {
                        try {
                            exportPicker.launch("TripCanvas_photos_" + tripId.take(8) + ".zip")
                        } catch (_: android.content.ActivityNotFoundException) {
                            exportError = "기기의 파일 선택기를 열 수 없습니다."
                        }
                    }
                )
                exportError?.let { TripErrorState(title = "사진 내보내기 오류", description = it) }
                exportStatus?.let { TripStatusTag(it) }
            }
        }
        Text("사진 원본은 복사하지 않습니다. 원본을 이동·삭제하거나 접근 권한이 만료되면 열리지 않을 수 있습니다.",
            style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
    }
}

internal fun formatMomentTime(timestamp: Long, zone: ZoneId): String =
    DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm", java.util.Locale.ROOT)
        .withZone(zone).format(Instant.ofEpochMilli(timestamp))

private sealed interface TravelPhotoPreview {
    data object Loading : TravelPhotoPreview
    data object Unavailable : TravelPhotoPreview
    data class Ready(val image: ImageBitmap) : TravelPhotoPreview
}

@Composable
internal fun TravelPhotoThumbnail(uris: List<String>, refresh: Int = 0) {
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
        TravelPhotoPreview.Unavailable -> Text("사진을 열 수 없습니다. 방문·사진 기록에서 원본을 다시 연결해 주세요.")
        is TravelPhotoPreview.Ready -> Image(
            bitmap = result.image, contentDescription = "여행 기록 사진",
            modifier = Modifier.fillMaxWidth().height(180.dp),
            contentScale = ContentScale.Fit
        )
    }
}
