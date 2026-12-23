package com.hebi.tripcanvas.data

import com.hebi.tripcanvas.data.local.ExpenseDao
import com.hebi.tripcanvas.data.local.ExpenseEntity
import com.hebi.tripcanvas.data.local.ExpenseShareEntity
import com.hebi.tripcanvas.data.local.TripFinanceDao
import com.hebi.tripcanvas.data.local.TripParticipantEntity
import com.hebi.tripcanvas.domain.ExpenseReview
import com.hebi.tripcanvas.domain.SplitMode
import com.hebi.tripcanvas.domain.convertedMinor
import com.hebi.tripcanvas.domain.hasObsoleteFinance
import com.hebi.tripcanvas.domain.resolveExpenseShares
import com.hebi.tripcanvas.domain.validCurrency
import com.hebi.tripcanvas.domain.validateExchangeRate
import java.time.Clock
import java.util.UUID

class TripFinanceRepository(
    private val finance: TripFinanceDao,
    private val expenses: ExpenseDao,
    private val clock: Clock = Clock.systemUTC()
) {
    fun participants(tripId: String) = finance.observeParticipants(tripId)
    fun shares(tripId: String) = finance.observeTripShares(tripId)
    fun expenseShares(expenseId: String) = finance.observeExpenseShares(expenseId)
    fun confirmation(tripId: String) = finance.observeConfirmation(tripId)

    suspend fun addParticipant(tripId: String, raw: String): String {
        requireNotNull(finance.getTrip(tripId)) { "여행을 찾을 수 없습니다." }
        val name = raw.trim()
        require(name.length in 1..80) { "참가자 이름은 1~80자입니다." }
        val id = UUID.randomUUID().toString()
        val time = clock.millis()
        finance.addParticipant(TripParticipantEntity(id, tripId, name, time, time))
        return id
    }

    suspend fun renameParticipant(tripId: String, id: String, raw: String) {
        val current = requireNotNull(finance.findParticipant(tripId, id))
        val name = raw.trim()
        require(name.length in 1..80)
        require(finance.renameParticipant(current.copy(
            displayName = name, updatedAtMillis = clock.millis()
        )) == 1)
    }

    suspend fun deleteParticipant(tripId: String, id: String) {
        require(finance.deleteUnusedParticipant(tripId, id)) {
            "참가자를 삭제할 수 없습니다."
        }
    }

    suspend fun saveRate(
        tripId: String,
        expenseId: String,
        rateInput: String,
        rateDateInput: String,
        expectedBaseCurrency: String? = null,
        expected: ExpenseReview? = null,
        adjustments: Map<String, String> = emptyMap()
    ) {
        val review = expected ?: expenses.readReview(tripId, expenseId)
        val source = review.expense
        require(source.id == expenseId && source.tripId == tripId &&
            review.base == requireTripCurrency(tripId, expectedBaseCurrency))
        val revised = review.withRate(source, rateInput, rateDateInput)
        val rows = review.recalculate(revised, adjustments)
        finance.replaceExpenseFinance(
            source, review.base, source.payerParticipantId, review.base, revised.rateToBaseDecimal,
            revised.rateDate, revised.rateSource, clock.millis(), rows, review.shares, review.participants
        )
    }

    suspend fun saveAllocation(
        tripId: String,
        expenseId: String,
        payerParticipantId: String,
        rateInput: String,
        rateDateInput: String,
        mode: SplitMode,
        shareInputs: List<Pair<String, String>>,
        expectedBaseCurrency: String? = null,
        expected: ExpenseReview? = null
    ) {
        val baseCurrency = requireTripCurrency(tripId, expectedBaseCurrency)
        val expense = requireNotNull(expenses.find(tripId, expenseId))
        require(finance.findParticipant(tripId, payerParticipantId) != null) {
            "결제자가 이 여행의 참가자가 아닙니다."
        }
        require(shareInputs.isNotEmpty() && shareInputs.size <= 100)
        val unique = shareInputs.map { it.first }
        require(unique.size == unique.distinct().size) { "중복 참가자입니다." }
        for (id in unique) {
            require(finance.findParticipant(tripId, id) != null) { "다른 여행의 참가자입니다." }
        }
        val foreign = expense.currencyCode != baseCurrency
        val date = rateDateInput.trim().takeIf { foreign }
        val rate = date?.let { validateExchangeRate(rateInput, it) }
        val context = expense.copy(
            payerParticipantId = payerParticipantId,
            baseCurrencyCode = baseCurrency,
            rateToBaseDecimal = rate,
            rateDate = date,
            rateSource = if (foreign) "사용자 입력" else null
        )
        val totalMinor = requireNotNull(
            convertedMinor(context, baseCurrency, rate)
        ) { "환산 결과가 유효하지 않습니다." }
        val saved = finance.getExpenseShares(expenseId)
        require(expected == null || (expense == expected.expense && saved == expected.shares)) {
            "지출 또는 분담이 변경되었습니다. 다시 열어 확인해 주세요."
        }
        val preserved = saved.takeIf {
            expense.baseCurrencyCode == baseCurrency && expense.rateToBaseDecimal == rate && expense.rateDate == date
        }.orEmpty()
        val amounts = resolveExpenseShares(totalMinor, mode, shareInputs, baseCurrency, preserved)
        val inputsById = shareInputs.toMap()
        val rows = amounts.map { amount ->
            ExpenseShareEntity(
                expenseId = expenseId,
                participantId = amount.participantId,
                amountMinor = amount.amountMinor,
                baseCurrencyCode = baseCurrency,
                splitMode = mode.name,
                enteredValue = if (mode == SplitMode.EQUAL) ""
                    else requireNotNull(inputsById[amount.participantId]).trim()
            )
        }
        finance.replaceExpenseFinance(
            expense, baseCurrency, payerParticipantId, baseCurrency, rate, date, context.rateSource,
            clock.millis(), rows, saved, expected?.participants
        )
    }

    suspend fun clearObsoleteFinance(tripId: String, expenseId: String, expectedBaseCurrency: String) {
        val expense = requireNotNull(expenses.find(tripId, expenseId))
        val shares = finance.getExpenseShares(expenseId)
        require(expense.hasObsoleteFinance(expectedBaseCurrency, shares)) {
            "현재 통화와 일치하지 않는 환율·분담이 없습니다."
        }
        finance.replaceExpenseFinance(
            expectedExpense = expense,
            expectedTripCurrency = expectedBaseCurrency,
            payer = null,
            baseCurrency = null,
            rate = null,
            rateDate = null,
            rateSource = null,
            now = clock.millis(),
            rows = emptyList(),
            expectedShares = shares
        )
    }

    private suspend fun requireTripCurrency(tripId: String, expected: String?): String {
        val current = requireNotNull(finance.getTrip(tripId)) { "여행을 찾을 수 없습니다." }.currencyCode
        require(expected == null || current == expected) {
            "여행 기본 통화가 바뀌었습니다. 다시 열어 환율과 분담을 확인해 주세요."
        }
        require(validCurrency(current) != null) {
            "여행 편집에서 금액을 표시할 수 있는 기본 통화를 선택해 주세요."
        }
        return current
    }

    suspend fun confirm(tripId: String) =
        finance.confirmCurrentSettlement(tripId, clock.millis())

    suspend fun currentPreview(tripId: String) = finance.currentPreview(tripId)

    suspend fun revokeConfirmation(tripId: String) = finance.clearConfirmation(tripId)
}
