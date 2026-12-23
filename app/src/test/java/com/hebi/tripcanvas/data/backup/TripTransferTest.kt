package com.hebi.tripcanvas.data.backup

import com.hebi.tripcanvas.data.local.TravelMomentEntity
import com.hebi.tripcanvas.data.local.TripBackupSnapshot
import com.hebi.tripcanvas.data.local.TripEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripTransferTest {
    private val trip = TripEntity(
        "selected", "제주 주말 여행", "2027-05-14", "2027-05-16", "한국", "제주",
        "Asia/Seoul", "KRW", "", "", 1L, 1L
    )
    private val base = TripBackupSnapshot(
        listOf(trip), emptyList(), emptyList(), emptyList(), emptyList(), emptyList()
    )
    private val mib = 1024L * 1024L
    private fun originals(count: Int, size: Long) = List(count) { index ->
        TransferCheck("photo:$index", "사진 $index", "content://fixture/$index", "image/png", size, "fixture")
    }

    @Test fun restoreNeedsRoomInBothTheDeviceAndTheManagedCopyBudget() {
        val files = 20L * mib
        val used = 180L * mib
        requireRestoreCapacity(used, files, files)
        requireRestoreCapacity(200L * mib, 0L, 1L)
        assertTrue(runCatching { requireRestoreCapacity(used + 1, files, 500L * mib) }.isFailure)
        assertTrue(runCatching { requireRestoreCapacity(used, files, files - 1) }.isFailure)
        assertTrue(runCatching { requireRestoreCapacity(0L, 0L, 0L) }.isFailure)
    }

    @Test fun scopeLimitsApplyToIncludedOriginalsOnly() {
        val large = TransferPlan(base, emptyList(), originals(3, 8L * mib))
        assertTrue(large.select(emptySet()).problem.orEmpty().contains("4.0 MiB"))
        val partial = large.select(setOf("photo:0"))
        assertEquals(16L * mib, partial.bytes)
        assertEquals(null, partial.problem)
        assertEquals(1, partial.omitted.size)
        assertTrue(runCatching { large.select(setOf("photo:unrelated")) }.isFailure)
        val exact = TransferPlan(base, emptyList(), originals(2, 10L * mib))
        assertEquals(null, exact.select(emptySet()).problem)
        val many = TransferPlan(base, emptyList(), originals(101, 10L))
        assertTrue(many.select(emptySet()).problem != null)
        assertEquals(null, many.select(setOf("photo:100")).problem)
    }

    @Test fun anOmissionRemovesOnlyTheSelectedLinkFromTheTransferCopy() {
        val records = listOf(
            TravelMomentEntity("0", trip.id, null, "content://fixture/0", "메모 유지", 1L),
            TravelMomentEntity("1", trip.id, null, "content://fixture/1", "", 2L),
            TravelMomentEntity("2", trip.id, null, "content://fixture/2", "", 3L)
        )
        val plan = TransferPlan(base.copy(moments = records), emptyList(), originals(3, 2L))
        val output = plan.select(setOf("photo:0", "photo:1")).forExport().first
        assertEquals(null, output.moments[0].photoUri)
        assertEquals("메모 유지", output.moments[0].caption)
        assertEquals("사진 원본 제외", output.moments[1].caption)
        assertEquals(records[2], output.moments[2])
        assertTrue(plan.snapshot.moments.all { it.photoUri != null })
    }

    @Test fun identityAndSimilarTripsAreNotInterchangeable() {
        val archive = PortableAttachmentPreview(base, emptyList(), 0, "unused", emptyList())
        val matching = trip.copy(id = "different")
        val arrival = TripArrival(archive, listOf(matching))
        assertFalse(arrival.duplicate)
        assertEquals(listOf(matching), arrival.similar)
        assertTrue(arrival.copy(existing = listOf(trip.copy(title = "이름 변경"))).duplicate)
    }
}
