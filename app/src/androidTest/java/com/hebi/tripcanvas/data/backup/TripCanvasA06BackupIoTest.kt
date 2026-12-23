package com.hebi.tripcanvas.data.backup

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hebi.tripcanvas.data.BookingRepository
import com.hebi.tripcanvas.data.TripCurrencyConflictException
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.BookingAttachmentEntity
import com.hebi.tripcanvas.data.local.BookingEntity
import com.hebi.tripcanvas.data.local.ChecklistItemEntity
import com.hebi.tripcanvas.data.local.ExpenseEntity
import com.hebi.tripcanvas.data.local.ExpenseShareEntity
import com.hebi.tripcanvas.data.local.ItineraryItemEntity
import com.hebi.tripcanvas.data.local.PlaceEntity
import com.hebi.tripcanvas.data.local.TripBackupSnapshot
import com.hebi.tripcanvas.data.local.TripBudgetEntity
import com.hebi.tripcanvas.data.local.TripDatabase
import com.hebi.tripcanvas.data.local.TripEntity
import com.hebi.tripcanvas.data.local.TripParticipantEntity
import com.hebi.tripcanvas.data.local.TripSettlementEntity
import com.hebi.tripcanvas.data.local.TravelMomentEntity
import com.hebi.tripcanvas.domain.calculateSettlement
import com.hebi.tripcanvas.domain.toInput
import java.io.File
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.UUID
import java.util.zip.ZipInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TripCanvasA06BackupIoTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun currencyChangeKeepsSavedFinanceAndBackupConsistent() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        try {
            val source = completeSnapshot()
            db.backupDao().replaceAll(source)
            val trip = source.trips.single()
            val failure = runCatching {
                TripRepository(db.tripDao()).update(trip.id, trip.toInput().copy(currencyCode = "EUR"))
            }.exceptionOrNull()
            assertTrue(failure is TripCurrencyConflictException)
            val stored = db.backupDao().snapshot()
            assertEquals(source, stored)
            TripBackupCodec.validate(stored)
        } finally {
            db.close()
        }
    }

    @Test
    fun contentUriExportPreviewRestoreKeepsFinancialRowsAndExcludesAttachmentUris() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        val uri = createTestDocument()
        try {
            val expected = completeSnapshot()
            db.backupDao().replaceAll(expected)

            val booking = BookingRepository(db.bookingDao(), db.tripDao())
            booking.attachDocument(
                "a06-trip", "a06-booking",
                "content://qa-a06.invalid/documents/private.pdf",
                "test-document.pdf", "application/pdf"
            ) { ByteArrayInputStream(byteArrayOf(1)) }
            assertEquals(1, booking.attachments("a06-booking").first().size)

            val service = TripBackupService(context, db, TestCheckpointStore())
            assertEquals(expected, service.export(uri))
            val exportedText = context.contentResolver.openInputStream(uri)!!.use {
                it.reader(StandardCharsets.UTF_8).readText()
            }
            assertTrue(exportedText.contains("QA-REFERENCE-EXAMPLE"))
            assertFalse(exportedText.contains("content://qa-a06.invalid"))
            assertFalse(exportedText.contains("test-document.pdf"))
            assertFalse(exportedText.contains("uriString"))

            val preview = service.preview(uri)
            assertEquals(expected, preview)
            assertEquals(expected.settlements.single().fingerprint,
                preview.settlements.single().fingerprint)

            db.tripDao().insert(trip("a06-unrelated"))
            assertEquals(2, db.backupDao().allTrips().size)
            service.restore(preview)

            assertEquals(expected, db.backupDao().snapshot())
            assertEquals(1, booking.observe("a06-trip").first().size)
            assertTrue(booking.attachments("a06-booking").first().isEmpty())
            assertEquals(1, db.backupDao().allTrips().size)
        } finally {
            context.contentResolver.delete(uri, null, null)
            db.close()
        }
    }

    @Test
    fun plainExportRedactsPhotoLinksAndPreservesRelinkableRecords() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        val file = createTestDocument()
        try {
            val uri = "content://qa-a06.invalid/private/original.jpg"
            val original = completeSnapshot().copy(moments = listOf(
                TravelMomentEntity("a", "a06-trip", null, uri, "", 1000L),
                TravelMomentEntity("b", "a06-trip", null, uri, "원본 메모", 2000L)
            ))
            db.backupDao().replaceAll(original)
            val service = TripBackupService(context, db, TestCheckpointStore())
            val exported = service.export(file)
            assertTrue(db.backupDao().snapshot().moments.all { it.photoUri == uri })
            assertTrue(exported.moments.all { it.photoUri == null })
            val raw = context.contentResolver.openInputStream(file)!!.use { it.bufferedReader().readText() }
            assertFalse(raw.contains("qa-a06.invalid"))
            val preview = service.preview(file)
            assertEquals(exported, preview)
            assertEquals("사진 기록", preview.moments.single { it.id == "a" }.caption)
            assertEquals("원본 메모", preview.moments.single { it.id == "b" }.caption)
            service.restore(preview)
            assertEquals(0, db.travelJournalDao().replaceMomentPhoto("wrong", "a", uri))
            assertEquals(1, db.travelJournalDao().replaceMomentPhoto("a06-trip", "a", uri))
            assertEquals(uri, db.backupDao().snapshot().moments.single { it.id == "a" }.photoUri)
        } finally {
            context.contentResolver.delete(file, null, null)
            db.close()
        }
    }

    @Test
    fun corruptedContentUriPreviewDoesNotAlterExistingRoomData() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        val uri = createTestDocument()
        try {
            val existing = TripBackupSnapshot(
                trips = listOf(trip("a06-existing")),
                places = emptyList(),
                itineraries = emptyList(),
                expenses = emptyList(),
                budgets = emptyList(),
                checklist = emptyList()
            )
            db.backupDao().replaceAll(existing)
            context.contentResolver.openOutputStream(uri, "wt")!!.use {
                it.write("{\"format\":\"wrong\",\"version\":99}".toByteArray(StandardCharsets.UTF_8))
            }

            val service = TripBackupService(context, db, TestCheckpointStore())
            assertTrue(runCatching { service.preview(uri) }.isFailure)
            assertEquals(existing, db.backupDao().snapshot())
        } finally {
            context.contentResolver.delete(uri, null, null)
            db.close()
        }
    }

    @Test
    fun encryptedContentUriRequiresCorrectPasswordAndPreservesExistingDataUntilRestore() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        val uri = createTestDocument()
        val password = "fixture-한글-passphrase".toCharArray()
        val wrong = "fixture-wrong-passphrase".toCharArray()
        try {
            val expected = completeSnapshot()
            db.backupDao().replaceAll(expected)
            val service = TripBackupService(context, db, TestCheckpointStore())
            assertEquals(expected, service.exportEncrypted(uri, password))
            val encrypted = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            assertTrue(EncryptedTripBackup.isEncrypted(encrypted))
            assertFalse(String(encrypted, Charsets.ISO_8859_1).contains("QA-REFERENCE-EXAMPLE"))
            assertTrue(runCatching { service.preview(uri) }.exceptionOrNull() is BackupPasswordRequired)
            db.tripDao().insert(trip("a06-unrelated"))
            val existing = db.backupDao().snapshot()
            assertTrue(runCatching { service.preview(uri, wrong) }.isFailure)
            assertEquals(existing, db.backupDao().snapshot())
            val preview = service.preview(uri, password)
            assertEquals(expected, preview)
            assertEquals(existing, db.backupDao().snapshot())
            context.contentResolver.openOutputStream(uri, "wt")!!.use { output ->
                encrypted[encrypted.lastIndex] = (encrypted.last().toInt() xor 1).toByte()
                output.write(encrypted)
            }
            assertTrue(runCatching { service.preview(uri, password) }.isFailure)
            assertEquals(existing, db.backupDao().snapshot())
            service.restore(preview)
            assertEquals(expected, db.backupDao().snapshot())
        } finally {
            password.fill('\u0000')
            wrong.fill('\u0000')
            context.contentResolver.delete(uri, null, null)
            db.close()
        }
    }

    @Test
    fun automaticCheckpointRestoresPreviousRowsAndSameDeviceAttachmentLinks() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        val unique = UUID.randomUUID().toString()
        val file = File(context.cacheDir, "tripcanvas-qa-checkpoint-" + unique)
        val alias = "tripcanvas.qa.checkpoint." + unique
        val store = DeviceRestoreCheckpointStore(context, file, alias)
        try {
            val previous = completeSnapshot()
            db.backupDao().replaceAll(previous)
            val booking = BookingRepository(db.bookingDao(), db.tripDao())
            booking.attachDocument("a06-trip", "a06-booking",
                "content://qa-a06.invalid/documents/private.pdf",
                "test-document.pdf", "application/pdf") { ByteArrayInputStream(byteArrayOf(1)) }
            val attachments = db.backupDao().allBookingAttachments()
            val replacement = previous.copy(trips = previous.trips.map { it.copy(title = "QA 새 여행명") })
            val service = TripBackupService(context, db, store)
            assertFalse(service.hasRestoreCheckpoint())

            service.restore(replacement)
            assertEquals(replacement, db.backupDao().snapshot())
            assertTrue(db.backupDao().allBookingAttachments().isEmpty())
            assertTrue(service.hasRestoreCheckpoint())
            val encrypted = file.readBytes()
            assertFalse(String(encrypted, Charsets.ISO_8859_1).contains("QA-REFERENCE-EXAMPLE"))
            assertFalse(String(encrypted, Charsets.ISO_8859_1).contains("test-document.pdf"))

            // Reload the encrypted checkpoint using a new service/store instance.
            val reopened = TripBackupService(context, db, DeviceRestoreCheckpointStore(context, file, alias))
            val checkpoint = reopened.previewRestoreCheckpoint()
            assertEquals(previous, checkpoint.snapshot)
            assertEquals(attachments, checkpoint.attachments)
            assertEquals(replacement, db.backupDao().snapshot())

            reopened.restoreCheckpoint(checkpoint)
            assertEquals(previous, db.backupDao().snapshot())
            assertEquals(attachments, db.backupDao().allBookingAttachments())
            val next = reopened.previewRestoreCheckpoint()
            assertEquals(replacement, next.snapshot)
            assertTrue(next.attachments.isEmpty())
            assertFalse(next.id == checkpoint.id)
            assertTrue(runCatching { reopened.restoreCheckpoint(checkpoint) }.isFailure)
            assertEquals(previous, db.backupDao().snapshot())
            assertEquals(attachments, db.backupDao().allBookingAttachments())

            val tampered = file.readBytes().also {
                it[it.lastIndex] = (it.last().toInt() xor 1).toByte()
            }
            file.writeBytes(tampered)
            assertTrue(runCatching { reopened.previewRestoreCheckpoint() }.isFailure)
            assertEquals(previous, db.backupDao().snapshot())
            reopened.deleteRestoreCheckpoint()
            assertFalse(reopened.hasRestoreCheckpoint())
            assertEquals(previous, db.backupDao().snapshot())
            assertEquals(attachments, db.backupDao().allBookingAttachments())
        } finally {
            runCatching { store.delete() }
            runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias) }
            db.close()
        }
    }

    @Test
    fun failedCheckpointWriteOrReadbackBlocksDestructiveReplacement() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        try {
            val previous = completeSnapshot()
            db.backupDao().replaceAll(previous)
            val booking = BookingRepository(db.bookingDao(), db.tripDao())
            booking.attachDocument("a06-trip", "a06-booking",
                "content://qa-a06.invalid/documents/private.pdf",
                "test-document.pdf", "application/pdf") { ByteArrayInputStream(byteArrayOf(1)) }
            val attachments = db.backupDao().allBookingAttachments()
            val replacement = previous.copy(trips = previous.trips.map { it.copy(title = "QA 새 여행명") })
            val store = TestCheckpointStore()
            val service = TripBackupService(context, db, store)
            store.failSave = true
            assertTrue(runCatching { service.restore(replacement) }.exceptionOrNull() is RestoreSafetyBackupFailed)
            assertEquals(previous, db.backupDao().snapshot())
            assertEquals(attachments, db.backupDao().allBookingAttachments())

            store.failSave = false
            store.failReadback = true
            assertTrue(runCatching { service.restore(replacement) }.exceptionOrNull() is RestoreSafetyBackupFailed)
            assertEquals(previous, db.backupDao().snapshot())
            assertEquals(attachments, db.backupDao().allBookingAttachments())

            store.failReadback = false
            service.restore(replacement)
            val checkpoint = service.previewRestoreCheckpoint()
            store.failSave = true
            assertTrue(runCatching { service.restoreCheckpoint(checkpoint) }.exceptionOrNull() is RestoreSafetyBackupFailed)
            assertEquals(replacement, db.backupDao().snapshot())
            assertTrue(db.backupDao().allBookingAttachments().isEmpty())
        } finally {
            db.close()
        }
    }

    private class TestCheckpointStore : RestoreCheckpointStore {
        private var saved: RestoreCheckpoint? = null
        var failSave = false
        var failReadback = false
        override fun exists(): Boolean = saved != null
        override fun save(checkpoint: RestoreCheckpoint) {
            if (failSave) throw IOException("QA simulated write failure")
            saved = checkpoint
        }
        override fun load(): RestoreCheckpoint? = if (failReadback) null else saved
        override fun delete() { saved = null }
    }

    @Test
    fun portableAttachmentExportPreservesOriginalBytesAndRedactsSourceUris() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        val photo = createTestDocument("image/png", "png")
        val pdf = createTestDocument("application/pdf", "pdf")
        val output = createTestDocument("application/octet-stream", "tcm")
        val password = "fixture-media-passphrase".toCharArray()
        val wrong = "fixture-wrong-passphrase".toCharArray()
        val managed = File(context.filesDir, "restored_media")
        val initialDirectories = managed.listFiles()?.map { it.name }?.toSet().orEmpty()
        fun newDirectories(): List<File> = managed.listFiles()?.filter { it.name !in initialDirectories }.orEmpty()
        try {
            val png = ByteArrayOutputStream().also { out ->
                val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
                try { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) }
                finally { bitmap.recycle() }
            }.toByteArray()
            val pdfBytes = "%PDF-1.4\nQA portable document fixture\n%%EOF\n".toByteArray(Charsets.UTF_8)
            context.contentResolver.openOutputStream(photo, "wt")!!.use { it.write(png) }
            context.contentResolver.openOutputStream(pdf, "wt")!!.use { it.write(pdfBytes) }
            val source = completeSnapshot().copy(moments = listOf(
                TravelMomentEntity("a06-photo", "a06-trip", null, photo.toString(), "QA photo", 1000L)
            ))
            db.backupDao().replaceAll(source)
            val booking = BookingRepository(db.bookingDao(), db.tripDao())
            booking.attachDocument("a06-trip", "a06-booking", pdf.toString(), "QA-original.pdf", "application/pdf") {
                context.contentResolver.openInputStream(pdf)
            }
            val links = db.backupDao().allBookingAttachments()
            val service = PortableAttachmentBackupService(context, db)
            service.checkSources()
            val exported = service.export(output, password)
            assertEquals(2, exported.files)
            assertEquals(png.size + pdfBytes.size, exported.originalBytes)
            assertEquals(source, db.backupDao().snapshot())
            assertEquals(links, db.backupDao().allBookingAttachments())
            assertArrayEquals(png, context.contentResolver.openInputStream(photo)!!.use { it.readBytes() })
            assertArrayEquals(pdfBytes, context.contentResolver.openInputStream(pdf)!!.use { it.readBytes() })

            val encrypted = context.contentResolver.openInputStream(output)!!.use { it.readBytes() }
            assertFalse(String(encrypted, Charsets.ISO_8859_1).contains("QA-original.pdf"))
            val plaintext = PortableMediaArchive.decryptVerified(encrypted, password)
            try {
                val entries = linkedMapOf<String, ByteArray>()
                ZipInputStream(ByteArrayInputStream(plaintext)).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        assertFalse(entries.containsKey(entry.name))
                        entries[entry.name] = zip.readBytes()
                        zip.closeEntry()
                    }
                }
                assertEquals(setOf("snapshot.json", "media/000.png", "media/001.pdf", "manifest.json"), entries.keys)
                assertArrayEquals(png, entries.getValue("media/000.png"))
                assertArrayEquals(pdfBytes, entries.getValue("media/001.pdf"))
                val snapshotText = entries.getValue("snapshot.json").toString(Charsets.UTF_8)
                val manifestText = entries.getValue("manifest.json").toString(Charsets.UTF_8)
                assertFalse(snapshotText.contains(photo.toString()))
                assertFalse(manifestText.contains(pdf.toString()))
                assertEquals(PortableMediaArchive.photoPlaceholder(0),
                    TripBackupCodec.decode(snapshotText).moments.single().photoUri)
                val manifest = JSONObject(manifestText)
                assertEquals(2, manifest.getJSONArray("media").length())
                assertEquals(exported.originalBytes, manifest.getInt("originalBytes"))
                val photoRow = manifest.getJSONArray("media").getJSONObject(0)
                assertEquals("a06-photo", photoRow.getString("id"))
                assertEquals(PortableMediaArchive.digest(ByteArrayInputStream(png)).second, photoRow.getString("sha256"))
                val pdfRow = manifest.getJSONArray("media").getJSONObject(1)
                assertEquals("a06-booking", pdfRow.getString("bookingId"))
                assertEquals(links.single().id, pdfRow.getString("id"))
                assertEquals("QA-original.pdf", pdfRow.getString("displayName"))
                assertEquals(PortableMediaArchive.digest(ByteArrayInputStream(pdfBytes)).second, pdfRow.getString("sha256"))
            } finally {
                plaintext.fill(0)
            }
            assertTrue(runCatching { service.export(photo, password) }.isFailure)
            assertTrue(runCatching { service.export(output, password) }.isFailure)
            assertArrayEquals(png, context.contentResolver.openInputStream(photo)!!.use { it.readBytes() })
            assertArrayEquals(encrypted, context.contentResolver.openInputStream(output)!!.use { it.readBytes() })
            assertEquals(source, db.backupDao().snapshot())

            val preview = service.preview(output, password)
            assertEquals(2, preview.media.size)
            assertEquals(exported.originalBytes, preview.originalBytes)
            assertEquals(source, db.backupDao().snapshot())
            assertTrue(newDirectories().isEmpty())
            assertTrue(runCatching { service.preview(output, wrong) }.isFailure)
            val checkpoint = TestCheckpointStore()
            val restore = TripBackupService(context, db, checkpoint)
            val beforeRestore = source.copy(trips = source.trips.map { it.copy(title = "QA 이전 여행") })
            db.backupDao().replaceAll(beforeRestore)
            db.backupDao().insertBookingAttachments(links)
            checkpoint.failSave = true
            assertTrue(runCatching { service.restore(output, password, preview, restore) }.exceptionOrNull() is RestoreSafetyBackupFailed)
            assertEquals(beforeRestore, db.backupDao().snapshot())
            assertEquals(links, db.backupDao().allBookingAttachments())
            assertTrue(newDirectories().isEmpty())
            checkpoint.failSave = false

            val changed = encrypted.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
            context.contentResolver.openOutputStream(output, "wt")!!.use { it.write(changed) }
            assertTrue(runCatching { service.restore(output, password, preview, restore) }.isFailure)
            assertEquals(beforeRestore, db.backupDao().snapshot())
            assertTrue(newDirectories().isEmpty())
            context.contentResolver.openOutputStream(output, "wt")!!.use { it.write(encrypted) }

            service.restore(output, password, preview, restore)
            val current = db.backupDao().snapshot()
            val currentPhoto = Uri.parse(current.moments.single().photoUri)
            val currentLinks = db.backupDao().allBookingAttachments()
            val currentPdf = Uri.parse(currentLinks.single().uriString)
            assertEquals(context.packageName + ".restoredmedia", currentPhoto.authority)
            assertEquals(context.packageName + ".restoredmedia", currentPdf.authority)
            assertEquals(source, current.copy(moments = current.moments.map { it.copy(photoUri = photo.toString()) }))
            assertEquals(links, currentLinks.map { it.copy(uriString = pdf.toString()) })
            assertEquals("image/png", context.contentResolver.getType(currentPhoto))
            assertEquals("application/pdf", context.contentResolver.getType(currentPdf))
            assertArrayEquals(png, context.contentResolver.openInputStream(currentPhoto)!!.use { it.readBytes() })
            assertArrayEquals(pdfBytes, context.contentResolver.openInputStream(currentPdf)!!.use { it.readBytes() })
            assertTrue(runCatching { context.contentResolver.openOutputStream(currentPdf, "wt")?.close() }.isFailure)
            assertArrayEquals(png, context.contentResolver.openInputStream(photo)!!.use { it.readBytes() })
            assertArrayEquals(pdfBytes, context.contentResolver.openInputStream(pdf)!!.use { it.readBytes() })
            val previous = restore.previewRestoreCheckpoint()
            assertEquals(beforeRestore, previous.snapshot)
            assertEquals(links, previous.attachments)
            restore.restoreCheckpoint(previous)
            assertEquals(beforeRestore, db.backupDao().snapshot())
            assertEquals(links, db.backupDao().allBookingAttachments())
            // The newly saved checkpoint still references the restored copies.
            assertArrayEquals(png, context.contentResolver.openInputStream(currentPhoto)!!.use { it.readBytes() })
            assertArrayEquals(pdfBytes, context.contentResolver.openInputStream(currentPdf)!!.use { it.readBytes() })
            service.cleanupUnused(restore)
            assertArrayEquals(png, context.contentResolver.openInputStream(currentPhoto)!!.use { it.readBytes() })
            assertArrayEquals(pdfBytes, context.contentResolver.openInputStream(currentPdf)!!.use { it.readBytes() })
            restore.deleteRestoreCheckpoint()
            assertTrue(service.cleanupUnused(restore) >= 2)
            assertTrue(newDirectories().isEmpty())
            assertArrayEquals(png, context.contentResolver.openInputStream(photo)!!.use { it.readBytes() })
            assertArrayEquals(pdfBytes, context.contentResolver.openInputStream(pdf)!!.use { it.readBytes() })
        } finally {
            password.fill('\u0000')
            wrong.fill('\u0000')
            newDirectories().forEach { it.deleteRecursively() }
            listOf(photo, pdf, output).forEach { context.contentResolver.delete(it, null, null) }
            db.close()
        }
    }

    @Test
    fun missingAttachmentSourceLeavesDestinationEmptyAndDatabaseUnchanged() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        val output = createTestDocument("application/octet-stream", "tcm")
        val password = "fixture-media-passphrase".toCharArray()
        try {
            val source = completeSnapshot()
            db.backupDao().replaceAll(source)
            db.bookingDao().addAttachment(BookingAttachmentEntity(
                "legacy-missing", "a06-booking", "content://qa-a06.invalid/documents/missing.pdf",
                "missing.pdf", "application/pdf", 1000L
            ))
            val links = db.backupDao().allBookingAttachments()
            val failure = runCatching {
                PortableAttachmentBackupService(context, db).export(output, password)
            }.exceptionOrNull()
            assertTrue(failure is PortableAttachmentSourceException && failure.message.orEmpty().contains("missing.pdf"))
            assertEquals(-1, context.contentResolver.openInputStream(output)!!.use { it.read() })
            assertEquals(source, db.backupDao().snapshot())
            assertEquals(links, db.backupDao().allBookingAttachments())
        } finally {
            password.fill('\u0000')
            context.contentResolver.delete(output, null, null)
            db.close()
        }
    }

    @Test
    fun bookingRejectsUnsupportedOrOversizedAttachmentBeforePersistingIt() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        try {
            db.backupDao().replaceAll(completeSnapshot())
            val booking = BookingRepository(db.bookingDao(), db.tripDao())
            val syntheticUri = "content://qa-a06.invalid/documents/source"
            val unsupported = runCatching {
                booking.attachDocument("a06-trip", "a06-booking", syntheticUri, "source.bmp", "image/bmp") {
                    error("Unsupported attachments should be rejected before opening their stream")
                }
            }.exceptionOrNull()
            assertTrue(unsupported is IllegalArgumentException)
            val oversized = runCatching {
                booking.attachDocument("a06-trip", "a06-booking", syntheticUri, "large.pdf", "application/pdf") {
                    object : InputStream() {
                        private var remaining = PortableMediaArchive.MAX_FILE_BYTES + 1

                        override fun read(): Int = if (remaining-- > 0) 0 else -1

                        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                            if (remaining == 0) return -1
                            val count = minOf(remaining, length)
                            buffer.fill(0, offset, offset + count)
                            remaining -= count
                            return count
                        }
                    }
                }
            }.exceptionOrNull()
            assertTrue(oversized is IllegalArgumentException)
            assertTrue(db.backupDao().allBookingAttachments().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun transferChecksOnlySelectedTripAndAddsWithoutReplacingAnotherTrip() = runBlocking {
        val from = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        val to = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        val photo = createTestDocument("image/png", "png")
        val pdf = createTestDocument("application/pdf", "pdf")
        val output = createTestDocument("application/octet-stream", "tct")
        val password = UUID.randomUUID().toString().toCharArray()
        val resolver = context.contentResolver
        val png = byteArrayOf(1, 2, 3, 4)
        val document = "%PDF-1.4\nQA original\n%%EOF\n".toByteArray()
        val root = File(context.filesDir, "restored_media")
        val existingDirectories = root.listFiles().orEmpty().toSet()
        fun newDirectories() = root.listFiles().orEmpty().filterNot { it in existingDirectories }
        try {
            requireNotNull(resolver.openOutputStream(photo, "wt")).use { it.write(png) }
            requireNotNull(resolver.openOutputStream(pdf, "wt")).use { it.write(document) }
            val missing = "content://qa-a06.invalid/documents/missing.png"
            val departure = completeSnapshot().copy(moments = listOf(
                TravelMomentEntity("alpha", "a06-trip", null, photo.toString(), "기록", 1000L),
                TravelMomentEntity("beta", "a06-trip", null, missing, "", 2000L)
            ))
            val dao = from.backupDao()
            dao.insertSnapshot(departure)
            dao.insertBookingAttachments(listOf(BookingAttachmentEntity(
                "ticket", "a06-booking", pdf.toString(), "QA-REFERENCE-EXAMPLE.pdf", "application/pdf", 1200L
            )))
            dao.insertTrips(listOf(trip("other")))
            dao.insertMoments(listOf(TravelMomentEntity("gamma", "other", null, missing, "other only", 3000L)))
            val exporter = PortableAttachmentBackupService(context, from)
            val plan = exporter.prepareTrip("a06-trip")
            assertEquals(departure, plan.snapshot)
            assertEquals(3, plan.originals.size)
            assertTrue(plan.originals.none { it.label.contains("QA-REFERENCE-EXAMPLE") })
            assertTrue(plan.select(emptySet()).problem != null)
            assertTrue(runCatching { exporter.exportTrip(output, password, plan.select(emptySet())) }.isFailure)
            assertTrue(runCatching { exporter.checkSources() }.isFailure)
            val relinked = exporter.prepareTrip("a06-trip", mapOf("photo:beta" to photo))
            assertEquals(null, relinked.select(emptySet()).problem)
            val selection = plan.select(setOf("photo:beta"))
            assertEquals(2, selection.included.size)
            requireNotNull(resolver.openOutputStream(photo, "wt")).use { it.write(png.reversedArray()) }
            assertTrue(runCatching { exporter.exportTrip(output, password, selection) }.isFailure)
            assertEquals(-1, requireNotNull(resolver.openInputStream(output)).use { it.read() })
            requireNotNull(resolver.openOutputStream(photo, "wt")).use { it.write(png) }
            assertEquals(2, exporter.exportTrip(output, password, selection).files)
            assertEquals(departure, dao.tripSnapshot("a06-trip"))
            assertArrayEquals(png, requireNotNull(resolver.openInputStream(photo)).use { it.readBytes() })

            val importer = PortableAttachmentBackupService(context, to)
            val before = trip("already-here")
            to.tripDao().insert(before)
            assertTrue(runCatching { importer.preview(output, password) }.isFailure)
            assertTrue(runCatching { importer.previewTrip(output, password.reversedArray()) }.isFailure)
            val preview = importer.previewTrip(output, password)
            assertEquals(listOf(before), preview.similar)
            assertFalse(preview.duplicate)
            assertEquals(1, preview.archive.excludedOriginals?.size)
            assertEquals(2, preview.archive.media.size)
            assertEquals("사진 원본 제외", preview.archive.snapshot.moments.last().caption)
            assertFalse(preview.archive.snapshot.moments.any { it.photoUri == missing || it.photoUri == photo.toString() })
            assertEquals(listOf(before), to.backupDao().allTrips())
            assertTrue(runCatching { importer.restore(output, password, preview.archive) }.isFailure)
            val bytes = requireNotNull(resolver.openInputStream(output)).use { it.readBytes() }
            requireNotNull(resolver.openOutputStream(output, "wt")).use { it.write(bytes.dropLast(1).toByteArray()) }
            assertTrue(runCatching { importer.importTrip(output, password, preview) }.isFailure)
            assertTrue(newDirectories().isEmpty())
            assertEquals(listOf(before), to.backupDao().allTrips())
            requireNotNull(resolver.openOutputStream(output, "wt")).use { it.write(bytes) }

            importer.importTrip(output, password, preview)
            val loaded = to.backupDao().tripSnapshot("a06-trip")
            assertEquals(before, to.tripDao().findById(before.id))
            assertEquals(departure.copy(moments = loaded.moments), loaded)
            assertEquals(2, loaded.moments.size)
            assertEquals(null, loaded.moments.last().photoUri)
            val restored = Uri.parse(requireNotNull(loaded.moments.first().photoUri))
            val restoredPdf = Uri.parse(to.backupDao().allBookingAttachments().single().uriString)
            assertArrayEquals(png, requireNotNull(resolver.openInputStream(restored)).use { it.readBytes() })
            assertArrayEquals(document, requireNotNull(resolver.openInputStream(restoredPdf)).use { it.readBytes() })
            val duplicate = importer.previewTrip(output, password)
            assertTrue(duplicate.duplicate)
            assertTrue(runCatching { importer.importTrip(output, password, duplicate) }.isFailure)
            assertEquals(2, to.backupDao().allTrips().size)
            assertEquals(1, newDirectories().size)
        } finally {
            password.fill('\u0000')
            newDirectories().forEach { it.deleteRecursively() }
            listOf(photo, pdf, output).forEach { resolver.delete(it, null, null) }
            from.close()
            to.close()
        }
    }

    @Test
    fun dataOnlyTransferRequiresConsentAndRollsBackOnChildIdCollision() = runBlocking {
        val from = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        val to = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        val output = createTestDocument("application/octet-stream", "tct")
        val password = UUID.randomUUID().toString().toCharArray()
        try {
            val snapshot = completeSnapshot()
            from.backupDao().insertSnapshot(snapshot)
            val exporter = PortableAttachmentBackupService(context, from)
            val selection = exporter.prepareTrip("a06-trip").select(emptySet())
            assertTrue(runCatching { exporter.exportTrip(output, password, selection) }.isFailure)
            exporter.exportTrip(output, password, selection, dataOnlyConfirmed = true)
            val importer = PortableAttachmentBackupService(context, to)
            val request = importer.previewTrip(output, password)
            assertEquals(emptyList<String>(), request.archive.excludedOriginals)
            assertTrue(request.archive.media.isEmpty())
            val previous = trip("other")
            to.tripDao().insert(previous)
            assertTrue(runCatching { importer.importTrip(output, password, request) }.isFailure)
            val checkAgain = importer.previewTrip(output, password)
            to.backupDao().insertPlaces(snapshot.places.map { it.copy(tripId = previous.id) })
            val existing = to.backupDao().snapshot()
            assertTrue(runCatching { importer.importTrip(output, password, checkAgain) }.isFailure)
            assertEquals(existing, to.backupDao().snapshot())
            assertEquals(snapshot, from.backupDao().snapshot())
        } finally {
            password.fill('\u0000')
            context.contentResolver.delete(output, null, null)
            from.close()
            to.close()
        }
    }

    @Test
    fun archiveReaderRejectsTraversalMissingLinksAndWrongDigest() = runBlocking {
        val snapshot = completeSnapshot().copy(moments = listOf(
            TravelMomentEntity("a06-photo", "a06-trip", null,
                PortableMediaArchive.photoPlaceholder(0), "QA photo", 1000L)
        ))
        val bytes = byteArrayOf(1, 2, 3)
        val sha = PortableMediaArchive.digest(ByteArrayInputStream(bytes)).second
        fun archive(path: String, row: JSONObject): ByteArray =
            ByteArrayOutputStream().also { out ->
                ZipOutputStream(out).use { zip ->
                    fun entry(name: String, data: ByteArray) {
                        zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry()
                    }
                    entry("snapshot.json", TripBackupCodec.encode(snapshot).toByteArray(Charsets.UTF_8))
                    entry(path, bytes)
                    entry("manifest.json", JSONObject().put("format", "tripcanvas-portable-media")
                        .put("version", 1).put("originalBytes", bytes.size)
                        .put("media", org.json.JSONArray().put(row)).toString().toByteArray(Charsets.UTF_8))
                }
            }.toByteArray()
        fun row() = JSONObject().put("kind", "photo").put("id", "a06-photo")
            .put("path", "media/000.png").put("mimeType", "image/png")
            .put("bytes", bytes.size).put("sha256", sha)
        val fingerprint = "a".repeat(64)
        val valid = PortableMediaReader.inspect(archive("media/000.png", row()), fingerprint)
        assertEquals(1, valid.media.size)
        assertTrue(runCatching { PortableMediaReader.inspect(archive("../outside.png", row()), fingerprint) }.isFailure)
        assertTrue(runCatching { PortableMediaReader.inspect(archive("media/000.png", row().put("id", "missing")), fingerprint) }.isFailure)
        assertTrue(runCatching { PortableMediaReader.inspect(archive("media/000.png", row().put("sha256", "0".repeat(64))), fingerprint) }.isFailure)
        assertTrue(runCatching { PortableMediaReader.inspect(archive("media/000.png", row().put("mimeType", "application/pdf")), fingerprint) }.isFailure)
    }

    @Test
    fun journalPhotoZipRetainsSourceBytesAndExistingRecords() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        val photo = createTestDocument("image/png", "png")
        val destination = createTestDocument("application/zip", "zip")
        val resolver = context.contentResolver
        try {
            val original = ByteArrayOutputStream().use { out ->
                val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(android.graphics.Color.DKGRAY)
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                } finally {
                    bitmap.recycle()
                }
                out.toByteArray()
            }
            requireNotNull(resolver.openOutputStream(photo, "wt")).use { it.write(original) }
            db.tripDao().insert(trip("qa-photo-trip"))
            val withPhoto = TravelMomentEntity(
                "qa-photo", "qa-photo-trip", null, photo.toString(), "QA photo", 1000L
            )
            val noteOnly = TravelMomentEntity(
                "qa-note", "qa-photo-trip", null, null, "QA memo", 2000L
            )
            db.travelJournalDao().insertMoment(withPhoto)
            db.travelJournalDao().insertMoment(noteOnly)
            val before = db.travelJournalDao().observeMoments("qa-photo-trip").first()
            val service = TravelMediaExportService(context)
            assertTrue(runCatching { service.export("qa-photo-trip", photo, before) }.isFailure)
            assertArrayEquals(original, requireNotNull(resolver.openInputStream(photo)).use { it.readBytes() })
            val missingOlderPhoto = withPhoto.copy(
                id = "qa-missing", photoUri = "content://qa-a06.invalid/documents/missing.png", caption = "Missing photo"
            )
            val failure = runCatching {
                service.export("qa-photo-trip", destination, before + missingOlderPhoto)
            }.exceptionOrNull()
            assertTrue(failure is PhotoArchiveSourceException && failure.message.orEmpty().contains("Missing photo"))
            assertEquals(-1, requireNotNull(resolver.openInputStream(destination)).use { it.read() })
            assertEquals(1, service.export("qa-photo-trip", destination, before))
            val entries = linkedMapOf<String, ByteArray>()
            ZipInputStream(requireNotNull(resolver.openInputStream(destination))).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries[entry.name] = zip.readBytes()
                    zip.closeEntry()
                }
            }
            val beforeRetry = requireNotNull(resolver.openInputStream(destination)).use { it.readBytes() }
            assertTrue(runCatching { service.export("qa-photo-trip", destination, before) }.isFailure)
            assertArrayEquals(beforeRetry, requireNotNull(resolver.openInputStream(destination)).use { it.readBytes() })
            assertEquals(setOf("photos/000.png", "manifest.json"), entries.keys)
            assertArrayEquals(original, requireNotNull(entries["photos/000.png"]))
            val manifestText = requireNotNull(entries["manifest.json"]).toString(Charsets.UTF_8)
            val manifest = JSONObject(manifestText)
            assertEquals("tripcanvas-media-export", manifest.getString("format"))
            assertEquals("qa-photo-trip", manifest.getString("tripId"))
            assertEquals(2, manifest.getJSONArray("moments").length())
            assertTrue(manifestText.contains("QA photo") && manifestText.contains("QA memo"))
            assertFalse("원본 파일의 접근 URI를 ZIP에 포함하면 안 됩니다.", manifestText.contains(photo.toString()))
            assertEquals(before, db.travelJournalDao().observeMoments("qa-photo-trip").first())
            assertArrayEquals(original, requireNotNull(resolver.openInputStream(photo)).use { it.readBytes() })
        } finally {
            resolver.delete(photo, null, null)
            resolver.delete(destination, null, null)
            db.close()
        }
    }

    private fun createTestDocument(mime: String = "application/json", suffix: String = "json"): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "tripcanvas-qa-a06-${System.nanoTime()}.$suffix")
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/TripCanvasQA"
            )
        }
        val resolver = context.contentResolver
        val uri = requireNotNull(
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ) { "Android MediaStore could not create a temporary QA document" }
        try {
            // MediaStore may create only the row on insert. Materialize the new,
            // zero-byte file before testing the SAF export destination guard.
            requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.flush() }
            assertEquals(-1, requireNotNull(resolver.openInputStream(uri)).use { it.read() })
            return uri
        } catch (failure: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw failure
        }
    }

    private fun completeSnapshot(): TripBackupSnapshot {
        val people = listOf(
            TripParticipantEntity("a06-payer", "a06-trip", "결제자", 1L, 1L),
            TripParticipantEntity("a06-traveler", "a06-trip", "동행자", 1L, 1L)
        )
        val expense = ExpenseEntity(
            "a06-expense", "a06-trip", "12.50", "USD", "2026-11-11T09:30:00",
            "FOOD", "테스트 식사", "a06-place", 1L, 1L,
            payerParticipantId = "a06-payer", baseCurrencyCode = "KRW",
            rateToBaseDecimal = "1320", rateDate = "2026-11-10",
            rateSource = "사용자 입력"
        )
        val shares = listOf(
            ExpenseShareEntity("a06-expense", "a06-payer", 8250L, "KRW", "EQUAL"),
            ExpenseShareEntity("a06-expense", "a06-traveler", 8250L, "KRW", "EQUAL")
        )
        val fingerprint = calculateSettlement(
            "KRW", people, listOf(expense), shares
        ).fingerprint
        return TripBackupSnapshot(
            trips = listOf(trip("a06-trip")),
            places = listOf(PlaceEntity(
                "a06-place", "a06-trip", "서울역", "서울시", "",
                37.555, 126.97, 1L, 1L
            )),
            itineraries = listOf(ItineraryItemEntity(
                "a06-plan", "a06-trip", "2026-11-11", "기차",
                "09:00", "10:00", "a06-place", "",
                false, true, 0, 1L, 1L
            )),
            expenses = listOf(expense),
            budgets = listOf(TripBudgetEntity("a06-trip", "100000", "KRW", 1L)),
            checklist = listOf(ChecklistItemEntity(
                "a06-item", "a06-trip", "여권", true, 0, 1L, 1L
            )),
            participants = people,
            shares = shares,
            settlements = listOf(TripSettlementEntity("a06-trip", fingerprint, 1000L)),
            bookings = listOf(BookingEntity(
                "a06-booking", "a06-trip", "LODGING", "테스트 숙소",
                "2026-11-11T14:00", "QA-REFERENCE-EXAMPLE", "", 1L, 1L
            ))
        )
    }

    private fun trip(id: String) = TripEntity(
        id, "QA 테스트 여행", "2026-11-10", "2026-11-12",
        "한국", "서울", "Asia/Seoul", "KRW",
        "", "", 1L, 1L
    )
}
