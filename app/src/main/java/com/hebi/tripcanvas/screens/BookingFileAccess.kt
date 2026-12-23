package com.hebi.tripcanvas.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import com.hebi.tripcanvas.data.BookingFileSource
import com.hebi.tripcanvas.data.BookingRepository
import com.hebi.tripcanvas.data.local.BookingAttachmentEntity
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import java.io.FileNotFoundException
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

internal suspend fun bookingFileSource(context: Context, uri: Uri): BookingFileSource =
    withContext(Dispatchers.IO) {
        require(uri.scheme == "content" && !uri.authority.isNullOrBlank() && uri.toString().length <= 2048)
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
        BookingFileSource(
            uri.toString(), name?.take(250)?.ifBlank { "예약 문서" } ?: "예약 문서",
            resolver.getType(uri).orEmpty(),
            retainReadPermission = { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) },
            openInputStream = { resolver.openInputStream(uri) }
        )
    }

// A successful permission check alone cannot tell whether a document is still there.
private suspend fun accessProblem(context: Context, document: BookingAttachmentEntity): String? =
    withContext(Dispatchers.IO) {
        try {
            val uri = Uri.parse(document.uriString)
            require(uri.scheme == "content" && !uri.authority.isNullOrBlank())
            val read = context.contentResolver.openInputStream(uri)?.use { it.read() }
            if (read == null || read < 0) "읽을 내용이 없습니다. 파일을 다시 연결해 주세요." else null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            "접근 권한이 만료됐습니다. 예약 편집에서 파일을 다시 연결해 주세요."
        } catch (_: FileNotFoundException) {
            "원본을 찾을 수 없습니다. 파일 위치와 연결 상태를 확인해 주세요."
        } catch (_: IOException) {
            "파일을 읽지 못했습니다. 연결 상태를 확인한 뒤 다시 시도해 주세요."
        } catch (_: Exception) {
            "원본을 열지 못했습니다. 예약 편집에서 파일을 다시 연결해 주세요."
        }
    }

internal suspend fun openBookingFile(
    context: Context,
    document: BookingAttachmentEntity,
    lifecycle: Lifecycle
): String? {
    accessProblem(context, document)?.let { return it }
    if (lifecycle.currentState != Lifecycle.State.RESUMED) return "화면으로 돌아온 뒤 다시 열어 주세요."
    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(document.uriString), document.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
        null
    } catch (_: ActivityNotFoundException) {
        "파일을 열 수 있는 앱이 없습니다. PDF 또는 이미지 뷰어를 확인해 주세요."
    } catch (_: SecurityException) {
        "파일 접근 권한을 확인해 주세요. 예약 편집에서 파일을 다시 연결할 수 있습니다."
    } catch (_: Exception) {
        "파일을 열지 못했습니다. 뷰어와 연결 상태를 확인한 뒤 다시 시도해 주세요."
    }
}

private data class BookingCheck(val bookingId: String, val title: String, val name: String, val issue: String?)

@Composable
internal fun BookingFileCheckDialog(
    repository: BookingRepository,
    tripId: String,
    onDismiss: () -> Unit,
    onEdit: (String) -> Unit
) {
    val context = LocalContext.current
    val palette = TripDesign.palette
    var retry by remember { mutableIntStateOf(0) }
    var checks by remember(retry) { mutableStateOf<List<BookingCheck>?>(null) }
    var failed by remember(retry) { mutableStateOf(false) }
    var timestamp by remember(retry) { mutableStateOf("") }
    LaunchedEffect(tripId, retry) {
        try {
            val results = mutableListOf<BookingCheck>()
            for (booking in repository.observe(tripId).first()) {
                for (document in repository.attachments(booking.id).first()) {
                    results += BookingCheck(
                        booking.id, bookingListLabel(booking.title, booking.referenceNumber),
                        bookingListLabel(document.displayName, booking.referenceNumber),
                        accessProblem(context, document)
                    )
                }
            }
            timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM.dd HH:mm"))
            checks = results.sortedBy { it.issue == null }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("예약 첨부 확인", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
            ) {
                val rows = checks
                when {
                    failed -> Text("예약 자료를 불러오지 못했습니다. 다시 확인해 주세요.", color = palette.error)
                    rows == null -> Text("이 여행의 예약 파일을 확인하고 있어요.")
                    rows.isEmpty() -> Text("이 여행에 연결된 예약 파일이 없습니다.")
                    else -> {
                        val good = rows.count { it.issue == null }
                        Text("접근 가능 ${good}개 · 확인 필요 ${rows.size - good}개",
                            style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Text("기기 시각 $timestamp 기준으로 파일 접근을 확인했습니다. 출발 전에 오프라인에서 직접 열어 보세요.",
                            style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        rows.forEach { row ->
                            TripDivider()
                            Text(row.title, style = MaterialTheme.typography.titleSmall)
                            Text(row.name, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                            Text(row.issue ?: "현재 접근 가능", color = if (row.issue == null) palette.primaryAction else palette.warning)
                            if (row.issue != null) {
                                TextButton(onClick = { onEdit(row.bookingId) }, modifier = Modifier.fillMaxWidth()) {
                                    Text("예약 편집에서 다시 연결")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기") } },
        dismissButton = { TextButton(onClick = { retry++ }, enabled = failed || checks != null) { Text("다시 확인") } },
        shape = MaterialTheme.shapes.large,
        containerColor = palette.surface
    )
}
