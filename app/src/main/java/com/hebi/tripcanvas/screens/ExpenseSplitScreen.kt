package com.hebi.tripcanvas.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.hebi.tripcanvas.data.ExpenseRepository
import com.hebi.tripcanvas.data.TripFinanceRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.designsystem.components.TripChoiceChip
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.SplitMode
import com.hebi.tripcanvas.domain.convertedMinor
import com.hebi.tripcanvas.domain.displayMinor
import com.hebi.tripcanvas.domain.hasObsoleteFinance
import com.hebi.tripcanvas.domain.participantLabels
import com.hebi.tripcanvas.domain.resolveExpenseShares
import com.hebi.tripcanvas.domain.validCurrency
import com.hebi.tripcanvas.domain.validateExchangeRate
import com.hebi.tripcanvas.ui.TripPageFrame
import java.math.BigDecimal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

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
    val scope = rememberCoroutineScope()
    val trip by remember(trips, tripId) { trips.observeTrip(tripId) }
        .collectAsState(initial = null)
    val expense by remember(expenses, tripId, expenseId) {
        expenses.observeItem(tripId, expenseId)
    }.collectAsState(initial = null)
    val people by remember(finance, tripId) {
        finance.participants(tripId)
    }.collectAsState(initial = emptyList())
    val labels = remember(people) { participantLabels(people) }
    val shares by remember(finance, expenseId) {
        finance.expenseShares(expenseId)
    }.collectAsState(initial = null)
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
    var showRateOnlyConfirm by remember(expenseId, baseCurrency) { mutableStateOf(false) }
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

    TripPageFrame(
        title = "환율·분담 설정",
        onBack = { if (!saving) onBack() },
        contentSpacing = TripSpacing.md
    ) {
        val current = expense
        val tripInfo = trip
        if (current == null || tripInfo == null || !hydrated) {
            TripLoadingState("지출 정보를 확인하는 중")
        } else if (validCurrency(tripInfo.currencyCode) == null) {
            TripErrorState(
                title = "기본 통화를 확인해 주세요",
                description = "여행 편집에서 금액을 표시할 수 있는 기본 통화를 선택한 뒤 환율과 분담을 설정해 주세요."
            )
        } else {
            val foreign = current.currencyCode != tripInfo.currencyCode
            val draftDate = rateDate.trim().takeIf { foreign }
            val draftRate = if (draftDate != null) {
                runCatching { validateExchangeRate(rate, draftDate) }.getOrNull()
            } else null
            val estimate = convertedMinor(
                current.copy(
                    baseCurrencyCode = tripInfo.currencyCode,
                    rateToBaseDecimal = draftRate,
                    rateDate = draftDate,
                    rateSource = if (draftRate != null) "사용자 입력" else null
                ),
                tripInfo.currencyCode,
                draftRate
            )
            TripSectionHeading(
                title = current.amountDecimal + " " + current.currencyCode,
                supportingText = "기본 통화: " + tripInfo.currencyCode +
                    " · 환산 비율은 이 지출에만 저장됩니다."
            )
            val previousBase = current.baseCurrencyCode
            if (previousBase != null && previousBase != tripInfo.currencyCode) {
                Text(
                    "이전에 저장한 환율과 분담 금액은 $previousBase 기준입니다. 현재 기본 통화에 맞게 확인해 주세요.",
                    color = palette.textSecondary
                )
            }
            if (foreign) {
                TripSectionHeading(
                    title = "환율 스냅샷",
                    supportingText = "1 " + current.currencyCode + "당 " + tripInfo.currencyCode +
                        " 금액을 직접 입력합니다. 자동 시세 조회값이 아닙니다."
                )
                TripTextField(
                    value = rate,
                    onValueChange = { rate = it; error = null },
                    label = "환율 *",
                    placeholder = "예: 1350.25",
                    supportingText = "양수 · 소수점 최대 10자리"
                )
                TripTextField(
                    value = rateDate,
                    onValueChange = { rateDate = it; error = null },
                    label = "환율 기준일 *",
                    placeholder = "yyyy-MM-dd",
                    supportingText = "출처: 사용자 입력"
                )
                Text(
                    estimate?.let { "환산 예정: " + displayMinor(it, tripInfo.currencyCode) }
                        ?: "환산 필요 · 환율과 기준일을 입력해 주세요.",
                    color = palette.textSecondary
                )
                TripSecondaryButton(
                    label = "환율만 저장 (기존 분담 초기화)",
                    enabled = !saving && draftRate != null,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { showRateOnlyConfirm = true }
                )
            } else {
                Text(
                    "기본 통화 지출로 별도 환율이 필요하지 않습니다.",
                    color = palette.textSecondary
                )
            }
            TripSectionHeading(
                title = "결제자",
                supportingText = "실제 결제한 로컬 동행자 1명을 선택해 주세요."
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
                        onClick = { payerId = person.id }
                    )
                }
            }
            TripSecondaryButton(
                label = "동행자 관리",
                modifier = Modifier.fillMaxWidth(),
                onClick = onParticipants
            )
            TripSectionHeading(
                title = "부담 참가자",
                supportingText = "비율 분담의 잔여 금액은 계산 결과의 소수 부분이 큰 참가자부터 배정합니다."
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
            ) {
                people.forEach { person ->
                    TripChoiceChip(
                        label = labels.getValue(person.id),
                        selected = person.id in chosen,
                        onClick = {
                            chosen = if (person.id in chosen) chosen - person.id else chosen + person.id
                        }
                    )
                }
            }
            TripSectionHeading(title = "분담 방식")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
            ) {
                SplitMode.entries.forEach { option ->
                    TripChoiceChip(
                        label = option.label,
                        selected = option == mode,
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
                        placeholder = if (mode == SplitMode.PERCENT) "예: 50" else "예: 12000"
                    )
                }
            }
            val previousShares = shares.orEmpty().takeIf {
                previousBase == tripInfo.currencyCode && current.rateToBaseDecimal == draftRate &&
                    current.rateDate == draftDate
            }.orEmpty()
            val preview = if (estimate != null && chosen.isNotEmpty() && chosen.size <= 100 &&
                chosen.all { it in labels }) {
                runCatching {
                    resolveExpenseShares(
                        estimate, mode, chosen.map { id -> id to values[id].orEmpty() },
                        tripInfo.currencyCode, previousShares
                    )
                }.getOrNull()
            } else null
            TripSectionHeading(
                title = "분담 미리보기",
                supportingText = "확정 전 계산 결과입니다. 저장된 분담 내역이 아닙니다."
            )
            TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(TripSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    when {
                        estimate == null -> Text("환산 금액을 먼저 확인해 주세요.", color = palette.textSecondary)
                        chosen.isEmpty() -> Text("부담 참가자를 선택해 주세요.", color = palette.textSecondary)
                        preview == null -> Text("참가자와 분담 비율 또는 금액 합계를 확인해 주세요.", color = palette.textSecondary)
                        else -> {
                            preview.forEach { allocation ->
                                Text(
                                    labels.getValue(allocation.participantId) + " · " +
                                        displayMinor(allocation.amountMinor, tripInfo.currencyCode),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = palette.textPrimary
                                )
                            }
                            Text(
                                "분담 합계: " + displayMinor(preview.sumOf { it.amountMinor }, tripInfo.currencyCode),
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary
                            )
                        }
                    }
                }
            }
            Text(
                "지정 금액 합계는 지출액과 일치해야 합니다. 균등 분담과 비율 동점의 잔여 금액은 " +
                    "정해진 참가자 순서로 배정합니다.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )
            if (error != null) {
                TripErrorState(
                    title = "환율·분담 저장 오류",
                    description = requireNotNull(error),
                    onRetry = { error = null }
                )
            }
            TripPrimaryButton(
                label = if (saving) "저장 중" else "결제자·분담 확정",
                enabled = !saving && payerId in labels && preview != null,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    saving = true; error = null
                    scope.launch {
                        try {
                            finance.saveAllocation(
                                tripId, expenseId, payerId, rate, rateDate, mode,
                                chosen.map { id -> id to values[id].orEmpty() },
                                expectedBaseCurrency = tripInfo.currencyCode
                            )
                            onSaved()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failed: Exception) {
                            error = failed.message ?: "금액 합계를 확인해 주세요."
                        } finally { saving = false }
                    }
                }
            )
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
    if (showRateOnlyConfirm) {
        TripConfirmDialog(
            title = "환율만 저장",
            message = "환율만 저장하면 기존 결제자와 분담 내역이 초기화됩니다. 원래 지출 금액과 통화는 유지됩니다.",
            confirmLabel = "환율만 저장",
            destructive = true,
            onConfirm = {
                showRateOnlyConfirm = false
                if (!saving) {
                    saving = true
                    error = null
                    scope.launch {
                        try {
                            finance.saveRate(tripId, expenseId, rate, rateDate, expectedBaseCurrency = baseCurrency)
                            onSaved()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failed: Exception) {
                            error = failed.message ?: "환율을 저장할 수 없습니다."
                        } finally { saving = false }
                    }
                }
            },
            onDismiss = { showRateOnlyConfirm = false }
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
                        } finally { saving = false }
                    }
                }
            },
            onDismiss = { showClearObsolete = false }
        )
    }
}
