package com.hebi.tripcanvas.domain

import com.hebi.tripcanvas.data.local.ExpenseEntity
import com.hebi.tripcanvas.data.local.ExpenseShareEntity
import com.hebi.tripcanvas.data.local.TripParticipantEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettlementRulesTest {
    private val first = TripParticipantEntity("p1", "trip", "민재", 1L, 1L)
    private val second = TripParticipantEntity("p2", "trip", "현지", 2L, 2L)

    private fun expense(
        currency: String = "KRW",
        amount: String = "101",
        payer: String? = "p1",
        rate: String? = null
    ) = ExpenseEntity(
        id = "exp", tripId = "trip", amountDecimal = amount, currencyCode = currency,
        occurredAtLocal = "2026-11-11T09:30:00", category = "FOOD",
        note = "", placeId = null, createdAtMillis = 1L, updatedAtMillis = 1L,
        payerParticipantId = payer,
        baseCurrencyCode = if (rate == null && currency != "KRW") null else "KRW",
        rateToBaseDecimal = rate,
        rateDate = if (rate == null) null else "2026-11-10",
        rateSource = if (rate == null) null else "사용자 입력"
    )

    @Test fun equalSplitDistributesRemainderDeterministically() {
        val rows = allocateShares(
            101L, SplitMode.EQUAL,
            listOf("p1" to "", "p2" to "", "p3" to ""), "KRW"
        )
        assertEquals(listOf(34L, 34L, 33L), rows.map { it.amountMinor })
        assertEquals(101L, rows.sumOf { it.amountMinor })
    }

    @Test fun reorderingParticipantsDoesNotChangeEqualShares() {
        val rows = allocateShares(101L, SplitMode.EQUAL, listOf("p2" to "", "p1" to ""), "KRW")
        assertEquals(mapOf("p1" to 51L, "p2" to 50L), rows.associate { it.participantId to it.amountMinor })
    }

    @Test fun zeroPercentNeverReceivesARemainder() {
        val rows = allocateShares(
            10_001L, SplitMode.PERCENT, listOf("p0" to "0", "p2" to "50", "p1" to "50"), "KRW"
        )
        assertEquals(
            mapOf("p0" to 0L, "p1" to 5_001L, "p2" to 5_000L),
            rows.associate { it.participantId to it.amountMinor }
        )
    }

    @Test fun largestRemainderGoesToClosestFractionalShare() {
        val rows = allocateShares(
            101L, SplitMode.PERCENT, listOf("p1" to "40", "p2" to "60"), "KRW"
        )
        assertEquals(listOf(40L, 61L), rows.map { it.amountMinor })
    }

    @Test fun identicalParticipantNamesAreDisambiguatedInStableOrder() {
        val sameName = second.copy(displayName = first.displayName)
        val reserved = second.copy(id = "p3", displayName = first.displayName + " (1)")
        val labels = participantLabels(listOf(sameName, reserved, first))
        assertEquals(mapOf("p1" to "민재 (2)", "p2" to "민재 (3)", "p3" to "민재 (1)"), labels)
        assertEquals(labels, participantLabels(listOf(first, sameName, reserved)))
    }

    @Test fun percentAndAmountSharesRequireExactTotals() {
        val percent = allocateShares(
            101L, SplitMode.PERCENT,
            listOf("p1" to "60", "p2" to "40"), "KRW"
        )
        assertEquals(listOf(61L, 40L), percent.map { it.amountMinor })
        val fixed = allocateShares(
            101L, SplitMode.AMOUNT,
            listOf("p1" to "50", "p2" to "51"), "KRW"
        )
        assertEquals(listOf(50L, 51L), fixed.map { it.amountMinor })
        assertTrue(runCatching {
            allocateShares(101L, SplitMode.AMOUNT, listOf("p1" to "50", "p2" to "50"), "KRW")
        }.isFailure)
        assertTrue(runCatching {
            allocateShares(101L, SplitMode.PERCENT, listOf("p1" to "30", "p2" to "60"), "KRW")
        }.isFailure)
    }

    @Test fun foreignCurrencyRequiresAnExplicitSnapshot() {
        val original = expense(currency = "USD", amount = "12.50", payer = null)
        assertEquals(null, convertedMinor(original, "KRW", null))
        val converted = expense(currency = "USD", amount = "12.50", rate = "1320")
        assertEquals(16500L, convertedMinor(converted, "KRW", "1320"))
        assertEquals("1320", validateExchangeRate("1320.0000", "2026-11-10"))
        assertTrue(runCatching { validateExchangeRate("0", "2026-11-10") }.isFailure)
        assertTrue(runCatching { validateExchangeRate("1.5", "invalid") }.isFailure)
    }

    @Test fun settlementTracksPayerAndNetTransferWithoutSendingFunds() {
        val cost = expense()
        val shares = listOf(
            ExpenseShareEntity("exp", "p1", 51, "KRW"),
            ExpenseShareEntity("exp", "p2", 50, "KRW")
        )
        val report = calculateSettlement("KRW", listOf(first, second), listOf(cost), shares)
        assertTrue(report.readyToConfirm)
        assertEquals(0, report.unconverted)
        assertEquals(0, report.unallocated)
        assertEquals(1, report.includedExpenses)
        assertEquals(listOf("p2" to "p1"), report.transfers.map {
            it.fromParticipantId to it.toParticipantId
        })
        assertEquals(50L, report.transfers.single().amountMinor)
        assertEquals(50L, report.balances.first().netMinor)
        assertEquals(-50L, report.balances.last().netMinor)
        assertFalse(report.fingerprint == settlementFingerprint(
            "KRW", listOf(first, second), listOf(cost.copy(updatedAtMillis = 2L)), shares
        ))
        assertFalse(report.fingerprint == settlementFingerprint(
            "KRW", listOf(first, second), listOf(cost),
            shares.map { it.copy(splitMode = "EQUAL") }
        ))
        assertFalse(report.fingerprint == settlementFingerprint(
            "KRW", listOf(first, second), listOf(cost),
            shares.map { it.copy(splitMode = "PERCENT", enteredValue = "50") }
        ))
    }

    @Test fun missingRateOrParticipantsNeverCountAsCompletedSettlement() {
        val rateMissing = expense(currency = "USD", amount = "10", payer = null)
        val report = calculateSettlement(
            "KRW", listOf(first, second), listOf(rateMissing), emptyList()
        )
        assertFalse(report.readyToConfirm)
        assertEquals(1, report.unconverted)
        val another = calculateSettlement("KRW", listOf(first, second), listOf(expense()), emptyList())
        assertFalse(another.readyToConfirm)
        assertEquals(1, another.unallocated)
        assertEquals(rateMissing.id, report.firstMissingRateId)
        assertEquals(expense().id, another.firstMissingSplitId)
        assertEquals(expense().id, completedFocus(another, null).expenseToReview)
        val mixed = calculateSettlement(
            "KRW", listOf(first, second),
            listOf(expense().copy(id = "split"), rateMissing.copy(id = "rate")), emptyList()
        )
        assertEquals("rate", completedFocus(mixed, null).expenseToReview)
        assertEquals("split", mixed.firstMissingSplitId)
    }
}
