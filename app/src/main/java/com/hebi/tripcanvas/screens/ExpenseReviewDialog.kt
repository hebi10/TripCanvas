package com.hebi.tripcanvas.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.hebi.tripcanvas.data.local.ExpenseEntity
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.ExpenseReview
import com.hebi.tripcanvas.domain.ExpenseRevision
import com.hebi.tripcanvas.domain.SplitMode
import com.hebi.tripcanvas.domain.amountDifference
import com.hebi.tripcanvas.domain.convertedMinor
import com.hebi.tripcanvas.domain.displayMinor
import com.hebi.tripcanvas.domain.displayMoney
import com.hebi.tripcanvas.domain.participantLabels

internal fun allocationDifferenceLabel(difference: Long, base: String): String {
    val amount = displayMinor(kotlin.math.abs(difference), base)
    return if (difference > 0) "분담 합계가 $amount 부족합니다." else "분담 합계가 $amount 초과합니다."
}

@Composable
internal fun ExpenseReviewDialog(
    source: ExpenseReview,
    next: ExpenseEntity,
    initialRate: String,
    initialDate: String,
    saving: Boolean,
    onCancel: () -> Unit,
    allowSplitNavigation: Boolean = false,
    onSave: (ExpenseRevision, Boolean) -> Unit
) {
    val p = TripDesign.palette
    val previous = source.expense
    val base = source.base
    val changedCurrency = previous.currencyCode != next.currencyCode
    val foreign = next.currencyCode != base
    var rate by remember(source, next) { mutableStateOf(if (changedCurrency) "" else initialRate) }
    var date by remember(source, next) { mutableStateOf(
        if (changedCurrency) next.occurredAtLocal.substringBefore("T") else initialDate
    ) }
    var inputs by remember(source, next) { mutableStateOf(source.inputs()) }
    var adjusting by remember(source, next) { mutableStateOf(false) }
    val labels = remember(source) { participantLabels(source.participants) }
    val payer = previous.payerParticipantId?.let { labels[it] } ?: "결제자 확인 필요"
    val revised = runCatching { source.withRate(next, rate, date) }.getOrNull()
    val total = revised?.let { convertedMinor(it, base, it.rateToBaseDecimal) }?.takeIf { it > 0 }
    val old = convertedMinor(previous, base, previous.rateToBaseDecimal)
    val rows = revised?.let { runCatching { source.recalculate(it, inputs) }.getOrNull() }
    val direct = source.mode == SplitMode.AMOUNT
    val diff = if (direct && total != null) amountDifference(total, inputs.values, base) else null
    val needsAdjustment = direct && total != null && diff != 0L && !adjusting
    val valid = !saving && rows != null && total != null
    val confirm: (Boolean) -> Unit = { view ->
        if (valid) onSave(ExpenseRevision(source, rate, date, inputs), view)
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onCancel() },
        title = { Text(if (source.mode == null) "환율 적용 확인" else "분담 변경 확인") },
        shape = MaterialTheme.shapes.medium,
        containerColor = p.surface,
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
                Text("지출 " + displayMoney(next.amountDecimal, next.currencyCode), color = p.textPrimary)
                if (foreign && changedCurrency) {
                    TripTextField(rate, { rate = it }, "1 ${next.currencyCode}당 $base",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), enabled = !saving)
                    TripDateField(label = "환율 기준일", date = date, error = null,
                        onDateSelected = { date = it })
                } else if (foreign) {
                    Text("적용 환율 $rate · " + tripDateLabel(date), color = p.textSecondary)
                }
                if (old != null) Text("기존 금액 " + displayMinor(old, base), color = p.textSecondary)
                if (total != null) {
                    Text("변경 금액 " + displayMinor(total, base),
                        style = MaterialTheme.typography.titleMedium, color = p.primaryAction)
                }
                source.mode?.let { mode ->
                    TripDivider()
                    Text("$payer 결제 · ${mode.label} ${source.shares.size}명",
                        style = MaterialTheme.typography.titleSmall)
                    if (diff != null && diff != 0L) {
                        Text(allocationDifferenceLabel(diff, base), color = p.warning)
                    }
                    source.shares.forEach { row ->
                        val id = row.participantId
                        val name = labels[id].orEmpty()
                        val amount = rows?.firstOrNull { it.participantId == id }?.amountMinor
                        if (direct && adjusting) {
                            TripTextField(inputs[id].orEmpty(), { inputs = inputs + (id to it) },
                                "$name 부담액 ($base)", enabled = !saving,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        } else {
                            val ratio = if (mode == SplitMode.PERCENT) " (${row.enteredValue}%)" else ""
                            val before = displayMinor(row.amountMinor, base)
                            val after = if (amount != null && row.amountMinor != amount)
                                " → " + displayMinor(amount, base) else ""
                            Text("$name$ratio · $before$after", color = p.textPrimary)
                        }
                    }
                }
                when {
                    total == null -> Text("유효한 금액과 환율, 기준일을 확인해 주세요.", color = p.warning)
                    rows == null && (!direct || diff == 0L) ->
                        Text("환율·분담 설정에서 기존 분담 정보를 확인해 주세요.", color = p.warning)
                    direct && diff == null -> Text("각 부담액을 확인해 주세요.", color = p.warning)
                    source.mode != null && !adjusting && !needsAdjustment ->
                        Text("기존 결제자와 분담 방식을 유지합니다.", color = p.textSecondary)
                    source.mode == null ->
                        Text("이 지출에만 환율을 적용합니다. 결제자와 분담은 따로 정할 수 있어요.", color = p.textSecondary)
                }
            }
        },
        confirmButton = {
            if (needsAdjustment) {
                TextButton(onClick = { adjusting = true }) { Text("분담 조정") }
            } else {
                if (allowSplitNavigation) {
                    TextButton(enabled = valid, onClick = { confirm(true) }) { Text("저장 후 분담 보기") }
                }
                TextButton(enabled = valid, onClick = { confirm(false) }) { Text("변경 저장") }
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, enabled = !saving) { Text("취소") }
        }
    )
}
