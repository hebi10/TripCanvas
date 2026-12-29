package com.hebi.tripcanvas.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import com.hebi.tripcanvas.data.TripCurrencyConflictException
import com.hebi.tripcanvas.data.TripPeriodConflictException
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.TripEntity
import com.hebi.tripcanvas.designsystem.components.TripChoiceChip
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripOptionalFields
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.TripField
import com.hebi.tripcanvas.domain.TripInput
import com.hebi.tripcanvas.domain.defaultTripInput
import com.hebi.tripcanvas.domain.localDay
import com.hebi.tripcanvas.domain.toInput
import com.hebi.tripcanvas.domain.validateTrip
import com.hebi.tripcanvas.ui.TripPageFrame
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val TripInputSaver = listSaver<TripInput, String>(
    save = {
        listOf(it.title, it.startDate, it.endDate, it.country, it.city,
            it.timeZoneId, it.currencyCode, it.purpose, it.note)
    },
    restore = {
        TripInput(
            title = it[0], startDate = it[1], endDate = it[2], country = it[3],
            city = it[4], timeZoneId = it[5], currencyCode = it[6],
            purpose = it[7], note = it[8]
        )
    }
)

internal fun retainTripFormErrors(
    previous: TripInput,
    next: TripInput,
    errors: Map<TripField, String>
): Map<TripField, String> = errors.filterKeys { field ->
    when (field) {
        TripField.Title -> previous.title == next.title
        TripField.StartDate, TripField.EndDate ->
            previous.startDate == next.startDate && previous.endDate == next.endDate
        TripField.Country -> previous.country == next.country
        TripField.City -> previous.city == next.city
        TripField.TimeZone -> previous.timeZoneId == next.timeZoneId
        TripField.Currency -> previous.currencyCode == next.currencyCode
        TripField.Purpose -> previous.purpose == next.purpose
        TripField.Note -> previous.note == next.note
    }
}

private sealed interface TripFormState {
    data object Loading : TripFormState
    data object Failed : TripFormState
    data class Ready(val trip: TripEntity?) : TripFormState
}

@Composable
fun TripFormScreen(
    repository: TripRepository,
    tripId: String?,
    onBack: () -> Unit,
    onSaved: (String) -> Unit
) {
    val defaults = remember(tripId) { defaultTripInput() }
    var input by rememberSaveable(tripId, stateSaver = TripInputSaver) { mutableStateOf(defaults) }
    var hydrated by rememberSaveable(tripId) { mutableStateOf(tripId == null) }
    var errors by remember { mutableStateOf<Map<TripField, String>>(emptyMap()) }
    var saveFailed by remember { mutableStateOf(false) }
    var periodWarning by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var showDiscard by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val flow = remember(repository, tripId, retry) {
        if (tripId == null) {
            flowOf<TripFormState>(TripFormState.Ready(null))
        } else {
            repository.observeTrip(tripId)
                .map<TripEntity?, TripFormState> { TripFormState.Ready(it) }
                .catch { emit(TripFormState.Failed) }
        }
    }
    val state by flow.collectAsState(initial = TripFormState.Loading)
    val currentTrip = (state as? TripFormState.Ready)?.trip

    LaunchedEffect(tripId, currentTrip?.id) {
        if (tripId != null && currentTrip != null && !hydrated) {
            input = currentTrip.toInput()
            hydrated = true
        }
    }
    val dirty = hydrated && (
        if (tripId == null) input != defaults
        else currentTrip != null && input != currentTrip.toInput()
    )
    val requestBack = {
        if (!saving) {
            if (dirty) showDiscard = true else onBack()
        }
    }
    BackHandler(enabled = dirty || saving) { requestBack() }

    val scroll = rememberScrollState()
    TripPageFrame(
        title = if (tripId == null) "새 여행" else "여행 정보 수정",
        contentScrollState = scroll,
        onBack = requestBack
    ) {
        when {
            state == TripFormState.Loading || (tripId != null && !hydrated && currentTrip != null) ->
                TripLoadingState("여행 정보를 불러오는 중")
            state == TripFormState.Failed -> TripErrorState(
                title = "여행 정보를 읽지 못했습니다",
                description = "다시 시도해 주세요.",
                onRetry = { retry++ }
            )
            tripId != null && currentTrip == null -> TripErrorState(
                title = "여행을 찾을 수 없습니다",
                description = "다른 기기 또는 화면에서 삭제된 여행일 수 있습니다."
            )
            else -> {
                TripSectionHeading(
                    title = "여행 기본 정보",
                    supportingText = "* 표시는 필수 항목입니다."
                )
                TripFormFields(
                    creating = tripId == null,
                    input = input,
                    errors = errors,
                    onChange = { changed ->
                        errors = retainTripFormErrors(input, changed, errors)
                        input = changed
                        saveFailed = false
                        periodWarning = null
                    }
                )
                if (periodWarning != null) {
                    TripErrorState(
                        title = "여행 기간을 변경할 수 없습니다",
                        description = requireNotNull(periodWarning)
                    )
                }
                if (saveFailed) {
                    TripErrorState(
                        title = "저장하지 못했습니다",
                        description = "입력한 내용은 유지됩니다. 저장소를 확인하고 다시 시도해 주세요."
                    )
                }
                TripPrimaryButton(
                    label = if (saving) "저장 중" else if (tripId == null) "여행 만들기" else "변경 사항 저장",
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (!saving) {
                            val validated = validateTrip(input)
                            if (!validated.isValid) {
                                errors = validated.errors
                                if (TripField.Title in errors || TripField.StartDate in errors || TripField.EndDate in errors) {
                                    scope.launch { scroll.scrollTo(0) }
                                }
                            } else {
                                saving = true
                                saveFailed = false
                                scope.launch {
                                    try {
                                        val savedId = if (tripId == null) {
                                            repository.create(input)
                                        } else {
                                            repository.update(tripId, input)
                                            tripId
                                        }
                                        onSaved(savedId)
                                    } catch (error: CancellationException) {
                                        throw error
                                    } catch (error: TripPeriodConflictException) {
                                        val dates = error.affectedDates.distinct()
                                        val datesText = dates.take(8).joinToString(", ") +
                                            if (dates.size > 8) " 외 ${dates.size - 8}개 날짜" else ""
                                        periodWarning = "기간 밖 일정 ${error.affectedDates.size}개 " +
                                            "($datesText). 일정을 기간 안으로 이동하거나 삭제한 뒤 " +
                                            "다시 저장해 주세요."
                                    } catch (error: TripCurrencyConflictException) {
                                        val currencies = error.savedCurrencies.joinToString(", ")
                                        errors = errors + (TripField.Currency to
                                            "예산·환율·분담 기록의 통화($currencies)와 일치하는 " +
                                            "기본 통화를 선택해 주세요. 여러 통화가 섞여 있다면 경비에서 해당 기록을 확인해 주세요.")
                                    } catch (error: Exception) {
                                        saveFailed = true
                                    } finally {
                                        saving = false
                                    }
                                }
                            }
                        }
                    }
                )
            }
        }
    }
    if (showDiscard) {
        TripConfirmDialog(
            title = "변경 사항을 버리시겠습니까?",
            message = "저장하지 않은 변경 내용은 사라집니다.",
            confirmLabel = "변경 폐기",
            destructive = true,
            onConfirm = { showDiscard = false; onBack() },
            onDismiss = { showDiscard = false }
        )
    }
}

@Composable
private fun TripFormFields(
    creating: Boolean,
    input: TripInput,
    errors: Map<TripField, String>,
    onChange: (TripInput) -> Unit
) {
    val p = TripDesign.palette
    TripTextField(
        value = input.title,
        onValueChange = { onChange(input.copy(title = it)) },
        label = "여행 제목 *",
        placeholder = "예: 교토 3박 4일",
        supportingText = errors[TripField.Title] ?: "1~80자",
        isError = errors.containsKey(TripField.Title)
    )
    val clock = LocalTripClock.current
    val localDay = input.localDay(clock.instant())
    TripSectionHeading(
        title = "여행 기간·목적지",
        supportingText = if (creating) "여행 날짜를 선택해 주세요."
            else "기존 일정이 모두 포함되도록 날짜를 선택해 주세요."
    )
    val startField: @Composable () -> Unit = {
        TripDateField(label = "시작일 *", date = input.startDate,
            error = errors[TripField.StartDate],
            initialMonth = input.endDate.ifBlank { localDay.orEmpty() },
            onDateSelected = { onChange(input.copy(startDate = it)) })
    }
    val endField: @Composable () -> Unit = {
        TripDateField(label = "종료일 *", date = input.endDate,
            error = errors[TripField.EndDate],
            initialMonth = input.startDate.ifBlank { localDay.orEmpty() },
            onDateSelected = { onChange(input.copy(endDate = it)) })
    }
    if (LocalConfiguration.current.screenWidthDp >= 400 && LocalDensity.current.fontScale < 1.3f) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
            Column(Modifier.weight(1f)) { startField() }
            Column(Modifier.weight(1f)) { endField() }
        }
    } else {
        startField()
        endField()
    }
    if (creating) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TripSpacing.sm)
        ) {
            TripSecondaryButton(
                label = "오늘 하루",
                enabled = localDay != null,
                onClick = {
                    input.localDay(clock.instant())?.let { date ->
                        onChange(input.copy(startDate = date, endDate = date))
                    }
                }
            )
            Text(
                if (localDay == null) "현지 시간대를 확인해 주세요." else "여행지 시간 기준",
                modifier = Modifier.weight(1f),
                color = p.textSecondary,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
    TripTextField(
        value = input.country,
        onValueChange = { onChange(input.copy(country = it)) },
        label = "국가",
        placeholder = "예: 일본",
        supportingText = errors[TripField.Country],
        isError = errors.containsKey(TripField.Country)
    )
    TripTextField(
        value = input.city,
        onValueChange = { onChange(input.copy(city = it)) },
        label = "도시",
        placeholder = "예: 교토",
        supportingText = errors[TripField.City],
        isError = errors.containsKey(TripField.City)
    )
    TripOptionalFields(
        title = "현지 설정",
        summary = listOf(
            localSettingsZoneLabel(input.timeZoneId.trim(), input.startDate.ifBlank { localDay.orEmpty() }),
            input.currencyCode.ifBlank { "통화 미입력" }
        ).joinToString(" · "),
        expandLabel = "시간대·통화 변경",
        hasError = TripField.TimeZone in errors || TripField.Currency in errors
    ) {
        TripTextField(
            value = input.timeZoneId,
            onValueChange = { onChange(input.copy(timeZoneId = it)) },
            label = "여행 현지 시간대 *",
            supportingText = errors[TripField.TimeZone] ?: "직접 입력할 때는 Asia/Seoul처럼 적어 주세요.",
            isError = errors.containsKey(TripField.TimeZone),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii)
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
        ) {
            listOf(
                "Asia/Seoul" to "서울", "Asia/Tokyo" to "도쿄",
                "Europe/Paris" to "파리", "America/Los_Angeles" to "로스앤젤레스"
            ).forEach { (zone, city) ->
                TripChoiceChip(
                    label = city,
                    selected = input.timeZoneId == zone,
                    onClick = { onChange(input.copy(timeZoneId = zone)) }
                )
            }
        }
        TripTextField(
            value = input.currencyCode,
            onValueChange = { onChange(input.copy(currencyCode = it)) },
            label = "기본 통화 *",
            supportingText = errors[TripField.Currency] ?: "여행의 예산과 경비를 이 통화로 합산해요.",
            isError = errors.containsKey(TripField.Currency),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii)
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
        ) {
            listOf("KRW", "JPY", "USD", "EUR").forEach { currency ->
                TripChoiceChip(
                    label = currency,
                    selected = input.currencyCode.equals(currency, ignoreCase = true),
                    onClick = { onChange(input.copy(currencyCode = currency)) }
                )
            }
        }
    }
    TripSectionHeading(
        title = "추가 정보",
        supportingText = "여행 목적과 메모는 선택 사항입니다."
    )
    TripTextField(
        value = input.purpose,
        onValueChange = { onChange(input.copy(purpose = it)) },
        label = "여행 목적",
        supportingText = errors[TripField.Purpose] ?: "최대 120자",
        isError = errors.containsKey(TripField.Purpose)
    )
    TripTextField(
        value = input.note,
        onValueChange = { onChange(input.copy(note = it)) },
        label = "메모",
        supportingText = errors[TripField.Note] ?: "최대 2,000자",
        isError = errors.containsKey(TripField.Note),
        singleLine = false
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripDateField(
    label: String,
    date: String,
    error: String?,
    buttonModifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true,
    initialMonth: String = "",
    openInitially: Boolean = false,
    onDateSelected: (String) -> Unit
) {
    var showPicker by rememberSaveable { mutableStateOf(openInitially) }
    val p = TripDesign.palette
    Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
        TripSecondaryButton(
            label = label + "  " + date.ifBlank { "선택" },
            onClick = { showPicker = true },
            enabled = enabled,
            modifier = buttonModifier
        )
        if (error != null) {
            Text(error, style = MaterialTheme.typography.bodyMedium, color = p.error)
        }
    }
    if (showPicker) {
        fun utcMillis(iso: String): Long? = if (iso.isBlank()) null else runCatching {
            LocalDate.parse(iso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrNull()
        val selected = utcMillis(date)
        val state = androidx.compose.material3.rememberDatePickerState(
            initialSelectedDateMillis = selected,
            initialDisplayedMonthMillis = selected ?: utcMillis(initialMonth)
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    enabled = state.selectedDateMillis != null,
                    onClick = {
                        state.selectedDateMillis?.let { selectedMillis ->
                            val value = Instant.ofEpochMilli(selectedMillis)
                                .atZone(ZoneOffset.UTC).toLocalDate().toString()
                            onDateSelected(value)
                        }
                        showPicker = false
                    }
                ) {
                    Text("확인")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text("취소") }
            }
        ) {
            DatePicker(state = state)
        }
    }
}

private fun localSettingsZoneLabel(id: String, startDate: String): String = when (id) {
    "" -> "시간대 미입력"
    "Asia/Seoul" -> "서울 · 한국 시간 (KST)"
    "UTC", "Etc/UTC", "Z" -> "협정 세계시 (UTC)"
    else -> tripZoneLabel(id, startDate)
}
