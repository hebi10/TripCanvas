package com.hebi.tripcanvas.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hebi.tripcanvas.data.ExpenseRepository
import com.hebi.tripcanvas.data.PlaceRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.ExpenseEntity
import com.hebi.tripcanvas.data.ocr.ReceiptOcrService
import com.hebi.tripcanvas.designsystem.components.TripChoiceChip
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.ExpenseCategory
import com.hebi.tripcanvas.domain.ExpenseField
import com.hebi.tripcanvas.domain.ExpenseInput
import com.hebi.tripcanvas.domain.ocr.ReceiptSuggestion
import com.hebi.tripcanvas.domain.ocr.ReceiptSuggestionParser
import com.hebi.tripcanvas.domain.ExpenseReview
import com.hebi.tripcanvas.domain.ExpenseRevision
import com.hebi.tripcanvas.domain.requiresAllocationReview
import com.hebi.tripcanvas.domain.toInput
import com.hebi.tripcanvas.domain.validateExpense
import com.hebi.tripcanvas.ui.TripPageFrame
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val ExpenseInputSaver = listSaver<ExpenseInput, String>(
    save = {
        listOf(it.amount, it.currencyCode, it.date, it.time,
            it.category.name, it.note, it.placeId)
    },
    restore = {
        ExpenseInput(
            amount = it[0], currencyCode = it[1],
            date = it[2], time = it[3],
            category = ExpenseCategory.valueOf(it[4]),
            note = it[5], placeId = it[6]
        )
    }
)

private sealed interface ExpenseFormState {
    data object Loading : ExpenseFormState
    data object Failed : ExpenseFormState
    data class Ready(val expense: ExpenseEntity?) : ExpenseFormState
}

@Composable
fun ExpenseFormScreen(
    tripId: String,
    itemId: String?,
    trips: TripRepository,
    repository: ExpenseRepository,
    places: PlaceRepository,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    quick: Boolean = false,
    onReallocate: (String) -> Unit = { onSaved() }
) {
    val p = TripDesign.palette
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val ocrService = remember(context) { ReceiptOcrService(context.applicationContext) }
    var ocrBusy by remember { mutableStateOf(false) }
    var ocrError by remember { mutableStateOf<String?>(null) }
    var receiptSuggestion by remember { mutableStateOf<ReceiptSuggestion?>(null) }
    val receiptPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null && !ocrBusy) {
            ocrBusy = true
            ocrError = null
            receiptSuggestion = null
            scope.launch {
                try {
                    val rawText = ocrService.recognizeSelectedImage(uri)
                    val proposed = ReceiptSuggestionParser.parse(rawText)
                    if (proposed.hasApplicableFields) receiptSuggestion = proposed
                    else ocrError = "확실한 결제 금액·날짜 후보를 찾지 못했습니다. 직접 입력해 주세요."
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    ocrError = "영수증 이미지 인식에 실패했습니다. 이미지 권한·용량·화질을 확인해 주세요."
                } finally {
                    ocrBusy = false
                }
            }
        }
    }

    val trip by remember(trips, tripId) { trips.observeTrip(tripId) }
        .collectAsState(initial = null)
    var refresh by remember { mutableIntStateOf(0) }
    val flow = remember(repository, tripId, itemId, refresh) {
        if (itemId == null) flowOf<ExpenseFormState>(ExpenseFormState.Ready(null))
        else repository.observeItem(tripId, itemId)
            .map<ExpenseEntity?, ExpenseFormState> { ExpenseFormState.Ready(it) }
            .catch { emit(ExpenseFormState.Failed) }
    }
    val state by flow.collectAsState(initial = ExpenseFormState.Loading)
    val original = (state as? ExpenseFormState.Ready)?.expense
    val placeList by remember(places, tripId) { places.observePlaces(tripId) }
        .collectAsState(initial = emptyList())

    var input by rememberSaveable(tripId, itemId, stateSaver = ExpenseInputSaver) {
        mutableStateOf(ExpenseInput())
    }
    var showDetails by rememberSaveable(tripId, itemId, quick) { mutableStateOf(!quick || itemId != null) }
    var initialInput by rememberSaveable(tripId, itemId, stateSaver = ExpenseInputSaver) {
        mutableStateOf(ExpenseInput())
    }
    var hydrated by rememberSaveable(tripId, itemId) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var errors by remember { mutableStateOf<Map<ExpenseField, String>>(emptyMap()) }
    var showDiscard by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var deleteFailed by remember { mutableStateOf(false) }

    var pendingReview by remember(tripId, itemId) { mutableStateOf<Pair<ExpenseReview, ExpenseInput>?>(null) }

    fun saveExpense(submitted: ExpenseInput, revision: ExpenseRevision? = null, viewSplit: Boolean = false) {
        if (saving) return
        saving = true
        failed = false
        scope.launch {
            try {
                // Keep the action locked until this route leaves composition after a successful save.
                val id = repository.save(tripId, submitted, itemId, revision)
                revision?.source?.mode?.let { mode ->
                    android.widget.Toast.makeText(context, "기존 ${mode.label} 분담을 유지했어요.", android.widget.Toast.LENGTH_SHORT).show()
                }
                if (viewSplit) onReallocate(id) else onSaved()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failed = true
                saving = false
            }
        }
    }

    val defaults = remember(trip?.id, trip?.timeZoneId, trip?.currencyCode) {
        trip?.let {
            val local = LocalDateTime.now(ZoneId.of(it.timeZoneId))
            ExpenseInput(
                currencyCode = it.currencyCode,
                date = local.toLocalDate().toString(),
                time = local.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm", java.util.Locale.ROOT))
            )
        }
    }
    LaunchedEffect(trip?.id, original?.id, itemId) {
        if (!hydrated && trip != null && (itemId == null || original != null)) {
            input = if (itemId == null) requireNotNull(defaults) else requireNotNull(original).toInput()
            initialInput = input
            hydrated = true
        }
    }
    val dirty = hydrated && (
        if (itemId == null) input != initialInput
        else original != null && input != original.toInput()
    )
    val requestBack = {
        if (!saving) {
            if (dirty) showDiscard = true else onBack()
        }
    }
    BackHandler(enabled = dirty || saving) { requestBack() }

    val invalidFields = remember { ExpenseField.entries.associateWith { BringIntoViewRequester() } }
    var invalidSubmit by remember { mutableIntStateOf(0) }
    LaunchedEffect(invalidSubmit) {
        if (invalidSubmit > 0) {
            ExpenseField.entries.firstOrNull { it in errors }?.let { field ->
                invalidFields.getValue(field).bringIntoView()
            }
        }
    }

    fun submit() {
        if (saving || ocrBusy) return
        val validated = validateExpense(input)
        val next = validated.valid
        when {
            next == null -> {
                errors = validated.errors
                if (errors.keys.any { it != ExpenseField.Amount && it != ExpenseField.Currency }) {
                    showDetails = true
                }
                invalidSubmit++
            }
            original != null && initialInput != original.toInput() -> failed = true
            original != null && original.requiresAllocationReview(next) -> {
                val submitted = input
                saving = true
                scope.launch {
                    try {
                        pendingReview = repository.review(original) to submitted
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        saving = false
                    }
                }
            }
            else -> saveExpense(input)
        }
    }

    val ready = trip != null && hydrated && state is ExpenseFormState.Ready && (itemId == null || original != null)
    ExpenseEditorFrame(
        title = if (quick) "빠른 지출 등록" else if (itemId == null) "지출 추가" else "지출 편집",
        quickEntry = quick && !showDetails && ready,
        protectInput = dirty || saving,
        onBack = requestBack,
        saveAction = {
            if (ready) {
                TripPrimaryButton(
                    label = if (saving) "저장 중" else "지출 저장",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving && !ocrBusy,
                    onClick = ::submit
                )
            }
        }
    ) {
        when {
            trip == null || state == ExpenseFormState.Loading ->
                TripLoadingState("지출 정보를 불러오는 중")
            state == ExpenseFormState.Failed -> TripErrorState(
                title = "지출 정보를 불러오지 못했습니다",
                description = "저장소를 확인하고 다시 시도해 주세요.",
                onRetry = { refresh++ }
            )
            itemId != null && original == null -> TripErrorState(
                title = "지출을 찾을 수 없습니다",
                description = "삭제된 항목이거나 다른 여행의 지출입니다."
            )
            !hydrated -> TripLoadingState("지출 정보를 불러오는 중")
            else -> {
                TripSectionHeading(
                    title = "지출 정보",
                    supportingText = trip!!.title + " · 기본 통화 " + trip!!.currencyCode
                )
                val amountField: @Composable (Modifier) -> Unit = { modifier ->
                    TripTextField(
                        modifier = modifier.bringIntoViewRequester(invalidFields.getValue(ExpenseField.Amount)),
                        value = input.amount,
                        onValueChange = {
                            input = input.copy(amount = it)
                            errors = errors - ExpenseField.Amount; failed = false
                        },
                        label = "금액 *",
                        placeholder = "예: 12000 또는 12.50",
                        supportingText = errors[ExpenseField.Amount]
                            ?: "0보다 큰 금액 · 쉼표 없이 입력",
                        isError = errors.containsKey(ExpenseField.Amount),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                }
                val currencyField: @Composable (Modifier) -> Unit = { modifier ->
                    TripTextField(
                        modifier = modifier.bringIntoViewRequester(invalidFields.getValue(ExpenseField.Currency)),
                        value = input.currencyCode,
                        onValueChange = {
                            input = input.copy(currencyCode = it)
                            errors = errors - ExpenseField.Currency; failed = false
                        },
                        label = "통화 *",
                        supportingText = errors[ExpenseField.Currency]
                            ?: "통화 코드 3자",
                        isError = errors.containsKey(ExpenseField.Currency),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii)
                    )
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth >= 360.dp && LocalDensity.current.fontScale < 1.3f) {
                        Row(horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                            amountField(Modifier.weight(1.25f))
                            currencyField(Modifier.weight(1f))
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
                            amountField(Modifier.fillMaxWidth())
                            currencyField(Modifier.fillMaxWidth())
                        }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    listOf(trip!!.currencyCode, "KRW", "JPY", "USD", "EUR")
                        .distinct().forEach { code ->
                            TripChoiceChip(
                                label = code,
                                selected = input.currencyCode.equals(code, true),
                                enabled = !saving,
                                onClick = { input = input.copy(currencyCode = code); errors = errors - ExpenseField.Currency }
                            )
                        }
                }
                TripSectionHeading(title = "분류 *")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    ExpenseCategory.entries.forEach { category ->
                        TripChoiceChip(
                            label = category.label, selected = input.category == category,
                            enabled = !saving,
                            onClick = { input = input.copy(category = category) }
                        )
                    }
                }
                if (quick) {
                    Text(
                        input.date + " " + input.time + " · " + trip!!.timeZoneId,
                        style = MaterialTheme.typography.bodyMedium, color = p.textSecondary
                    )
                    TripSecondaryButton(
                        label = if (showDetails) "상세 입력 접기" else "일시·분류·영수증 등 상세 입력",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !saving && !ocrBusy,
                        onClick = { showDetails = !showDetails }
                    )
                }
                if (showDetails) {
                    TripSectionHeading(
                        title = "영수증 OCR (선택)",
                        supportingText = "영수증 사진을 기기에서 인식합니다. 후보를 확인한 후에만 입력란에 반영하며 자동 저장하지 않습니다."
                    )
                    TripSecondaryButton(
                        label = if (ocrBusy) "인식 중" else "영수증 사진에서 금액·날짜 읽기",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !ocrBusy && !saving,
                        onClick = {
                            try {
                                receiptPicker.launch(arrayOf("image/*"))
                            } catch (_: android.content.ActivityNotFoundException) {
                                ocrError = "사진을 선택할 앱이 없습니다. 금액과 날짜를 직접 입력해 주세요."
                            }
                        }
                    )
                    ocrError?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error)
                    }
                    TripSectionHeading(
                        title = "지출 일시",
                        supportingText = "여행 현지 시각을 그대로 기록합니다. 선결제도 저장할 수 있습니다."
                    )
                    TripDateField(
                        label = "지출 날짜 *",
                        date = input.date,
                        error = errors[ExpenseField.Date],
                        buttonModifier = Modifier.fillMaxWidth().bringIntoViewRequester(invalidFields.getValue(ExpenseField.Date)),
                        onDateSelected = { input = input.copy(date = it); errors = errors - ExpenseField.Date }
                    )
                    TripTextField(
                        modifier = Modifier.bringIntoViewRequester(invalidFields.getValue(ExpenseField.Time)),
                        value = input.time,
                        onValueChange = { input = input.copy(time = it); errors = errors - ExpenseField.Time },
                        label = "현지 시각 *",
                        placeholder = "14:30",
                        supportingText = errors[ExpenseField.Time] ?: "HH:mm · 여행 전 선결제 날짜도 저장 가능",
                        isError = errors.containsKey(ExpenseField.Time),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii)
                    )
                    TripSectionHeading(title = "장소·메모", supportingText = "선택 사항")
                    Text(
                        "장소 연결 · 이 여행에 등록된 장소만 선택할 수 있습니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = p.textSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                    ) {
                        TripChoiceChip(
                            label = "연결 안 함",
                            selected = input.placeId.isBlank(),
                            enabled = !saving,
                            onClick = { input = input.copy(placeId = "") }
                        )
                        placeList.forEach { place ->
                            TripChoiceChip(
                                label = place.name,
                                selected = input.placeId == place.id,
                                enabled = !saving,
                                onClick = { input = input.copy(placeId = place.id) }
                            )
                        }
                    }
                    TripTextField(
                        modifier = Modifier.bringIntoViewRequester(invalidFields.getValue(ExpenseField.Note)),
                        value = input.note,
                        onValueChange = { input = input.copy(note = it); errors = errors - ExpenseField.Note },
                        label = "메모",
                        supportingText = errors[ExpenseField.Note] ?: "최대 2,000자",
                        isError = errors.containsKey(ExpenseField.Note),
                        singleLine = false
                    )
                }
                if (failed) {
                    TripErrorState(
                        title = "지출을 저장하지 못했습니다",
                        description = "입력은 유지됩니다. 기존 내역이 변경되었거나 저장할 수 없습니다. 지출과 분담을 다시 확인해 주세요."
                    )
                }
                if (itemId != null) {
                    TripSecondaryButton(
                        label = "지출 삭제",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { showDelete = true },
                        enabled = !saving
                    )
                }
            }
        }
    }
    pendingReview?.let { (review, submitted) ->
        val valid = requireNotNull(validateExpense(submitted).valid)
        val next = review.expense.copy(
            amountDecimal = valid.amountDecimal, currencyCode = valid.currencyCode,
            occurredAtLocal = valid.occurredAtLocal
        )
        ExpenseReviewDialog(
            source = review, next = next,
            initialRate = review.expense.rateToBaseDecimal.orEmpty(),
            initialDate = review.expense.rateDate ?: next.occurredAtLocal.substringBefore("T"),
            saving = saving,
            onCancel = { pendingReview = null },
            allowSplitNavigation = true,
            onSave = { revision, view ->
                pendingReview = null
                saveExpense(submitted, revision, view)
            }
        )
    }
    receiptSuggestion?.let { suggestion ->
        AlertDialog(
            onDismissRequest = { receiptSuggestion = null },
            title = { Text("영수증 인식 후보 확인") },
            shape = MaterialTheme.shapes.medium,
            containerColor = p.surface,
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.md)
                ) {
                    val candidates = listOf(
                        "금액" to (suggestion.amount ?: "인식 불확실"),
                        "통화" to (suggestion.currencyCode ?: "현재 입력 유지"),
                        "날짜" to (suggestion.date ?: "현재 입력 유지"),
                        "상호 후보 (참고)" to (suggestion.merchant ?: "없음")
                    )
                    candidates.forEachIndexed { index, (label, value) ->
                        Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
                            Text(label, style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
                            Text(
                                value,
                                style = if (index == 0) MaterialTheme.typography.titleLarge
                                    else MaterialTheme.typography.bodyLarge,
                                color = p.textPrimary
                            )
                        }
                    }
                    Text(
                        "반영 후에도 직접 수정할 수 있습니다. 저장은 별도로 진행합니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = p.textSecondary
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    input = input.copy(
                        amount = suggestion.amount ?: input.amount,
                        currencyCode = suggestion.currencyCode ?: input.currencyCode,
                        date = suggestion.date ?: input.date
                    )
                    errors = emptyMap()
                    receiptSuggestion = null
                }) { Text("입력란에 반영") }
            },
            dismissButton = {
                TextButton(onClick = { receiptSuggestion = null }) { Text("취소") }
            }
        )
    }
    if (showDiscard) {
        TripConfirmDialog(
            title = "변경 사항 폐기",
            message = "저장하지 않은 지출 변경 내용을 버리시겠습니까?",
            confirmLabel = "변경 폐기",
            destructive = true,
            onConfirm = { showDiscard = false; onBack() },
            onDismiss = { showDiscard = false }
        )
    }
    if (showDelete && itemId != null) {
        TripConfirmDialog(
            title = "지출 삭제",
            message = "지출을 삭제하시겠습니까? 백업이 없다면 복구할 수 없습니다." +
                if (deleteFailed) " 이전 삭제에 실패했습니다." else "",
            confirmLabel = "삭제",
            destructive = true,
            enabled = !saving,
            onConfirm = {
                if (!saving) {
                    saving = true
                    scope.launch {
                        try {
                            repository.delete(tripId, itemId)
                            onSaved()
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            deleteFailed = true
                            saving = false
                        }
                    }
                }
            },
            onDismiss = { if (!saving) showDelete = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExpenseEditorFrame(
    title: String,
    quickEntry: Boolean,
    protectInput: Boolean,
    onBack: () -> Unit,
    saveAction: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (!quickEntry || maxHeight < 640.dp || maxWidth < 360.dp || density.fontScale >= 1.3f) {
            TripPageFrame(
                title = title, onBack = onBack, contentSpacing = TripSpacing.md,
                bottomAction = saveAction, content = content
            )
        } else {
            val guardDismissal by rememberUpdatedState(protectInput)
            val requestClose by rememberUpdatedState(onBack)
            val sheet = rememberModalBottomSheetState(
                skipPartiallyExpanded = true,
                confirmValueChange = { next ->
                    if (next == SheetValue.Hidden && guardDismissal) {
                        requestClose()
                        false
                    } else true
                }
            )
            ModalBottomSheet(
                onDismissRequest = onBack,
                sheetState = sheet,
                containerColor = TripDesign.palette.surface
            ) {
                // Keep the focused field in the same window when the keyboard opens.
                val keyboard = WindowInsets.ime.getBottom(density) > 0
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .then(if (keyboard) Modifier.fillMaxHeight() else Modifier)
                        .padding(horizontal = TripSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                        TextButton(onClick = onBack) { Text("취소") }
                    }
                    Column(
                        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(TripSpacing.sm),
                        content = content
                    )
                    Column(Modifier.padding(bottom = TripSpacing.sm), content = saveAction)
                }
            }
        }
    }
}
