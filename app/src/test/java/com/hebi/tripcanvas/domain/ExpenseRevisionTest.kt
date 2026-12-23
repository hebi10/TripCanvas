package com.hebi.tripcanvas.domain

import com.hebi.tripcanvas.data.local.ExpenseEntity
import com.hebi.tripcanvas.data.local.ExpenseShareEntity
import com.hebi.tripcanvas.data.local.TripEntity
import com.hebi.tripcanvas.data.local.TripParticipantEntity
import com.hebi.tripcanvas.data.local.TripSettlementEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpenseRevisionTest {
    private val people = listOf(
        TripParticipantEntity("a", "trip", "민재", 1, 1),
        TripParticipantEntity("b", "trip", "현지", 2, 2)
    )
    private val original = ExpenseEntity(
        "one", "trip", "12.50", "USD", "2027-05-14T13:00:00", "FOOD", "private memo", null,
        1, 1, "a", "KRW", "1350", "2027-05-14", "사용자 입력"
    )
    private val equal = listOf(
        ExpenseShareEntity("one", "a", 8438, "KRW", "EQUAL"),
        ExpenseShareEntity("one", "b", 8437, "KRW", "EQUAL")
    )
    private val review = ExpenseReview(original, "KRW", equal, people)
    private val trip = TripEntity(
        "trip", "제주 여행", "2027-05-14", "2027-05-16", "대한민국", "제주",
        "Asia/Seoul", "KRW", "", "secret", 1, 1
    )

    @Test fun pendingExpenseAffectsTheRemainingBudgetOnlyAfterApplyingItsRate() {
        val pending = original.copy(payerParticipantId = null, baseCurrencyCode = null,
            rateToBaseDecimal = null, rateDate = null, rateSource = null)
        val domestic = pending.copy(id = "domestic", currencyCode = "KRW", amountDecimal = "190000")
        val before = calculateExpenseTotals(listOf(domestic, pending), "KRW")
        assertEquals(110000L, 300000L - before.baseSpent.longValueExact())
        assertEquals("12.50", before.unconvertedByCurrency.getValue("USD").toPlainString())
        val revised = ExpenseReview(pending, "KRW", emptyList(), people)
            .withRate(pending, "1400", "2027-05-15")
        val after = calculateExpenseTotals(listOf(domestic, revised), "KRW")
        assertEquals(92500L, 300000L - after.baseSpent.longValueExact())
        assertTrue(after.unconvertedByCurrency.isEmpty())
        assertNull(revised.payerParticipantId)
        assertNull(pending.rateToBaseDecimal)
    }

    @Test fun reviewRecalculatesWithoutChangingPayerOrRatio() {
        val repriced = review.withRate(original, "1400", "2027-05-15")
        assertEquals("a", repriced.payerParticipantId)
        val shares = review.recalculate(repriced)
        assertEquals(listOf(8750L, 8750L), shares.map { it.amountMinor })
        val summary = calculateSettlement("KRW", people, listOf(repriced), shares)
        assertEquals(SettlementTransfer("b", "a", 8750L), summary.transfers.single())
        val ratio = review.copy(shares = listOf(
            equal[0].copy(amountMinor = 10125L, splitMode = "PERCENT", enteredValue = "60"),
            equal[1].copy(amountMinor = 6750L, splitMode = "PERCENT", enteredValue = "40")
        ))
        assertEquals(listOf(10500L, 7000L), ratio.recalculate(repriced).map { it.amountMinor })
        val missing = ratio.copy(shares = ratio.shares.map { it.copy(enteredValue = "") })
        assertTrue(runCatching { missing.recalculate(repriced) }.isFailure)
        val invalid = review.copy(participants = people.dropLast(1))
        assertTrue(runCatching { invalid.recalculate(repriced) }.isFailure)
    }

    @Test fun legacyFixedAmountsMustBeAdjustedBeforeSaving() {
        val direct = review.copy(shares = equal.map { it.copy(splitMode = "AMOUNT") })
        val revised = direct.withRate(original, "1400", "2027-05-15")
        assertEquals(625L, amountDifference(17500L, direct.inputs().values, "KRW"))
        assertEquals(-500L, amountDifference(17500L, listOf("8000", "10000"), "KRW"))
        assertNull(amountDifference(17500L, listOf("8000.1", "9500"), "KRW"))
        assertTrue(runCatching { direct.recalculate(revised) }.isFailure)
        val adjusted = direct.recalculate(revised, mapOf("a" to "9000", "b" to "8500"))
        assertEquals(listOf(9000L, 8500L), adjusted.map { it.amountMinor })
        assertEquals(listOf("9000", "8500"), adjusted.map { it.enteredValue })
        assertTrue(runCatching { direct.withRate(original.copy(currencyCode = "JPY"), "", "") }.isFailure)
        assertTrue(runCatching { direct.recalculate(revised.copy(amountDecimal = "99999999999999999999")) }.isFailure)
    }

    @Test fun suggestionsKeepOnlyValidLatestRatesForTheSameTripAndCurrencyPair() {
        val candidate = original.copy(id = "two", rateToBaseDecimal = "1400.00", rateDate = "2027-05-15")
        val history = listOf(
            original, candidate, candidate.copy(id = "same"), candidate.copy(id = "other", rateToBaseDecimal = "1401"),
            candidate.copy(id = "bad", rateToBaseDecimal = "0", rateDate = "2027-05-17"),
            candidate.copy(id = "third", rateDate = "2027-05-14"),
            candidate.copy(id = "foreign", tripId = "another", rateDate = "2027-05-16"),
            candidate.copy(id = "wrong", baseCurrencyCode = "EUR", rateDate = "2027-05-16"),
            candidate.copy(id = "yen", currencyCode = "JPY", rateDate = "2027-05-16")
        )
        assertEquals(listOf(RateSuggestion("1400", "2027-05-15"), RateSuggestion("1401", "2027-05-15")),
            recentRates(history, original, "KRW"))
        assertTrue(recentRates(listOf(original), original, "KRW").isEmpty())
    }

    @Test fun onlyApprovedCurrentSummariesAreShareableAndByDefaultAnonymous() {
        val summary = calculateSettlement("KRW", people, listOf(original), equal)
        val confirmed = TripSettlementEntity("trip", summary.fingerprint, 1)
        assertNull(settlementPreview(trip, summary, null))
        assertNull(settlementPreview(trip, summary.copy(unallocated = 1), confirmed))
        assertNull(settlementPreview(trip, summary.copy(unconverted = 1), confirmed))
        assertNull(settlementPreview(trip, summary.copy(fingerprint = "changed"), confirmed))
        val snapshot = requireNotNull(settlementPreview(trip, summary, confirmed))
        val text = snapshot.text(false, false, false, true)
        assertTrue(text.contains("B → A  8,437원"))
        assertTrue(text.contains("A  지불 16,875원 · 부담 8,438원"))
        assertTrue(text.contains("실제 송금은 진행되지 않습니다."))
        listOf("private", "secret", "민재", "현지", "제주", "2027").forEach { assertFalse(text.contains(it)) }
        val optedIn = snapshot.text(true, true, true, false)
        assertTrue(optedIn.contains("현지 → 민재"))
        assertTrue(optedIn.contains("제주 여행"))
        assertTrue(optedIn.contains("2027.05.14"))
        assertFalse(optedIn.contains("지불"))
        val paidOwn = calculateSettlement("KRW", people, listOf(original), listOf(equal[0].copy(amountMinor = 16875)))
        val none = requireNotNull(settlementPreview(trip, paidOwn, confirmed.copy(fingerprint = paidOwn.fingerprint)))
        assertTrue(none.text(false, false, false, true).contains("보낼 금액 없음"))
    }
}
