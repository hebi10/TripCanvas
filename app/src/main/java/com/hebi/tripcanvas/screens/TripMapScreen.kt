package com.hebi.tripcanvas.screens

import android.os.Bundle
import android.graphics.Color
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.Alignment
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.hebi.tripcanvas.data.ItineraryRepository
import com.hebi.tripcanvas.data.PlaceRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.ItineraryItemEntity
import com.hebi.tripcanvas.data.local.PlaceEntity
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripStatusTone
import java.time.LocalDate
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripStatusTag
import com.hebi.tripcanvas.designsystem.icons.TripIcons
import com.hebi.tripcanvas.designsystem.responsive.TripAdaptiveContainer
import com.hebi.tripcanvas.designsystem.responsive.TripWindowWidth
import com.hebi.tripcanvas.designsystem.responsive.classifyWindowWidth
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.ui.TripPageFrame
import com.hebi.tripcanvas.designsystem.components.TripViewSwitch
import com.hebi.tripcanvas.designsystem.components.rememberTripPlaceButtonAction
import androidx.compose.material3.TextButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.tile.TileOperation
import androidx.compose.runtime.rememberUpdatedState
import com.google.gson.JsonObject
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource

private data class PlacePin(val place: PlaceEntity, val label: String)

internal fun PlaceEntity.hasMapCoordinates(): Boolean = latitude != null && longitude != null

private enum class InitialMapRender { Loading, Delayed, Failed, Ready }

private const val PIN_SOURCE = "tripcanvas-place-source"
private const val PIN_CONFIRMED = "tripcanvas-place-confirmed"
private const val PIN_CANDIDATE = "tripcanvas-place-candidate"
private const val PIN_SAVED = "tripcanvas-place-saved"
private const val PIN_SELECTED = "tripcanvas-place-selected"
private val PIN_LAYERS = arrayOf(PIN_CONFIRMED, PIN_CANDIDATE, PIN_SAVED)

@Composable
fun TripMapScreen(
    tripId: String,
    initialDate: String,
    initialPlaceId: String,
    trips: TripRepository,
    places: PlaceRepository,
    itinerary: ItineraryRepository,
    onBack: () -> Unit,
    onSearch: (() -> Unit)?,
    onManagePlaces: () -> Unit,
    onPlace: (String) -> Unit,
    onSchedule: (String) -> Unit,
    onTimeline: (() -> Unit)? = null,
    onDateChanged: (String) -> Unit,
    onFocusChanged: ((String) -> Unit)? = null,
    embeddedPane: Boolean = false
) {
    val p = TripDesign.palette
    val placeManagement = rememberTripPlaceButtonAction(onManagePlaces)
    val trip by remember(trips, tripId) { trips.observeTrip(tripId) }
        .collectAsState(initial = null)
    val placesResult by remember(places, tripId) { places.observePlaces(tripId) }
        .collectAsState(initial = null)
    val schedulesResult by remember(itinerary, tripId) { itinerary.observeTrip(tripId) }
        .collectAsState(initial = null)
    val savedPlaces = placesResult.orEmpty()
    val schedules = schedulesResult.orEmpty()
    val current = trip
    val start = current?.let { LocalDate.parse(it.startDate) }
    val end = current?.let { LocalDate.parse(it.endDate) }
    val selectedDate = if (initialDate == "all" || start == null || end == null) {
        initialDate
    } else {
        runCatching { LocalDate.parse(initialDate) }.getOrDefault(start).coerceIn(start, end).toString()
    }
    LaunchedEffect(initialDate, selectedDate) {
        // A trip edit can invalidate the restored filter. Correct both map and timeline.
        if (selectedDate != initialDate) onDateChanged(selectedDate)
    }
    var localFocus by rememberSaveable(tripId) {
        mutableStateOf(initialPlaceId.takeUnless { it == "all" }.orEmpty())
    }
    val selectedId = if (onFocusChanged == null) localFocus else initialPlaceId
    fun focusPlace(id: String) {
        if (onFocusChanged == null) localFocus = id else onFocusChanged(id)
    }
    val dateItems = schedules.filter { selectedDate == "all" || it.date == selectedDate }
    val selectedPlaces = dateItems.mapNotNull { it.placeId }.toSet()
    val visiblePlaces = if (selectedDate == "all") savedPlaces
        else savedPlaces.filter { it.id in selectedPlaces }
    // Pin availability is independent of network or background tile rendering.
    val (located, unlocated) = visiblePlaces.partition(PlaceEntity::hasMapCoordinates)
    val pins = located.map { place ->
        val linked = dateItems.filter { it.placeId == place.id }
        val label = when {
            linked.any { it.confirmed } -> "확정"
            linked.isNotEmpty() -> "후보"
            else -> "저장"
        }
        PlacePin(place, label)
    }
    val focusedPlace = visiblePlaces.firstOrNull { it.id == selectedId }
    val selectionReady = current != null && placesResult != null && schedulesResult != null
    LaunchedEffect(visiblePlaces, selectedId, selectionReady) {
        if (selectionReady) {
            val retained = retainedMapPlaceSelection(selectedId, visiblePlaces.map { it.id })
            if (retained != selectedId) focusPlace(retained)
        }
    }

    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val compactMapHeight = (configuration.screenHeightDp * 0.62f).coerceIn(240f, 520f).dp
    val compactSelection = configuration.screenHeightDp < 560 || configuration.screenWidthDp < 360 ||
        density.fontScale >= 1.3f
    val pinPlacePanel = !compactSelection &&
        (embeddedPane || classifyWindowWidth(configuration.screenWidthDp) == TripWindowWidth.Compact)
    val selectedPlacePanel: @Composable () -> Unit = {
        focusedPlace?.let { place ->
            TripMapSelectedPlace(
                place = place,
                linked = dateItems.filter { it.placeId == place.id },
                onDetail = { onPlace(place.id) },
                onSchedule = onSchedule,
                onClose = { focusPlace("") },
                initiallyExpanded = !compactSelection,
                inContent = !pinPlacePanel
            )
        }
    }
    var availableHeight by remember(
        tripId, selectedDate, configuration.screenWidthDp, configuration.screenHeightDp,
        density.fontScale, pins.isNotEmpty(), focusedPlace?.id
    ) { mutableStateOf<Dp?>(null) }
    TripPageFrame(
        title = "여행 지도",
        onBack = if (embeddedPane) null else onBack,
        contentSpacing = TripSpacing.sm,
        tripName = current?.title,
        trailingActions = {
            if (onTimeline == null || embeddedPane) {
                TextButton(
                    onClick = placeManagement.onClick,
                    modifier = placeManagement.modifier.semantics { contentDescription = "저장 장소 관리" }
                ) { Text("저장 장소") }
            }
        },
        viewSwitcher = if (onTimeline == null || embeddedPane) null else {
            {
                TripViewSwitch(
                    firstLabel = "타임라인",
                    secondLabel = "지도",
                    secondSelected = true,
                    onFirst = onTimeline,
                    onSecond = {},
                    thirdLabel = "저장 장소",
                    onThird = placeManagement.onClick,
                    thirdModifier = placeManagement.modifier
                )
            }
        },
        bottomAction = if (pinPlacePanel && focusedPlace != null) {
            { selectedPlacePanel() }
        } else null
    ) {
        if (current == null || start == null || end == null || !selectionReady) {
            TripLoadingState("여행과 저장 장소를 불러오는 중")
        } else {
            val pivot = if (selectedDate == "all") {
                LocalDate.now(java.time.ZoneId.of(current.timeZoneId)).coerceIn(start, end)
            } else {
                LocalDate.parse(selectedDate)
            }
            var dateError by remember(selectedDate, start, end) { mutableStateOf<String?>(null) }
            fun selectDate(date: String) {
                dateError = null
                onDateChanged(date)
            }
            val dateRow = remember { BringIntoViewRequester() }
            Column(Modifier.fillMaxWidth().bringIntoViewRequester(dateRow)) {
                ScheduleDateChips(
                    dates = visibleScheduleDates(start, end, pivot),
                    selectedDate = selectedDate,
                    includeAll = true,
                    onSelect = ::selectDate
                )
            }
            if (scheduleUsesDatePicker(start, end)) {
                TripDateField(
                    label = "다른 날짜 선택", date = pivot.toString(), error = dateError,
                    onDateSelected = { date ->
                        if (LocalDate.parse(date) in start..end) selectDate(date)
                        else dateError = "여행 기간 ${tripDateRange(current.startDate, current.endDate)} " +
                            "안에서 날짜를 선택해 주세요."
                    }
                )
            }
            val scope = rememberCoroutineScope()
            val routePanel: @Composable () -> Unit = {
                TripRouteComparisonPanel(
                    selectedDate, schedules, savedPlaces,
                    onSelectDate = { scope.launch { dateRow.bringIntoView() } },
                    onTimeline = onTimeline.takeUnless { embeddedPane },
                    onPlace = onPlace
                )
            }
            val missingCard = remember { BringIntoViewRequester() }
            val missingFocus = remember { FocusRequester() }
            val firstMissingId = unlocated.firstOrNull()?.id
            val firstMissingModifier = Modifier.bringIntoViewRequester(missingCard).focusRequester(missingFocus)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
            ) {
                Text(
                    "장소 ${visiblePlaces.size} · 지도 핀 ${pins.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = p.textSecondary,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                if (firstMissingId != null) {
                    TextButton(
                        onClick = {
                            missingFocus.requestFocus()
                            scope.launch { missingCard.bringIntoView() }
                        },
                        modifier = Modifier.heightIn(min = TripSizes.minimumTouchTarget)
                            .semantics { onClick(label = "첫 위치 미지정 장소로 이동", action = null) }
                    ) {
                        Text("위치 미지정 ${unlocated.size}곳", color = p.primaryAction)
                    }
                }
            }
            TripAdaptiveContainer(
                modifier = Modifier.fillMaxWidth().onGloballyPositioned { coordinates ->
                    // Measure below the wrapped date chips once. Scrolling must not resize the map.
                    if (availableHeight == null && pins.isNotEmpty()) {
                        val visible = coordinates.boundsInWindow()
                        if (visible.height > 0f && visible.top <= coordinates.positionInWindow().y + 1f) {
                            availableHeight = with(density) { visible.height.toDp() }
                        }
                    }
                }
            ) { width ->
                val preferred = if (width == TripWindowWidth.Compact) compactMapHeight else 500.dp
                val mapHeight = (availableHeight ?: preferred).coerceIn(160.dp, preferred)
                if (embeddedPane || compactSelection || width == TripWindowWidth.Compact) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(TripSpacing.md)
                    ) {
                        TripMapPane(
                            pins = pins,
                            selectedId = selectedId,
                            mapHeight = mapHeight,
                            onPinClick = { focusPlace(it) }
                        )
                        if (!pinPlacePanel) selectedPlacePanel()
                        TripPrimaryButton(
                            label = if (onSearch != null) "외부 장소 검색" else "저장 장소 관리",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = onSearch ?: onManagePlaces
                        )
                        routePanel()
                        TripMapPlacesPane(
                            visiblePlaces = visiblePlaces,
                            firstMissingId = firstMissingId,
                            firstMissingModifier = firstMissingModifier,
                            dateItems = dateItems,
                            selectedId = selectedId,
                            onFocusPlace = { focusPlace(it) },
                            onPlace = onPlace,
                            onSchedule = onSchedule
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(TripSpacing.md)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(TripSpacing.md)
                        ) {
                            Column(
                                modifier = Modifier.weight(3f),
                                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
                            ) {
                                TripMapPane(
                                    pins = pins,
                                    selectedId = selectedId,
                                    mapHeight = mapHeight,
                                    onPinClick = { focusPlace(it) }
                                )
                            }
                            Column(
                                modifier = Modifier.weight(2f),
                                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
                            ) {
                                TripPrimaryButton(
                                    label = if (onSearch != null) "외부 장소 검색" else "저장 장소 관리",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = onSearch ?: onManagePlaces
                                )
                                if (!pinPlacePanel) selectedPlacePanel()
                                TripMapPlacesPane(
                                    visiblePlaces = visiblePlaces,
                                    firstMissingId = firstMissingId,
                                    firstMissingModifier = firstMissingModifier,
                                    dateItems = dateItems,
                                    selectedId = selectedId,
                                    onFocusPlace = { focusPlace(it) },
                                    onPlace = onPlace,
                                    onSchedule = onSchedule
                                )
                            }
                        }
                        routePanel()
                    }
                }
            }
        }
    }
}

@Composable
private fun TripMapPane(
    pins: List<PlacePin>,
    selectedId: String,
    mapHeight: Dp,
    onPinClick: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
        if (pins.isEmpty()) {
            TripEmptyState(
                title = "표시할 지도 핀이 없습니다",
                description = "좌표가 있는 장소를 추가하거나 날짜를 바꿔 주세요."
            )
        } else {
            TripMapCanvas(pins, selectedId, mapHeight, onSelected = onPinClick)
        }
    }
}

@Composable
private fun TripMapSelectedPlace(
    place: PlaceEntity,
    linked: List<ItineraryItemEntity>,
    onDetail: () -> Unit,
    onSchedule: (String) -> Unit,
    onClose: () -> Unit,
    initiallyExpanded: Boolean,
    inContent: Boolean
) {
    val p = TripDesign.palette
    var expanded by rememberSaveable(place.id, initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    var showSchedules by remember(place.id) { mutableStateOf(false) }
    val panelRequester = remember { BringIntoViewRequester() }
    LaunchedEffect(place.id, inContent, expanded) {
        if (inContent) {
            withFrameNanos { }
            panelRequester.bringIntoView()
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(panelRequester),
        color = p.surfaceSubtle,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 12.dp, bottomEnd = 12.dp)
    ) {
        Column(
            modifier = Modifier.padding(TripSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    if (expanded) {
                        Text(
                            if (linked.isEmpty()) "저장 장소"
                            else "${if (linked.any { it.confirmed }) "확정 일정" else "후보 일정"} · ${linked.size}개",
                            style = MaterialTheme.typography.labelMedium,
                            color = p.textSecondary
                        )
                    }
                    Text(
                        place.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = p.textPrimary,
                        maxLines = if (expanded) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { contentDescription = "지도 선택 · ${place.name}" }
                    )
                }
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        if (expanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                        contentDescription = if (expanded) "선택 장소 접기" else "선택 장소 펼치기",
                        tint = p.textPrimary
                    )
                }
                IconButton(onClick = onClose) {
                    Icon(TripIcons.Close, contentDescription = "선택 장소 닫기", tint = p.textPrimary)
                }
            }
            if (!expanded) return@Column
            if (place.address.isNotBlank()) {
                Text(
                    place.address,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val scheduleAction: @Composable (Modifier) -> Unit = { modifier ->
                Box(modifier) {
                    TripPrimaryButton(
                        label = if (linked.size == 1) "일정 편집" else "연결 일정 ${linked.size}개",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            if (linked.size == 1) onSchedule(linked.single().id) else showSchedules = true
                        }
                    )
                    DropdownMenu(expanded = showSchedules, onDismissRequest = { showSchedules = false }) {
                        linked.forEach { item ->
                            DropdownMenuItem(
                                text = { Text(item.title) },
                                onClick = {
                                    showSchedules = false
                                    onSchedule(item.id)
                                }
                            )
                        }
                    }
                }
            }
            val detailAction: @Composable (Modifier) -> Unit = { modifier ->
                TripSecondaryButton(
                    label = "장소 상세",
                    modifier = modifier.semantics { contentDescription = "선택 장소 상세" },
                    onClick = onDetail
                )
            }
            if (linked.isEmpty()) {
                detailAction(Modifier.fillMaxWidth())
            } else {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth < 280.dp || LocalDensity.current.fontScale >= 1.3f) {
                        Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
                            scheduleAction(Modifier.fillMaxWidth())
                            detailAction(Modifier.fillMaxWidth())
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                            scheduleAction(Modifier.weight(1f))
                            detailAction(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TripMapPlacesPane(
    visiblePlaces: List<PlaceEntity>,
    firstMissingId: String?,
    firstMissingModifier: Modifier,
    dateItems: List<ItineraryItemEntity>,
    selectedId: String,
    onFocusPlace: (String) -> Unit,
    onPlace: (String) -> Unit,
    onSchedule: (String) -> Unit
) {
    val p = TripDesign.palette
    var missingFocused by remember(firstMissingId) { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
    ) {
        TripSectionHeading(title = "장소 " + visiblePlaces.size + "개")
        if (visiblePlaces.isEmpty()) {
            TripEmptyState(
                "연결된 장소가 없습니다",
                "날짜를 변경하거나 장소를 새로 등록해 주세요."
            )
        }
        visiblePlaces.forEach { place ->
            val linked = dateItems.filter { it.placeId == place.id }
            val firstMissing = firstMissingId == place.id
            val highlighted = selectedId == place.id || (firstMissing && missingFocused)
            Surface(
                modifier = (if (firstMissing) firstMissingModifier else Modifier).fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = p.surface,
                border = BorderStroke(
                    if (highlighted) 2.dp else 1.dp,
                    if (highlighted) p.primaryAction else p.outline
                ),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp
            ) {
                Column(
                    modifier = Modifier.padding(TripSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    if (selectedId == place.id) {
                        TripStatusTag("선택한 장소", TripStatusTone.Accent)
                    }
                    Text(
                        place.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = p.textPrimary,
                        modifier = if (firstMissing) {
                            Modifier.onFocusChanged { missingFocused = it.isFocused }.focusable()
                        } else Modifier
                    )
                    Text(
                        place.address.ifBlank { "주소 미등록" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = p.textSecondary
                    )
                    if (!place.hasMapCoordinates()) {
                        Text(
                            "좌표 없음 · 지도 핀 제외",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.textSecondary
                        )
                    } else {
                        TripSecondaryButton(
                            label = if (selectedId == place.id) {
                                "지도 선택됨: " + place.name
                            } else {
                                "지도에서 선택: " + place.name
                            },
                            onClick = { onFocusPlace(place.id) }
                        )
                    }
                    if (linked.isNotEmpty()) {
                        Text(
                            linked.joinToString(" · ") {
                                if (it.confirmed) "확정" else "후보"
                            } + " · 일정 " + linked.size + "개",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.textSecondary
                        )
                    }
                    TripSecondaryButton(
                        label = "장소 상세",
                        onClick = { onPlace(place.id) }
                    )
                    linked.forEach { item ->
                        TripSecondaryButton(
                            label = "일정 편집: " + item.title,
                            onClick = { onSchedule(item.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TripMapCanvas(
    pins: List<PlacePin>,
    selectedId: String,
    mapHeight: Dp,
    onSelected: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember(context) {
        MapLibre.getInstance(context.applicationContext)
        MapView(context).apply { onCreate(null as Bundle?) }
    }
    var map by remember(mapView) { mutableStateOf<MapLibreMap?>(null) }
    var mapSize by remember(mapView) { mutableStateOf(IntSize.Zero) }
    var styleRequest by remember(mapView) { mutableIntStateOf(0) }
    var loadedStyleRequest by remember(mapView) { mutableIntStateOf(-1) }
    val density = LocalDensity.current
    val pinInsetPx = with(density) { 40.dp.roundToPx() }
    val controlInsetPx = with(density) { 64.dp.roundToPx() }
    val uriHandler = LocalUriHandler.current
    val p = TripDesign.palette
    var showMapInfo by rememberSaveable { mutableStateOf(false) }
    var initialRender by remember(mapView) { mutableStateOf(InitialMapRender.Loading) }
    var initialViewportConfigured by remember(mapView) { mutableStateOf(false) }
    var backgroundTileParsed by remember(mapView) { mutableStateOf(false) }
    val renderListener = remember(mapView) {
        MapView.OnDidFinishRenderingFrameListener { fully, _, _ ->
            if (fully && loadedStyleRequest == styleRequest &&
                initialViewportConfigured && backgroundTileParsed && initialRender != InitialMapRender.Ready) {
                initialRender = InitialMapRender.Ready
            }
        }
    }
    val failureListener = remember(mapView) {
        MapView.OnDidFailLoadingMapListener {
            if (initialRender != InitialMapRender.Ready) initialRender = InitialMapRender.Failed
        }
    }
    val tileListener = remember(mapView) {
        MapView.OnTileActionListener { operation, _, _, _, _, _, sourceId ->
            // The local GeoJSON pin source is not evidence of a loaded background.
            if (sourceId != PIN_SOURCE) {
                if (operation == TileOperation.EndParse) backgroundTileParsed = true
                if (operation == TileOperation.Error && initialRender == InitialMapRender.Loading) {
                    initialRender = InitialMapRender.Delayed
                }
            }
        }
    }
    LaunchedEffect(mapView, styleRequest) {
        delay(12_000)
        if (initialRender == InitialMapRender.Loading) initialRender = InitialMapRender.Delayed
    }
    // Reload the style on the existing renderer instead of replacing its
    // AndroidView and losing the measured viewport or camera lifecycle.
    LaunchedEffect(map, styleRequest) {
        val ready = map ?: return@LaunchedEffect
        val request = styleRequest
        ready.setStyle(Style.Builder().fromUri("https://tiles.openfreemap.org/styles/positron")) {
            if (styleRequest == request) loadedStyleRequest = request
        }
    }
    DisposableEffect(lifecycle, mapView) {
        var destroyed = false
        val observer = LifecycleEventObserver { _, event ->
            if (!destroyed) when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> {
                    destroyed = true
                    mapView.removeOnDidFinishRenderingFrameListener(renderListener)
                    mapView.removeOnDidFailLoadingMapListener(failureListener)
                    mapView.removeOnTileActionListener(tileListener)
                    mapView.onDestroy()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStart()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()
        onDispose {
            lifecycle.removeObserver(observer)
            if (!destroyed) {
                destroyed = true
                mapView.removeOnDidFinishRenderingFrameListener(renderListener)
                mapView.removeOnDidFailLoadingMapListener(failureListener)
                mapView.removeOnTileActionListener(tileListener)
                mapView.onPause()
                mapView.onStop()
                mapView.onDestroy()
            }
        }
    }
    Box(Modifier.fillMaxWidth()) {
        AndroidView(
            factory = {
                mapView.apply {
                    addOnDidFinishRenderingFrameListener(renderListener)
                    addOnDidFailLoadingMapListener(failureListener)
                    addOnTileActionListener(tileListener)
                    getMapAsync { ready -> map = ready }
                }
            },
            modifier = Modifier.fillMaxWidth().height(mapHeight).onSizeChanged { mapSize = it }
        )
        Row(
            modifier = Modifier.align(Alignment.TopEnd).padding(TripSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
        ) {
            Surface(shape = CircleShape, color = p.surface, border = BorderStroke(1.dp, p.outline)) {
                IconButton(onClick = { showMapInfo = true }) {
                    Icon(TripIcons.Info, contentDescription = "지도 정보", tint = p.textPrimary)
                }
            }
            Surface(shape = CircleShape, color = p.surface, border = BorderStroke(1.dp, p.outline)) {
                IconButton(
                    enabled = initialRender != InitialMapRender.Loading && map != null,
                    onClick = {
                        initialRender = InitialMapRender.Loading
                        initialViewportConfigured = false
                        backgroundTileParsed = false
                        loadedStyleRequest = -1
                        styleRequest++
                    }
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "지도 다시 불러오기")
                }
            }
        }
        Surface(
            modifier = Modifier.align(Alignment.BottomStart).padding(TripSpacing.xs)
                .semantics {
                    contentDescription = if (initialRender == InitialMapRender.Ready) {
                        "지도 렌더링 완료 · OpenFreeMap · OpenStreetMap"
                    } else {
                        "지도 출처 · OpenFreeMap · OpenStreetMap"
                    }
                },
            shape = MaterialTheme.shapes.small,
            color = p.surface,
            onClick = { showMapInfo = true }
        ) {
            Text(
                "© OpenMapTiles · © OpenStreetMap contributors",
                modifier = Modifier.padding(horizontal = TripSpacing.xs, vertical = TripSpacing.xxs),
                style = MaterialTheme.typography.labelSmall,
                color = p.textPrimary
            )
        }
    }
    val loadingMessage = when (initialRender) {
        InitialMapRender.Loading -> "지도를 불러오는 중입니다."
        InitialMapRender.Delayed -> "지도 로딩이 지연되고 있습니다. 연결을 확인하거나 장소 목록을 이용해 주세요."
        InitialMapRender.Failed -> "지도를 불러오지 못했습니다. 연결을 확인하거나 장소 목록을 이용해 주세요."
        InitialMapRender.Ready -> null
    }
    if (loadingMessage != null) {
        Text(
            loadingMessage,
            style = MaterialTheme.typography.bodySmall,
            color = if (initialRender == InitialMapRender.Failed) p.error else p.textSecondary
        )
    }
    if (showMapInfo) {
        AlertDialog(
            onDismissRequest = { showMapInfo = false },
            title = { Text("지도 정보") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                    Text("핀 구분: 확정 일정 · 후보 일정 · 저장 장소")
                    Text("지도 타일에는 인터넷 연결이 필요합니다. 위치가 없는 장소는 목록에서 확인하세요.")
                    Text("OpenFreeMap · © OpenMapTiles · © OpenStreetMap contributors")
                    TextButton(onClick = { uriHandler.openUri("https://www.openstreetmap.org/copyright") }) {
                        Text("OpenStreetMap 저작권 및 라이선스")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMapInfo = false }) { Text("닫기") }
            }
        )
    }
    val currentOnSelected by rememberUpdatedState(onSelected)
    val currentSelectedId by rememberUpdatedState(selectedId)
    DisposableEffect(map) {
        val ready = map
        if (ready == null) {
            onDispose { }
        } else {
            val listener = MapLibreMap.OnMapClickListener { coordinate ->
                val features = ready.queryRenderedFeatures(
                    ready.projection.toScreenLocation(coordinate),
                    *PIN_LAYERS
                )
                val placeId = features.firstOrNull()?.getStringProperty("placeId")
                when {
                    !placeId.isNullOrBlank() -> {
                        currentOnSelected(placeId)
                        true
                    }
                    currentSelectedId.isNotBlank() -> {
                        currentOnSelected("")
                        true
                    }
                    else -> false
                }
            }
            ready.addOnMapClickListener(listener)
            onDispose { ready.removeOnMapClickListener(listener) }
        }
    }
    LaunchedEffect(map, loadedStyleRequest, pins, selectedId, mapSize, pinInsetPx, controlInsetPx) {
        if (loadedStyleRequest != styleRequest || mapSize.width <= 0 || mapSize.height <= 0) {
            return@LaunchedEffect
        }
        val ready = map ?: return@LaunchedEffect
        val style = ready.style ?: return@LaunchedEffect
        if (initialRender != InitialMapRender.Ready) initialViewportConfigured = false
        val features = pins.map { item ->
            val attributes = JsonObject().apply {
                addProperty("placeId", item.place.id)
                addProperty("status", item.label)
            }
            Feature.fromGeometry(
                Point.fromLngLat(
                    requireNotNull(item.place.longitude),
                    requireNotNull(item.place.latitude)
                ),
                attributes
            )
        }.toTypedArray()
        val collection = FeatureCollection.fromFeatures(features)
        val source = style.getSource(PIN_SOURCE) as? GeoJsonSource
        if (source == null) {
            style.addSource(GeoJsonSource(PIN_SOURCE, collection))
        } else {
            source.setGeoJson(collection)
        }
        val selectedFilter = Expression.eq(
            Expression.get("placeId"),
            Expression.literal(selectedId)
        )
        val selectedLayer = style.getLayer(PIN_SELECTED) as? CircleLayer
        if (selectedLayer == null) {
            style.addLayer(
                CircleLayer(PIN_SELECTED, PIN_SOURCE)
                    .withFilter(selectedFilter)
                    .withProperties(
                        PropertyFactory.circleColor(Color.WHITE),
                        PropertyFactory.circleRadius(16f),
                        PropertyFactory.circleStrokeWidth(3f),
                        PropertyFactory.circleStrokeColor(Color.BLACK)
                    )
            )
        } else {
            selectedLayer.setFilter(selectedFilter)
        }
        listOf(
            Triple(PIN_CONFIRMED, "확정", Color.rgb(22, 22, 22)),
            Triple(PIN_CANDIDATE, "후보", Color.rgb(153, 107, 36)),
            Triple(PIN_SAVED, "저장", Color.rgb(84, 84, 84))
        ).forEach { (layerId, status, color) ->
            if (style.getLayer(layerId) == null) {
                style.addLayer(
                    CircleLayer(layerId, PIN_SOURCE)
                        .withFilter(
                            Expression.eq(
                                Expression.get("status"),
                                Expression.literal(status)
                            )
                        )
                        .withProperties(
                            PropertyFactory.circleColor(color),
                            PropertyFactory.circleRadius(11f),
                            PropertyFactory.circleStrokeWidth(2.5f),
                            PropertyFactory.circleStrokeColor(Color.WHITE)
                        )
                )
            }
        }
        val focusedPin = pins.firstOrNull { it.place.id == selectedId }
        val positions = pins.map { item ->
            LatLng(requireNotNull(item.place.latitude), requireNotNull(item.place.longitude))
        }.distinct()
        when {
            focusedPin != null -> ready.moveCamera(
                CameraUpdateFactory.newLatLngZoom(
                    LatLng(
                        requireNotNull(focusedPin.place.latitude),
                        requireNotNull(focusedPin.place.longitude)
                    ),
                    12.0
                )
            )
            positions.size == 1 -> ready.moveCamera(
                CameraUpdateFactory.newLatLngZoom(positions.single(), 12.0)
            )
            positions.size > 1 && mapSize.width > 0 && mapSize.height > 0 -> {
                val bounds = LatLngBounds.Builder().includes(positions).build()
                val padding = minOf(pinInsetPx, minOf(mapSize.width, mapSize.height) / 4)
                val verticalPadding = minOf(controlInsetPx, mapSize.height / 3)
                val camera = ready.getCameraForLatLngBounds(
                    bounds, intArrayOf(padding, verticalPadding, padding, verticalPadding)
                )
                if (camera != null && camera.target != null) {
                    ready.moveCamera(
                        CameraUpdateFactory.newLatLngZoom(
                            requireNotNull(camera.target), minOf(camera.zoom, 12.0)
                        )
                    )
                } else {
                    ready.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, padding))
                }
            }
        }
        initialViewportConfigured = positions.isNotEmpty() && mapSize.width > 0 && mapSize.height > 0
    }
}

internal fun retainedMapPlaceSelection(
    selectedId: String,
    visiblePlaceIds: Collection<String>
): String = selectedId.takeIf { it.isNotBlank() && it in visiblePlaceIds }.orEmpty()
