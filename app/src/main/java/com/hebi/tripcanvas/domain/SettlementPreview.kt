package com.hebi.tripcanvas.domain

import com.hebi.tripcanvas.data.local.TripEntity
import com.hebi.tripcanvas.data.local.TripSettlementEntity
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/** Only the fields a traveller can choose in the preview. Never serialize an expense or a trip. */
data class SettlementPreview(
    val reviewedAt: Long,
    val tripName: String,
    val startDate: String,
    val endDate: String,
    val summary: SettlementSummary
) {
    private val people = summary.balances.filter { it.paidMinor != 0L || it.owedMinor != 0L }

    val aliases = people.mapIndexed { index, person ->
        person.participantId to anonymousParticipant(index)
    }.toMap()

    fun keyForPreview(): String = people.joinToString(" · ") {
        aliases.getValue(it.participantId) + " = " + it.displayName.singleLine()
    }

    fun text(includeNames: Boolean, includeTitle: Boolean, includeDates: Boolean, includeBalances: Boolean): String {
        val currency = summary.baseCurrencyCode
        val labels = if (includeNames) people.associate { it.participantId to it.displayName.singleLine() } else aliases
        val digits = requireNotNull(validCurrency(currency)).defaultFractionDigits
        val number = NumberFormat.getNumberInstance(Locale.KOREA).apply {
            minimumFractionDigits = digits
            maximumFractionDigits = digits
            roundingMode = RoundingMode.UNNECESSARY
        }
        fun amount(minor: Long): String {
            val normalized = number.format(BigDecimal.valueOf(minor, digits))
            return if (currency == "KRW") "${normalized}원" else "$currency $normalized"
        }
        return buildList {
            if (includeTitle) add(tripName.singleLine())
            if (includeDates) add(startDate.replace('-', '.') + " – " + endDate.replace('-', '.'))
            add("정산 제안 ($currency)")
            if (summary.transfers.isEmpty()) add("보낼 금액 없음")
            for (transfer in summary.transfers) {
                val from = labels.getValue(transfer.fromParticipantId)
                val to = labels.getValue(transfer.toParticipantId)
                add("$from → $to  " + amount(transfer.amountMinor))
            }
            if (includeBalances) {
                add("")
                for (person in people) {
                    val id = labels.getValue(person.participantId)
                    add("$id  지불 " + amount(person.paidMinor) + " · 부담 " + amount(person.owedMinor))
                }
            }
            add("")
            add("실제 송금은 진행되지 않습니다.")
        }.joinToString("\n")
    }
}

internal fun settlementPreview(
    trip: TripEntity,
    summary: SettlementSummary,
    review: TripSettlementEntity?
): SettlementPreview? {
    if (review == null || !summary.readyToConfirm || review.tripId != trip.id ||
        review.fingerprint != summary.fingerprint || trip.currencyCode != summary.baseCurrencyCode
    ) return null
    return SettlementPreview(review.confirmedAtMillis, trip.title, trip.startDate, trip.endDate, summary)
}

private fun String.singleLine(): String = replace(Regex("[\\p{Cc}\\p{Zl}\\p{Zp}]+"), " ").trim()

private fun anonymousParticipant(index: Int): String {
    var i = index
    var result = ""
    do {
        result = ('A' + (i % 26)) + result
        i = i / 26 - 1
    } while (i >= 0)
    return result
}
