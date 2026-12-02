package com.hebi.tripcanvas.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.heightIn
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.style.TextOverflow
import com.hebi.tripcanvas.data.ExpenseRepository
import com.hebi.tripcanvas.data.PlaceRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.ExpenseEntity
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripProgressIndicator
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.responsive.TripAdaptiveContainer
import com.hebi.tripcanvas.designsystem.responsive.TripWindowWidth
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.ExpenseCategory
import com.hebi.tripcanvas.domain.calculateExpenseTotals
import com.hebi.tripcanvas.domain.budgetUsageProgress
import com.hebi.tripcanvas.domain.displayMoney
import com.hebi.tripcanvas.domain.validateMoney
import com.hebi.tripcanvas.ui.TripPageFrame
import java.math.BigDecimal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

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
    var showBudgetEditor by remember { mutableStateOf(false) }
    var budgetInput by remember { mutableStateOf("") }
    var budgetCurrency by remember { mutableStateOf("") }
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
    val placeNames = savedPlaces.associate { it.id to it.name }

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
        onBack = onBack,
        contentSpacing = TripSpacing.sm,
        bottomAction = {
            TripPrimaryButton(label = "지출 추가", modifier = Modifier.fillMaxWidth(),
                enabled = trip != null && state is ExpenseListState.Ready && !working, onClick = onNew)
        }
    ) {
        val current = trip
        if (current == null) {
            TripLoadingState("여행 정보를 불러오는 중")
        } else {
            TripSectionHeading(
                title = current.title,
                supportingText = "기본 통화 " + current.currencyCode
            )
            when (val result = state) {
                ExpenseListState.Loading -> TripLoadingState("지출 내역을 불러오는 중")
                ExpenseListState.Failed -> TripErrorState(
                    title = "지출 내역을 불러오지 못했습니다",
                    description = "기기 저장소를 확인해 주세요.",
                    onRetry = { refresh++ }
                )
                is ExpenseListState.Ready -> {
                    val totals = calculateExpenseTotals(result.expenses, current.currencyCode)
                    val activeBudget = budget?.takeIf { it.currencyCode == current.currencyCode }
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
                    TripSectionHeading(title = "예산 현황")
                    TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(TripSpacing.sm),
                            verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("지출 합계", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = p.textSecondary)
                                TextButton(onClick = {
                                    budgetCurrency = current.currencyCode
                                    budgetInput = activeBudget?.amountDecimal.orEmpty()
                                    budgetError = null
                                    showBudgetEditor = true
                                }, modifier = Modifier.heightIn(min = TripSizes.minimumTouchTarget)) {
                                    Text("예산 설정·변경", color = p.textPrimary)
                                }
                            }
                            Text(spentValue, style = MaterialTheme.typography.headlineMedium, color = p.textPrimary)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(TripSpacing.md),
                                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                            ) {
                                ExpenseSummaryMetric("총예산", budgetValue)
                                ExpenseSummaryMetric("잔액", remainingValue, warning = remaining?.signum() == -1)
                            }
                            if (usage != null) {
                                Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                                    ) {
                                        Text(
                                            "예산 사용률",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = p.textSecondary
                                        )
                                        Text(
                                            usage.percentage +
                                                if (usage.overBudget) " · 예산 초과" else "",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (usage.overBudget) p.warning else p.textPrimary
                                        )
                                    }
                                    TripProgressIndicator(
                                        progress = usage.fraction,
                                        description = "예산 사용률 ${usage.percentage}" +
                                            if (usage.overBudget) " · 예산 초과" else "",
                                        warning = usage.overBudget
                                    )
                                }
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
                            if (budget != null && activeBudget == null) {
                                Text(
                                    "기존 예산 " + displayMoney(
                                        budget!!.amountDecimal, budget!!.currencyCode
                                    ) + " · 현재 기본 통화와 달라 비교하지 않습니다.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = p.textSecondary
                                )
                            }
                            Text("환산 가능한 지출만 합산합니다.",
                                style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                        }
                    }
                    if (totals.unconvertedByCurrency.isNotEmpty()) {
                        TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(TripSpacing.xs), verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
                                Text("환산 필요", style = MaterialTheme.typography.titleSmall, color = p.warning)
                                Text("환율 없는 지출은 합계·예산에서 제외합니다.",
                                    style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                                totals.unconvertedByCurrency.forEach { (code, amount) ->
                                    Text(displayMoney(amount.toPlainString(), code),
                                        style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                                }
                            }
                        }
                    }
                     TripSectionHeading(
                        title = "지출 " + result.expenses.size + "건",
                        supportingText = "날짜별 내역 · 환율 스냅샷과 분담 상태는 지출별로 관리합니다."
                    )
                    if (result.expenses.isEmpty()) {
                        TripEmptyState(
                            title = "기록한 지출이 없습니다",
                            description = "첫 지출을 추가해 보세요.",
                            actionLabel = null
                        )
                    } else {
                        result.expenses.groupBy { it.occurredAtLocal.substringBefore("T") }
                            .forEach { (date, rows) ->
                                Text(
                                    date,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = p.textPrimary
                                )
                                rows.forEach { item ->
                                    TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                                        Column(
                                            modifier = Modifier.padding(TripSpacing.sm),
                                            verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
                                        ) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
                                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
                                                    Text(ExpenseCategory.valueOf(item.category).label,
                                                        style = MaterialTheme.typography.titleMedium, color = p.textPrimary)
                                                    Text(item.occurredAtLocal.substringAfter("T").take(5),
                                                        style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                                                }
                                                Text(displayMoney(item.amountDecimal, item.currencyCode),
                                                    modifier = Modifier.weight(1f),
                                                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                                    style = MaterialTheme.typography.titleMedium, color = p.textPrimary)
                                            }
                                            item.placeId?.let(placeNames::get)?.let { place ->
                                                Text(place, color = p.textSecondary)
                                            }
                                            if (item.note.isNotEmpty()) {
                                                Text(item.note, color = p.textSecondary)
                                            }
                                            if (item.rateToBaseDecimal != null) {
                                                Text(
                                                    "환율 " + item.rateToBaseDecimal +
                                                        " · " + item.rateDate.orEmpty() +
                                                        " · " + item.rateSource.orEmpty(),
                                                    color = p.textSecondary
                                                )
                                            } else if (item.currencyCode != current.currencyCode) {
                                                Text("환산 필요", color = p.textSecondary)
                                            }
                                            FlowRow(horizontalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
                                                TextButton(onClick = { onSplit(item.id) },
                                                    modifier = Modifier.heightIn(min = TripSizes.minimumTouchTarget)) {
                                                    Text("환율·분담", color = p.textPrimary)
                                                }
                                                TextButton(onClick = { onEdit(item.id) },
                                                    modifier = Modifier.heightIn(min = TripSizes.minimumTouchTarget)) {
                                                    Text("편집", color = p.textPrimary)
                                                }
                                                TextButton(onClick = { deleteTarget = item },
                                                    modifier = Modifier.heightIn(min = TripSizes.minimumTouchTarget)) {
                                                    Text("삭제", color = p.error)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                    }
                }
            }
            if (actionError != null) {
                TripErrorState(
                    title = "경비 저장 오류",
                    description = requireNotNull(actionError),
                    onRetry = { actionError = null }
                )
            }
            TripSectionHeading(
                title = "동행자·정산",
                supportingText = "참가자 관리와 비용 정산은 별도로 확인할 수 있습니다."
            )
            TripSecondaryButton(
                label = "동행자 정산",
                onClick = onSettlement,
                modifier = Modifier.fillMaxWidth()
            )
            TripSecondaryButton(
                label = "동행자 관리",
                onClick = onParticipants,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    if (showBudgetEditor && trip != null) {
        val current = requireNotNull(trip)
        val currencyChanged = current.currencyCode != budgetCurrency
        AlertDialog(
            onDismissRequest = { if (!working) showBudgetEditor = false },
            title = { Text("총예산 · " + budgetCurrency) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                    TripTextField(
                        value = budgetInput,
                        onValueChange = { budgetInput = it; budgetError = null },
                        label = "총예산",
                        supportingText = budgetError ?: "기본 통화의 양수 금액",
                        isError = budgetError != null
                    )
                    Text(
                        if (currencyChanged) "기본 통화가 바뀌었습니다. 예산 편집을 다시 열어 주세요."
                        else "예산이 다른 통화로 저장되어 있어도 기존 값을 자동 환산하지 않습니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = p.textSecondary
                    )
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
            shape = RectangleShape,
            containerColor = p.surface
        )
    }

    deleteTarget?.let { item ->
        TripConfirmDialog(
            title = "지출 삭제",
            message = displayMoney(item.amountDecimal, item.currencyCode) +
                " 지출을 삭제하시겠습니까? 삭제 후에는 복원할 백업이 없다면 되돌릴 수 없습니다.",
            confirmLabel = "지출 삭제",
            destructive = true,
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
    modifier: Modifier = Modifier,
    warning: Boolean = false
) {
    val p = TripDesign.palette
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = p.textSecondary
        )
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            color = if (warning) p.warning else p.textPrimary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}
