package com.hebi.tripcanvas.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hebi.tripcanvas.data.BookingFileSource
import com.hebi.tripcanvas.data.BookingInput
import com.hebi.tripcanvas.data.BookingRepository
import com.hebi.tripcanvas.data.TravelJournalRepository
import com.hebi.tripcanvas.data.backup.TravelMediaArchivePolicy
import com.hebi.tripcanvas.data.backup.TripBackupCodec
import java.io.ByteArrayInputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JournalBookingChangesTest {
    private fun database() = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(), TripDatabase::class.java
    ).build()

    private fun trip(id: String) = TripEntity(
        id, "제주 주말 여행", "2027-05-14", "2027-05-16", "한국", "제주",
        "Asia/Seoul", "KRW", "", "", 1L, 1L
    )

    @Test
    fun editingOneMomentPreservesVisitsAndSharedPhotoReferences() = runBlocking {
        val db = database()
        try {
            db.tripDao().insert(trip("a"))
            db.tripDao().insert(trip("b"))
            val journal = TravelJournalRepository(db.travelJournalDao(), db.tripDao(), db.itineraryDao())
            val visit = VisitRecordEntity("visit", "a", null, "함덕 해변", 100, "방문 메모", 100)
            db.travelJournalDao().insertVisit(visit)
            val uri = "content://example.invalid/photo"
            journal.addMoment("a", visit.id, uri, "바다")
            journal.addMoment("a", null, uri, "지울 기록")
            journal.addMoment("b", null, uri, "부산")
            val moments = journal.moments("a").first()
            val first = moments.single { it.visitId != null }
            val second = moments.single { it.visitId == null }
            assertTrue(runCatching { journal.editMoment(first, " ", detachPhoto = true) }.isFailure)
            assertTrue(runCatching { journal.editMoment(first, "가".repeat(2001)) }.isFailure)
            assertFalse(journal.deleteMoment(first.copy(tripId = "b")))
            assertTrue(journal.editMoment(first, "  함덕의 바다  "))
            assertFalse(journal.deleteMoment(first))
            assertTrue(journal.deleteMoment(second))
            val changed = journal.moments("a").first().single()
            assertEquals(first.copy(caption = "함덕의 바다"), changed)
            assertEquals(1, TravelMediaArchivePolicy.acceptedPhotoCount(listOf(changed), "a"))
            assertTrue(journal.editMoment(changed, changed.caption, detachPhoto = true))
            val current = journal.moments("a").first()
            assertEquals(changed.copy(photoUri = null), current.single())
            assertTrue(runCatching { TravelMediaArchivePolicy.acceptedPhotoCount(current, "a") }.isFailure)
            assertEquals(listOf(visit), journal.visits("a").first())
            assertEquals(uri, journal.moments("b").first().single().photoUri)
            TripBackupCodec.validate(db.backupDao().snapshot())
        } finally {
            db.close()
        }
    }

    @Test
    fun draftFileFailureIsAtomicAndFailedRelinkPreservesPreviousFile() = runBlocking {
        val db = database()
        try {
            db.tripDao().insert(trip("a"))
            db.tripDao().insert(trip("b"))
            val booking = BookingRepository(db.bookingDao(), db.tripDao())
            val input = BookingInput(title = "숙소 예약")
            var retained = 0
            fun source(name: String, readable: Boolean = true) = BookingFileSource(
                "content://example.invalid/$name", "$name.pdf", "application/pdf",
                retainReadPermission = { retained++ },
                openInputStream = { if (readable) ByteArrayInputStream(byteArrayOf(1)) else null }
            )
            val first = source("a")
            val missing = source("missing", false)
            assertTrue(runCatching { booking.save("a", input, draftFiles = listOf(first, missing)) }.isFailure)
            assertTrue(runCatching { booking.save("a", input, draftFiles = listOf(first, first)) }.isFailure)
            assertEquals(0, retained)
            assertTrue(booking.observe("a").first().isEmpty())
            assertTrue(db.backupDao().allBookingAttachments().isEmpty())
            val id = booking.save("a", input, draftFiles = listOf(first, source("b")))
            assertEquals(2, retained)
            val files = booking.attachments(id).first()
            val previous = files.single { it.uriString == first.uri }
            val replacement = source("new")
            assertTrue(runCatching { booking.linkDocument("a", id, missing, previous) }.isFailure)
            assertTrue(runCatching { booking.linkDocument("b", id, replacement, previous) }.isFailure)
            assertEquals(files, booking.attachments(id).first())
            assertEquals(previous.id, booking.linkDocument("a", id, replacement, previous))
            val result = booking.attachments(id).first()
            assertEquals(2, result.size)
            assertEquals(replacement.uri, result.single { it.id == previous.id }.uriString)
        } finally {
            db.close()
        }
    }
}
