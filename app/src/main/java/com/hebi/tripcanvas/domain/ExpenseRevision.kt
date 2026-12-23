package com.hebi.tripcanvas.domain

import com.hebi.tripcanvas.data.local.ExpenseEntity
import com.hebi.tripcanvas.data.local.ExpenseShareEntity
import com.hebi.tripcanvas.data.local.TripParticipantEntity
import java.math.BigDecimal

data class ExpenseReview(
    val expense: ExpenseEntity,
    val base: String,
    val shares: List<ExpenseShareEntity>,
    val participants: List<TripParticipantEntity>
) {
    val mode: SplitMode? get() = shares.firstOrNull()?.let { SplitMode.valueOf(it.splitMode) }

    fun inputs(): Map<String, String> = shares.associate { share ->
        val input = if (share.splitMode == SplitMode.AMOUNT.name) {
            BigDecimal.valueOf(share.amountMinor, validCurrency(share.baseCurrencyCode)?.defaultFractionDigits ?: 0)
                .toPlainString()
        } else share.enteredValue
        share.participantId to input
    }

    fun withRate(next: ExpenseEntity, rateInput: String, dateInput: String): ExpenseEntity {
        require(next.tripId == expense.tripId && next.id == expense.id && next.payerParticipantId == expense.payerParticipantId)
        require(!expense.hasObsoleteFinance(base, shares)) { "이전 통화의 분담과 환율을 먼저 확인해 주세요." }
        val foreign = next.currencyCode != base
        val date = dateInput.trim().takeIf { foreign }
        val rate = date?.let { validateExchangeRate(rateInput, it) }
        return next.copy(
            baseCurrencyCode = base, rateToBaseDecimal = rate, rateDate = date,
            rateSource = if (foreign) "사용자 입력" else null
        )
    }

    /** Preview and commit must use exactly the same rounding and participant set. */
    fun recalculate(revised: ExpenseEntity, adjustments: Map<String, String> = emptyMap()): List<ExpenseShareEntity> {
        val total = requireNotNull(convertedMinor(revised, base, revised.rateToBaseDecimal)?.takeIf { it > 0 }) {
            "환산할 수 없는 금액입니다. 지출 금액과 환율을 확인해 주세요."
        }
        val split = mode ?: return emptyList()
        val ids = participants.map { it.id }.toSet()
        require(expense.payerParticipantId != null && expense.payerParticipantId in ids && shares.size <= 100 &&
            shares.all { it.participantId in ids && it.splitMode == split.name && it.baseCurrencyCode == base }
        ) { "저장된 결제자와 분담을 다시 확인해 주세요." }
        val values = if (split == SplitMode.AMOUNT && adjustments.isNotEmpty()) adjustments else inputs()
        val allocations = resolveExpenseShares(
            total, split, shares.map { it.participantId to values.getValue(it.participantId) }, base, shares
        )
        return shares.zip(allocations) { row, value ->
            val input = values.getValue(row.participantId).trim()
            row.copy(amountMinor = value.amountMinor, enteredValue =
                if (split == SplitMode.AMOUNT && value.amountMinor != row.amountMinor) input else row.enteredValue)
        }
    }
}

data class ExpenseRevision(
    val source: ExpenseReview,
    val rate: String,
    val date: String,
    val adjustments: Map<String, String> = emptyMap()
)

internal fun amountDifference(total: Long, values: Collection<String>, currency: String): Long? {
    val digits = validCurrency(currency)?.defaultFractionDigits ?: return null
    return runCatching {
        val sum = values.fold(0L) { acc, raw ->
            val input = raw.trim()
            require(input.length <= 30 && input.matches(Regex("""[0-9]+(\.[0-9]+)?""")))
            Math.addExact(acc, BigDecimal(input).movePointRight(digits).longValueExact())
        }
        Math.subtractExact(total, sum)
    }.getOrNull()
}

internal data class RateSuggestion(val rate: String, val date: String)

internal fun recentRates(
    expenses: List<ExpenseEntity>, current: ExpenseEntity, base: String
): List<RateSuggestion> {
    if (current.currencyCode == base) return emptyList()
    val candidates = expenses.mapNotNull { item ->
        if (item.tripId != current.tripId || item.id == current.id || item.currencyCode != current.currencyCode ||
            item.baseCurrencyCode != base || item.rateSource != "사용자 입력"
        ) return@mapNotNull null
        val date = item.rateDate ?: return@mapNotNull null
        val value = item.rateToBaseDecimal ?: return@mapNotNull null
        val rate = runCatching { validateExchangeRate(value, date) }.getOrNull() ?: return@mapNotNull null
        if ((convertedMinor(current.copy(baseCurrencyCode = base, rateDate = date, rateSource = item.rateSource),
                base, rate) ?: 0L) <= 0L) return@mapNotNull null
        RateSuggestion(rate, date)
    }
    val latest = candidates.maxOfOrNull { it.date } ?: return emptyList()
    return candidates.filter { it.date == latest }.distinct()
}
