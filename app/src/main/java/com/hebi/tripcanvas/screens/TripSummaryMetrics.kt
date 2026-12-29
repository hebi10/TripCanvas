package com.hebi.tripcanvas.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import com.hebi.tripcanvas.data.local.TripBudgetEntity
import com.hebi.tripcanvas.designsystem.components.TripProgressIndicator
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.ExpenseTotals
import com.hebi.tripcanvas.domain.budgetUsageProgress
import com.hebi.tripcanvas.domain.checklistCompletionFraction
import com.hebi.tripcanvas.domain.checklistCompletionPercent
import com.hebi.tripcanvas.domain.displayMoney

@Composable
internal fun SummaryLine(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null,
    emphasizeValue: Boolean = false,
    details: @Composable ColumnScope.() -> Unit = {}
) {
    val p = TripDesign.palette
    val interaction = if (onClick == null) {
        Modifier.semantics(mergeDescendants = true) {}
    } else {
        Modifier.heightIn(min = TripSizes.minimumTouchTarget)
            .clickable(role = Role.Button, onClickLabel = "$label 보기", onClick = onClick)
            .padding(vertical = TripSpacing.xs)
    }
    Column(
        modifier = Modifier.fillMaxWidth().then(interaction),
        verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
    ) {
        if (emphasizeValue) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
            Text(value, style = MaterialTheme.typography.headlineMedium, color = p.textPrimary)
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs),
                maxItemsInEachRow = if (LocalDensity.current.fontScale >= 1.3f) 1 else 2
            ) {
                Text(label, style = MaterialTheme.typography.bodyLarge, color = p.textSecondary)
                Text(value, style = MaterialTheme.typography.titleSmall, color = p.textPrimary)
            }
        }
        details()
    }
}

@Composable
internal fun SummaryPacking(
    completed: Int,
    total: Int,
    label: String = "준비물",
    onClick: (() -> Unit)? = null
) {
    val percent = checklistCompletionPercent(completed, total)
    val value = if (percent == null) "미등록" else "$completed / $total · $percent%"
    SummaryLine(label, value, onClick) {
        if (percent != null) {
            TripProgressIndicator(checklistCompletionFraction(completed, total), "$label $percent% 완료")
        }
    }
}

@Composable
internal fun SummaryExpenses(
    totals: ExpenseTotals,
    budget: TripBudgetEntity?,
    showBudgetFirst: Boolean = false,
    onClick: (() -> Unit)? = null,
    showRemainingFirst: Boolean = false
) {
    val p = TripDesign.palette
    val currency = totals.baseCurrency
    val spent = displayMoney(totals.baseSpent.toPlainString(), currency)
    val planned = budget?.let { displayMoney(it.amountDecimal, it.currencyCode) } ?: "미설정"
    val amount = budget?.takeIf { it.currencyCode == currency }?.amountDecimal?.toBigDecimalOrNull()
    val usage = amount?.let { budgetUsageProgress(totals.baseSpent, it) }
    val difference = amount?.subtract(totals.baseSpent)?.abs()?.let { displayMoney(it.toPlainString(), currency) }
    val showBalance = showRemainingFirst && difference != null && usage != null
    val label = when {
        showBalance && usage.overBudget -> "예산 초과"
        showBalance -> "남은 예산"
        showBudgetFirst -> "예산"
        else -> "경비"
    }
    val value = when {
        showBalance -> requireNotNull(difference)
        showBudgetFirst -> planned
        else -> spent
    }
    SummaryLine(label, value, onClick, emphasizeValue = showRemainingFirst) {
        val exclusions = budgetExclusionLabel(totals.unconvertedByCurrency)
        if (exclusions != null) {
            Text(exclusions, style = MaterialTheme.typography.bodyMedium, color = p.warning)
        }
        if (difference != null && usage != null) {
            TripProgressIndicator(
                usage.fraction,
                listOfNotNull("예산 사용률 ${usage.percentage}", exclusions).joinToString(" · "),
                warning = usage.overBudget
            )
            val description = when {
                showBalance -> "지출 $spent / 총예산 $planned"
                usage.overBudget -> "${usage.percentage} 사용 · $difference 초과"
                else -> "${usage.percentage} 사용 · 잔액 $difference"
            }
            Text(
                description, style = MaterialTheme.typography.bodyMedium,
                color = if (usage.overBudget) p.warning else p.textSecondary
            )
        } else if (budget != null) {
            Text("예산 $planned · 직접 비교 불가", style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
        }
        if (showBudgetFirst && totals.count > 0) {
            Text("지출 $spent", style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
        } else if (!showBudgetFirst && !showBalance && usage != null) {
            Text("예산 $planned", style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
        }
    }
}
