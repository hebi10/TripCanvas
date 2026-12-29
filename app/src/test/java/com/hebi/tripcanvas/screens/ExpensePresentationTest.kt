package com.hebi.tripcanvas.screens

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpensePresentationTest {
    @Test fun singleExclusionExplainsTheCorrectNextAction() {
        assertEquals(
            "미환산 USD 12.50 제외 · 환율 입력",
            pendingConversionLabel("USD 12.50", 1, 0, expanded = false)
        )
        assertEquals(
            "정산 범위 초과 KRW 9,223,372,036,854,775,808 제외 · 금액 수정",
            pendingConversionLabel("KRW 9,223,372,036,854,775,808", 1, 1, expanded = false)
        )
    }

    @Test fun twoCurrenciesRemainSeparateInTheBudgetAnnouncement() {
        val pending = linkedMapOf("USD" to "12.50".toBigDecimal(), "JPY" to "1000".toBigDecimal())
        assertEquals("USD 12.50, JPY 1,000 합계 제외", budgetExclusionLabel(pending))
        assertEquals(null, budgetExclusionLabel(emptyMap()))
    }

    @Test fun mixedExclusionsKeepTheCountAndReasonWhenExpanded() {
        val summary = "USD 20.00 · 3건 합계 제외 · 환산 필요 2건 · 정산 범위 초과 1건"
        assertEquals("$summary · 펼치기", pendingConversionLabel("USD 20.00", 3, 1, expanded = false))
        assertEquals("$summary · 접기", pendingConversionLabel("USD 20.00", 3, 1, expanded = true))
    }

    @Test fun reviewTimeUsesTheDestinationDateAndTime() {
        val time = Instant.parse("2026-11-19T16:23:00Z").toEpochMilli()
        val label = settlementReviewTimeLabel(time, "Asia/Seoul")
        assertTrue(label.contains("2026.11.20 (금) 01:23"))
        assertTrue(label.contains("한국 시간 (KST)"))
    }

    @Test fun repeatedLocalReviewHourKeepsTheOffsetOfTheActualInstant() {
        val first = Instant.parse("2026-11-01T05:30:00Z").toEpochMilli()
        val second = Instant.parse("2026-11-01T06:30:00Z").toEpochMilli()
        val earlier = settlementReviewTimeLabel(first, "America/New_York")
        val later = settlementReviewTimeLabel(second, "America/New_York")
        assertTrue(earlier.contains("01:30") && earlier.contains("UTC-04:00"))
        assertTrue(later.contains("01:30") && later.contains("UTC-05:00"))
    }
}
