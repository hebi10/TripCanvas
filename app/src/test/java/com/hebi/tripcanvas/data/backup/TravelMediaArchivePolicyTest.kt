package com.hebi.tripcanvas.data.backup

import com.hebi.tripcanvas.data.local.TravelMomentEntity
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TravelMediaArchivePolicyTest {
    @Test fun filenamesUseOnlyDeterministicIndexAndSupportedType() {
        assertEquals("photos/000.jpg", TravelMediaArchivePolicy.photoPath(0, "image/jpeg"))
        assertEquals("photos/099.png", TravelMediaArchivePolicy.photoPath(99, "image/png"))
        assertEquals("photos/003.heic", TravelMediaArchivePolicy.photoPath(3, "image/heic"))
        assertEquals("photos/004.gif", TravelMediaArchivePolicy.photoPath(4, "image/gif"))
        assertEquals("photos/005.avif", TravelMediaArchivePolicy.photoPath(5, "IMAGE/AVIF"))
    }

    @Test fun photoStreamMustContainBytesWithinRemainingLimit() {
        val input = byteArrayOf(1, 2, 3)
        val output = ByteArrayOutputStream()
        val copied = TravelMediaArchivePolicy.readPhoto(ByteArrayInputStream(input), 3) { bytes, count ->
            output.write(bytes, 0, count)
        }
        assertEquals(3L, copied)
        assertArrayEquals(input, output.toByteArray())
        assertTrue(runCatching {
            TravelMediaArchivePolicy.readPhoto(ByteArrayInputStream(input), 2) { _, _ -> }
        }.isFailure)
        assertTrue(runCatching {
            TravelMediaArchivePolicy.readPhoto(ByteArrayInputStream(ByteArray(0)), 3) { _, _ -> }
        }.isFailure)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnknownMediaType() {
        TravelMediaArchivePolicy.photoPath(1, "application/pdf")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPathIndexOutsideLimit() {
        TravelMediaArchivePolicy.photoPath(100, "image/png")
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesToExportAnotherTripsMoments() {
        TravelMediaArchivePolicy.acceptedPhotoCount(listOf(moment("other", "content://photo/1")), "trip")
    }

    @Test fun onlyCountsAttachedPhotosAndLeavesTextOnlyRecords() {
        assertEquals(
            1, TravelMediaArchivePolicy.acceptedPhotoCount(
                listOf(moment("trip", null), moment("trip", "content://photo/1")), "trip"
            )
        )
    }

    private fun moment(tripId: String, uri: String?) = TravelMomentEntity(
        id = "id", tripId = tripId, visitId = null,
        photoUri = uri, caption = "memo", createdAtUtcMillis = 1
    )
}
