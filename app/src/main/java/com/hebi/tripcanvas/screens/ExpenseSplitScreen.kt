package com.hebi.tripcanvas.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import com.hebi.tripcanvas.data.ExpenseRepository
import com.hebi.tripcanvas.data.TripFinanceRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.designsystem.components.TripChoiceChip
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.ExpenseCategory
import com.hebi.tripcanvas.domain.ExpenseReview
import com.hebi.tripcanvas.domain.amountDifference
import com.hebi.tripcanvas.domain.recentRates
import com.hebi.tripcanvas.domain.SplitMode
import com.hebi.tripcanvas.domain.convertedMinor
import com.hebi.tripcanvas.domain.displayMinor
import com.hebi.tripcanvas.domain.displayMoney
import com.hebi.tripcanvas.domain.hasObsoleteFinance
import com.hebi.tripcanvas.domain.participantLabels
import com.hebi.tripcanvas.domain.resolveExpenseShares
import com.hebi.tripcanvas.domain.validCurrency
import com.hebi.tripcanvas.domain.validateExchangeRate
import com.hebi.tripcanvas.ui.TripPageFrame
import java.math.BigDecimal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun canSaveRateOnly(draftRate: String?, estimate: Long?): Boolean =
    !draftRate.isNullOrBlank() && estimate != null && estimate > 0L

@Composable
fun ExpenseSplitScreen(
    tripId: String,
    expenseId: String,
    trips: TripRepository,
    expenses: ExpenseRepository,
    finance: TripFinanceRepository,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onParticipants: () -> Unit
) {
    val palette = TripDesign.palette
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val trip by remember(trips, tripId) { trips.observeTrip(tripId) }
        .collectAsState(initial = null)
    val expense by remember(expenses, tripId, expenseId) {
        expenses.observeItem(tripId, expenseId)
    }.collectAsState(initial = null)
    val participants by remember(finance, tripId) {
        finance.participants(tripId)
    }.collectAsState(initial = null)
    val people = participants.orEmpty()
    val labels = remember(people) { participantLabels(people) }
    val shares by remember(finance, expenseId) {
        finance.expenseShares(expenseId)
    }.collectAsState(initial = null)
    val history by remember(expenses, tripId) { expenses.observe(tripId) }
        .collectAsState(initial = emptyList())
    val baseCurrency = trip?.currencyCode
    var hydratedCurrency by rememberSaveable(expenseId) { mutableStateOf<String?>(null) }
    val hydrated = baseCurrency != null && hydratedCurrency == baseCurrency
    var rate by rememberSaveable(expenseId) { mutableStateOf("") }
    var rateDate by rememberSaveable(expenseId) { mutableStateOf("") }
    var payerId by rememberSaveable(expenseId) { mutableStateOf("") }
    var chosen by rememberSaveable(expenseId) { mutableStateOf<List<String>>(emptyList()) }
    var mode by rememberSaveable(expenseId) { mutableStateOf(SplitMode.EQUAL) }
    var values by rememberSaveable(expenseId) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var saving by remember { mutableStateOf(false) }
    var review by remember(expenseId, baseCurrency) { mutableStateOf<ExpenseReview?>(null) }
    var showClearObsolete by remember(expenseId, baseCurrency) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(expense?.id, shares, baseCurrency) {
        val current = expense
        val prior = shares
        if (!hydrated && current != null && prior != null && baseCurrency != null) {
            val sameBase = current.baseCurrencyCode == baseCurrency
            rate = current.rateToBaseDecimal.takeIf { sameBase }.orEmpty()
            rateDate = current.rateDate.takeIf { sameBase } ?: current.occurredAtLocal.substringBefore("T")
            payerId = current.payerParticipantId.orEmpty()
            chosen = prior.map { it.participantId }
            mode = SplitMode.EQUAL
            values = emptyMap()
            if (prior.isNotEmpty()) {
                mode = SplitMode.entries.firstOrNull {
                    it.name == prior.first().splitMode
                } ?: SplitMode.AMOUNT
                val digits = validCurrency(prior.first().baseCurrencyCode)?.defaultFractionDigits ?: 0
                values = prior.filter { mode == SplitMode.PERCENT || it.baseCurrencyCode == baseCurrency }
                    .associate {
                        it.participantId to it.enteredValue.ifEmpty {
                            if (mode == SplitMode.AMOUNT) BigDecimal.valueOf(it.amountMinor, digits).toPlainString()
                            else ""
                        }
                    }
            }
            hydratedCurrency = baseCurrency
        }
    }

    val current = expense
    val tripInfo = trip
    val ready = current != null && tripInfo != null && hydrated && participants != null && shares != null
    val snapshot = if (ready && current != null && baseCurrency != null) {
        ExpenseReview(current, baseCurrency, shares.orEmpty(), people)
    } else null
    val rates = remember(history, current, baseCurrency) {
        if (current == null || baseCurrency == null) emptyList() else recentRates(history, current, baseCurrency)
    }
    val foreign = current != null && baseCurrency != null && current.currencyCode != baseCurrency
    val draftDate = rateDate.trim().takeIf { foreign }
    val draftRate = if (draftDate == null) null else {
        runCatching { validateExchangeRate(rate, draftDate) }.getOrNull()
    }
    val estimate = if (current != null && baseCurrency != null) {
        convertedMinor(
            current.copy(
                baseCurrencyCode = baseCurrency,
                rateToBaseDecimal = draftRate,
                rateDate = draftDate,
                rateSource = if (draftRate != null) "사용자 입력" else null
            ),
            baseCurrency,
            draftRate
        )
    } else null
    val rateOnlyReady = ready && foreign && canSaveRateOnly(draftRate, estimate)
    val previousBase = current?.baseCurrencyCode
    val previousShares = shares.orEmpty().takeIf {
        current != null && previousBase == baseCurrency && current.rateToBaseDecimal == draftRate &&
            current.rateDate == draftDate
    }.orEmpty()
    val preview = if (ready && estimate != null && baseCurrency != null &&
        chosen.size in 1..100 && chosen.all { it in labels }
    ) {
        runCatching {
            resolveExpenseShares(
                estimate, mode, chosen.map { id -> id to values[id].orEmpty() },
                baseCurrency, previousShares
            )
        }.getOrNull()
    } else null

    BackHandler(enabled = saving) {}
    TripPageFrame(
        title = "환율·분담 설정",
        onBack = { if (!saving) onBack() },
        contentSpacing = TripSpacing.sm,
        bottomAction = {
            if (ready && baseCurrency != null && validCurrency(baseCurrency) != null) {
                TripPrimaryButton(
                    label = if (saving) "저장 중" else "결제자·분담 확정",
                    enabled = !saving && payerId in labels && preview != null,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (!saving && payerId in labels && preview != null) {
                            saving = true
                            error = null
                            scope.launch {
                                try {
                                    finance.saveAllocation(
                                        tripId, expenseId, payerId, rate, rateDate, mode,
                                        chosen.map { id -> id to values[id].orEmpty() },
                                        expectedBaseCurrency = baseCurrency, expected = snapshot
                                    )
                                    onSaved()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failed: Exception) {
                                    error = failed.message ?: "금액 합계를 확인해 주세요."
                                    saving = false
                                }
                            }
                        }
                    }
                )
            }
        }
    ) {
        if (current == null || tripInfo == null || !ready) {
            TripLoadingState("지출 정보를 확인하는 중")
        } else if (validCurrency(tripInfo.currencyCode) == null) {
            TripErrorState(
                title = "기본 통화를 확인해 주세요",
                description = "여행 편집에서 금액을 표시할 수 있는 기본 통화를 선택한 뒤 환율과 분담을 설정해 주세요."
            )
        } else {
            TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(TripSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    Text(
                        ExpenseCategory.valueOf(current.category).label + " · " +
                            current.occurredAtLocal.replace("T", " ").take(16),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                    Text(displayMoney(current.amountDecimal, current.currencyCode),
                        style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                    Text("기본 통화 " + tripInfo.currencyCode, style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary)
                }
            }
            if (previousBase != null && previousBase != tripInfo.currencyCode) {
                Text(
                    "이전에 저장한 환율과 분담 금액은 $previousBase 기준입니다. 현재 기본 통화에 맞게 확인해 주세요.",
                    color = palette.warning
                )
            }
            if (foreign) {
                TripSectionHeading(
                    title = "환율 스냅샷",
                    supportingText = "1 " + current.currencyCode + "당 " + tripInfo.currencyCode +
                        " 금액을 입력해 주세요. 이 지출에만 적용합니다."
                )
                val invalidRate = rate.isNotBlank() && draftRate == null
                TripTextField(
                    value = rate,
                    onValueChange = { rate = it; error = null },
                    label = "환율 *",
                    placeholder = "예: 1350.25",
                    supportingText = if (invalidRate) "환율은 0보다 크고 10억 이하로 입력해 주세요. 소수점은 최대 10자리입니다."
                        else "수동 입력 · 소수점 최대 10자리",
                    isError = invalidRate,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                if (rates.isNotEmpty()) {
                    Text("이 여행에 저장한 환율 · " + tripDateLabel(rates.first().date),
                        style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                        rates.forEach { suggestion ->
                            TripChoiceChip(
                                label = "${suggestion.rate} ${tripInfo.currencyCode} 적용",
                                selected = suggestion.rate == draftRate && suggestion.date == draftDate,
                                enabled = !saving,
                                onClick = {
                                    rate = suggestion.rate
                                    rateDate = suggestion.date
                                    error = null
                                }
                            )
                        }
                    }
                }
                TripDateField(
                    label = "환율 기준일 *",
                    date = rateDate,
                    error = if (rateDate.isBlank()) "기준일을 선택해 주세요." else null,
                    onDateSelected = { rateDate = it; error = null }
                )
                Text(
                    when {
                        draftRate == null -> "환산 필요 · 환율과 기준일을 확인해 주세요."
                        estimate == null -> "환산 금액이 정산 범위를 넘습니다. 지출 금액과 환율을 확인해 주세요."
                        estimate <= 0 -> "환산한 금액이 0입니다. 지출 금액과 환율을 확인해 주세요."
                        else -> "환산 예정 " + displayMinor(estimate, tripInfo.currencyCode)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = if (rateOnlyReady) palette.textPrimary else palette.warning
                )
                TripSecondaryButton(
                    label = if (shares.isNullOrEmpty()) "환율만 저장" else "환율 변경 및 분담 재계산",
                    enabled = !saving && rateOnlyReady && snapshot != null,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { review = snapshot }
                )
            } else if (estimate == null) {
                Text("정산 범위를 넘는 금액입니다. 지출 내역에서 금액을 수정해 주세요.", color = palette.warning)
            } else {
                Text(
                    "기본 통화 지출로 별도 환율이 필요하지 않습니다.",
                    color = palette.textSecondary
                )
            }
            TripSectionHeading(
                title = "결제자",
                supportingText = "실제로 결제한 한 명을 선택해 주세요."
            )
            if (people.isEmpty()) Text("먼저 동행자를 등록해 주세요.", color = palette.textSecondary)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
            ) {
                people.forEach { person ->
                    TripChoiceChip(
                        label = labels.getValue(person.id),
                        selected = payerId == person.id,
                        enabled = !saving,
                        onClick = { payerId = person.id; error = null }
                    )
                }
            }
            TripSecondaryButton(
                label = "동행자 관리",
                modifier = Modifier.fillMaxWidth(),
                enabled = !saving,
                onClick = onParticipants
            )
            TripSectionHeading(
                title = "부담 참가자",
                supportingText = "비용을 나눌 사람을 모두 선택해 주세요. 결제자도 포함할 수 있어요."
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
            ) {
                people.forEach { person ->
                    TripChoiceChip(
                        label = labels.getValue(person.id),
                        selected = person.id in chosen,
                        enabled = !saving,
                        onClick = {
                            error = null
                            chosen = if (person.id in chosen) chosen - person.id else chosen + person.id
                        }
                    )
                }
            }
            TripSectionHeading(
                title = "분담 방식",
                supportingText = when (mode) {
                    SplitMode.EQUAL -> "선택한 사람끼리 같은 금액으로 나눠요."
                    SplitMode.AMOUNT -> "지정 금액의 합계를 환산한 지출액에 맞춰 주세요."
                    SplitMode.PERCENT -> "비율의 합계를 100%로 맞춰 주세요. 소수점은 최대 4자리입니다."
                }
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
            ) {
                SplitMode.entries.forEach { option ->
                    TripChoiceChip(
                        label = option.label,
                        selected = option == mode,
                        enabled = !saving,
                        onClick = { mode = option; error = null }
                    )
                }
            }
            if (mode != SplitMode.EQUAL) {
                chosen.forEach { id ->
                    val label = labels[id] ?: return@forEach
                    TripTextField(
                        value = values[id].orEmpty(),
                        onValueChange = { values = values + (id to it); error = null },
                        label = label + if (mode == SplitMode.PERCENT) " 부담 비율 (%)" else
                            " 부담액 (" + tripInfo.currencyCode + ")",
                        placeholder = if (mode == SplitMode.PERCENT) "예: 50" else "예: 12000",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                }
            }
            TripSectionHeading(
                title = "분담 미리보기",
                supportingText = labels[payerId]?.let { "$it 결제 · ${chosen.size}명 분담 예정" }
                    ?: "저장하려면 결제자를 먼저 선택해 주세요."
            )
            TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(TripSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    when {
                        estimate == null || estimate <= 0 -> Text(
                            if (foreign) "환산 금액을 먼저 확인해 주세요." else "지출 금액을 먼저 확인해 주세요.",
                            color = palette.textSecondary
                        )
                        chosen.isEmpty() -> Text("부담 참가자를 선택해 주세요.", color = palette.textSecondary)
                        preview == null -> Text(
                            when {
                                chosen.any { it !in labels } -> "삭제된 동행자가 있어요. 설정을 다시 열어 주세요."
                                chosen.size > 100 -> "분담 대상은 최대 100명까지 선택할 수 있어요."
                                mode == SplitMode.PERCENT -> "각 비율을 입력하고 합계를 100%로 맞춰 주세요."
                                else -> amountDifference(estimate, chosen.map { values[it].orEmpty() }, tripInfo.currencyCode)
                                    ?.takeIf { it != 0L }?.let { allocationDifferenceLabel(it, tripInfo.currencyCode) }
                                    ?: ("부담액 합계를 " + displayMinor(estimate, tripInfo.currencyCode) + "에 맞춰 주세요.")
                            },
                            color = palette.warning
                        )
                        else -> {
                            preview.forEach { allocation ->
                                Text(
                                    labels.getValue(allocation.participantId) + " · " +
                                        displayMinor(allocation.amountMinor, tripInfo.currencyCode),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = palette.textPrimary
                                )
                            }
                            TripDivider()
                            Text(
                                "분담 합계: " + displayMinor(preview.sumOf { it.amountMinor }, tripInfo.currencyCode),
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary
                            )
                        }
                    }
                }
            }
            if (mode != SplitMode.AMOUNT && chosen.size > 1) {
                Text(
                    if (mode == SplitMode.PERCENT) {
                        "나머지는 소수 부분이 큰 순서로, 같으면 정해진 동행자 순서로 배정해요."
                    } else "나누고 남은 금액은 정해진 동행자 순서로 배정해요.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }
            if (error != null) {
                TripErrorState(
                    title = "환율·분담 저장 오류",
                    description = requireNotNull(error),
                    onRetry = { error = null }
                )
            }
        }
        if (hydrated && current != null && baseCurrency != null &&
            current.hasObsoleteFinance(baseCurrency, shares.orEmpty())
        ) {
            TripSecondaryButton(
                label = "이전 환율·분담 제거",
                onClick = { showClearObsolete = true },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (baseCurrency != null && validCurrency(baseCurrency) == null && error != null) {
            TripErrorState(
                title = "환율·분담 저장 오류",
                description = requireNotNull(error),
                onRetry = { error = null }
            )
        }
    }
    review?.let { source ->
        ExpenseReviewDialog(
            source = source, next = source.expense, initialRate = rate, initialDate = rateDate.trim(),
            saving = saving, onCancel = { review = null },
            onSave = { revision, _ ->
                if (!saving) {
                    review = null
                    saving = true
                    error = null
                    scope.launch {
                        try {
                            finance.saveRate(
                                tripId, expenseId, revision.rate, revision.date, source.base,
                                expected = source, adjustments = revision.adjustments
                            )
                            source.mode?.let { preserved ->
                                android.widget.Toast.makeText(context, "기존 ${preserved.label} 분담을 유지했어요.",
                                    android.widget.Toast.LENGTH_SHORT).show()
                            }
                            onSaved()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failed: Exception) {
                            error = failed.message ?: "환율을 저장할 수 없습니다."
                            saving = false
                        }
                    }
                }
            }
        )
    }
    if (showClearObsolete && baseCurrency != null) {
        TripConfirmDialog(
            title = "이전 환율·분담을 제거할까요?",
            message = "이 지출의 결제자, 환율, 분담 기록이 제거됩니다. 원래 지출 금액과 통화는 유지됩니다.",
            confirmLabel = "환율·분담 제거",
            destructive = true,
            onConfirm = {
                showClearObsolete = false
                if (!saving) {
                    saving = true
                    error = null
                    scope.launch {
                        try {
                            finance.clearObsoleteFinance(tripId, expenseId, baseCurrency)
                            onSaved()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failed: Exception) {
                            error = failed.message ?: "이전 환율과 분담을 제거할 수 없습니다."
                            saving = false
                        }
                    }
                }
            },
            onDismiss = { showClearObsolete = false }
        )
    }
}
