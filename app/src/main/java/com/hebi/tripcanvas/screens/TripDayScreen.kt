package com.hebi.tripcanvas.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import com.hebi.tripcanvas.designsystem.components.TripViewSwitch
import com.hebi.tripcanvas.designsystem.components.rememberTripPlaceButtonAction
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.hebi.tripcanvas.data.ItineraryRepository
import com.hebi.tripcanvas.data.PlaceRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.ItineraryItemEntity
import com.hebi.tripcanvas.data.local.TripEntity
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripStatusTag
import com.hebi.tripcanvas.designsystem.components.TripStatusTone
import com.hebi.tripcanvas.designsystem.icons.TripIcons
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.scheduleOverlaps
import com.hebi.tripcanvas.ui.TripPageFrame
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private sealed interface DayState {
    data object Loading : DayState
    data object Failed : DayState
    data class Ready(val items: List<ItineraryItemEntity>) : DayState
}

private sealed interface DayTripState {
    data object Loading : DayTripState
    data object Failed : DayTripState
    data class Ready(val trip: TripEntity?) : DayTripState
}

@Composable
fun TripDayScreen(
    tripRepository: TripRepository,
    itineraryRepository: ItineraryRepository,
    placeRepository: PlaceRepository,
    tripId: String,
    onBack: () -> Unit,
    onAdd: (String) -> Unit,
    onEdit: (String) -> Unit,
    onPlaces: () -> Unit,
    onMap: (String) -> Unit = {},
    onWallpaper: ((String) -> Unit)? = null,
    savedScheduleDate: String? = null,
    onSavedScheduleDateConsumed: () -> Unit = {},
    activeDate: String,
    onDateChanged: (String) -> Unit,
    focusedPlace: String,
    onMapPlace: (String) -> Unit,
    embeddedPane: Boolean = false
) {
    val p = TripDesign.palette
    val scope = rememberCoroutineScope()
    val placeManagement = rememberTripPlaceButtonAction(onPlaces)
    val selectedDate = activeDate
    var refresh by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var failedAction by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<ItineraryItemEntity?>(null) }

    var tripRefresh by remember { mutableIntStateOf(0) }
    val tripFlow = remember(tripRepository, tripId, tripRefresh) {
        tripRepository.observeTrip(tripId)
            .map<TripEntity?, DayTripState> { DayTripState.Ready(it) }
            .catch { emit(DayTripState.Failed) }
    }
    val tripState by tripFlow.collectAsState(initial = DayTripState.Loading)
    val trip = (tripState as? DayTripState.Ready)?.trip
    val clock = LocalTripClock.current
    LaunchedEffect(trip?.startDate, trip?.endDate, trip?.timeZoneId, savedScheduleDate, clock) {
        val current = trip ?: return@LaunchedEffect
        val start = LocalDate.parse(current.startDate)
        val end = LocalDate.parse(current.endDate)
        if (savedScheduleDate != null) {
            val savedDate = runCatching { LocalDate.parse(savedScheduleDate) }.getOrNull()
            onSavedScheduleDateConsumed()
            if (savedDate != null && savedDate in start..end) {
                onDateChanged(savedScheduleDate)
                return@LaunchedEffect
            }
        }
        val oldDate = runCatching { LocalDate.parse(selectedDate) }.getOrNull()
        if (oldDate == null || oldDate.isBefore(start) || oldDate.isAfter(end)) {
            val today = clock.instant().atZone(ZoneId.of(current.timeZoneId)).toLocalDate()
            onDateChanged(today.coerceIn(start, end).toString())
        }
    }
    val itemsFlow = remember(itineraryRepository, tripId, selectedDate, refresh) {
        itineraryRepository.observeDay(tripId, selectedDate)
            .map<List<ItineraryItemEntity>, DayState> { DayState.Ready(it) }
            .catch { emit(DayState.Failed) }
    }
    // Do not allow yesterday's rows to be edited under a newly selected date.
    val state by key(selectedDate, refresh) { itemsFlow.collectAsState(initial = DayState.Loading) }
    val places by remember(placeRepository, tripId) {
        placeRepository.observePlaces(tripId)
    }.collectAsState(initial = emptyList())
    val placeNames = places.associate { it.id to it.name }

    // Restoring a long day into the short loading state would clamp its saved offset to zero.
    val dayScroll = key(tripId, selectedDate) { rememberScrollState() }
    TripPageFrame(
        title = "여행 일정",
        tripName = trip?.title,
        contentScrollState = if (trip != null && state is DayState.Ready) dayScroll else rememberScrollState(),
        onBack = if (embeddedPane) null else onBack,
        viewSwitcher = if (embeddedPane) null else {
            {
                TripViewSwitch(
                    firstLabel = "타임라인",
                    secondLabel = "지도",
                    secondSelected = false,
                    onFirst = {},
                    onSecond = { if (selectedDate.isNotEmpty() && !busy) onMap(selectedDate) },
                    thirdLabel = "저장 장소",
                    onThird = placeManagement.onClick,
                    thirdEnabled = !busy,
                    thirdModifier = placeManagement.modifier
                )
            }
        },
        trailingActions = {
            if (embeddedPane) {
                TextButton(
                    onClick = placeManagement.onClick, enabled = !busy,
                    modifier = placeManagement.modifier.semantics { contentDescription = "저장 장소 관리" }
                ) { Text("저장 장소") }
            }
            if (onWallpaper != null && trip != null && selectedDate.isNotBlank()) {
                var showMenu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(TripIcons.MoreVert, contentDescription = "일정 더보기")
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("배경화면 만들기") },
                            onClick = {
                                showMenu = false
                                onWallpaper(selectedDate)
                            }
                        )
                    }
                }
            }
        },
        contentSpacing = TripSpacing.sm,
        bottomAction = {
            if (trip != null) TripPrimaryButton(
                label = "+ 일정 추가",
                modifier = Modifier.align(Alignment.End),
                shape = CircleShape,
                onClick = { onAdd(selectedDate) },
                enabled = selectedDate.isNotBlank() && !busy
            )
        }
    ) {
        if (tripState == DayTripState.Loading) {
            TripLoadingState("여행 정보를 불러오는 중")
        } else if (tripState == DayTripState.Failed) {
            TripErrorState(
                title = "여행 정보를 읽지 못했습니다",
                description = "기기 저장소를 확인하고 다시 시도해 주세요.",
                onRetry = { tripRefresh++ }
            )
        } else if (trip == null) {
            TripEmptyState(
                title = "여행을 찾을 수 없습니다",
                description = "삭제되었거나 존재하지 않는 여행입니다."
            )
        } else {
            val current = requireNotNull(trip)
            val start = LocalDate.parse(current.startDate)
            val end = LocalDate.parse(current.endDate)
            val selected = runCatching { LocalDate.parse(selectedDate) }.getOrNull()
            if (selected != null) {
                ScheduleDateChips(
                    dates = visibleScheduleDates(start, end, selected),
                    selectedDate = selectedDate,
                    enabled = !busy,
                    onSelect = onDateChanged
                )
                if (scheduleUsesDatePicker(start, end)) TripDateField(
                    label = "다른 날짜 선택",
                    date = selectedDate,
                    error = null,
                    enabled = !busy,
                    onDateSelected = { chosen ->
                        val date = LocalDate.parse(chosen)
                        if (!date.isBefore(start) && !date.isAfter(end)) {
                            onDateChanged(chosen)
                        } else {
                            failedAction = true
                        }
                    }
                )
                Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
                    Text(
                        text = "${selected.monthValue}월 ${selected.dayOfMonth}일 · " +
                            selected.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.KOREAN),
                        style = MaterialTheme.typography.titleLarge,
                        color = p.textPrimary
                    )
                    Text(
                        text = tripZoneLabel(current.timeZoneId, selectedDate),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textSecondary
                    )
                }
            }
            if (failedAction) {
                TripErrorState(
                    title = "일정 작업을 처리하지 못했습니다",
                    description = "여행 날짜 범위를 확인하거나 다시 시도해 주세요.",
                    onRetry = { failedAction = false }
                )
            }
            when (val result = state) {
                DayState.Loading -> TripLoadingState("선택 날짜의 일정을 불러오는 중")
                DayState.Failed -> TripErrorState(
                    title = "일정을 불러오지 못했습니다",
                    description = "다시 시도해 주세요.",
                    onRetry = { refresh++ }
                )
                is DayState.Ready -> {
                    val timed = result.items.filter { it.startTime != null }
                    val untimed = result.items.filter { it.startTime == null }
                    if (result.items.isEmpty()) {
                        TripEmptyState(
                            title = "이 날짜에는 일정이 없습니다",
                            description = "일정을 추가하거나 다른 날짜를 선택해 주세요.",
                            actionLabel = null
                        )
                    } else {
                        if (timed.isNotEmpty()) {
                            TripSectionHeading(title = "시간 지정 일정")
                        }
                        Column(Modifier.fillMaxWidth()) {
                            timed.forEachIndexed { index, item ->
                                ScheduleTimelineRow(
                                    isFirst = index == 0,
                                    isLast = index == timed.lastIndex,
                                    item = item,
                                    placeName = item.placeId?.let(placeNames::get),
                                    focused = focusedPlace.isNotBlank() && focusedPlace == item.placeId,
                                    onMapPlace = onMapPlace,
                                    disabled = busy,
                                    canMoveUp = index > 0,
                                    canMoveDown = index < timed.lastIndex,
                                    hasConflict = result.items.any { other ->
                                        other.id != item.id && scheduleOverlaps(
                                            item.startTime, item.endTime,
                                            other.startTime, other.endTime
                                        )
                                    },
                                    onEdit = { onEdit(item.id) },
                                    onDuplicate = {
                                        if (!busy) {
                                            busy = true
                                            scope.launch {
                                                try {
                                                    itineraryRepository.duplicate(tripId, item.id)
                                                } catch (error: CancellationException) {
                                                    throw error
                                                } catch (error: Exception) {
                                                    failedAction = true
                                                } finally {
                                                    busy = false
                                                }
                                            }
                                        }
                                    },
                                    onDelete = { deleteTarget = item },
                                    onMove = { offset ->
                                        if (!busy && offset != 0) {
                                            busy = true
                                            scope.launch {
                                                try {
                                                    itineraryRepository.moveWithinDay(
                                                        tripId, selectedDate, item.id, offset
                                                    )
                                                } catch (error: CancellationException) {
                                                    throw error
                                                } catch (error: Exception) {
                                                    failedAction = true
                                                } finally {
                                                    busy = false
                                                }
                                            }
                                        }
                                    }
                                )
                            }
                        }
                        if (untimed.isNotEmpty()) {
                            TripSectionHeading(title = "시간 미정")
                        }
                        untimed.forEachIndexed { index, item ->
                            ScheduleRow(
                                item = item,
                                placeName = item.placeId?.let(placeNames::get),
                                focused = focusedPlace.isNotBlank() && focusedPlace == item.placeId,
                                onMapPlace = onMapPlace,
                                disabled = busy,
                                canMoveUp = index > 0,
                                canMoveDown = index < untimed.lastIndex,
                                hasConflict = result.items.any { other ->
                                    other.id != item.id && scheduleOverlaps(
                                        item.startTime, item.endTime,
                                        other.startTime, other.endTime
                                    )
                                },
                                onEdit = { onEdit(item.id) },
                                onDuplicate = {
                                    if (!busy) {
                                        busy = true
                                        scope.launch {
                                            try {
                                                itineraryRepository.duplicate(tripId, item.id)
                                            } catch (error: CancellationException) {
                                                throw error
                                            } catch (error: Exception) {
                                                failedAction = true
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    }
                                },
                                onDelete = { deleteTarget = item },
                                onMove = { offset ->
                                    if (!busy && offset != 0) {
                                        busy = true
                                        scope.launch {
                                            try {
                                                itineraryRepository.moveWithinDay(
                                                    tripId, selectedDate, item.id, offset
                                                )
                                            } catch (error: CancellationException) {
                                                throw error
                                            } catch (error: Exception) {
                                                failedAction = true
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
    deleteTarget?.let { target ->
        TripConfirmDialog(
            title = "일정 삭제",
            message = target.title + " 일정을 영구 삭제하시겠습니까?",
            confirmLabel = "일정 삭제",
            destructive = true,
            onDismiss = { if (!busy) deleteTarget = null },
            onConfirm = {
                if (!busy) {
                    busy = true
                    scope.launch {
                        try {
                            itineraryRepository.delete(tripId, target.id)
                            deleteTarget = null
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            failedAction = true
                        } finally {
                            busy = false
                        }
                    }
                }
            }
        )
    }
}


@Composable
private fun ScheduleTimelineRow(
    isFirst: Boolean,
    isLast: Boolean,
    item: ItineraryItemEntity,
    placeName: String?,
    focused: Boolean,
    onMapPlace: (String) -> Unit,
    disabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    hasConflict: Boolean,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onMove: (Int) -> Unit
) {
    val p = TripDesign.palette
    val inlineTime = LocalDensity.current.fontScale >= 1.25f ||
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 360
    if (inlineTime) {
        ScheduleRow(
            item, placeName, focused, onMapPlace, disabled, canMoveUp, canMoveDown, hasConflict,
            onEdit, onDuplicate, onDelete, onMove
        )
        if (!isLast) Spacer(Modifier.size(TripSpacing.sm))
        return
    }
    val dot = when {
        hasConflict -> p.warning
        item.confirmed -> p.textPrimary
        else -> p.textSecondary
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val axisX = 6.dp.toPx()
                val dotY = 22.dp.toPx()
                val lineWidth = 1.dp.toPx()
                if (!isFirst) {
                    drawLine(p.outline, Offset(axisX, 0f), Offset(axisX, dotY), lineWidth)
                }
                if (!isLast) {
                    drawLine(p.outline, Offset(axisX, dotY), Offset(axisX, size.height), lineWidth)
                }
                drawCircle(p.background, radius = 6.dp.toPx(), center = Offset(axisX, dotY))
                drawCircle(dot, radius = 3.5.dp.toPx(), center = Offset(axisX, dotY))
            }
            .padding(bottom = if (isLast) 0.dp else TripSpacing.sm),
        verticalAlignment = Alignment.Top
    ) {
        Spacer(Modifier.width(18.dp))
        Column(
            modifier = Modifier.width(50.dp).padding(top = TripSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
        ) {
            Text(
                text = requireNotNull(item.startTime),
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "'tnum' 1"),
                color = p.textPrimary
            )
            item.endTime?.let { end ->
                Text(
                    text = end,
                    style = MaterialTheme.typography.labelSmall,
                    color = p.textSecondary
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        ScheduleRow(
            item = item,
            placeName = placeName,
            focused = focused,
            onMapPlace = onMapPlace,
            disabled = disabled,
            canMoveUp = canMoveUp,
            canMoveDown = canMoveDown,
            hasConflict = hasConflict,
            onEdit = onEdit,
            onDuplicate = onDuplicate,
            onDelete = onDelete,
            onMove = onMove,
            modifier = Modifier.weight(1f),
            showTimeInCard = false
        )
    }
}

@Composable
private fun ScheduleRow(
    item: ItineraryItemEntity,
    placeName: String?,
    focused: Boolean,
    onMapPlace: (String) -> Unit,
    disabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    hasConflict: Boolean,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onMove: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showTimeInCard: Boolean = true
) {
    val p = TripDesign.palette
    var dragY by remember(item.id) { mutableFloatStateOf(0f) }
    var heightPx by remember(item.id) { mutableIntStateOf(1) }
    var showMenu by remember(item.id) { mutableStateOf(false) }
    val dragHandle = Modifier
        .width(TripSizes.minimumTouchTarget)
        .heightIn(min = TripSizes.minimumTouchTarget)
        .semantics { contentDescription = "${item.title} 순서 이동 핸들" }
        .pointerInput(item.id, disabled) {
            if (!disabled) {
                detectDragGesturesAfterLongPress(
                    onDrag = { change, amount ->
                        change.consume()
                        dragY += amount.y
                    },
                    onDragCancel = { dragY = 0f },
                    onDragEnd = {
                        val steps = (dragY / heightPx.coerceAtLeast(1)).roundToInt()
                        dragY = 0f
                        if (steps != 0) onMove(steps)
                    }
                )
            }
        }
    val controls: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = dragHandle, contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Default.Menu,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = p.textSecondary
                )
            }
            Box {
                IconButton(
                    onClick = { showMenu = true },
                    enabled = !disabled,
                    modifier = Modifier
                        .size(TripSizes.minimumTouchTarget)
                        .semantics { contentDescription = "${item.title} 일정 메뉴" }
                ) {
                    Icon(imageVector = TripIcons.MoreVert, contentDescription = null, tint = p.textPrimary)
                }
                DropdownMenu(
                    expanded = showMenu && !disabled,
                    onDismissRequest = { showMenu = false },
                    containerColor = p.surface,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    border = BorderStroke(1.dp, p.outline)
                ) {
                    DropdownMenuItem(
                        text = { Text("수정") },
                        onClick = { showMenu = false; onEdit() }
                    )
                    if (placeName != null) {
                        item.placeId?.let { id ->
                            DropdownMenuItem(
                                text = { Text("지도에서 보기") },
                                onClick = { showMenu = false; onMapPlace(id) }
                            )
                        }
                    }
                    DropdownMenuItem(
                        text = { Text("복제") },
                        onClick = { showMenu = false; onDuplicate() }
                    )
                    DropdownMenuItem(
                        text = { Text("위로") },
                        enabled = canMoveUp,
                        onClick = { showMenu = false; onMove(-1) }
                    )
                    DropdownMenuItem(
                        text = { Text("아래로") },
                        enabled = canMoveDown,
                        onClick = { showMenu = false; onMove(1) }
                    )
                    DropdownMenuItem(
                        text = { Text("삭제", color = p.error) },
                        onClick = { showMenu = false; onDelete() }
                    )
                }
            }
        }
    }
    Surface(
        modifier = modifier.fillMaxWidth()
            .onSizeChanged { heightPx = it.height }
            .offset { IntOffset(0, dragY.roundToInt()) }
            .zIndex(if (dragY == 0f) 0f else 1f),
        shape = MaterialTheme.shapes.medium,
        color = p.surfaceSubtle,
        border = if (focused) BorderStroke(1.dp, p.primaryAction) else null
    ) {
        BoxWithConstraints(
            modifier = Modifier.padding(start = TripSpacing.md, end = TripSpacing.xs, top = TripSpacing.xs, bottom = TripSpacing.xs)
        ) {
            val stackControls = maxWidth < 200.dp || LocalDensity.current.fontScale >= 1.3f
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f).padding(vertical = TripSpacing.xxs),
                        verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
                    ) {
                        if (showTimeInCard) {
                            Text(
                                listOfNotNull(item.startTime, item.endTime).joinToString(" – ").ifBlank { "시간 미정" },
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "'tnum' 1"),
                                color = p.textPrimary
                            )
                        }
                        if (focused || hasConflict || item.important || item.confirmed) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xxs),
                                verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
                            ) {
                                if (hasConflict) TripStatusTag("시간 겹침", TripStatusTone.Warning)
                                if (item.important) TripStatusTag("중요", TripStatusTone.Accent)
                                if (item.confirmed) TripStatusTag("확정")
                                if (focused) TripStatusTag("지도에서 선택", TripStatusTone.Accent)
                            }
                        }
                        Text(
                            item.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = p.textPrimary
                        )
                        val details = listOfNotNull(placeName, item.note.takeIf { it.isNotBlank() })
                        if (details.isNotEmpty()) {
                            Text(
                                details.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.textSecondary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (!stackControls) controls()
                }
                if (stackControls) {
                    Box(Modifier.align(Alignment.End)) { controls() }
                }
            }
        }
    }
}

internal fun visibleScheduleDates(
    start: LocalDate,
    end: LocalDate,
    selected: LocalDate
): List<LocalDate> {
    if (start.isAfter(end) || selected.isBefore(start) || selected.isAfter(end)) {
        return emptyList()
    }
    if (!scheduleUsesDatePicker(start, end)) {
        return (0L..(end.toEpochDay() - start.toEpochDay()))
            .map(start::plusDays)
    }
    return (-2L..2L)
        .map { selected.plusDays(it) }
        .filter { !it.isBefore(start) && !it.isAfter(end) }
}

internal fun scheduleUsesDatePicker(start: LocalDate, end: LocalDate): Boolean =
    !start.isAfter(end) && start.plusDays(4).isBefore(end)
