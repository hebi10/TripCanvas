package com.hebi.tripcanvas.data.backup

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.room.withTransaction
import com.hebi.tripcanvas.data.local.BookingAttachmentEntity
import com.hebi.tripcanvas.data.local.TripBackupSnapshot
import com.hebi.tripcanvas.data.local.TripDatabase
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

data class PortableAttachmentExportResult(val trips: Int, val files: Int, val originalBytes: Int)

class PortableAttachmentSourceException(message: String) : IOException(message)

private const val MAX_MANAGED_BYTES = 200L * 1024 * 1024

internal fun requireRestoreCapacity(owned: Long, incoming: Long, usable: Long) {
    require(incoming in 0L..MAX_MANAGED_BYTES && owned in 0L..(MAX_MANAGED_BYTES - incoming)) {
        "복원한 첨부 저장 공간이 부족합니다. 사용하지 않는 복원 파일을 정리해 주세요."
    }
    require(usable > 0L && usable >= incoming) {
        "기기에 원본을 저장할 공간이 부족합니다. 여유 공간을 확인해 주세요."
    }
}

/** Full portable archive creation. The archive never replaces or deletes its source files. */
class PortableAttachmentBackupService(
    private val context: Context,
    private val database: TripDatabase
) {
    private data class Source(
        val uri: String,
        val id: String,
        val bookingId: String? = null,
        val displayName: String? = null,
        val mimeType: String? = null,
        val addedAtMillis: Long? = null
    ) {
        val photo: Boolean get() = bookingId == null
    }

    private fun attachmentSources(
        snapshot: com.hebi.tripcanvas.data.local.TripBackupSnapshot,
        attachments: List<BookingAttachmentEntity>
    ): List<Source> =
        snapshot.moments.mapNotNull { moment ->
            moment.photoUri?.let {
                Source(uri = it, id = moment.id, displayName = moment.caption.take(60))
            }
        } + attachments.map { attachment ->
            Source(attachment.uriString, attachment.id, attachment.bookingId,
                attachment.displayName, attachment.mimeType, attachment.addedAtMillis)
        }

    // Validate the actual streams before the user creates a destination. Export checks them again.
    suspend fun checkSources() = withContext(Dispatchers.IO) {
        val sources = database.withTransaction {
            val dao = database.backupDao()
            attachmentSources(dao.snapshot(), dao.allBookingAttachments())
        }
        if (sources.isEmpty()) throw PortableAttachmentSourceException("백업할 원본이 없습니다. 데이터만 암호화를 이용하세요.")
        if (sources.size > PortableMediaArchive.MAX_FILES) {
            throw PortableAttachmentSourceException("전체 여행의 사진과 예약 첨부를 합쳐 100개까지 백업할 수 있습니다.")
        }
        val task = currentCoroutineContext()
        val resolver = context.contentResolver
        var remaining = PortableMediaArchive.MAX_MEDIA_BYTES
        sources.forEachIndexed { index, source ->
            task.ensureActive()
            try {
                val uri = Uri.parse(source.uri)
                require(uri.scheme == "content" && uri.authority != null)
                val type = requireNotNull(resolver.getType(uri)).lowercase(Locale.ROOT)
                PortableMediaArchive.extension(type, source.photo)
                if (!source.photo) require(type == source.mimeType?.lowercase(Locale.ROOT))
                remaining -= requireNotNull(resolver.openInputStream(uri)).use { stream ->
                    PortableMediaArchive.measureMedia(stream, remaining) { task.ensureActive() }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                val kind = if (source.photo) "사진" else "예약 첨부"
                val name = source.displayName?.take(60)?.takeIf { it.isNotBlank() } ?: "파일"
                throw PortableAttachmentSourceException(
                    "${index + 1}번째 $kind ‘$name’을 확인해 주세요. 파일당 10MiB, 전체 20MiB까지입니다. 원본 크기와 접근 권한, 형식을 확인해 주세요."
                )
            }
        }
    }

    private suspend fun tripContent(tripId: String) = database.withTransaction {
        val dao = database.backupDao()
        dao.tripSnapshot(tripId) to dao.scopedBookingAttachment(tripId)
    }

    internal suspend fun prepareTrip(
        tripId: String,
        replacements: Map<String, Uri> = emptyMap()
    ): TransferPlan = withContext(Dispatchers.IO) {
        val (snapshot, attachments) = tripContent(tripId)
        require(snapshot.trips.single().id == tripId)
        val bookings = snapshot.bookings.associateBy { it.id }
        val moments = snapshot.moments.associateBy { it.id }
        val sources = attachmentSources(snapshot, attachments)
        val task = currentCoroutineContext()
        val records = sources.mapIndexed { index, source ->
            task.ensureActive()
            val key = (if (source.photo) "photo:" else "booking:") + source.id
            val label = if (source.photo) {
                val instant = java.time.Instant.ofEpochMilli(moments.getValue(source.id).createdAtUtcMillis)
                val date = instant.atZone(java.time.ZoneId.of(snapshot.trips.single().timeZoneId)).toLocalDate()
                "사진 " + (index + 1) + " · " + date.toString().replace('-', '.')
            } else {
                val reference = bookings.getValue(requireNotNull(source.bookingId)).referenceNumber
                val name = requireNotNull(source.displayName)
                val masked = if (reference.isBlank()) name else name.replace(reference, "•••", ignoreCase = true)
                // A repeated short confirmation number can expand when masked.
                "예약 · " + masked.take(250)
            }
            val replacement = replacements[key]
            context.contentResolver.inspectOriginal(
                key, label, replacement?.toString() ?: source.uri,
                source.mimeType.takeIf { replacement == null }
            )
        }
        TransferPlan(snapshot, attachments, records)
    }

    internal suspend fun exportTrip(
        destination: Uri, password: CharArray, approved: TransferSelection, dataOnlyConfirmed: Boolean = false
    ): PortableAttachmentExportResult {
        require(approved.included.isNotEmpty() || dataOnlyConfirmed)
        require(approved == approved.plan.select(approved.omitted.map { it.key }.toSet()))
        return writeArchive(destination, password, approved)
    }

    suspend fun export(destination: Uri, password: CharArray): PortableAttachmentExportResult =
        writeArchive(destination, password, null)

    private suspend fun writeArchive(
        destination: Uri, password: CharArray, transfer: TransferSelection?
    ): PortableAttachmentExportResult =
        withContext(Dispatchers.IO) {
            require(EncryptedTripBackup.validPassword(password))
            require(destination.scheme == "content" && destination.authority != null)
            val coroutine = currentCoroutineContext()
            val (snapshot, attachments) = if (transfer != null) {
                checkTransferCurrent(transfer)
                transfer.forExport()
            } else database.withTransaction {
                val dao = database.backupDao()
                dao.snapshot() to dao.allBookingAttachments()
            }
            RestoreCheckpointCodec.validate(RestoreCheckpoint("portable", System.currentTimeMillis(), snapshot, attachments))
            val sources = attachmentSources(snapshot, attachments)
            require(sources.size <= PortableMediaArchive.MAX_FILES && (sources.isNotEmpty() || transfer != null)) {
                "첨부 파일은 1~100개까지 백업할 수 있습니다."
            }
            require(sources.none { Uri.parse(it.uri) == destination }) {
                "원본 파일을 백업 저장 대상으로 지정할 수 없습니다."
            }
            val checks = transfer?.included?.associateBy { it.key }
            if (transfer != null) {
                require(sources.size == transfer.included.size)
                require(transfer.plan.originals.none { Uri.parse(it.uri) == destination })
            }

            // Portable snapshots never persist a device-specific photo URI.
            val photoIndexes = sources.mapIndexedNotNull { index, source ->
                if (source.photo) source.id to index else null
            }.toMap()
            val portable = snapshot.copy(moments = snapshot.moments.map { moment ->
                val index = photoIndexes[moment.id]
                if (index == null) moment else moment.copy(photoUri = PortableMediaArchive.photoPlaceholder(index))
            })
            val snapshotBytes = TripBackupCodec.encode(portable).toByteArray(Charsets.UTF_8)
            val resolver = context.contentResolver
            var stage: File? = null
            try {
                require(snapshotBytes.size <= TripBackupCodec.MAX_BYTES)
                val staged = File.createTempFile("tc-media-", ".encrypted", context.cacheDir)
                stage = staged
                var total = 0
                FileOutputStream(staged).use { output ->
                    PortableMediaArchive.writeEncryptedZip(output, password) { zip ->
                        zip.putNextEntry(ZipEntry("snapshot.json"))
                        zip.write(snapshotBytes)
                        zip.closeEntry()
                        val media = JSONArray()
                        sources.forEachIndexed { index, source ->
                            coroutine.ensureActive()
                            val kind = if (source.photo) "여행 사진" else "예약 첨부"
                            val name = source.displayName?.ifBlank { null }?.let { " ‘$it’" }.orEmpty()
                            val action = if (source.photo) {
                                "방문·사진 기록에서 지원 형식의 파일을 다시 연결하세요."
                            } else {
                                "예약 편집에서 지원 파일을 다시 첨부하고 기존 연결을 제거하세요."
                            }
                            try {
                                val uri = Uri.parse(source.uri)
                                require(uri.scheme == "content" && uri.authority != null)
                                val mime = resolver.getType(uri)?.lowercase(Locale.ROOT)
                                    ?: throw IOException("첨부 파일 형식을 확인할 수 없습니다.")
                                if (!source.photo) {
                                    require(source.mimeType?.lowercase(Locale.ROOT) == mime) {
                                        "예약 첨부 파일 형식이 변경되었습니다."
                                    }
                                }
                                val entry = PortableMediaArchive.mediaPath(index, mime, source.photo)
                                val row = JSONObject()
                                    .put("kind", if (source.photo) "photo" else "booking")
                                    .put("id", source.id)
                                    .put("path", entry)
                                    .put("mimeType", mime)
                                if (!source.photo) {
                                    row.put("bookingId", source.bookingId)
                                        .put("displayName", source.displayName)
                                        .put("addedAtMillis", source.addedAtMillis)
                                }
                                val input = resolver.openInputStream(uri)
                                    ?: throw IOException("첨부 원본을 열 수 없습니다.")
                                val copied = input.use {
                                    zip.putNextEntry(ZipEntry(entry))
                                    PortableMediaArchive.copyMedia(it, zip, PortableMediaArchive.MAX_MEDIA_BYTES - total)
                                        .also { zip.closeEntry() }
                                }
                                if (checks != null) {
                                    val key = (if (source.photo) "photo:" else "booking:") + source.id
                                    val approved = checks.getValue(key)
                                    require(approved.mime == mime && approved.sha == copied.sha256 &&
                                        approved.size == copied.bytes.toLong())
                                }
                                total += copied.bytes
                                media.put(row.put("bytes", copied.bytes).put("sha256", copied.sha256))
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                if (checks != null) throw PortableAttachmentSourceException(
                                    "확인한 원본이 바뀌었거나 읽을 수 없습니다. 다시 확인해 주세요."
                                )
                                throw PortableAttachmentSourceException(
                                    "$kind$name 파일을 백업할 수 없습니다. 형식·접근 권한과 용량(파일당 10MB, 전체 20MB)을 확인하세요. $action"
                                )
                            }
                        }
                        val manifest = JSONObject()
                            .put("format", if (transfer != null) TRIP_TRANSFER_FORMAT else "tripcanvas-portable-media")
                            .put("version", 1).put("media", media).put("originalBytes", total)
                            .apply {
                                if (transfer != null) {
                                    put("originalCount", transfer.plan.originals.size)
                                    put("excluded", JSONArray(transfer.omitted.map { it.label }))
                                }
                            }
                            .toString().toByteArray(Charsets.UTF_8)
                        try {
                            require(manifest.size <= PortableMediaArchive.MAX_MANIFEST_BYTES)
                            zip.putNextEntry(ZipEntry("manifest.json"))
                            zip.write(manifest)
                            zip.closeEntry()
                        } finally {
                            manifest.fill(0)
                        }
                    }
                    output.fd.sync()
                }
                coroutine.ensureActive()
                val expected = staged.inputStream().use { PortableMediaArchive.digest(it) }
                require(expected.first > 0 && expected.first <= PortableMediaArchive.MAX_ENVELOPE_BYTES.toLong())

                // SAF CreateDocument is used by the UI. Refuse any nonempty destination,
                // including a distinct URI pointing at the same nonempty source file.
                val empty = resolver.openInputStream(destination)?.use { it.read() == -1 }
                    ?: throw IOException("새 백업 저장 파일을 확인할 수 없습니다.")
                require(empty) { "이미 자료가 있는 파일은 덮어쓰지 않습니다." }
                if (transfer != null) checkTransferCurrent(transfer)
                coroutine.ensureActive()
                val output = resolver.openOutputStream(destination, "wt")
                    ?: throw IOException("백업 저장 파일을 열 수 없습니다.")
                output.use { out -> staged.inputStream().use { it.copyTo(out) } }
                val actual = resolver.openInputStream(destination)?.use { PortableMediaArchive.digest(it) }
                    ?: throw IOException("저장된 백업을 다시 열 수 없습니다.")
                require(actual == expected) { "저장된 백업 파일 검증에 실패했습니다." }
                PortableAttachmentExportResult(snapshot.trips.size, sources.size, total)
            } finally {
                snapshotBytes.fill(0)
                stage?.delete()
            }
        }

    private suspend fun checkTransferCurrent(selection: TransferSelection) {
        val plan = selection.plan
        val (snapshot, attachments) = tripContent(plan.trip.id)
        if (snapshot != plan.snapshot || attachments != plan.attachments) {
            throw PortableAttachmentSourceException("여행 내용이 바뀌었습니다. 다시 확인해 주세요.")
        }
    }

    internal suspend fun previewTrip(source: Uri, password: CharArray): TripArrival =
        withContext(Dispatchers.IO) {
            val verified = readVerified(source, password, transfer = true)
            TripArrival(verified, database.backupDao().allTrips())
        }

    suspend fun preview(source: Uri, password: CharArray): PortableAttachmentPreview =
        withContext(Dispatchers.IO) {
            readVerified(source, password)
        }

    suspend fun restore(
        source: Uri,
        password: CharArray,
        approved: PortableAttachmentPreview,
        backupService: TripBackupService = TripBackupService(context, database)
    ) {
        require(approved.excludedOriginals == null)
        applyArchive(source, password, approved, backupService, null)
    }

    internal suspend fun importTrip(source: Uri, password: CharArray, approved: TripArrival) {
        require(approved.archive.excludedOriginals != null && !approved.duplicate)
        applyArchive(source, password, approved.archive, TripBackupService(context, database), approved)
    }

    private suspend fun applyArchive(
        source: Uri,
        password: CharArray,
        approved: PortableAttachmentPreview,
        backupService: TripBackupService,
        transfer: TripArrival?
    ) = withContext(Dispatchers.IO) {
        mediaMutex.withLock {
            require(source.scheme == "content" && source.authority != null)
            val coroutine = currentCoroutineContext()
            val root = File(context.filesDir, "restored_media")
            val directory = File(root, UUID.randomUUID().toString())
            val media = File(directory, "media")
            val authority = context.packageName + ".restoredmedia"
            var committed = false
            try {
                // Free space can still change during import. Keep rollback on any write failure.
                requireRestoreCapacity(ownedBytes(root), approved.originalBytes.toLong(), context.filesDir.usableSpace)
                if (approved.media.isNotEmpty()) {
                    check(media.mkdirs()) { "첨부 복원 저장 공간을 만들 수 없습니다." }
                }
                val verified = readVerified(source, password, approved.archiveSha256, transfer != null) { path ->
                    coroutine.ensureActive()
                    // The reader accepts only canonical sequential media/NNN.ext paths.
                    val file = File(media, path.substringAfter('/'))
                    require(file.canonicalFile.parentFile == media.canonicalFile && !file.exists())
                    object : FileOutputStream(file) {
                        override fun close() {
                            try { fd.sync() } finally { super.close() }
                        }
                    }
                }
                require(verified == approved) { "미리보기 이후 첨부 백업이 변경되었습니다." }
                val photoLinks = mutableMapOf<String, String>()
                val attachments = mutableListOf<BookingAttachmentEntity>()
                verified.media.forEach { record ->
                    coroutine.ensureActive()
                    val file = File(media, record.path.substringAfter('/'))
                    val uri = FileProvider.getUriForFile(context, authority, file)
                    val actual = context.contentResolver.openInputStream(uri)?.use {
                        PortableMediaArchive.digest(it, PortableMediaArchive.MAX_FILE_BYTES.toLong())
                    } ?: throw IOException("복원 파일을 다시 열 수 없습니다.")
                    require(actual == (record.bytes.toLong() to record.sha256))
                    if (record.kind == "photo") {
                        photoLinks[record.id] = uri.toString()
                    } else {
                        attachments.add(BookingAttachmentEntity(
                            record.id, requireNotNull(record.bookingId), uri.toString(),
                            requireNotNull(record.displayName), record.mimeType, requireNotNull(record.addedAtMillis)
                        ))
                    }
                }
                val restored = verified.snapshot.copy(moments = verified.snapshot.moments.map { moment ->
                    if (moment.photoUri == null) moment
                    else moment.copy(photoUri = requireNotNull(photoLinks[moment.id]))
                })
                coroutine.ensureActive()
                // Only a full replacement advances the checkpoint. Once either transaction
                // commits, cancellation must not remove the files now referenced by Room.
                withContext(NonCancellable) {
                    if (transfer == null) backupService.restorePortable(restored, attachments)
                    else backupService.appendTrip(restored, attachments, transfer.existing)
                    committed = true
                }
            } finally {
                if (!committed) directory.deleteRecursively()
            }
        }
    }

    suspend fun cleanupUnused(backupService: TripBackupService = TripBackupService(context, database)): Int =
        withContext(Dispatchers.IO) { mediaMutex.withLock { backupService.cleanupUnusedRestoredMedia() } }

    private fun readVerified(
        source: Uri,
        password: CharArray,
        expectedSha: String? = null,
        transfer: Boolean = false,
        openMediaOutput: ((String) -> java.io.OutputStream)? = null
    ): PortableAttachmentPreview {
        require(source.scheme == "content" && source.authority != null)
        val envelope = context.contentResolver.openInputStream(source)?.use {
            PortableMediaReader.readBounded(it, PortableMediaArchive.MAX_ENVELOPE_BYTES)
        } ?: throw IOException("첨부 백업 파일을 열 수 없습니다.")
        try {
            val fingerprint = PortableMediaArchive.digest(ByteArrayInputStream(envelope)).second
            require(expectedSha == null || expectedSha == fingerprint) {
                "미리보기 이후 첨부 백업이 변경되었습니다."
            }
            val plaintext = PortableMediaArchive.decryptVerified(envelope, password)
            try {
                return PortableMediaReader.inspect(plaintext, fingerprint, openMediaOutput, transfer)
            } finally {
                plaintext.fill(0)
            }
        } finally {
            envelope.fill(0)
        }
    }

    private fun ownedBytes(root: File): Long =
        if (!root.exists()) 0L else root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private companion object {
        val mediaMutex = Mutex()
    }

}
