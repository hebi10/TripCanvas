package com.hebi.tripcanvas.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hebi.tripcanvas.data.ExpenseRepository
import com.hebi.tripcanvas.data.PlaceRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.ExpenseEntity
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripProgressIndicator
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.components.TripViewSwitch
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.ExpenseCategory
import com.hebi.tripcanvas.domain.ExpenseTotals
import com.hebi.tripcanvas.domain.budgetUsageProgress
import com.hebi.tripcanvas.domain.calculateExpenseTotals
import com.hebi.tripcanvas.domain.convertedMinor
import com.hebi.tripcanvas.domain.displayMinor
import com.hebi.tripcanvas.domain.displayMoney
import com.hebi.tripcanvas.domain.validCurrency
import com.hebi.tripcanvas.domain.validateExchangeRate
import com.hebi.tripcanvas.domain.validateMoney
import com.hebi.tripcanvas.ui.TripPageFrame
import java.math.BigDecimal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

// A missing conversion can also mean the amount cannot fit in the settlement's minor units.
internal fun ExpenseEntity.exceedsSettlementRange(baseCurrency: String): Boolean {
    if (validCurrency(currencyCode) == null || validCurrency(baseCurrency) == null) return false
    if (currencyCode != baseCurrency) {
        val rate = rateToBaseDecimal ?: return false
        val date = rateDate ?: return false
        if (baseCurrencyCode != baseCurrency || rateSource.isNullOrBlank()) return false
        if (runCatching { validateExchangeRate(rate, date) }.isFailure) return false
    }
    return convertedMinor(this, baseCurrency, rateToBaseDecimal) == null
}

private sealed interface ExpenseListState {
    data object Loading : ExpenseListState
    data object Failed : ExpenseListState
    data class Ready(val expenses: List<ExpenseEntity>) : ExpenseListState
}

@Composable
fun ExpenseListScreen(
    tripId: String,
    trips: TripRepository,
    repository: ExpenseRepository,
    places: PlaceRepository,
    onBack: () -> Unit,
    onNew: () -> Unit,
    onEdit: (String) -> Unit,
    onSplit: (String) -> Unit = {},
    onSettlement: () -> Unit = {},
    onParticipants: () -> Unit = {}
) {
    val p = TripDesign.palette
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var working by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<ExpenseEntity?>(null) }
    var showBudgetEditor by rememberSaveable(tripId) { mutableStateOf(false) }
    var budgetInput by rememberSaveable(tripId) { mutableStateOf("") }
    var budgetCurrency by rememberSaveable(tripId) { mutableStateOf("") }
    var budgetError by remember { mutableStateOf<String?>(null) }

    val trip by remember(trips, tripId) { trips.observeTrip(tripId) }
        .collectAsState(initial = null)
    val flow = remember(repository, tripId, refresh) {
        repository.observe(tripId)
            .map<List<ExpenseEntity>, ExpenseListState> { ExpenseListState.Ready(it) }
            .catch { emit(ExpenseListState.Failed) }
    }
    val state by flow.collectAsState(initial = ExpenseListState.Loading)
    val budget by remember(repository, tripId) { repository.observeBudget(tripId) }
        .collectAsState(initial = null)
    val savedPlaces by remember(places, tripId) { places.observePlaces(tripId) }
        .collectAsState(initial = emptyList())
    val placeNames = remember(savedPlaces) { savedPlaces.associate { it.id to it.name } }

    fun submit(action: suspend () -> Unit) {
        if (working) return
        working = true
        actionError = null
        scope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                actionError = "변경 내용을 저장하지 못했습니다. 다시 시도해 주세요."
            } finally {
                working = false
            }
        }
    }

    TripPageFrame(
        title = "예산·경비",
        tripName = trip?.title,
        onBack = onBack,
        trailingActions = {
            TextButton(onClick = onParticipants, enabled = !working) {
                Text("동행자 관리")
            }
        },
        viewSwitcher = {
            TripViewSwitch(
                firstLabel = "지출 내역", secondLabel = "동행자 정산",
                secondSelected = false, onFirst = {}, onSecond = onSettlement
            )
        },
        contentSpacing = TripSpacing.xs,
        floatingAction = {
            TripPrimaryButton(label = "+ 지출 추가",
                enabled = trip != null && state is ExpenseListState.Ready && !working, onClick = onNew)
        }
    ) {
        val current = trip
        if (current == null) {
            TripLoadingState("여행 정보를 불러오는 중")
        } else {
            when (val result = state) {
                ExpenseListState.Loading -> TripLoadingState("지출 내역을 불러오는 중")
                ExpenseListState.Failed -> TripErrorState(
                    title = "지출 내역을 불러오지 못했습니다",
                    description = "기기 저장소를 확인해 주세요.",
                    onRetry = { refresh++ }
                )
                is ExpenseListState.Ready -> {
                    val totals = remember(result.expenses, current.currencyCode) {
                        calculateExpenseTotals(result.expenses, current.currencyCode)
                    }
                    val portions = remember(result.expenses, totals) {
                        expenseBreakdown(result.expenses, totals)
                    }
                    val outsideRange = remember(result.expenses, totals) {
                        if (totals.unconvertedByCurrency.isEmpty()) emptySet() else result.expenses.asSequence()
                            .filter { it.currencyCode in totals.unconvertedByCurrency }
                            .filter { it.exceedsSettlementRange(totals.baseCurrency) }
                            .map { it.id }.toSet()
                    }
                    val excluded = remember(result.expenses, totals) {
                        if (totals.unconvertedByCurrency.isEmpty()) 0 else result.expenses.count {
                            convertedMinor(it, totals.baseCurrency, it.rateToBaseDecimal) == null
                        }
                    }
                    val savedBudget = budget
                    val activeBudget = savedBudget?.takeIf { it.currencyCode == current.currencyCode }
                    val remaining = activeBudget?.let {
                        BigDecimal(it.amountDecimal).subtract(totals.baseSpent)
                    }
                    val usage = activeBudget?.let {
                        budgetUsageProgress(totals.baseSpent, BigDecimal(it.amountDecimal))
                    }
                    val budgetValue = activeBudget?.let {
                        displayMoney(it.amountDecimal, current.currencyCode)
                    } ?: if (budget == null) "미설정" else "통화 불일치"
                    val spentValue = displayMoney(
                        totals.baseSpent.toPlainString(), current.currencyCode
                    )
                    val remainingValue = when {
                        remaining == null -> "비교 불가"
                        remaining.signum() < 0 -> displayMoney(
                            remaining.abs().toPlainString(), current.currencyCode
                        ) + " 초과"
                        else -> displayMoney(remaining.toPlainString(), current.currencyCode) + " 남음"
                    }
                    TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(horizontal = TripSpacing.md)
                                .padding(top = TripSpacing.xxs, bottom = TripSpacing.sm),
                            verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
                        ) {
                            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
                                Row(
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                    horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("예산 현황", style = MaterialTheme.typography.titleSmall, color = p.textPrimary)
                                    Text("기본 통화 ${current.currencyCode}",
                                        style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                                }
                                TextButton(enabled = !working, onClick = {
                                    budgetCurrency = current.currencyCode
                                    budgetInput = activeBudget?.amountDecimal.orEmpty()
                                    budgetError = null
                                    actionError = null
                                    showBudgetEditor = true
                                }, modifier = Modifier.heightIn(min = TripSizes.minimumTouchTarget)) {
                                    Text("예산 설정·변경", color = p.primaryAction)
                                }
                            }
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(TripSpacing.md),
                                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                            ) {
                                ExpenseSummaryMetric("지출 합계", spentValue)
                                ExpenseSummaryMetric("잔액", remainingValue, warning = remaining?.signum() == -1,
                                    notice = when {
                                        excluded == 0 -> null
                                        outsideRange.isEmpty() -> "미환산 ${excluded}건 별도"
                                        else -> "합계 제외 ${excluded}건"
                                    })
                            }
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(TripSpacing.md),
                                verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                                    Text("총예산", style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                                    Text(budgetValue, style = MaterialTheme.typography.bodyMedium, color = p.textPrimary)
                                }
                                if (usage != null) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                                        Text("예산 사용률", style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                                        Text(
                                            usage.percentage +
                                                if (usage.overBudget) " · 예산 초과" else "",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (usage.overBudget) p.warning else p.textPrimary
                                        )
                                    }
                                }
                            }
                            if (usage != null) {
                                TripProgressIndicator(
                                    progress = usage.fraction,
                                    description = "예산 $budgetValue 중 $spentValue 사용 · ${usage.percentage}" +
                                        if (usage.overBudget) " · 예산 초과" else "",
                                    warning = usage.overBudget
                                )
                            } else {
                                Text(
                                    text = when {
                                        budget == null -> "예산 미설정 · 사용률 표시 불가"
                                        activeBudget == null -> "예산 통화 불일치 · 사용률 표시 불가"
                                        else -> "예산 금액 확인 필요 · 사용률 표시 불가"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.textSecondary
                                )
                            }
                            if (savedBudget != null && activeBudget == null) {
                                Text(
                                    "기존 예산 " + displayMoney(
                                        savedBudget.amountDecimal, savedBudget.currencyCode
                                    ) + " · 현재 기본 통화와 달라 비교하지 않습니다.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = p.textSecondary
                                )
                            }
                        }
                    }
                    if (totals.unconvertedByCurrency.isNotEmpty()) {
                        PendingConversions(
                            totals = totals, items = result.expenses, enabled = !working,
                            outsideRange = outsideRange, onSplit = onSplit, onEdit = onEdit
                        )
                    }
                    if (portions.size > 1) {
                        CategoryBreakdown(portions, totals.baseCurrency, spentValue)
                    }
                    if (result.expenses.isEmpty()) {
                        TripEmptyState(
                            title = "기록한 지출이 없습니다",
                            description = "첫 지출을 추가해 보세요.",
                            actionLabel = null
                        )
                    } else {
                        val days = remember(result.expenses) {
                            result.expenses.groupBy { it.occurredAtLocal.substringBefore("T") }
                        }
                        days.forEach { (date, rows) ->
                            TripSectionHeading(title = tripDateLabel(date) + " · " + rows.size + "건")
                            TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(horizontal = TripSpacing.md)) {
                                    rows.forEachIndexed { index, item ->
                                        if (index > 0) TripDivider()
                                        ExpenseListRow(
                                            item = item,
                                            place = item.placeId?.let(placeNames::get),
                                            baseCurrency = current.currencyCode,
                                            outsideRange = item.id in outsideRange,
                                            enabled = !working,
                                            onSplit = { onSplit(item.id) },
                                            onEdit = { onEdit(item.id) },
                                            onDelete = { actionError = null; deleteTarget = item }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (actionError != null && !showBudgetEditor && deleteTarget == null) {
                TripErrorState(
                    title = "경비 저장 오류",
                    description = requireNotNull(actionError),
                    onRetry = { actionError = null }
                )
            }
        }
    }

    if (showBudgetEditor && trip != null) {
        val current = requireNotNull(trip)
        val currencyChanged = current.currencyCode != budgetCurrency
        AlertDialog(
            onDismissRequest = { if (!working) showBudgetEditor = false },
            title = { Text("총예산 · " + budgetCurrency) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    TripTextField(
                        value = budgetInput,
                        onValueChange = { budgetInput = it; budgetError = null },
                        label = "총예산",
                        supportingText = budgetError ?: "기본 통화의 양수 금액",
                        isError = budgetError != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                    Text(
                        if (currencyChanged) "기본 통화가 바뀌었습니다. 예산 편집을 다시 열어 주세요."
                        else "예산이 다른 통화로 저장되어 있어도 기존 값을 자동 환산하지 않습니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (currencyChanged) p.warning else p.textSecondary
                    )
                    actionError?.let { Text(it, color = p.error) }
                    if (budget != null) {
                        TripSecondaryButton(
                            label = "예산 해제",
                            enabled = !working && !currencyChanged,
                            onClick = {
                                submit {
                                    repository.clearBudget(tripId)
                                    showBudgetEditor = false
                                }
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !working && !currencyChanged, onClick = {
                    if (validateMoney(budgetInput, budgetCurrency) == null) {
                        budgetError = "0보다 큰 금액을 정확한 소수 자릿수로 입력해 주세요."
                    } else {
                        submit {
                            repository.setBudget(tripId, budgetInput, budgetCurrency)
                            showBudgetEditor = false
                        }
                    }
                }) { Text(if (working) "저장 중" else "저장", color = p.primaryAction) }
            },
            dismissButton = {
                TextButton(enabled = !working, onClick = { showBudgetEditor = false }) {
                    Text("취소", color = p.textSecondary)
                }
            },
            shape = MaterialTheme.shapes.medium,
            containerColor = p.surface
        )
    }

    deleteTarget?.let { item ->
        TripConfirmDialog(
            title = "지출 삭제",
            message = displayMoney(item.amountDecimal, item.currencyCode) +
                " 지출을 삭제하시겠습니까? 백업이 없으면 되돌릴 수 없습니다." +
                if (actionError == null) "" else " 삭제하지 못했습니다. 다시 시도해 주세요.",
            confirmLabel = "지출 삭제",
            destructive = true,
            enabled = !working,
            onConfirm = {
                submit {
                    repository.delete(tripId, item.id)
                    deleteTarget = null
                }
            },
            onDismiss = { if (!working) deleteTarget = null }
        )
    }
}

@Composable
private fun ExpenseSummaryMetric(
    label: String,
    value: String,
    warning: Boolean = false,
    notice: String? = null
) {
    val p = TripDesign.palette
    Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
            if (notice != null) Text(notice, style = MaterialTheme.typography.labelMedium, color = p.warning)
        }
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            color = if (warning) p.warning else p.textPrimary
        )
    }
}

internal fun expenseDateTimeLabel(local: String) =
    tripDateLabel(local.substringBefore('T')) + " " + local.substringAfter('T').take(5)

internal fun pendingConversionLabel(
    amount: String,
    count: Int,
    outsideRangeCount: Int,
    expanded: Boolean
): String {
    val summary = "$amount · ${count}건 합계 제외"
    if (count == 1) {
        return if (outsideRangeCount == 1) "$summary · 정산 범위 초과 · 금액 수정"
        else "$summary · 환율 입력"
    }
    return buildList {
        add(summary)
        if (count > outsideRangeCount) add("환산 필요 ${count - outsideRangeCount}건")
        if (outsideRangeCount > 0) add("정산 범위 초과 ${outsideRangeCount}건")
        add(if (expanded) "접기" else "펼치기")
    }.joinToString(" · ")
}

@Composable
private fun PendingConversions(
    totals: ExpenseTotals,
    items: List<ExpenseEntity>,
    enabled: Boolean,
    outsideRange: Set<String>,
    onSplit: (String) -> Unit,
    onEdit: (String) -> Unit
) {
    val p = TripDesign.palette
    var selected by rememberSaveable(totals.baseCurrency) { mutableStateOf<String?>(null) }
    val pending = remember(items, totals.baseCurrency) {
        items.filter { convertedMinor(it, totals.baseCurrency, it.rateToBaseDecimal) == null }
            .groupBy { it.currencyCode }
    }
    fun open(item: ExpenseEntity) {
        if (item.id in outsideRange) onEdit(item.id) else onSplit(item.id)
    }
    TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
            if (pending.size > 1) {
                Text(
                    "합계 제외 ${pending.values.sumOf { it.size }}건 · 통화별 내역",
                    modifier = Modifier.padding(start = TripSpacing.md, top = TripSpacing.sm),
                    style = MaterialTheme.typography.titleSmall, color = p.warning
                )
            }
            totals.unconvertedByCurrency.forEach { (code, amount) ->
                val targets = pending.getValue(code)
                val single = targets.singleOrNull()
                val expanded = single == null && selected == code
                TextButton(
                    modifier = Modifier.fillMaxWidth().heightIn(min = TripSizes.minimumTouchTarget),
                    enabled = enabled,
                    onClick = {
                        if (single != null) open(single)
                        else selected = if (expanded) null else code
                    }
                ) {
                    Text(
                        pendingConversionLabel(
                            displayMoney(amount.toPlainString(), code), targets.size,
                            targets.count { it.id in outsideRange }, expanded
                        ),
                        style = MaterialTheme.typography.labelLarge, color = p.warning
                    )
                }
                if (expanded) {
                    targets.forEach { item ->
                        val editAmount = item.id in outsideRange
                        TextButton(
                            onClick = { open(item) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = TripSizes.minimumTouchTarget),
                            enabled = enabled
                        ) {
                            Text(
                                expenseDateTimeLabel(item.occurredAtLocal) + " · " +
                                    ExpenseCategory.valueOf(item.category).label + " · " +
                                    displayMoney(item.amountDecimal, item.currencyCode) +
                                    if (editAmount) " · 정산 범위 초과 · 금액 수정" else " · 환율 입력"
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryBreakdown(parts: List<ExpensePortion>, currencyCode: String, total: String) {
    val p = TripDesign.palette
    var expanded by rememberSaveable { mutableStateOf(false) }
    val largest = parts.first()
    TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(horizontal = TripSpacing.md)
                .padding(bottom = if (expanded) TripSpacing.md else 0.dp),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
        ) {
            TextButton(
                modifier = Modifier.fillMaxWidth().heightIn(min = TripSizes.minimumTouchTarget),
                onClick = { expanded = !expanded }
            ) {
                Text(
                    "분류별 지출 · ${largest.label} ${largest.percentage} · " +
                        if (expanded) "접기" else "펼치기",
                    style = MaterialTheme.typography.labelLarge, color = p.primaryAction
                )
            }
            if (!expanded) return@Column
            parts.forEach { part ->
                val amount = displayMoney(part.amount.toPlainString(), currencyCode)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
                ) {
                    Text(part.label + " · " + part.percentage, style = MaterialTheme.typography.bodyMedium,
                        color = p.textSecondary)
                    Text(amount, style = MaterialTheme.typography.labelLarge, color = p.textPrimary)
                }
                TripProgressIndicator(
                    progress = part.fraction,
                    description = "${part.label} · $total 중 $amount · ${part.percentage}"
                )
            }
        }
    }
}

@Composable
private fun ExpenseListRow(
    item: ExpenseEntity,
    place: String?,
    baseCurrency: String,
    outsideRange: Boolean,
    enabled: Boolean,
    onSplit: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val p = TripDesign.palette
    val category = ExpenseCategory.valueOf(item.category).label
    val time = item.occurredAtLocal.substringAfter("T").take(5)
    val linkedPlace = place?.takeIf { it.isNotBlank() }
    Column(
        modifier = Modifier.padding(top = TripSpacing.xxs),
        verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
    ) {
        ExpenseAmountLine(
            title = linkedPlace ?: category,
            amount = displayMoney(item.amountDecimal, item.currencyCode),
            details = if (linkedPlace == null) time else "$category · $time"
        )
        if (item.note.isNotBlank()) {
            Text(item.note, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
        }
        if (outsideRange) {
            Text(
                "정산 범위 초과 · 지출 합계에서 제외",
                style = MaterialTheme.typography.bodyMedium, color = p.warning
            )
        } else if (item.currencyCode != baseCurrency) {
            val converted = remember(item, baseCurrency) {
                convertedMinor(item, baseCurrency, item.rateToBaseDecimal)
            }
            Text(
                if (converted == null) "환산 필요 · 지출 합계에서 제외" else
                    displayMinor(converted, baseCurrency) + " · 환율 " + item.rateToBaseDecimal +
                        " · " + item.rateDate?.let { tripDateLabel(it) }.orEmpty() + " · " + item.rateSource.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = if (converted == null) p.warning else p.textSecondary
            )
        }
        val touch = Modifier.heightIn(min = TripSizes.minimumTouchTarget)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
        ) {
            if (!outsideRange || item.currencyCode != baseCurrency) {
                TextButton(onClick = onSplit, enabled = enabled, modifier = touch) { Text("환율·분담") }
            }
            TextButton(onClick = onEdit, enabled = enabled, modifier = touch) { Text("편집", color = p.textPrimary) }
            TextButton(onClick = onDelete, enabled = enabled, modifier = touch) { Text("삭제", color = p.error) }
        }
    }
}

@Composable
internal fun ExpenseAmountLine(title: String, amount: String, details: String? = null) {
    val p = TripDesign.palette
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val largeText = LocalDensity.current.fontScale >= 1.4f
        if (maxWidth < 280.dp || largeText || amount.length > 14 || title.length > 16) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = p.textPrimary)
                if (details != null) {
                    Text(details, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                }
                Text(amount, Modifier.fillMaxWidth(), textAlign = TextAlign.End,
                    style = MaterialTheme.typography.titleMedium, color = p.textPrimary)
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                    Text(title, Modifier.align(Alignment.CenterVertically),
                        style = MaterialTheme.typography.titleSmall, color = p.textPrimary)
                    if (details != null) {
                        Text(details, Modifier.align(Alignment.CenterVertically),
                            style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                    }
                }
                Text(amount, textAlign = TextAlign.End, style = MaterialTheme.typography.titleMedium, color = p.textPrimary)
            }
        }
    }
}
