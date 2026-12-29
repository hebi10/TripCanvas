package com.hebi.tripcanvas.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import com.hebi.tripcanvas.domain.settlementPreview
import com.hebi.tripcanvas.ui.TripPageFrame
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class ReviewAction { Confirm, Revoke }

internal fun settlementReviewTimeLabel(millis: Long, zoneId: String): String {
    val local = Instant.ofEpochMilli(millis).atZone(ZoneId.of(zoneId))
    val date = tripDateLabel(local.toLocalDate().toString())
    val time = local.format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT))
    return "$date $time · ${tripZoneLabel(local)}"
}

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
    val savedReview = confirmation
    val confirmed = summary != null && savedReview?.fingerprint == summary.fingerprint
    var busy by remember { mutableStateOf(false) }
    var failedAction by remember(tripId, summary?.fingerprint, savedReview) {
        mutableStateOf<ReviewAction?>(null)
    }

    fun updateReview(action: ReviewAction) {
        if (busy || summary == null) return
        if (action == ReviewAction.Confirm && (!summary.readyToConfirm || confirmed)) return
        if (action == ReviewAction.Revoke && savedReview == null) return
        busy = true
        failedAction = null
        scope.launch {
            try {
                when (action) {
                    ReviewAction.Confirm -> finance.confirm(tripId)
                    ReviewAction.Revoke -> finance.revokeConfirmation(tripId)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                failedAction = action
            } finally {
                busy = false
            }
        }
    }

    TripPageFrame(
        title = "동행자 정산", onBack = onBack, contentSpacing = TripSpacing.sm,
        tripName = trip?.title,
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
                        confirmed -> "검토 완료"
                        else -> "검토 완료로 표시"
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy && report.readyToConfirm && !confirmed,
                    onClick = { updateReview(ReviewAction.Confirm) }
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
            failedAction?.let { action ->
                TripErrorState(
                    title = "정산 검토 오류",
                    description = when (action) {
                        ReviewAction.Confirm -> "검토 완료를 기록하지 못했습니다."
                        ReviewAction.Revoke -> "검토 완료를 취소하지 못했습니다."
                    },
                    onRetry = { updateReview(action) }
                )
            }
            if (savedReview != null && !confirmed) {
                TripStatusTag("내역 변경 · 재검토 필요", TripStatusTone.Warning)
            }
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
                            if (outsideRange.isEmpty()) "미완료 지출은 정산에서 제외했어요. 환율과 분담을 입력한 후 정산 내역을 검토해 주세요."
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
                                        expenseDateTimeLabel(entry.occurredAtLocal) + " · " +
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
            ExpenseOverviewLayout(
                overview = {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = palette.surfaceSubtle
                    ) {
                        Column(
                            Modifier.padding(TripSpacing.md),
                            verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
                        ) {
                            TripSectionHeading(
                                title = "정산 제안 " + report.transfers.size + "건",
                                supportingText = "분담 확정 ${report.includedExpenses}건 · 기본 통화 ${current.currencyCode}"
                            )
                            if (report.transfers.isEmpty()) {
                                Text(
                                    text = when {
                                        entries.isEmpty() -> "지출 내역에서 지출을 추가해 주세요."
                                        pending > 0 -> "미완료 지출을 확인하면 정산 금액을 다시 계산합니다."
                                        else -> "현재 정산할 금액이 없습니다."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textSecondary
                                )
                            }
                            report.transfers.forEachIndexed { index, transfer ->
                                if (index > 0) TripDivider()
                                val from = balancesById.getValue(transfer.fromParticipantId).displayName
                                val to = balancesById.getValue(transfer.toParticipantId).displayName
                                val amount = displayMinor(transfer.amountMinor, report.baseCurrencyCode)
                                Column(
                                    modifier = Modifier.clearAndSetSemantics {
                                        contentDescription = "보낼 사람 $from, 받을 사람 $to, 보낼 금액 $amount"
                                    },
                                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
                                ) {
                                    Text("$from → $to", style = MaterialTheme.typography.titleSmall,
                                        color = palette.textPrimary)
                                    Text(amount, style = MaterialTheme.typography.headlineSmall,
                                        color = palette.textPrimary)
                                }
                            }
                            Text("실제 송금은 진행되지 않습니다.", style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary)
                            if (savedReview != null && confirmed) {
                                Text(
                                    "검토 완료 시각 " +
                                        settlementReviewTimeLabel(savedReview.confirmedAtMillis, current.timeZoneId),
                                    style = MaterialTheme.typography.bodySmall, color = palette.textSecondary
                                )
                            }
                            savedReview?.let { review ->
                                settlementPreview(current, report, review)?.let { preview ->
                                    SettlementSharing(tripId, finance, preview, enabled = !busy)
                                }
                            }
                        }
                    }
                    if (savedReview != null) {
                        TripSecondaryButton(
                            label = "검토 완료 취소",
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy,
                            onClick = { updateReview(ReviewAction.Revoke) }
                        )
                    }
                },
                history = {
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
                    if (pending == 0 && entries.isNotEmpty()) {
                        TripSectionHeading("지출별 환율·분담 검토")
                        entries.forEach { entry -> SettlementExpenseLink(entry, onExpenseSplit) }
                    }
                }
            )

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
            expenseDateTimeLabel(expense.occurredAtLocal) + " · " +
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
