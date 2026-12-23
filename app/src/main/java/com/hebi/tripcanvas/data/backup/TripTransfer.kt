package com.hebi.tripcanvas.data.backup

import android.content.ContentResolver
import android.net.Uri
import com.hebi.tripcanvas.data.local.BookingAttachmentEntity
import com.hebi.tripcanvas.data.local.TripBackupSnapshot
import com.hebi.tripcanvas.data.local.TripEntity
import java.io.FileNotFoundException
import java.util.Locale
import kotlinx.coroutines.CancellationException

internal const val TRIP_TRANSFER_FORMAT = "tripcanvas-single-trip"

internal data class TripArrival(val archive: PortableAttachmentPreview, val existing: List<TripEntity>) {
    val trip get() = archive.snapshot.trips.single()
    val duplicate get() = existing.any { it.id == trip.id }
    val similar get() = existing.filter {
        it.id != trip.id && it.title == trip.title && it.startDate == trip.startDate && it.endDate == trip.endDate
    }
}

internal data class TransferCheck(
    val key: String,
    val label: String,
    val uri: String,
    val mime: String? = null,
    val size: Long = 0,
    val sha: String? = null,
    val problem: String? = null
)

internal data class TransferPlan(
    val snapshot: TripBackupSnapshot,
    val attachments: List<BookingAttachmentEntity>,
    val originals: List<TransferCheck>
) {
    val trip get() = snapshot.trips.single()
    fun select(excluded: Set<String>): TransferSelection {
        val (omitted, included) = originals.partition { it.key in excluded }
        require(omitted.size == excluded.size)
        return TransferSelection(this, included, omitted)
    }
}

internal data class TransferSelection(
    val plan: TransferPlan,
    val included: List<TransferCheck>,
    val omitted: List<TransferCheck>
) {
    val bytes = included.sumOf { it.size }
    val problem: String? get() = when {
        included.any { it.problem != null } -> "확인이 필요한 원본을 다시 연결하거나 제외하세요."
        included.size > PortableMediaArchive.MAX_FILES -> "원본을 100개 이하로 선택하세요."
        bytes > PortableMediaArchive.MAX_MEDIA_BYTES ->
            formatTransferSize(bytes - PortableMediaArchive.MAX_MEDIA_BYTES) + " 초과 · 큰 파일을 제외해 주세요."
        else -> null
    }

    // All changes are applied to the exported copy, never the live trip.
    fun forExport(): Pair<TripBackupSnapshot, List<BookingAttachmentEntity>> {
        require(problem == null)
        val links = included.associateBy { it.key }
        val schedules = plan.snapshot.itineraries.map { it.id }.toHashSet()
        val portable = plan.snapshot.copy(
            visits = plan.snapshot.visits.map { visit ->
                // Historical visits may outlive a removed schedule. Retain their title and timestamp.
                visit.copy(itineraryItemId = visit.itineraryItemId?.takeIf { it in schedules })
            },
            moments = plan.snapshot.moments.map { moment ->
                val replacement = links["photo:" + moment.id]
                when {
                    moment.photoUri == null -> moment
                    replacement != null -> moment.copy(photoUri = replacement.uri)
                    else -> moment.copy(photoUri = null, caption = moment.caption.ifBlank { "사진 원본 제외" })
                }
            }
        )
        return portable to plan.attachments.mapNotNull { attachment ->
            links["booking:" + attachment.id]?.let { link ->
                attachment.copy(uriString = link.uri, mimeType = requireNotNull(link.mime))
            }
        }
    }
}

internal fun formatTransferSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.KOREA, "%.1f KiB", bytes / 1024.0)
    else -> String.format(Locale.KOREA, "%.1f MiB", bytes / 1048576.0)
}

/** Capture a digest as well as the length, so replacing an original between
 * preview and save cannot silently change the user's selection. */
internal fun ContentResolver.inspectOriginal(
    key: String, label: String, uri: String, expectedMime: String?
): TransferCheck {
    val pending = TransferCheck(key, label, uri)
    return try {
        val source = Uri.parse(uri)
        if (source.scheme != "content" || source.authority.isNullOrBlank()) {
            return pending.copy(problem = "원본 위치를 확인하세요.")
        }
        val mime = getType(source)?.lowercase(Locale.ROOT)
            ?: return pending.copy(problem = "원본 위치와 형식을 확인하세요.")
        if (expectedMime != null && !mime.equals(expectedMime, ignoreCase = true)) {
            return pending.copy(problem = "원본 형식이 바뀌었습니다.")
        }
        if (mime !in (if (key.startsWith("photo:")) PortableMediaArchive.photoMimeTypes
            else PortableMediaArchive.bookingMimeTypes)) {
            return pending.copy(problem = "지원하지 않는 형식입니다.")
        }
        val (size, sha) = openInputStream(source)?.use {
            PortableMediaArchive.digest(it, PortableMediaArchive.MAX_FILE_BYTES.toLong())
        } ?: return pending.copy(problem = "원본을 열 수 없습니다.")
        if (size <= 0L) pending.copy(problem = "빈 파일입니다.")
        else pending.copy(mime = mime, size = size, sha = sha)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: SecurityException) {
        pending.copy(problem = "읽기 권한이 없습니다.")
    } catch (_: FileNotFoundException) {
        pending.copy(problem = "원본을 찾을 수 없습니다.")
    } catch (_: IllegalArgumentException) {
        pending.copy(problem = "파일당 10MiB 한도와 파일 형식을 확인하세요.")
    } catch (_: Exception) {
        pending.copy(problem = "원본에 접근할 수 없습니다. 연결을 확인하세요.")
    }
}
