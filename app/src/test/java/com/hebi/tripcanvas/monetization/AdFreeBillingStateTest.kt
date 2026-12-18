package com.hebi.tripcanvas.monetization

import org.junit.Assert.assertEquals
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

    @Test fun failedRefreshAfterCheckoutAllowsRetryWithoutAnotherPurchase() {
        val opening = free.copy(purchaseStatus = PurchaseStatus.Opening)
        assertFalse(opening.canRestorePurchases)
        val failed = opening.purchaseQueryFailed()
        assertTrue(failed.canRestorePurchases)
        assertFalse(failed.resolved)
        assertFalse(failed.canPurchase)
        assertFalse(failed.adFree)
        assertFalse(failed.message.isNullOrBlank())
    }

    @Test fun failedRefreshDoesNotDiscardAPendingPurchaseOrAcknowledgement() {
        listOf(PurchaseStatus.Pending, PurchaseStatus.Acknowledging).forEach { status ->
            val failed = free.copy(purchaseStatus = status).purchaseQueryFailed()
            assertEquals(status, failed.purchaseStatus)
            assertTrue(failed.canRestorePurchases)
            assertFalse(failed.canPurchase)
        }
    }
}
