package com.hebi.tripcanvas.navigation

object TripDestinations {
    const val Welcome = "welcome"
    const val Home = "home"
    const val Settings = "settings"
    const val WorkspacePreview = "workspace-preview"
    const val DesignSystemPreview = "design-system-preview"
    const val CreateTrip = "trip/new"
    const val WorkspaceRoute = "trip/{tripId}"
    const val EditTripRoute = "trip/{tripId}/edit"

    const val DayRoute = "trip/{tripId}/day"
    const val WallpaperRoute = "trip/{tripId}/wallpaper?date={date}"
    const val NewScheduleRoute = "trip/{tripId}/day/{date}/new"
    const val EditScheduleRoute = "trip/{tripId}/schedule/{itemId}/edit"
    const val MoveScheduleRoute = "trip/{tripId}/schedule/{itemId}/move"
    const val CopyScheduleRoute = "trip/{tripId}/schedule/{itemId}/copy"
    const val PlacesRoute = "trip/{tripId}/places"
    const val PickPlaceRoute = "trip/{tripId}/places/pick"
    const val NewPlaceRoute = "trip/{tripId}/places/new"
    const val EditPlaceRoute = "trip/{tripId}/places/{placeId}/edit"
    const val MapRoute = "trip/{tripId}/map/{date}/{focusId}"
    const val ExternalPlaceSearchRoute = "trip/{tripId}/places/search"
    const val PlaceDetailRoute = "trip/{tripId}/places/{placeId}/detail"
    const val ChecklistRoute = "trip/{tripId}/checklist"
    const val ExpensesRoute = "trip/{tripId}/expenses"
    const val NewExpenseRoute = "trip/{tripId}/expenses/new?quick={quick}"
    const val EditExpenseRoute = "trip/{tripId}/expenses/{expenseId}/edit"
    const val ParticipantsRoute = "trip/{tripId}/participants"
    const val SettlementRoute = "trip/{tripId}/settlement"
    const val ExpenseSplitRoute = "trip/{tripId}/expenses/{expenseId}/split"
    const val BookingsRoute = "trip/{tripId}/bookings?date={date}"
    const val NewBookingRoute = "trip/{tripId}/bookings/new"
    const val EditBookingRoute = "trip/{tripId}/bookings/{bookingId}/edit"
    const val BackupRoute = "settings/backup"
    const val LiveRoute = "trip/{tripId}/live"
    const val MemoriesRoute = "trip/{tripId}/memories"
    const val ReportRoute = "trip/{tripId}/report"

    fun workspace(tripId: String): String = "trip/" + tripId
    fun editTrip(tripId: String): String = "trip/" + tripId + "/edit"
    fun day(tripId: String): String = "trip/" + tripId + "/day"
    fun wallpaper(tripId: String, date: String? = null): String =
        "trip/$tripId/wallpaper" + (date?.let { "?date=$it" } ?: "")
    fun newSchedule(tripId: String, date: String): String =
        "trip/" + tripId + "/day/" + date + "/new"
    fun editSchedule(tripId: String, itemId: String): String =
        "trip/" + tripId + "/schedule/" + itemId + "/edit"
    fun moveSchedule(tripId: String, itemId: String) = "trip/$tripId/schedule/$itemId/move"
    fun copySchedule(tripId: String, itemId: String): String =
        "trip/" + tripId + "/schedule/" + itemId + "/copy"
    fun places(tripId: String): String = "trip/" + tripId + "/places"
    fun pickPlace(tripId: String): String = "trip/" + tripId + "/places/pick"
    fun newPlace(tripId: String): String = "trip/" + tripId + "/places/new"
    fun editPlace(tripId: String, placeId: String): String =
        "trip/" + tripId + "/places/" + placeId + "/edit"

    fun map(tripId: String, date: String = "all", focusId: String = "all"): String =
        "trip/" + tripId + "/map/" + date + "/" + focusId
    fun externalPlaceSearch(tripId: String): String = "trip/" + tripId + "/places/search"
    fun placeDetail(tripId: String, placeId: String): String =
        "trip/" + tripId + "/places/" + placeId + "/detail"

    fun participants(tripId: String) = "trip/" + tripId + "/participants"
    fun settlement(tripId: String) = "trip/" + tripId + "/settlement"
    fun expenseSplit(tripId: String, expenseId: String) =
        "trip/" + tripId + "/expenses/" + expenseId + "/split"
    fun bookings(tripId: String, date: String? = null): String =
        "trip/$tripId/bookings" + (date?.let { "?date=$it" } ?: "")
    fun newBooking(tripId: String) = "trip/" + tripId + "/bookings/new"
    fun editBooking(tripId: String, bookingId: String) =
        "trip/" + tripId + "/bookings/" + bookingId + "/edit"

    fun live(tripId: String) = "trip/" + tripId + "/live"
    fun memories(tripId: String) = "trip/" + tripId + "/memories"
    fun report(tripId: String) = "trip/" + tripId + "/report"

    fun checklist(tripId: String): String = "trip/" + tripId + "/checklist"
    fun expenses(tripId: String): String = "trip/" + tripId + "/expenses"
    fun newExpense(tripId: String, quick: Boolean = false): String =
        "trip/" + tripId + "/expenses/new" + if (quick) "?quick=true" else ""
    fun editExpense(tripId: String, itemId: String): String =
        "trip/" + tripId + "/expenses/" + itemId + "/edit"

    fun startDestination(onboardingCompleted: Boolean): String =
        if (onboardingCompleted) Home else Welcome

    internal val developerPreviewRoutes = listOf(WorkspacePreview, DesignSystemPreview)

    internal fun routeForBuild(route: String, debugBuild: Boolean): String =
        if (!debugBuild && route in developerPreviewRoutes) Settings else route

    val all = listOf(
        Welcome, Home, Settings, WorkspacePreview, DesignSystemPreview,
        CreateTrip, WorkspaceRoute, EditTripRoute, DayRoute, WallpaperRoute,
        NewScheduleRoute, EditScheduleRoute, CopyScheduleRoute, MoveScheduleRoute, PlacesRoute, PickPlaceRoute,
        NewPlaceRoute, EditPlaceRoute, ChecklistRoute,
        ExpensesRoute, NewExpenseRoute, EditExpenseRoute, BackupRoute,
        MapRoute, ExternalPlaceSearchRoute, PlaceDetailRoute,
        ParticipantsRoute, SettlementRoute, ExpenseSplitRoute,
        BookingsRoute, NewBookingRoute, EditBookingRoute,
        LiveRoute, MemoriesRoute, ReportRoute
    )
}
