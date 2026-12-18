package com.hebi.tripcanvas.screens

import com.hebi.tripcanvas.data.local.ExpenseEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpenseRangeTest {
    @Test fun rateResetRequiresAUsableConvertedAmount() {
        assertFalse(canSaveRateOnly(null, 100L))
        assertFalse(canSaveRateOnly("1", null))
        assertFalse(canSaveRateOnly("1", 0L))
        assertTrue(canSaveRateOnly("1", 1L))
    }

    @Test fun overflowIsNotAMissingExchangeRate() {
        val row = ExpenseEntity("e", "t", "9223372036854775808", "KRW",
            "2027-05-15T12:00", "FOOD", "", null, 1, 1)
        assertTrue(row.exceedsSettlementRange("KRW"))
        assertFalse(row.copy(amountDecimal = "320000").exceedsSettlementRange("KRW"))
        assertFalse(row.copy(currencyCode = "USD", amountDecimal = "12.50").exceedsSettlementRange("KRW"))
    }
}
