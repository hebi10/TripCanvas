package com.hebi.tripcanvas.screens

import com.hebi.tripcanvas.data.local.ExpenseEntity
import com.hebi.tripcanvas.domain.calculateExpenseTotals
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpenseBreakdownTest {
    private fun expense(id: String, amount: String, category: String, currency: String = "KRW") =
        ExpenseEntity(
            id = id, tripId = "jeju", amountDecimal = amount, currencyCode = currency,
            occurredAtLocal = "2027-05-15T12:00", category = category, note = "",
            placeId = null, createdAtMillis = 0L, updatedAtMillis = 0L
        )

    @Test
    fun missingRateIsExcludedFromBothTotalAndCategoryAmounts() {
        val rows = listOf(
            expense("room", "240000", "LODGING"),
            expense("lunch", "80000", "FOOD"),
            expense("taxi", "12.50", "TRANSPORT", "USD")
        )
        val totals = calculateExpenseTotals(rows, "KRW")
        val portions = expenseBreakdown(rows, totals)
        assertEquals(BigDecimal("12.50"), totals.unconvertedByCurrency["USD"])
        assertEquals(listOf("숙박", "식비"), portions.map { it.label })
        assertEquals(listOf("75%", "25%"), portions.map { it.percentage })
        assertEquals(BigDecimal("320000"), portions.sumOf { it.amount })
    }

    @Test
    fun convertedAmountsAreRoundedPerItemBeforeGrouping() {
        val rows = listOf("a", "b").map {
            expense(it, "0.01", "FOOD", "USD").copy(
                baseCurrencyCode = "KRW", rateToBaseDecimal = "1350",
                rateSource = "사용자 입력", rateDate = "2027-05-15"
            )
        }
        val portions = expenseBreakdown(rows, calculateExpenseTotals(rows, "KRW"))
        assertEquals(BigDecimal("28"), portions.single().amount)
        assertEquals("100%", portions.single().percentage)
    }

    @Test
    fun noChartForZeroOrInconsistentTotals() {
        val rows = listOf(expense("taxi", "12.50", "TRANSPORT", "USD"))
        val totals = calculateExpenseTotals(rows, "KRW")
        assertTrue(expenseBreakdown(rows, totals).isEmpty())
        val updated = rows + expense("lunch", "80000", "FOOD")
        assertTrue(expenseBreakdown(updated, totals.copy(baseSpent = BigDecimal.ONE)).isEmpty())
    }
}
