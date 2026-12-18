package com.hebi.tripcanvas.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation.NavController
import com.hebi.tripcanvas.data.BookingRepository
import com.hebi.tripcanvas.data.ChecklistRepository
import com.hebi.tripcanvas.data.ExpenseRepository
import com.hebi.tripcanvas.data.ItineraryRepository
import com.hebi.tripcanvas.data.PlaceRepository
import com.hebi.tripcanvas.data.TravelJournalRepository
import com.hebi.tripcanvas.data.TripFinanceRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.screens.ExpenseListScreen
import com.hebi.tripcanvas.screens.TripArchiveScreen
import com.hebi.tripcanvas.screens.TripDayScreen
import com.hebi.tripcanvas.screens.TripMapScreen
import com.hebi.tripcanvas.screens.TripSettlementScreen
import com.hebi.tripcanvas.screens.TripWorkspaceScreen

@Composable
internal fun TripWorkspaceHost(
    tripId: String,
    initial: TripPage,
    nav: NavController,
    trips: TripRepository,
    itinerary: ItineraryRepository,
    places: PlaceRepository,
    expenses: ExpenseRepository,
    finance: TripFinanceRepository,
    checklist: ChecklistRepository,
    bookings: BookingRepository,
    journal: TravelJournalRepository,
    search: (() -> Unit)?,
    savedDate: String?,
    consumeDate: () -> Unit,
    openTimeline: Boolean,
    consumeTimeline: () -> Unit
) {
    var day by rememberSaveable(tripId) { mutableStateOf("") }
    var mapDate by rememberSaveable(tripId) { mutableStateOf("all") }
    var focusedPlace by rememberSaveable(tripId) { mutableStateOf("") }
    fun visit(route: String) = nav.navigate(route) { launchSingleTop = true }
    val managePlaces = { visit(TripDestinations.places(tripId)) }
    val people = { visit(TripDestinations.participants(tripId)) }
    val openChecklist = { visit(TripDestinations.checklist(tripId)) }
    val openBookings = { visit(TripDestinations.bookings(tripId)) }
    val memories = { visit(TripDestinations.memories(tripId)) }
    val report = { visit(TripDestinations.report(tripId)) }
    val wallpaper = { visit(TripDestinations.wallpaper(tripId)) }
    val newSchedule = { date: String -> visit(TripDestinations.newSchedule(tripId, date)) }
    val editSchedule = { id: String -> visit(TripDestinations.editSchedule(tripId, id)) }
    val split = { id: String -> visit(TripDestinations.expenseSplit(tripId, id)) }

    TripTabShell(tripId, initial) { page, open ->
        LaunchedEffect(openTimeline, savedDate) {
            if (openTimeline) {
                // Let the timeline resolve today in the trip time zone, even after viewing another day.
                day = ""
                open(TripPage.Day)
                consumeTimeline()
            } else if (savedDate != null && page != TripPage.Day) {
                if (page == TripPage.Map) {
                    mapDate = savedDate
                    day = savedDate
                    consumeDate()
                } else {
                    open(TripPage.Day)
                }
            }
        }
        val summary = { open(TripPage.Summary) }
        when (page) {
            TripPage.Summary -> TripWorkspaceScreen(
                onBack = { nav.popBackStack() }, isPreview = false, tripId = tripId,
                repository = trips, journal = journal, itineraryRepository = itinerary,
                checklistRepository = checklist, expenseRepository = expenses,
                finance = finance, bookings = bookings,
                onEdit = { visit(TripDestinations.editTrip(tripId)) },
                onSchedule = { open(TripPage.Day) }, onPlaces = managePlaces,
                onMap = { mapDate = "all"; open(TripPage.Map) },
                onChecklist = openChecklist, onExpenses = { open(TripPage.Expenses) },
                onSettlement = { open(TripPage.Settlement) }, onParticipants = people,
                onBookings = openBookings, onLive = { visit(TripDestinations.live(tripId)) },
                onMemories = memories, onReport = report, onWallpaper = wallpaper,
                onAddSchedule = newSchedule,
                onQuickExpense = { visit(TripDestinations.newExpense(tripId, quick = true)) }
            )
            TripPage.Day -> TripDayScreen(
                tripRepository = trips, itineraryRepository = itinerary, placeRepository = places,
                tripId = tripId, onBack = summary, onAdd = newSchedule, onEdit = editSchedule,
                onPlaces = managePlaces, onMap = { date -> mapDate = date; open(TripPage.Map) },
                onWallpaper = { date -> visit(TripDestinations.wallpaper(tripId, date)) },
                savedScheduleDate = savedDate, onSavedScheduleDateConsumed = consumeDate,
                activeDate = day, onDateChanged = { day = it },
                focusedPlace = focusedPlace,
                onMapPlace = { id -> focusedPlace = id; mapDate = day; open(TripPage.Map) }
            )
            TripPage.Map -> TripMapScreen(
                tripId = tripId, trips = trips, places = places, itinerary = itinerary,
                initialDate = savedDate ?: mapDate, initialPlaceId = focusedPlace, onFocusChanged = { focusedPlace = it },
                onBack = summary, onSearch = search, onManagePlaces = managePlaces,
                onPlace = { id -> visit(TripDestinations.placeDetail(tripId, id)) },
                onSchedule = editSchedule, onTimeline = { open(TripPage.Day) },
                onDateChanged = { date ->
                    mapDate = date
                    day = timelineDate(day, date)
                }
            )
            TripPage.Expenses -> ExpenseListScreen(
                tripId = tripId, trips = trips, repository = expenses, places = places,
                onBack = summary, onNew = { visit(TripDestinations.newExpense(tripId)) },
                onEdit = { id -> visit(TripDestinations.editExpense(tripId, id)) },
                onSplit = split, onSettlement = { open(TripPage.Settlement) }, onParticipants = people
            )
            TripPage.Settlement -> TripSettlementScreen(
                tripId = tripId, trips = trips, expenses = expenses, finance = finance,
                onBack = summary, onParticipants = people, onExpenseSplit = split,
                onExpenses = { open(TripPage.Expenses) }
            )
            TripPage.Archive -> TripArchiveScreen(
                tripId = tripId, trips = trips, checklist = checklist, bookings = bookings, journal = journal,
                onBack = summary, onChecklist = openChecklist, onBookings = openBookings,
                onMemories = memories, onReport = report, onWallpaper = wallpaper
            )
        }
    }
}
