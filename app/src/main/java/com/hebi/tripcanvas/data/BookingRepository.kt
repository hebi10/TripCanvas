package com.hebi.tripcanvas.data

import com.hebi.tripcanvas.data.backup.PortableMediaArchive
import com.hebi.tripcanvas.data.local.BookingAttachmentEntity
import com.hebi.tripcanvas.data.local.BookingDao
import com.hebi.tripcanvas.data.local.BookingEntity
import com.hebi.tripcanvas.data.local.TripDao
import java.io.IOException
import java.io.InputStream
import java.time.Clock
import java.time.LocalDateTime
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class BookingType(val label: String) {
    FLIGHT("항공"), LODGING("숙소"), TRANSIT("교통"), ADMISSION("입장권"), OTHER("기타")
}

data class BookingInput(
    val type: BookingType = BookingType.OTHER,
    val title: String = "",
    val startAtLocal: String = "",
    val referenceNumber: String = "",
    val note: String = ""
)

class BookingFileSource(
    val uri: String,
    val displayName: String,
    val mimeType: String,
    val retainReadPermission: () -> Unit,
    val openInputStream: () -> InputStream?
)

fun BookingEntity.toInput(): BookingInput = BookingInput(
    type = BookingType.valueOf(type),
    title = title,
    startAtLocal = startAtLocal.orEmpty(),
    referenceNumber = referenceNumber,
    note = note
)

class BookingRepository(
    private val dao: BookingDao,
    private val trips: TripDao,
    private val clock: Clock = Clock.systemUTC()
) {
    fun observe(tripId: String) = dao.observe(tripId)
    fun observeItem(tripId: String, bookingId: String) = dao.observeItem(tripId, bookingId)
    fun attachments(bookingId: String) = dao.observeAttachments(bookingId)

    suspend fun save(
        tripId: String,
        input: BookingInput,
        bookingId: String? = null,
        draftFiles: List<BookingFileSource> = emptyList()
    ): String {
        require(bookingId == null || draftFiles.isEmpty())
        require(draftFiles.distinctBy { it.uri }.size == draftFiles.size)
        requireNotNull(trips.findById(tripId)) { "여행을 찾을 수 없습니다." }
        val name = input.title.trim()
        val reference = input.referenceNumber.trim()
        val note = input.note.trim()
        val startAt = input.startAtLocal.trim().ifBlank { null }
        require(name.length in 1..100) { "예약명은 1~100자입니다." }
        require(reference.length <= 180 && note.length <= 2000)
        require(startAt == null || runCatching { LocalDateTime.parse(startAt) }.isSuccess) {
            "날짜·시간은 yyyy-MM-ddTHH:mm 형식입니다."
        }
        val now = clock.millis()
        val existing = bookingId?.let { requireNotNull(dao.find(tripId, it)) }
        val id = bookingId ?: UUID.randomUUID().toString()
        val row = BookingEntity(
            id, tripId, input.type.name, name, startAt, reference, note,
            existing?.createdAtMillis ?: now, now
        )
        if (existing == null) {
            // No file/provider I/O inside the Room transaction. Check every attachment again on save.
            val documents = withContext(Dispatchers.IO) {
                val verified = draftFiles.map { verifiedDocument(id, it) }
                draftFiles.forEach { it.retainReadPermission() }
                verified
            }
            dao.insertWithAttachments(row, documents)
        } else require(dao.update(row) == 1)
        return id
    }

    suspend fun delete(tripId: String, id: String) {
        require(dao.delete(tripId, id) == 1)
    }

    suspend fun attachDocument(
        tripId: String,
        bookingId: String,
        uri: String,
        displayName: String,
        mimeType: String,
        retainReadPermission: () -> Unit = {},
        openInputStream: () -> InputStream?
    ): String = linkDocument(
        tripId, bookingId, BookingFileSource(uri, displayName, mimeType, retainReadPermission, openInputStream)
    )

    suspend fun linkDocument(
        tripId: String, bookingId: String, source: BookingFileSource, previous: BookingAttachmentEntity? = null
    ): String {
        requireNotNull(dao.find(tripId, bookingId))
        require(previous == null || previous.bookingId == bookingId)
        val next = withContext(Dispatchers.IO) {
            verifiedDocument(bookingId, source).also { source.retainReadPermission() }
        }
        if (previous == null) {
            dao.addAttachment(next)
            return next.id
        }
        check(dao.replaceAttachment(
            previous.id, bookingId, previous.uriString, next.uriString,
            next.displayName, next.mimeType, next.addedAtMillis
        ) == 1)
        return previous.id
    }

    private fun verifiedDocument(bookingId: String, file: BookingFileSource): BookingAttachmentEntity {
        require(file.uri.startsWith("content://") && file.uri.length <= 2048) { "파일 제공자 URI만 연결할 수 있습니다." }
        val name = file.displayName.trim().take(250).ifBlank { "예약 문서" }
        val mime = file.mimeType.lowercase(Locale.ROOT)
        PortableMediaArchive.extension(mime, photo = false)
        val stream = file.openInputStream() ?: throw IOException("첨부 원본을 열 수 없습니다.")
        stream.use { PortableMediaArchive.validateAttachmentSize(it) }
        return BookingAttachmentEntity(UUID.randomUUID().toString(), bookingId, file.uri, name, mime, clock.millis())
    }

    suspend fun detachDocument(tripId: String, bookingId: String, attachmentId: String) {
        requireNotNull(dao.find(tripId, bookingId))
        require(dao.deleteAttachment(bookingId, attachmentId) == 1)
    }
}
