package com.hebi.tripcanvas.screens

import com.hebi.tripcanvas.data.local.PlaceEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class TripMapSelectionTest {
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
