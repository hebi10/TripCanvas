package com.hebi.tripcanvas.screens

import com.hebi.tripcanvas.data.local.ExpenseEntity
import com.hebi.tripcanvas.domain.ExpenseCategory
import com.hebi.tripcanvas.domain.ExpenseTotals
import com.hebi.tripcanvas.domain.calculateExpenseTotals
import java.math.BigDecimal
import java.math.RoundingMode

internal data class ExpensePortion(
    val label: String,
    val amount: BigDecimal,
    val fraction: Float,
    val percentage: String
)

internal fun expenseBreakdown(
    expenses: List<ExpenseEntity>,
    totals: ExpenseTotals
): List<ExpensePortion> {
    val spent = totals.baseSpent
    if (spent.signum() <= 0) return emptyList()
    // Use the same per-item conversion and rounding as the total, including missing rates.
    val amounts = expenses.groupBy { it.category }.mapValues { (_, rows) ->
        calculateExpenseTotals(rows, totals.baseCurrency).baseSpent
    }.filterValues { it.signum() > 0 }
    if (amounts.values.sumOf { it }.compareTo(spent) != 0) return emptyList()
    return amounts.entries.sortedByDescending { it.value }.map { (category, amount) ->
        val ratio = amount.divide(spent, 8, RoundingMode.HALF_UP)
        val percent = ratio.movePointRight(2).setScale(1, RoundingMode.HALF_UP)
        ExpensePortion(
            label = ExpenseCategory.valueOf(category).label,
            amount = amount,
            fraction = ratio.toFloat(),
            percentage = when {
                percent.signum() == 0 -> "0.1% 미만"
                percent.toInt() == 100 && amount < spent -> "99.9% 초과"
                else -> percent.stripTrailingZeros().toPlainString() + "%"
            }
        )
    }
}
