package com.hebi.tripcanvas.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class TripDestinationsTest {
    @Test
    fun appStartsWithWelcomeBeforeFirstCompletion() {
        assertEquals(
            TripDestinations.Welcome,
            TripDestinations.startDestination(onboardingCompleted = false)
        )
    }

    @Test
    fun completedOnboardingStartsAtHome() {
        assertEquals(
            TripDestinations.Home,
            TripDestinations.startDestination(onboardingCompleted = true)
        )
    }

    @Test
    fun allRoutesAreUnique() {
        assertEquals(TripDestinations.all.size, TripDestinations.all.distinct().size)
    }

    @Test
    fun restoredPreviewRoutesReturnToSettingsInRelease() {
        for (route in listOf(TripDestinations.WorkspacePreview, TripDestinations.DesignSystemPreview)) {
            assertEquals(TripDestinations.Settings, TripDestinations.routeForBuild(route, debugBuild = false))
        }
    }

    @Test
    fun debugBuildKeepsBothPreviewRoutes() {
        for (route in listOf(TripDestinations.WorkspacePreview, TripDestinations.DesignSystemPreview)) {
            assertEquals(route, TripDestinations.routeForBuild(route, debugBuild = true))
        }
    }

    @Test
    fun copyingStartsADraftForTheSameTripWithoutOpeningTheOriginalEditor() {
        val route = TripDestinations.copySchedule("trip-a", "stop-b")
        assertEquals("trip/trip-a/schedule/stop-b/copy", route)
        assertEquals("trip/trip-a/schedule/stop-b/edit", TripDestinations.editSchedule("trip-a", "stop-b"))
        assertEquals(1, TripDestinations.all.count { it == TripDestinations.CopyScheduleRoute })
        assertEquals("trip/trip-a/schedule/stop-b/move", TripDestinations.moveSchedule("trip-a", "stop-b"))
        assertEquals(
            route,
            TripDestinations.CopyScheduleRoute
                .replace("{tripId}", "trip-a")
                .replace("{itemId}", "stop-b")
        )
    }

    @Test
    fun bookingsKeepAnOptionalTripLocalDateWithoutChangingTheArchiveEntry() {
        assertEquals("trip/one/bookings", TripDestinations.bookings("one"))
        assertEquals("trip/one/bookings?date=2027-05-15", TripDestinations.bookings("one", "2027-05-15"))
    }

    @Test
    fun wallpaperUsesATravelRouteAndCanCarryTheSelectedDay() {
        val destination = TripDestinations.wallpaper("existing-trip", "2027-05-15")
        assertEquals("trip/existing-trip/wallpaper?date=2027-05-15", destination)
        assertEquals("trip/existing-trip/wallpaper", TripDestinations.wallpaper("existing-trip"))
        assertEquals(destination, TripDestinations.routeForBuild(destination, debugBuild = false))
    }

    @Test
    fun releaseBuildKeepsRealTripAndBackupRoutes() {
        val routes = listOf(TripDestinations.workspace("existing-trip"), TripDestinations.BackupRoute)
        for (route in routes) {
            assertEquals(route, TripDestinations.routeForBuild(route, debugBuild = false))
        }
    }

    @Test fun onlyTheLiveShortcutOpensTheShortExpenseForm() {
        assertEquals("trip/t/expenses/new", TripDestinations.newExpense("t"))
        assertEquals("trip/t/expenses/new?quick=true", TripDestinations.newExpense("t", quick = true))
    }
}
