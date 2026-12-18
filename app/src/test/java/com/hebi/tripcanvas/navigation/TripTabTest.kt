package com.hebi.tripcanvas.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class TripTabTest {
    @Test fun mapAndSettlementBelongToTheirRespectiveTripTabs() {
        assertEquals(4, TripTab.entries.size)
        assertEquals(TripTab.Schedule, TripPage.Map.tab)
        assertEquals(TripTab.Finance, TripPage.Settlement.tab)
        assertEquals(TripTab.Archive, TripPage.Archive.tab)
    }

    @Test fun switchingTabsRestoresTheLastSubviewOnlyWithinThatTab() {
        assertEquals(TripPage.Day, TripTab.Schedule.page(false, true))
        assertEquals(TripPage.Map, TripTab.Schedule.page(true, false))
        assertEquals(TripPage.Expenses, TripTab.Finance.page(true, false))
        assertEquals(TripPage.Settlement, TripTab.Finance.page(false, true))
        assertEquals(TripPage.Summary, TripTab.Summary.page(true, true))
    }

    @Test fun allPlacesDoesNotEraseTheTimelineDate() {
        assertEquals("2027-05-15", timelineDate("2027-05-15", "all"))
        assertEquals("2027-05-16", timelineDate("2027-05-15", "2027-05-16"))
    }
}
