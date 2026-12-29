package com.hebi.tripcanvas.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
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
    savedItem: String,
    lastEditedDate: String?,
    consumeDate: () -> Unit
) {
    var day by rememberSaveable(tripId) { mutableStateOf("") }
    var mapDate by rememberSaveable(tripId) { mutableStateOf("all") }
    var focusedPlace by rememberSaveable(tripId) { mutableStateOf("") }
    fun visit(route: String) = nav.navigate(route) { launchSingleTop = true }
    val placeDetail = { id: String -> visit(TripDestinations.placeDetail(tripId, id)) }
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

    TripTabShell(tripId, initial) { page, open, expanded, directEntry ->
        LaunchedEffect(savedDate, page) {
            if (savedDate != null && page != TripPage.Day) {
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
                onBookings = { date -> visit(TripDestinations.bookings(tripId, date)) },
                onVisitBooking = { id -> visit(TripDestinations.editBooking(tripId, id)) },
                onEditSchedule = editSchedule, onSplit = split,
                onTodaySchedule = { date ->
                    day = date
                    mapDate = date
                    focusedPlace = ""
                    open(TripPage.Day)
                },
                onPlaceDetail = placeDetail,
                onMemories = memories, onReport = report, onWallpaper = wallpaper,
                onAddSchedule = newSchedule,
                onQuickExpense = { visit(TripDestinations.newExpense(tripId, quick = true)) },
                places = places,
                onScheduleMap = { date, place ->
                    focusedPlace = place
                    day = date
                    mapDate = date
                    open(TripPage.Map)
                }
            )
            TripPage.Day, TripPage.Map -> {
                val splitPane = expanded && LocalDensity.current.fontScale < 1.3f
                val showMap: (String) -> Unit = { date ->
                    mapDate = date
                    if (!splitPane) open(TripPage.Map)
                }
                val timeline: @Composable () -> Unit = {
                    TripDayScreen(
                        tripRepository = trips, itineraryRepository = itinerary, placeRepository = places,
                        tripId = tripId,
                        onBack = { if (directEntry) nav.popBackStack() else summary() },
                        onAdd = newSchedule, onEdit = editSchedule,
                        onMoveDate = { visit(TripDestinations.moveSchedule(tripId, it)) },
                        onCopy = { visit(TripDestinations.copySchedule(tripId, it)) },
                        onTripInfo = { visit(TripDestinations.editTrip(tripId)) },
                        journal = journal, bookings = bookings,
                        onBookings = { date -> visit(TripDestinations.bookings(tripId, date)) },
                        onSettlement = { open(TripPage.Settlement) },
                        onMemories = memories, lastEditedDate = lastEditedDate,
                        savedItem = savedItem,
                        onPlaces = managePlaces, onMap = showMap,
                        onWallpaper = { date -> visit(TripDestinations.wallpaper(tripId, date)) },
                        savedScheduleDate = savedDate.takeIf { page == TripPage.Day },
                        onSavedScheduleDateConsumed = consumeDate,
                        activeDate = day, onDateChanged = { date ->
                            if (day.isNotBlank() && date != day) focusedPlace = ""
                            day = date
                            if (splitPane) mapDate = date
                        },
                        focusedPlace = focusedPlace,
                        onMapPlace = { id -> focusedPlace = id; showMap(day) },
                        onPlaceDetail = placeDetail,
                        embeddedPane = splitPane
                    )
                }
                val map: @Composable () -> Unit = {
                    TripMapScreen(
                        tripId = tripId, trips = trips, places = places, itinerary = itinerary,
                        initialDate = savedDate ?: mapDate, initialPlaceId = focusedPlace,
                        onFocusChanged = { focusedPlace = it },
                        onBack = summary, onSearch = search, onManagePlaces = managePlaces,
                        onPlace = placeDetail,
                        onSchedule = editSchedule, onTimeline = { open(TripPage.Day) },
                        onDateChanged = { date ->
                            mapDate = date
                            day = timelineDate(day, date)
                        },
                        embeddedPane = splitPane
                    )
                }
                if (splitPane) {
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(0.48f).fillMaxSize()) { timeline() }
                        Box(Modifier.weight(0.52f).fillMaxSize()) { map() }
                    }
                } else if (page == TripPage.Day) {
                    timeline()
                } else {
                    map()
                }
            }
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
