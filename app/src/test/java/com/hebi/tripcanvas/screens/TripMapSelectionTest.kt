package com.hebi.tripcanvas.screens

import com.hebi.tripcanvas.data.local.PlaceEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class TripMapSelectionTest {
    @Test fun placeReadFailureLeavesTheVisitWithoutAnOptionalPlace() = runBlocking {
        val unavailable = summaryPlace { flow { throw IllegalStateException("lookup failed") } }
        assertEquals(null, unavailable.first())
    }

    @Test(expected = CancellationException::class)
    fun leavingTheScreenStillCancelsThePlaceLookup() {
        runBlocking {
            summaryPlace { throw CancellationException("screen left") }.first()
        }
    }

    @Test fun locationCountsUseVisibleCoordinatesAndKeepTheFirstMissingPlaceInListOrder() {
        val origin = PlaceEntity(
            id = "origin", tripId = "trip", name = "Origin", address = "", note = "",
            latitude = 0.0, longitude = 0.0, createdAtMillis = 0, updatedAtMillis = 0
        )
        val missing = origin.copy(id = "missing", latitude = null, longitude = null)
        val visible = listOf(
            origin,
            origin.copy(id = "no-lat", latitude = null),
            missing,
            origin.copy(id = "no-lng", longitude = null)
        )
        val (pins, unlocated) = visible.partition(PlaceEntity::hasMapCoordinates)
        assertEquals(listOf(origin), pins)
        assertEquals(listOf("no-lat", "missing", "no-lng"), unlocated.map { it.id })
        assertEquals(0, listOf(origin).count { !it.hasMapCoordinates() })
        assertEquals(1, listOf(missing).count { !it.hasMapCoordinates() })
    }

    @Test fun itineraryLinkOpensDetailsForAnAddressAndTheMapOnlyForAPin() {
        val place = PlaceEntity("p", "t", "시장", "제주", "", null, null, 0L, 0L)
        val actions = mutableListOf<String>()
        fun link(row: PlaceEntity) = row.scheduleLink(
            onMap = { actions.add("map-$it") }, onDetail = { actions.add("detail-$it") }
        )
        val address = link(place)
        assertEquals("장소 상세", address.label)
        address.open()
        val located = link(place.copy(latitude = 33.5, longitude = 126.5))
        assertEquals("지도에서 보기", located.label)
        located.open()
        assertEquals(listOf("detail-p", "map-p"), actions)
    }

    @Test fun selectedPlaceIsPreservedWithinCurrentDateFilter() {
        assertEquals(
            "place-airport",
            retainedMapPlaceSelection("place-airport", listOf("place-airport", "place-hotel"))
        )
    }

    @Test fun selectionClearsWhenDateFilterHidesPlace() {
        assertEquals(
            "",
            retainedMapPlaceSelection("place-airport", listOf("place-hotel"))
        )
        assertEquals("", retainedMapPlaceSelection("place-airport", emptyList()))
    }

    @Test fun unselectedStateDoesNotPickAnUnrequestedPlace() {
        assertEquals("", retainedMapPlaceSelection("", listOf("place-airport")))
        assertEquals("", retainedMapPlaceSelection("place-missing", listOf("place-airport")))
    }

    @Test fun selectionSwitchesBetweenVisiblePlacesWithoutChangingTheirIdentity() {
        val visible = listOf("place-airport", "place-hotel")
        assertEquals("place-hotel", retainedMapPlaceSelection("place-hotel", visible))
        assertEquals("place-airport", retainedMapPlaceSelection("place-airport", visible))
    }
}
