package com.hebi.tripcanvas
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import com.hebi.tripcanvas.monetization.TripBillingManager
import com.hebi.tripcanvas.monetization.TripAdConsent

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.hebi.tripcanvas.data.ChecklistRepository
import com.hebi.tripcanvas.data.ExpenseRepository
import com.hebi.tripcanvas.data.TripFinanceRepository
import com.hebi.tripcanvas.data.BookingRepository
import com.hebi.tripcanvas.data.ItineraryRepository
import com.hebi.tripcanvas.data.PlaceRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.TravelJournalRepository
import com.hebi.tripcanvas.data.search.PhotonPlaceSearch
import com.hebi.tripcanvas.data.local.TripDatabase
import com.hebi.tripcanvas.data.TripUserPreferences
import com.hebi.tripcanvas.data.tripPreferencesRepository
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.theme.TripCanvasTheme
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.theme.TripThemeMode
import com.hebi.tripcanvas.designsystem.theme.isTripDarkMode
import com.hebi.tripcanvas.navigation.TripDestinations
import com.hebi.tripcanvas.screens.BackupScreen
import com.hebi.tripcanvas.screens.ChecklistScreen
import com.hebi.tripcanvas.screens.ExpenseFormScreen
import com.hebi.tripcanvas.screens.ExpenseListScreen
import com.hebi.tripcanvas.screens.ExpenseSplitScreen
import com.hebi.tripcanvas.screens.TripSettlementScreen
import com.hebi.tripcanvas.screens.TripParticipantsScreen
import com.hebi.tripcanvas.screens.TripBookingsScreen
import com.hebi.tripcanvas.screens.BookingFormScreen
import com.hebi.tripcanvas.screens.HomeScreen
import com.hebi.tripcanvas.screens.PlaceFormScreen
import com.hebi.tripcanvas.screens.PlaceListScreen
import com.hebi.tripcanvas.screens.ScheduleFormScreen
import com.hebi.tripcanvas.screens.TripDayScreen
import com.hebi.tripcanvas.screens.TripFormScreen
import com.hebi.tripcanvas.screens.SettingsScreen
import com.hebi.tripcanvas.screens.TripWorkspaceScreen
import com.hebi.tripcanvas.screens.TripMapScreen
import com.hebi.tripcanvas.screens.TripPlaceSearchScreen
import com.hebi.tripcanvas.screens.TripPlaceDetailScreen
import com.hebi.tripcanvas.screens.WelcomeScreen
import com.hebi.tripcanvas.screens.TripLiveScreen
import com.hebi.tripcanvas.screens.TripMemoriesScreen
import com.hebi.tripcanvas.screens.TripReportScreen
import com.hebi.tripcanvas.screens.TripWallpaperScreen
import com.hebi.tripcanvas.wallpaper.WallpaperExportViewModel
import com.hebi.tripcanvas.showcase.DesignSystemScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private sealed interface SettingsLoadState {
    data object Loading : SettingsLoadState
    data object Failed : SettingsLoadState
    data class Ready(val preferences: TripUserPreferences) : SettingsLoadState
}

private const val SELECTED_PLACE_ID = "selectedPlaceId"
private const val SAVED_SCHEDULE_DATE = "savedScheduleDate"

private fun NavController.finishScheduleEdit(date: String) {
    previousBackStackEntry?.let { previous ->
        if (previous.destination.route == TripDestinations.DayRoute ||
            previous.destination.route == TripDestinations.WallpaperRoute
        ) {
            previous.savedStateHandle[SAVED_SCHEDULE_DATE] = date
        }
    }
    popBackStack()
}

@Composable
fun TripApp(onThemeResolved: (Boolean) -> Unit) {
    val host = LocalContext.current
    val activity = generateSequence(host as Context?) { current ->
        (current as? ContextWrapper)?.baseContext
    }.filterIsInstance<Activity>().firstOrNull()
    val context = host.applicationContext
    val billingManager = remember(context) {
        if (BuildConfig.ADS_CONFIGURED) TripBillingManager(context) else null
    }
    val adConsent = remember(activity) {
        if (BuildConfig.ADS_CONFIGURED) activity?.let(::TripAdConsent) else null
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(billingManager, lifecycleOwner) {
        billingManager?.connect()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) billingManager?.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            billingManager?.close()
        }
    }
    DisposableEffect(adConsent) {
        adConsent?.request()
        onDispose { }
    }
    val billingState = billingManager?.state?.collectAsState()?.value
        ?: com.hebi.tripcanvas.monetization.AdFreeBillingState()
    val canRequestAds by (adConsent?.canShowAds ?: remember { kotlinx.coroutines.flow.MutableStateFlow(false) })
        .collectAsState()
    val privacyOptionsAvailable by (adConsent?.privacyOptionsAvailable ?: remember {
        kotlinx.coroutines.flow.MutableStateFlow(false)
    }).collectAsState()
    val repository = remember(context) { tripPreferencesRepository(context) }
    val tripDatabase = remember(context) { TripDatabase.get(context) }
    val tripRepository = remember(tripDatabase) { TripRepository(tripDatabase.tripDao()) }
    val placeRepository = remember(tripDatabase) {
        PlaceRepository(tripDatabase.placeDao(), tripDatabase.tripDao())
    }
    val itineraryRepository = remember(tripDatabase) {
        ItineraryRepository(
            tripDatabase.itineraryDao(), tripDatabase.tripDao(), tripDatabase.placeDao()
        )
    }
    val expenseRepository = remember(tripDatabase) {
        ExpenseRepository(
            tripDatabase.expenseDao(), tripDatabase.tripDao(), tripDatabase.placeDao()
        )
    }
    val tripFinanceRepository = remember(tripDatabase) {
        TripFinanceRepository(tripDatabase.financeDao(), tripDatabase.expenseDao())
    }
    val bookingRepository = remember(tripDatabase) {
        BookingRepository(tripDatabase.bookingDao(), tripDatabase.tripDao())
    }
    val travelJournalRepository = remember(tripDatabase) {
        TravelJournalRepository(tripDatabase.travelJournalDao(), tripDatabase.tripDao(), tripDatabase.itineraryDao())
    }
    val photonPlaceSearch = remember { PhotonPlaceSearch() }
    val checklistRepository = remember(tripDatabase) {
        ChecklistRepository(tripDatabase.checklistDao(), tripDatabase.tripDao())
    }
    val scope = rememberCoroutineScope()
    var retryCount by remember { mutableIntStateOf(0) }
    val settingsFlow = remember(repository, retryCount) {
        repository.preferences
            .map<TripUserPreferences, SettingsLoadState> { SettingsLoadState.Ready(it) }
            .catch { emit(SettingsLoadState.Failed) }
    }
    val settingsState by settingsFlow.collectAsState(initial = SettingsLoadState.Loading)

    val ready = settingsState as? SettingsLoadState.Ready
    val mode = ready?.preferences?.themeMode ?: TripThemeMode.System

    var onboardingSaving by remember { mutableStateOf(false) }
    var onboardingSaveFailed by remember { mutableStateOf(false) }
    var themeSaving by remember { mutableStateOf(false) }
    var themeSaveFailed by remember { mutableStateOf(false) }

    TripCanvasTheme(mode = mode) {
        val isDark = isTripDarkMode(mode)
        SideEffect { onThemeResolved(isDark) }

        when (val state = settingsState) {
            SettingsLoadState.Loading -> {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = TripDesign.palette.background
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        TripLoadingState(label = "설정을 불러오는 중")
                    }
                }
            }
            SettingsLoadState.Failed -> {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = TripDesign.palette.background
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        TripErrorState(
                            title = "앱 설정을 불러오지 못했습니다",
                            description = "설정 데이터에 접근할 수 없습니다. 다시 시도해 주세요.",
                            onRetry = { retryCount++ }
                        )
                    }
                }
            }
            is SettingsLoadState.Ready -> {
                key(state.preferences.onboardingCompleted) {
                    val navController = rememberNavController()
                    val currentEntry by navController.currentBackStackEntryAsState()
                    fun externalPlaceSearchAction(tripId: String): (() -> Unit)? {
                        if (!photonPlaceSearch.available) return null
                        return { navController.navigate(TripDestinations.externalPlaceSearch(tripId)) }
                    }

                    val updateTheme: (TripThemeMode) -> Unit = { selected ->
                        if (!themeSaving && selected != mode) {
                            themeSaving = true
                            themeSaveFailed = false
                            scope.launch {
                                try {
                                    repository.saveThemeMode(selected)
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Exception) {
                                    themeSaveFailed = true
                                } finally {
                                    themeSaving = false
                                }
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = TripDestinations.startDestination(
                            state.preferences.onboardingCompleted
                        ),
                        enterTransition = { EnterTransition.None },
                        exitTransition = { ExitTransition.None },
                        popEnterTransition = { EnterTransition.None },
                        popExitTransition = { ExitTransition.None }
                    ) {
                        composable(TripDestinations.Welcome) {
                            WelcomeScreen(
                                isSaving = onboardingSaving,
                                saveFailed = onboardingSaveFailed,
                                onContinue = {
                                    if (!onboardingSaving) {
                                        onboardingSaving = true
                                        onboardingSaveFailed = false
                                        scope.launch {
                                            try {
                                                repository.completeOnboarding()
                                            } catch (error: CancellationException) {
                                                throw error
                                            } catch (error: Exception) {
                                                onboardingSaveFailed = true
                                            } finally {
                                                onboardingSaving = false
                                            }
                                        }
                                    }
                                }
                            )
                        }
                        composable(TripDestinations.Home) {
                            HomeScreen(
                                repository = tripRepository,
                                onOpenSettings = { navController.navigate(TripDestinations.Settings) },
                                onCreateTrip = { navController.navigate(TripDestinations.CreateTrip) },
                                onToday = { id -> navController.navigate(TripDestinations.live(id)) },
                                onOpenTrip = { id ->
                                    navController.navigate(TripDestinations.workspace(id))
                                },
                                onEditTrip = { id ->
                                    navController.navigate(TripDestinations.editTrip(id))
                                },
                                canRequestAds = canRequestAds,
                                billingResolved = billingState.resolved,
                                adFree = billingState.adFree,
                                itineraryRepository = itineraryRepository,
                                checklistRepository = checklistRepository,
                                expenseRepository = expenseRepository,
                                isHomeCurrent = {
                                    currentEntry?.destination?.route == TripDestinations.Home &&
                                        navController.currentDestination?.route == TripDestinations.Home
                                },
                            )
                        }
                        composable(TripDestinations.Settings) {
                            SettingsScreen(
                                themeMode = mode,
                                themeSaving = themeSaving,
                                themeSaveFailed = themeSaveFailed,
                                onThemeModeChange = updateTheme,
                                onBack = { navController.popBackStack() },
                                onOpenWorkspacePreview = {
                                    navController.navigate(TripDestinations.WorkspacePreview)
                                },
                                onOpenDesignSystemPreview = {
                                    navController.navigate(TripDestinations.DesignSystemPreview)
                                },
                                onOpenBackup = {
                                    navController.navigate(TripDestinations.BackupRoute)
                                },
                                billingState = billingState,
                                onPurchase = { plan -> activity?.let { billingManager?.purchase(it, plan) } },
                                onRestorePurchases = { billingManager?.refresh() },
                                onPrivacyOptions = { adConsent?.showPrivacyOptions() },
                                privacyOptionsAvailable = privacyOptionsAvailable
                            )
                        }
                        composable(TripDestinations.CreateTrip) {
                            TripFormScreen(
                                repository = tripRepository,
                                tripId = null,
                                onBack = { navController.popBackStack() },
                                onSaved = { id ->
                                    navController.navigate(TripDestinations.workspace(id)) {
                                        popUpTo(TripDestinations.CreateTrip) { inclusive = true }
                                    }
                                }
                            )
                        }
                        composable(
                            route = TripDestinations.EditTripRoute,
                            arguments = listOf(navArgument("tripId") { type = NavType.StringType })
                        ) { entry ->
                            TripFormScreen(
                                repository = tripRepository,
                                tripId = entry.arguments?.getString("tripId"),
                                onBack = { navController.popBackStack() },
                                onSaved = { navController.popBackStack() }
                            )
                        }
                        TripDestinations.developerPreviewRoutes.forEach { route ->
                            composable(route) {
                                when (val destination = TripDestinations.routeForBuild(route, BuildConfig.DEBUG)) {
                                    TripDestinations.WorkspacePreview -> TripWorkspaceScreen(
                                        onBack = { navController.popBackStack() },
                                        isPreview = true
                                    )
                                    TripDestinations.DesignSystemPreview -> DesignSystemScreen(
                                        themeMode = mode,
                                        onThemeModeChange = updateTheme,
                                        onBack = { navController.popBackStack() }
                                    )
                                    else -> LaunchedEffect(route) {
                                        // Older releases may restore a preview on the navigation stack.
                                        if (!navController.popBackStack(destination, inclusive = false)) {
                                            navController.navigate(destination) {
                                                popUpTo(route) { inclusive = true }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        composable(
                            route = TripDestinations.WorkspaceRoute,
                            arguments = listOf(navArgument("tripId") {
                                type = NavType.StringType
                            })
                        ) { entry ->
                            val tripId = entry.arguments?.getString("tripId")
                            TripWorkspaceScreen(
                                onBack = { navController.popBackStack() },
                                isPreview = false,
                                repository = tripRepository,
                                journal = travelJournalRepository,
                                tripId = tripId,
                                onEdit = {
                                    if (tripId != null) {
                                        navController.navigate(TripDestinations.editTrip(tripId))
                                    }
                                },
                                itineraryRepository = itineraryRepository,
                                onSchedule = {
                                    if (tripId != null) {
                                        navController.navigate(TripDestinations.day(tripId))
                                    }
                                },
                                onPlaces = {
                                    if (tripId != null) {
                                        navController.navigate(TripDestinations.places(tripId))
                                    }
                                },
                                onMap = {
                                    if (tripId != null) navController.navigate(TripDestinations.map(tripId))
                                },
                                checklistRepository = checklistRepository,
                                expenseRepository = expenseRepository,
                                onChecklist = {
                                    if (tripId != null) {
                                        navController.navigate(TripDestinations.checklist(tripId))
                                    }
                                },
                                onExpenses = {
                                    if (tripId != null) {
                                        navController.navigate(TripDestinations.expenses(tripId))
                                    }
                                },
                                onSettlement = {
                                    if (tripId != null) navController.navigate(TripDestinations.settlement(tripId))
                                },
                                onParticipants = {
                                    if (tripId != null) navController.navigate(TripDestinations.participants(tripId))
                                },
                                onBookings = {
                                    if (tripId != null) navController.navigate(TripDestinations.bookings(tripId))
                                },
                                onLive = { if (tripId != null) navController.navigate(TripDestinations.live(tripId)) },
                                onMemories = { if (tripId != null) navController.navigate(TripDestinations.memories(tripId)) },
                                onReport = { if (tripId != null) navController.navigate(TripDestinations.report(tripId)) },
                                onWallpaper = { if (tripId != null) navController.navigate(TripDestinations.wallpaper(tripId)) }
                            )
                        }
                        composable(
                            route = TripDestinations.LiveRoute,
                            arguments = listOf(navArgument("tripId") { type = NavType.StringType })
                        ) { entry ->
                            val id = requireNotNull(entry.arguments?.getString("tripId"))
                            TripLiveScreen(
                                tripId = id, trips = tripRepository,
                                schedules = itineraryRepository, journal = travelJournalRepository,
                                bookings = bookingRepository,
                                onBack = { navController.popBackStack() },
                                onBooking = { booking -> navController.navigate(TripDestinations.editBooking(id, booking)) },
                                onExpenses = { navController.navigate(TripDestinations.newExpense(id, quick = true)) },
                                onMemories = { navController.navigate(TripDestinations.memories(id)) },
                                onSchedule = { scheduleId ->
                                    navController.navigate(TripDestinations.editSchedule(id, scheduleId))
                                },
                                onScheduleMap = { date, placeId ->
                                    navController.navigate(TripDestinations.map(id, date, placeId))
                                }
                            )
                        }
                        composable(
                            route = TripDestinations.MemoriesRoute,
                            arguments = listOf(navArgument("tripId") { type = NavType.StringType })
                        ) { entry ->
                            val id = requireNotNull(entry.arguments?.getString("tripId"))
                            TripMemoriesScreen(
                                tripId = id, journal = travelJournalRepository, trips = tripRepository,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(
                            route = TripDestinations.ReportRoute,
                            arguments = listOf(navArgument("tripId") { type = NavType.StringType })
                        ) { entry ->
                            val id = requireNotNull(entry.arguments?.getString("tripId"))
                            TripReportScreen(
                                tripId = id, trips = tripRepository, itineraries = itineraryRepository,
                                expenses = expenseRepository, journal = travelJournalRepository,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(TripDestinations.BackupRoute) {
                            BackupScreen(
                                database = tripDatabase,
                                tripRepository = tripRepository,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(
                            route = TripDestinations.ChecklistRoute,
                            arguments = listOf(navArgument("tripId") { type = NavType.StringType })
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            ChecklistScreen(
                                tripId = tripId,
                                repository = checklistRepository,
                                tripRepository = tripRepository,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(
                            route = TripDestinations.ExpensesRoute,
                            arguments = listOf(navArgument("tripId") { type = NavType.StringType })
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            ExpenseListScreen(
                                tripId = tripId,
                                trips = tripRepository,
                                repository = expenseRepository,
                                places = placeRepository,
                                onBack = { navController.popBackStack() },
                                onNew = {
                                    navController.navigate(TripDestinations.newExpense(tripId))
                                },
                                onEdit = { expenseId ->
                                    navController.navigate(TripDestinations.editExpense(tripId, expenseId))
                                },
                                onSplit = { id ->
                                    navController.navigate(TripDestinations.expenseSplit(tripId, id))
                                },
                                onSettlement = {
                                    navController.navigate(TripDestinations.settlement(tripId))
                                },
                                onParticipants = {
                                    navController.navigate(TripDestinations.participants(tripId))
                                }
                            )
                        }
                        composable(
                            route = TripDestinations.NewExpenseRoute,
                            arguments = listOf(
                                navArgument("tripId") { type = NavType.StringType },
                                navArgument("quick") { type = NavType.BoolType; defaultValue = false }
                            )
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            ExpenseFormScreen(
                                tripId = tripId,
                                itemId = null,
                                quick = entry.arguments?.getBoolean("quick") == true,
                                trips = tripRepository,
                                repository = expenseRepository,
                                places = placeRepository,
                                onBack = { navController.popBackStack() },
                                onSaved = { navController.popBackStack() }
                            )
                        }
                        composable(
                            route = TripDestinations.EditExpenseRoute,
                            arguments = listOf(
                                navArgument("tripId") { type = NavType.StringType },
                                navArgument("expenseId") { type = NavType.StringType }
                            )
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            val expenseId = requireNotNull(entry.arguments?.getString("expenseId"))
                            ExpenseFormScreen(
                                tripId = tripId,
                                itemId = expenseId,
                                trips = tripRepository,
                                repository = expenseRepository,
                                places = placeRepository,
                                onBack = { navController.popBackStack() },
                                onSaved = { navController.popBackStack() },
                                onReallocate = { id ->
                                    navController.navigate(TripDestinations.expenseSplit(tripId, id)) {
                                        popUpTo(TripDestinations.EditExpenseRoute) { inclusive = true }
                                    }
                                }
                            )
                        }
                        composable(
                            route = TripDestinations.ParticipantsRoute,
                            arguments = listOf(navArgument("tripId") { type = NavType.StringType })
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            TripParticipantsScreen(
                                tripId = tripId,
                                repository = tripFinanceRepository,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(
                            route = TripDestinations.SettlementRoute,
                            arguments = listOf(navArgument("tripId") { type = NavType.StringType })
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            TripSettlementScreen(
                                tripId = tripId,
                                trips = tripRepository,
                                expenses = expenseRepository,
                                finance = tripFinanceRepository,
                                onBack = { navController.popBackStack() },
                                onParticipants = {
                                    navController.navigate(TripDestinations.participants(tripId))
                                },
                                onExpenseSplit = { id ->
                                    navController.navigate(TripDestinations.expenseSplit(tripId, id))
                                }
                            )
                        }
                        composable(
                            route = TripDestinations.ExpenseSplitRoute,
                            arguments = listOf(
                                navArgument("tripId") { type = NavType.StringType },
                                navArgument("expenseId") { type = NavType.StringType }
                            )
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            val expenseId = requireNotNull(entry.arguments?.getString("expenseId"))
                            ExpenseSplitScreen(
                                tripId = tripId,
                                expenseId = expenseId,
                                trips = tripRepository,
                                expenses = expenseRepository,
                                finance = tripFinanceRepository,
                                onBack = { navController.popBackStack() },
                                onSaved = { navController.popBackStack() },
                                onParticipants = {
                                    navController.navigate(TripDestinations.participants(tripId))
                                }
                            )
                        }
                        composable(
                            route = TripDestinations.BookingsRoute,
                            arguments = listOf(navArgument("tripId") { type = NavType.StringType })
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            TripBookingsScreen(
                                tripId = tripId, repository = bookingRepository,
                                onBack = { navController.popBackStack() },
                                onCreate = {
                                    navController.navigate(TripDestinations.newBooking(tripId))
                                },
                                onEdit = { id ->
                                    navController.navigate(TripDestinations.editBooking(tripId, id))
                                }
                            )
                        }
                        composable(
                            route = TripDestinations.NewBookingRoute,
                            arguments = listOf(navArgument("tripId") { type = NavType.StringType })
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            BookingFormScreen(
                                tripId = tripId, bookingId = null,
                                repository = bookingRepository,
                                onBack = { navController.popBackStack() },
                                onSaved = { id ->
                                    navController.navigate(TripDestinations.editBooking(tripId, id)) {
                                        popUpTo(TripDestinations.NewBookingRoute) { inclusive = true }
                                    }
                                }
                            )
                        }
                        composable(
                            route = TripDestinations.EditBookingRoute,
                            arguments = listOf(
                                navArgument("tripId") { type = NavType.StringType },
                                navArgument("bookingId") { type = NavType.StringType }
                            )
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            val bookingId = requireNotNull(entry.arguments?.getString("bookingId"))
                            BookingFormScreen(
                                tripId = tripId, bookingId = bookingId,
                                repository = bookingRepository,
                                onBack = { navController.popBackStack() },
                                onSaved = { navController.popBackStack() }
                            )
                        }
                        composable(
                            route = TripDestinations.DayRoute,
                            arguments = listOf(navArgument("tripId") { type = NavType.StringType })
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            val savedDate by entry.savedStateHandle
                                .getStateFlow(SAVED_SCHEDULE_DATE, "").collectAsState()
                            TripDayScreen(
                                tripRepository = tripRepository,
                                itineraryRepository = itineraryRepository,
                                placeRepository = placeRepository,
                                tripId = tripId,
                                onBack = { navController.popBackStack() },
                                onAdd = { date ->
                                    navController.navigate(TripDestinations.newSchedule(tripId, date))
                                },
                                onEdit = { id ->
                                    navController.navigate(TripDestinations.editSchedule(tripId, id))
                                },
                                onPlaces = { navController.navigate(TripDestinations.places(tripId)) },
                                onMap = { date ->
                                    navController.navigate(TripDestinations.map(tripId, date))
                                },
                                onWallpaper = { date -> navController.navigate(TripDestinations.wallpaper(tripId, date)) },
                                savedScheduleDate = savedDate.takeIf(String::isNotBlank),
                                onSavedScheduleDateConsumed = { entry.savedStateHandle[SAVED_SCHEDULE_DATE] = "" }
                            )
                        }
                        composable(
                            route = TripDestinations.WallpaperRoute,
                            arguments = listOf(
                                navArgument("tripId") { type = NavType.StringType },
                                navArgument("date") {
                                    type = NavType.StringType
                                    nullable = true
                                    defaultValue = null
                                }
                            )
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            val savedDate by entry.savedStateHandle
                                .getStateFlow(SAVED_SCHEDULE_DATE, "").collectAsState()
                            TripWallpaperScreen(
                                tripId = tripId,
                                initialDate = entry.arguments?.getString("date"),
                                tripRepository = tripRepository,
                                itineraryRepository = itineraryRepository,
                                exporter = ViewModelProvider(entry)[WallpaperExportViewModel::class.java],
                                onBack = { navController.popBackStack() },
                                onAddSchedule = { date ->
                                    navController.navigate(TripDestinations.newSchedule(tripId, date))
                                },
                                savedScheduleDate = savedDate.takeIf(String::isNotBlank),
                                onSavedScheduleDateConsumed = { entry.savedStateHandle[SAVED_SCHEDULE_DATE] = "" }
                            )
                        }
                        composable(
                            route = TripDestinations.NewScheduleRoute,
                            arguments = listOf(
                                navArgument("tripId") { type = NavType.StringType },
                                navArgument("date") { type = NavType.StringType }
                            )
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            val date = requireNotNull(entry.arguments?.getString("date"))
                            val selectedPlace by entry.savedStateHandle
                                .getStateFlow(SELECTED_PLACE_ID, "").collectAsState()
                            ScheduleFormScreen(
                                tripRepository = tripRepository,
                                itineraryRepository = itineraryRepository,
                                placeRepository = placeRepository,
                                tripId = tripId,
                                itemId = null,
                                initialDate = date,
                                selectedPlaceId = selectedPlace,
                                onSelectedPlaceConsumed = { entry.savedStateHandle[SELECTED_PLACE_ID] = "" },
                                onBack = { navController.popBackStack() },
                                onSaved = navController::finishScheduleEdit,
                                onPickPlace = {
                                    navController.navigate(TripDestinations.pickPlace(tripId))
                                }
                            )
                        }
                        composable(
                            route = TripDestinations.EditScheduleRoute,
                            arguments = listOf(
                                navArgument("tripId") { type = NavType.StringType },
                                navArgument("itemId") { type = NavType.StringType }
                            )
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            val itemId = requireNotNull(entry.arguments?.getString("itemId"))
                            val selectedPlace by entry.savedStateHandle
                                .getStateFlow(SELECTED_PLACE_ID, "").collectAsState()
                            ScheduleFormScreen(
                                tripRepository = tripRepository,
                                itineraryRepository = itineraryRepository,
                                placeRepository = placeRepository,
                                tripId = tripId,
                                itemId = itemId,
                                initialDate = "",
                                selectedPlaceId = selectedPlace,
                                onSelectedPlaceConsumed = { entry.savedStateHandle[SELECTED_PLACE_ID] = "" },
                                onBack = { navController.popBackStack() },
                                onSaved = navController::finishScheduleEdit,
                                onPickPlace = {
                                    navController.navigate(TripDestinations.pickPlace(tripId))
                                }
                            )
                        }
                        composable(
                            route = TripDestinations.PlacesRoute,
                            arguments = listOf(navArgument("tripId") { type = NavType.StringType })
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            PlaceListScreen(
                                repository = placeRepository,
                                tripRepository = tripRepository,
                                tripId = tripId,
                                selectionMode = false,
                                onSelect = {},
                                onCreate = { navController.navigate(TripDestinations.newPlace(tripId)) },
                                onEdit = { id ->
                                    navController.navigate(TripDestinations.editPlace(tripId, id))
                                },
                                onBack = { navController.popBackStack() },
                                onMap = { navController.navigate(TripDestinations.map(tripId)) },
                                onExternalSearch = externalPlaceSearchAction(tripId),
                                onDetail = { id ->
                                    navController.navigate(TripDestinations.placeDetail(tripId, id))
                                }
                            )
                        }
                        composable(
                            route = TripDestinations.PickPlaceRoute,
                            arguments = listOf(navArgument("tripId") { type = NavType.StringType })
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            val newId by entry.savedStateHandle
                                .getStateFlow("newPlaceId", "").collectAsState()
                            val selectPlace: (String) -> Unit = { placeId ->
                                navController.previousBackStackEntry?.savedStateHandle
                                    ?.set(SELECTED_PLACE_ID, placeId)
                                navController.popBackStack()
                            }
                            PlaceListScreen(
                                repository = placeRepository,
                                tripRepository = tripRepository,
                                tripId = tripId,
                                selectionMode = true,
                                onSelect = selectPlace,
                                onCreate = { navController.navigate(TripDestinations.newPlace(tripId)) },
                                onEdit = { id ->
                                    navController.navigate(TripDestinations.editPlace(tripId, id))
                                },
                                onBack = { navController.popBackStack() },
                                newlyCreatedPlaceId = newId,
                                onMap = { navController.navigate(TripDestinations.map(tripId)) },
                                onExternalSearch = externalPlaceSearchAction(tripId),
                                onDetail = { id ->
                                    navController.navigate(TripDestinations.placeDetail(tripId, id))
                                }
                            )
                        }
                        composable(
                            route = TripDestinations.MapRoute,
                            arguments = listOf(
                                navArgument("tripId") { type = NavType.StringType },
                                navArgument("date") { type = NavType.StringType },
                                navArgument("focusId") { type = NavType.StringType }
                            )
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            TripMapScreen(
                                tripId = tripId,
                                initialDate = entry.arguments?.getString("date") ?: "all",
                                initialPlaceId = entry.arguments?.getString("focusId") ?: "all",
                                trips = tripRepository,
                                places = placeRepository,
                                itinerary = itineraryRepository,
                                onBack = { navController.popBackStack() },
                                onSearch = externalPlaceSearchAction(tripId),
                                onManagePlaces = { navController.navigate(TripDestinations.places(tripId)) },
                                onPlace = { id ->
                                    navController.navigate(TripDestinations.placeDetail(tripId, id))
                                },
                                onSchedule = { id ->
                                    navController.navigate(TripDestinations.editSchedule(tripId, id))
                                }
                            )
                        }
                        composable(
                            route = TripDestinations.ExternalPlaceSearchRoute,
                            arguments = listOf(navArgument("tripId") { type = NavType.StringType })
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            TripPlaceSearchScreen(
                                tripId = tripId,
                                repository = placeRepository,
                                searchService = photonPlaceSearch,
                                onBack = { navController.popBackStack() },
                                onCreatePlace = { navController.navigate(TripDestinations.newPlace(tripId)) },
                                onSaved = { id ->
                                    navController.previousBackStackEntry?.savedStateHandle
                                        ?.set("newPlaceId", id)
                                    navController.popBackStack()
                                }
                            )
                        }
                        composable(
                            route = TripDestinations.PlaceDetailRoute,
                            arguments = listOf(
                                navArgument("tripId") { type = NavType.StringType },
                                navArgument("placeId") { type = NavType.StringType }
                            )
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            val placeId = requireNotNull(entry.arguments?.getString("placeId"))
                            TripPlaceDetailScreen(
                                tripId = tripId,
                                placeId = placeId,
                                places = placeRepository,
                                itinerary = itineraryRepository,
                                onBack = { navController.popBackStack() },
                                onEdit = {
                                    navController.navigate(TripDestinations.editPlace(tripId, placeId))
                                },
                                onMap = {
                                    navController.navigate(TripDestinations.map(tripId, focusId = placeId))
                                },
                                onSchedule = { id ->
                                    navController.navigate(TripDestinations.editSchedule(tripId, id))
                                }
                            )
                        }
                        composable(
                            route = TripDestinations.NewPlaceRoute,
                            arguments = listOf(navArgument("tripId") { type = NavType.StringType })
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            PlaceFormScreen(
                                repository = placeRepository,
                                tripId = tripId,
                                placeId = null,
                                onBack = { navController.popBackStack() },
                                onSaved = { id ->
                                    navController.previousBackStackEntry?.savedStateHandle
                                        ?.set("newPlaceId", id)
                                    navController.popBackStack()
                                }
                            )
                        }
                        composable(
                            route = TripDestinations.EditPlaceRoute,
                            arguments = listOf(
                                navArgument("tripId") { type = NavType.StringType },
                                navArgument("placeId") { type = NavType.StringType }
                            )
                        ) { entry ->
                            val tripId = requireNotNull(entry.arguments?.getString("tripId"))
                            val placeId = requireNotNull(entry.arguments?.getString("placeId"))
                            PlaceFormScreen(
                                repository = placeRepository,
                                tripId = tripId,
                                placeId = placeId,
                                onBack = { navController.popBackStack() },
                                onSaved = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
