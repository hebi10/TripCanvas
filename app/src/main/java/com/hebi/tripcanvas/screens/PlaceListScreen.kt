package com.hebi.tripcanvas.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.hebi.tripcanvas.data.PlaceRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.PlaceEntity
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripStatusTag
import com.hebi.tripcanvas.designsystem.components.TripStatusTone
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.icons.TripIcons
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.ui.TripPageFrame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private sealed interface PlaceListState {
    data object Loading : PlaceListState
    data object Failed : PlaceListState
    data class Ready(val places: List<PlaceEntity>) : PlaceListState
}

@Composable
fun PlaceListScreen(
    repository: PlaceRepository,
    tripRepository: TripRepository,
    tripId: String,
    selectionMode: Boolean,
    onSelect: (String) -> Unit,
    onCreate: () -> Unit,
    onEdit: (String) -> Unit,
    onBack: () -> Unit,
    newlyCreatedPlaceId: String? = null,
    onMap: () -> Unit = {},
    onExternalSearch: (() -> Unit)? = null,
    onDetail: (String) -> Unit = {}
) {
    val p = TripDesign.palette
    val scope = rememberCoroutineScope()
    val trip by remember(tripRepository, tripId) {
        tripRepository.observeTrip(tripId)
    }.collectAsState(initial = null)
    var search by rememberSaveable(tripId, selectionMode) { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var deleting by remember { mutableStateOf(false) }
    var deleteFailed by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<PlaceEntity?>(null) }
    var linked by remember(deleteTarget?.id) { mutableStateOf<Int?>(null) }
    val flow = remember(repository, tripId, refresh) {
        repository.observePlaces(tripId)
            .map<List<PlaceEntity>, PlaceListState> { PlaceListState.Ready(it) }
            .catch { emit(PlaceListState.Failed) }
    }
    val state by flow.collectAsState(initial = PlaceListState.Loading)

    LaunchedEffect(newlyCreatedPlaceId) {
        if (selectionMode && !newlyCreatedPlaceId.isNullOrBlank()) onSelect(newlyCreatedPlaceId)
    }
    LaunchedEffect(deleteTarget?.id) {
        linked = null
        val target = deleteTarget
        if (target != null) {
            linked = try {
                repository.linkedCount(tripId, target.id)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                deleteFailed = true
                null
            }
        }
    }

    TripPageFrame(
        title = if (selectionMode) "일정 장소 선택" else "저장 장소",
        onBack = onBack,
        contentSpacing = TripSpacing.sm,
        bottomAction = {
            TripPrimaryButton(
                label = "새 장소 만들기",
                onClick = onCreate,
                enabled = !deleting,
                modifier = Modifier.fillMaxWidth()
            )
        }
    ) {
        TripSectionHeading(
            title = if (selectionMode) "장소 연결" else "여행 장소",
            supportingText = trip?.title
        )
        TripTextField(
            value = search,
            onValueChange = { search = it },
            label = "장소 검색",
            placeholder = "이름·주소·메모"
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
        ) {
            TripSecondaryButton(label = "지도에서 보기", onClick = onMap)
            onExternalSearch?.let { TripSecondaryButton(label = "외부 장소 검색", onClick = it) }
        }
        when (val result = state) {
            PlaceListState.Loading -> TripLoadingState("장소를 불러오는 중")
            PlaceListState.Failed -> TripErrorState(
                title = "장소 목록을 불러오지 못했습니다",
                description = "다시 시도해 주세요.",
                onRetry = { refresh++ }
            )
            is PlaceListState.Ready -> {
                val filtered = result.places.filter {
                    search.isBlank() ||
                        it.name.contains(search, ignoreCase = true) ||
                        it.address.contains(search, ignoreCase = true) ||
                        it.note.contains(search, ignoreCase = true)
                }
                if (filtered.isEmpty()) {
                    TripEmptyState(
                        title = if (search.isBlank()) "저장한 장소가 없습니다" else "검색 결과가 없습니다",
                        description = if (search.isBlank()) "이름만 입력해도 일정에 연결할 수 있어요."
                            else "다른 이름이나 주소로 검색해 보세요."
                    )
                    if (search.isNotBlank()) {
                        TripSecondaryButton(label = "검색 지우기", onClick = { search = "" })
                    }
                }
                filtered.forEach { place ->
                    SavedPlaceRow(
                        place = place,
                        selectionMode = selectionMode,
                        enabled = !deleting,
                        onSelect = { onSelect(place.id) },
                        onDetail = { onDetail(place.id) },
                        onEdit = { onEdit(place.id) },
                        onDelete = {
                            deleteFailed = false
                            deleteTarget = place
                        }
                    )
                }
            }
        }
    }
    deleteTarget?.let { target ->
        TripConfirmDialog(
            title = "장소 삭제",
            message = if (deleteFailed) {
                "연결 정보를 확인하거나 장소를 삭제하지 못했습니다. 취소 후 다시 시도해 주세요."
            } else if (linked == null) {
                "연결된 일정을 확인하는 중입니다."
            } else {
                target.name + " 장소를 삭제하시겠습니까? " +
                    "연결된 일정 " + linked + "개는 유지되고 장소 연결만 해제됩니다."
            },
            confirmLabel = if (deleting) "삭제 중" else "장소 삭제",
            destructive = true,
            onDismiss = {
                if (!deleting) {
                    deleteTarget = null
                    deleteFailed = false
                }
            },
            onConfirm = {
                if (!deleting && linked != null) {
                    deleting = true
                    scope.launch {
                        try {
                            repository.delete(tripId, target.id)
                            deleteTarget = null
                            deleteFailed = false
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            deleteFailed = true
                        } finally {
                            deleting = false
                        }
                    }
                }
            }
        )
    }
}

@Composable
private fun SavedPlaceRow(
    place: PlaceEntity,
    selectionMode: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onDetail: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val p = TripDesign.palette
    var expanded by remember(place.id) { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = p.surfaceSubtle
    ) {
        Column(
            modifier = Modifier.padding(start = TripSpacing.md, end = TripSpacing.xs, bottom = TripSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val detailsAction = if (selectionMode) Modifier else Modifier
                    .clickable(enabled = enabled, role = Role.Button, onClick = onDetail)
                    .semantics { contentDescription = "상세: ${place.name}" }
                Box(
                    Modifier.weight(1f).heightIn(min = TripSizes.minimumTouchTarget).then(detailsAction),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        place.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = p.textPrimary
                    )
                }
                Box {
                    IconButton(
                        onClick = { expanded = true },
                        enabled = enabled
                    ) {
                        Icon(TripIcons.MoreVert, contentDescription = "${place.name} 장소 메뉴", tint = p.textPrimary)
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        if (selectionMode) {
                            DropdownMenuItem(
                                text = { Text("상세") },
                                onClick = { expanded = false; onDetail() },
                                modifier = Modifier.semantics { contentDescription = "상세: ${place.name}" }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("편집") },
                            onClick = { expanded = false; onEdit() },
                            modifier = Modifier.semantics { contentDescription = "편집: ${place.name}" }
                        )
                        DropdownMenuItem(
                            text = { Text("삭제", color = p.error) },
                            onClick = { expanded = false; onDelete() },
                            modifier = Modifier.semantics { contentDescription = "삭제: ${place.name}" }
                        )
                    }
                }
            }
            if (place.address.isNotBlank()) {
                Text(
                    place.address,
                    style = MaterialTheme.typography.bodyMedium,
                    color = p.textSecondary
                )
            }
            if (place.note.isNotBlank()) {
                Text(
                    place.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TripStatusTag(
                label = if (place.hasMapCoordinates()) "좌표 등록됨" else "좌표 없음",
                tone = if (place.hasMapCoordinates()) TripStatusTone.Accent else TripStatusTone.Neutral
            )
            if (selectionMode) {
                TripPrimaryButton(
                    label = "선택",
                    onClick = onSelect,
                    modifier = Modifier.fillMaxWidth().padding(top = TripSpacing.xxs, end = TripSpacing.xs)
                        .semantics { contentDescription = "선택: ${place.name}" },
                    enabled = enabled
                )
            }
        }
    }
}
