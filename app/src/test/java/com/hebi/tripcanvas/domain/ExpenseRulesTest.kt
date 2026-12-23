package com.hebi.tripcanvas.domain

import com.hebi.tripcanvas.data.local.ExpenseEntity
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpenseRulesTest {
    private fun input(amount: String = "12.50", date: String = "2026-11-09", time: String = "14:30") =
        ExpenseInput(
            amount = amount, currencyCode = "USD",
            date = date, time = time, category = ExpenseCategory.FOOD
        )

    @Test fun validatesDateTimeAndAmount() {
        val valid = validateExpense(input())
        assertNotNull(valid.valid)
        assertEquals("2026-11-09T14:30:00", valid.valid?.occurredAtLocal)
        assertEquals("FOOD", valid.valid?.category)
        assertTrue(validateExpense(input("0")).errors.containsKey(ExpenseField.Amount))
        assertTrue(validateExpense(input(date = "2026-13-01")).errors.containsKey(ExpenseField.Date))
        assertTrue(validateExpense(input(time = "25:30")).errors.containsKey(ExpenseField.Time))
        assertTrue(validateExpense(input(amount = "12.345")).errors.containsKey(ExpenseField.Amount))
    }

    @Test fun keepsForeignCurrenciesOutOfBaseSummary() {
        val list = listOf(
            expense("one", "0.10", "USD"),
            expense("two", "0.20", "USD"),
            expense("three", "400", "JPY")
        )
        val totals = calculateExpenseTotals(list, "USD")
        assertEquals(BigDecimal("0.30"), totals.baseSpent)
        assertEquals(BigDecimal("400"), totals.unconvertedByCurrency["JPY"])
        assertEquals(3, totals.count)
    }

    private fun expense(id: String, amount: String, currency: String) = ExpenseEntity(
        id = id, tripId = "trip", amountDecimal = amount, currencyCode = currency,
        occurredAtLocal = "2026-11-09T14:30:00",
        category = "FOOD", note = "", placeId = null,
        createdAtMillis = 1L, updatedAtMillis = 1L
    )

    @Test fun expenseTimeRejectsEndOfDayRollover() {
        assertTrue(ExpenseField.Time in validateExpense(input(time = "24:00")).errors)
        assertEquals("2026-11-09T00:00:00", validateExpense(input(time = "00:00")).valid?.occurredAtLocal)
        assertEquals("2026-11-09T23:59:00", validateExpense(input(time = "23:59")).valid?.occurredAtLocal)
    }

    @Test fun warnsOnlyWhenExistingAllocationIsAffected() {
        val current = expense("one", "10", "USD").copy(payerParticipantId = "a")
        fun needs(input: ExpenseInput) = current.requiresAllocationReview(requireNotNull(validateExpense(input).valid))
        assertTrue(!needs(input("10.00").copy(note = "memo")))
        assertTrue(needs(input("11")))
        assertTrue(needs(input("10").copy(currencyCode = "EUR")))
        assertTrue(!current.copy(payerParticipantId = null).requiresAllocationReview(requireNotNull(validateExpense(input("11")).valid)))
    }
}
