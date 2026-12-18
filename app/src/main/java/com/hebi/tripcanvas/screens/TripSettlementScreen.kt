package com.hebi.tripcanvas.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.hebi.tripcanvas.data.ExpenseRepository
import com.hebi.tripcanvas.data.TripFinanceRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.ExpenseEntity
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripStatusTag
import com.hebi.tripcanvas.designsystem.components.TripStatusTone
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.components.TripViewSwitch
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.ExpenseCategory
import com.hebi.tripcanvas.domain.SettlementSummary
import com.hebi.tripcanvas.domain.calculateSettlement
import com.hebi.tripcanvas.domain.convertedMinor
import com.hebi.tripcanvas.domain.displayMinor
import com.hebi.tripcanvas.ui.TripPageFrame
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun TripSettlementScreen(
    tripId: String,
    trips: TripRepository,
    expenses: ExpenseRepository,
    finance: TripFinanceRepository,
    onBack: () -> Unit,
    onParticipants: () -> Unit,
    onExpenseSplit: (String) -> Unit,
    onExpenses: (() -> Unit)? = null
) {
    val palette = TripDesign.palette
    val scope = rememberCoroutineScope()
    val trip by remember(trips, tripId) { trips.observeTrip(tripId) }
        .collectAsState(initial = null)
    val participants by remember(finance, tripId) { finance.participants(tripId) }
        .collectAsState(initial = null)
    val expensesState by remember(expenses, tripId) { expenses.observe(tripId) }
        .collectAsState(initial = null)
    val shares by remember(finance, tripId) { finance.shares(tripId) }
        .collectAsState(initial = null)
    val confirmation by remember(finance, tripId) { finance.confirmation(tripId) }
        .collectAsState(initial = null)
    val entries = expensesState.orEmpty()
    val people = participants.orEmpty()
    val baseCurrency = trip?.currencyCode
    val calculation: Result<SettlementSummary>? = remember(baseCurrency, participants, expensesState, shares) {
        if (baseCurrency == null || participants == null || expensesState == null || shares == null) {
            null
        } else try {
            Result.success(calculateSettlement(baseCurrency, people, entries, shares.orEmpty()))
        } catch (overflow: ArithmeticException) {
            // Separate allocations may fit while the sum for a single participant does not.
            Result.failure(overflow)
        }
    }
    val summary = calculation?.getOrNull()
    var showReview by rememberSaveable(tripId) { mutableStateOf(false) }
    var selectedPerson by rememberSaveable(tripId) { mutableStateOf<String?>(null) }
    val confirmed = summary != null && confirmation?.fingerprint == summary.fingerprint
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    TripPageFrame(
        title = "동행자 정산", onBack = onBack, contentSpacing = TripSpacing.sm,
        trailingActions = {
            TextButton(onClick = onParticipants, enabled = !busy) {
                Text("동행자 관리")
            }
        },
        viewSwitcher = if (onExpenses == null) null else {
            {
                TripViewSwitch(
                    firstLabel = "지출 내역", secondLabel = "동행자 정산",
                    secondSelected = true, onFirst = onExpenses, onSecond = {}
                )
            }
        },
        bottomAction = {
            summary?.let { report ->
                TripPrimaryButton(
                    label = when {
                        busy -> "처리 중"
                        confirmed -> "확인 완료"
                        else -> "현재 정산 내역 확인"
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy && report.readyToConfirm && !confirmed,
                    onClick = {
                        busy = true; error = null
                        scope.launch {
                            try {
                                finance.confirm(tripId)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failed: Exception) {
                                error = failed.message ?: "정산을 완료할 수 없습니다."
                            } finally { busy = false }
                        }
                    }
                )
            }
        }
    ) {
        val current = trip
        if (calculation?.isFailure == true) {
            TripErrorState(
                title = "정산 합계가 계산 범위를 넘습니다",
                description = "동행자별로 합산할 수 있는 금액을 넘었습니다. 지출 내역에서 금액과 환율을 확인해 주세요.",
                actionLabel = if (onExpenses == null) "이전 화면으로" else "지출 내역 확인",
                onRetry = onExpenses ?: onBack
            )
        } else if (current == null || summary == null) {
            TripLoadingState("여행과 경비 정보를 불러오는 중")
        } else {
            val report = summary
            val pending = report.unconverted + report.unallocated
            val outsideRange = remember(entries, report.unconverted, report.baseCurrencyCode) {
                if (report.unconverted == 0) emptySet() else entries.asSequence()
                    .filter { it.exceedsSettlementRange(report.baseCurrencyCode) }
                    .map { it.id }.toSet()
            }
            val balancesById = remember(report) { report.balances.associateBy { it.participantId } }
            val sharesByExpense = remember(shares) { shares.orEmpty().groupBy { it.expenseId } }
            TripSectionHeading(
                title = current.title,
                supportingText = "기본 통화 " + current.currencyCode
            )
            if (people.isEmpty()) {
                TripEmptyState("등록한 동행자가 없습니다", "동행자 관리에서 결제자와 분담 대상을 등록해 주세요.")
            }
            if (pending > 0) {
                TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(TripSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                    ) {
                        TripStatusTag("정산 보류", TripStatusTone.Warning)
                        val needRate = report.unconverted - outsideRange.size
                        Text(
                            buildList {
                                if (outsideRange.isNotEmpty()) add("정산 범위 초과 ${outsideRange.size}건")
                                if (needRate > 0 || outsideRange.isEmpty()) add("환산 필요 ${needRate}건")
                                if (report.unallocated > 0 || outsideRange.isEmpty()) add("결제자·분담 미완료 ${report.unallocated}건")
                            }.joinToString(" · "),
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.textPrimary
                        )
                        Text(
                            if (outsideRange.isEmpty()) "미완료 지출은 정산에서 제외했어요. 환율과 분담을 입력한 후 정산을 확인해 주세요."
                            else "위 지출은 정산에서 제외했어요. 금액과 환율을 확인해 주세요.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                        if (outsideRange.isNotEmpty() && onExpenses != null) {
                            TripSecondaryButton(
                                label = "지출 내역에서 금액 확인",
                                onClick = onExpenses,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        TripSecondaryButton(
                            label = if (showReview) "검토 목록 접기" else "지출별 환율·분담 검토",
                            onClick = { showReview = !showReview },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (showReview) {
                            entries.forEach { entry ->
                                if (entry.id in outsideRange) {
                                    Text(
                                        entry.occurredAtLocal.substringBefore("T") + " · " +
                                            entry.amountDecimal + " " + entry.currencyCode + " · 정산 범위 초과",
                                        color = palette.warning
                                    )
                                    return@forEach
                                }
                                val reason = when {
                                    convertedMinor(entry, report.baseCurrencyCode, entry.rateToBaseDecimal) == null ->
                                        "환산 필요"
                                    entry.payerParticipantId == null ||
                                        entry.payerParticipantId !in balancesById -> "결제자 확인"
                                    sharesByExpense[entry.id].isNullOrEmpty() ||
                                        sharesByExpense[entry.id].orEmpty().any {
                                            it.baseCurrencyCode != report.baseCurrencyCode
                                        } -> "분담 확인"
                                    else -> null
                                }
                                SettlementExpenseLink(entry, onExpenseSplit, reason)
                            }
                        }
                    }
                }
            }
            TripSectionHeading(
                title = "정산 제안 " + report.transfers.size + "건",
                supportingText = "분담을 확정한 ${report.includedExpenses}건 기준"
            )
            if (report.transfers.isEmpty()) {
                Text(
                    text = when {
                        entries.isEmpty() -> "지출 내역에서 지출을 추가해 주세요."
                        pending > 0 -> "미완료 지출을 확인하면 정산 금액을 다시 계산합니다."
                        else -> "현재 정산할 금액이 없습니다."
                    },
                    color = palette.textSecondary
                )
            } else {
                TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(TripSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
                    ) {
                        Text("보낼 사람 → 받을 사람", style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary)
                        report.transfers.forEachIndexed { index, transfer ->
                            if (index > 0) TripDivider()
                            val from = balancesById.getValue(transfer.fromParticipantId).displayName
                            val to = balancesById.getValue(transfer.toParticipantId).displayName
                            ExpenseAmountLine(
                                title = "$from → $to",
                                amount = displayMinor(transfer.amountMinor, report.baseCurrencyCode)
                            )
                        }
                        Text("실제 송금은 진행되지 않습니다.", style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary)
                    }
                }
            }
            if (report.balances.isNotEmpty()) {
                TripSectionHeading("참가자별 지불·부담")
                TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(TripSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
                    ) {
                        report.balances.forEachIndexed { index, balance ->
                            if (index > 0) TripDivider()
                            val net = balance.netMinor
                            val currency = report.baseCurrencyCode
                            val id = balance.participantId
                            val expanded = selectedPerson == id
                            ExpenseAmountLine(
                                title = balance.displayName,
                                amount = when {
                                    net > 0 -> "받을 금액 " + displayMinor(net, currency)
                                    net < 0 -> "낼 금액 " + displayMinor(-net, currency)
                                    else -> "정산 차액 없음"
                                }
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(TripSpacing.md),
                                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                            ) {
                                Text("지불 " + displayMinor(balance.paidMinor, currency),
                                    style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                                Text("부담 " + displayMinor(balance.owedMinor, currency),
                                    style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                            }
                            TextButton(onClick = { selectedPerson = if (expanded) null else id }) {
                                Text(if (expanded) "관련 지출 접기" else "관련 지출 보기")
                            }
                            if (expanded) {
                                val linked = entries.filter { item ->
                                    item.payerParticipantId == id ||
                                        sharesByExpense[item.id].orEmpty().any { it.participantId == id }
                                }
                                if (linked.isEmpty()) {
                                    Text("연결된 지출이 없습니다.", color = palette.textSecondary)
                                }
                                linked.forEach { entry -> SettlementExpenseLink(entry, onExpenseSplit) }
                            }
                        }
                    }
                }
            }
            TripSectionHeading(
                title = when {
                    confirmed -> "정산 완료 확인"
                    confirmation != null -> "내역 변경 · 재확인 필요"
                    else -> "정산 검토 중"
                },
                supportingText = if (confirmed) {
                    val date = confirmation!!.confirmedAtMillis
                    val zone = ZoneId.of(current.timeZoneId)
                    "확인 시각 " + DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                        .withZone(zone).format(Instant.ofEpochMilli(date)) + " · " + zone.id
                } else if (entries.isEmpty()) "정산할 지출이 없습니다."
                else "현재 지출 내역을 기준으로 다시 계산했습니다."
            )
            if (error != null) {
                TripErrorState(
                    title = "정산 확인 오류",
                    description = requireNotNull(error),
                    onRetry = { error = null }
                )
            }
            if (confirmation != null) {
                TripSecondaryButton(
                    label = "정산 완료 표시 철회",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    onClick = {
                        busy = true; error = null
                        scope.launch {
                            try {
                                finance.revokeConfirmation(tripId)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failed: Exception) {
                                error = "정산 상태 변경에 실패했습니다."
                            } finally { busy = false }
                        }
                    }
                )
            }
            if (pending == 0 && entries.isNotEmpty()) {
                TripSectionHeading("지출별 환율·분담 검토")
                entries.forEach { entry -> SettlementExpenseLink(entry, onExpenseSplit) }
            }

        }
    }
}

@Composable
private fun SettlementExpenseLink(
    expense: ExpenseEntity,
    onExpenseSplit: (String) -> Unit,
    reason: String? = null
) {
    val p = TripDesign.palette
    Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
        Text(
            expense.occurredAtLocal.replace("T", " ").take(16) + " · " +
                ExpenseCategory.valueOf(expense.category).label + reason?.let { " · $it" }.orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            color = if (reason == null) p.textSecondary else p.warning
        )
        TripSecondaryButton(
            label = expense.amountDecimal + " " + expense.currencyCode + " · 환율·분담 설정",
            modifier = Modifier.fillMaxWidth(),
            onClick = { onExpenseSplit(expense.id) }
        )
    }
}
