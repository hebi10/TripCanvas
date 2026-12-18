package com.hebi.tripcanvas.monetization

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdFreeBillingStateTest {
    private val free = AdFreeBillingState(connected = true, resolved = true)

    @Test fun purchaseRequiresAResolvedFreeAccountAndAvailableConnection() {
        assertTrue(free.canPurchase)
        assertFalse(free.copy(connected = false).canPurchase)
        assertFalse(free.copy(resolved = false).canPurchase)
        assertFalse(free.copy(plansLoading = true).canPurchase)
        assertFalse(free.copy(adFree = true).canPurchase)
    }

    @Test fun preventResubmissionUntilCancelledOrResolved() {
        listOf(PurchaseStatus.Opening, PurchaseStatus.Pending, PurchaseStatus.Acknowledging).forEach {
            assertFalse(free.copy(purchaseStatus = it).canPurchase)
        }
        assertTrue(free.copy(purchaseStatus = PurchaseStatus.Cancelled).canPurchase)
    }
}
