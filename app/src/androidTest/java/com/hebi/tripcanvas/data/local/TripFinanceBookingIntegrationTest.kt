package com.hebi.tripcanvas.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import com.hebi.tripcanvas.data.BookingInput
import com.hebi.tripcanvas.data.BookingRepository
import com.hebi.tripcanvas.data.BookingType
import com.hebi.tripcanvas.data.ExpenseRepository
import com.hebi.tripcanvas.data.TripCurrencyConflictException
import com.hebi.tripcanvas.data.TripFinanceRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.backup.TripBackupCodec
import com.hebi.tripcanvas.domain.ExpenseInput
import com.hebi.tripcanvas.domain.ExpenseRevision
import com.hebi.tripcanvas.domain.SplitMode
import com.hebi.tripcanvas.domain.calculateSettlement
import com.hebi.tripcanvas.domain.toInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TripFinanceBookingIntegrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun financeAllocationsConfirmAndInvalidateAfterAmountChange() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        try {
            db.tripDao().insert(trip("trip"))
            val finance = TripFinanceRepository(db.financeDao(), db.expenseDao())
            val expense = ExpenseRepository(db.expenseDao(), db.tripDao(), db.placeDao())
            val first = finance.addParticipant("trip", "민재")
            val second = finance.addParticipant("trip", "현지")
            val id = expense.save(
                "trip", ExpenseInput(
                    amount = "10", currencyCode = "USD",
                    date = "2026-11-11", time = "09:30"
                )
            )
            finance.saveAllocation(
                "trip", id, first, "1320", "2026-11-10", SplitMode.EQUAL,
                listOf(first to "", second to "")
            )
            val row = requireNotNull(db.expenseDao().find("trip", id))
            assertEquals("1320", row.rateToBaseDecimal)
            assertEquals("사용자 입력", row.rateSource)
            val split = db.financeDao().observeExpenseShares(id).first()
            assertEquals(listOf(6600L, 6600L), split.map { it.amountMinor }.sorted())
            assertTrue(split.all { it.splitMode == "EQUAL" && it.enteredValue.isEmpty() })
            val participants = db.financeDao().getParticipants("trip")
            val summary = calculateSettlement("KRW", participants, listOf(row), split)
            assertTrue(summary.readyToConfirm)
            assertEquals(6600L, summary.transfers.single().amountMinor)
            finance.confirm("trip")
            val confirmed = db.financeDao().observeConfirmation("trip").first()
            assertEquals(summary.fingerprint, confirmed?.fingerprint)

            val revised = ExpenseInput(
                amount = "11", currencyCode = "USD", date = "2026-11-11", time = "09:30"
            )
            assertTrue(runCatching { expense.save("trip", revised, id) }.isFailure)
            assertEquals(row, db.expenseDao().find("trip", id))
            assertEquals(split, db.financeDao().observeExpenseShares(id).first())
            val previous = expense.review(row)
            expense.save("trip", revised.copy(amount = "10.00", note = "메모"), id)
            assertEquals(split, db.financeDao().observeExpenseShares(id).first())
            val stale = ExpenseRevision(previous, "1320", "2026-11-10")
            assertTrue(runCatching { expense.save("trip", revised, id, stale) }.isFailure)
            val current = requireNotNull(db.expenseDao().find("trip", id))
            expense.save("trip", revised, id, stale.copy(source = expense.review(current)))
            assertEquals(listOf(7260L, 7260L), db.financeDao().getExpenseShares(id).map { it.amountMinor })
            assertEquals("1320", db.expenseDao().find("trip", id)?.rateToBaseDecimal)
            assertEquals(first, db.expenseDao().find("trip", id)?.payerParticipantId)
            val updated = calculateSettlement(
                "KRW", participants, db.expenseDao().observeForTrip("trip").first(),
                db.financeDao().observeTripShares("trip").first()
            )
            assertTrue(updated.readyToConfirm)
            assertFalse(updated.fingerprint == confirmed?.fingerprint)
            assertEquals(confirmed, db.financeDao().currentConfirmation("trip"))
            assertNull(finance.currentPreview("trip"))
            assertTrue(runCatching { finance.deleteParticipant("trip", first) }.isFailure)
            TripBackupCodec.validate(db.backupDao().snapshot())
        } finally { db.close() }
    }

    @Test
    fun rateChangeKeepsPayerRecalculatesAndNeverPartiallySaves() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        try {
            db.tripDao().insert(trip("trip"))
            val finance = TripFinanceRepository(db.financeDao(), db.expenseDao())
            val expenses = ExpenseRepository(db.expenseDao(), db.tripDao(), db.placeDao())
            val a = finance.addParticipant("trip", "A")
            val b = finance.addParticipant("trip", "B")
            val day = "2026-11-11"
            val input = ExpenseInput(amount = "12.50", currencyCode = "USD", date = day, time = "09:30")
            val id = expenses.save("trip", input)
            finance.saveAllocation("trip", id, a, "1350", day, SplitMode.EQUAL, listOf(a to "", b to ""))
            finance.confirm("trip")
            val old = requireNotNull(finance.currentPreview("trip"))
            val original = db.expenseDao().readReview("trip", id)
            assertEquals(listOf(8438L, 8437L), original.shares.map { it.amountMinor })
            finance.saveRate("trip", id, "1400", day)
            assertNull(finance.currentPreview("trip"))
            val next = db.expenseDao().readReview("trip", id)
            assertEquals(a, next.expense.payerParticipantId)
            assertEquals(listOf(8750L, 8750L), next.shares.map { it.amountMinor })
            assertTrue(runCatching { finance.saveRate("trip", id, "1410", day, expected = original) }.isFailure)
            finance.confirm("trip")
            val revised = requireNotNull(finance.currentPreview("trip"))
            assertFalse(old == revised)
            assertEquals(8750L, revised.summary.transfers.single().amountMinor)
            finance.revokeConfirmation("trip")
            assertNull(finance.currentPreview("trip"))
            finance.saveAllocation("trip", id, a, "1350", day, SplitMode.AMOUNT, listOf(a to "8375", b to "8500"))
            val before = db.backupDao().snapshot()
            assertTrue(runCatching { finance.saveRate("trip", id, "1400", day) }.isFailure)
            assertEquals(before, db.backupDao().snapshot())
            finance.saveRate("trip", id, "1400", day, adjustments = mapOf(a to "9000", b to "8500"))
            assertEquals(9000L, db.financeDao().getExpenseShares(id).first { it.participantId == a }.amountMinor)
            finance.saveAllocation("trip", id, a, "1350", day, SplitMode.PERCENT, listOf(a to "60", b to "40"))
            finance.saveRate("trip", id, "1400", day)
            val ratio = db.expenseDao().readReview("trip", id)
            assertEquals(mapOf(a to 10500L, b to 7000L), ratio.shares.associate { it.participantId to it.amountMinor })
            assertEquals(mapOf(a to "60", b to "40"), ratio.inputs())
            val toBase = input.copy(amount = "18000", currencyCode = "KRW")
            expenses.save("trip", toBase, id, ExpenseRevision(ratio, "", ""))
            val domestic = db.expenseDao().readReview("trip", id)
            assertNull(domestic.expense.rateToBaseDecimal)
            assertNull(domestic.expense.rateDate)
            assertEquals(a, domestic.expense.payerParticipantId)
            assertTrue(runCatching {
                expenses.save("trip", input, id, ExpenseRevision(domestic, "", ""))
            }.isFailure)
            assertEquals(domestic, db.expenseDao().readReview("trip", id))
            val saved = db.backupDao().snapshot()
            assertEquals(saved, TripBackupCodec.decode(TripBackupCodec.encode(saved)))
        } finally { db.close() }
    }

    @Test
    fun participantReferencesCannotBeDeletedAndBookingMetadataSurvivesBackup() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        try {
            db.tripDao().insert(trip("trip"))
            val finance = TripFinanceRepository(db.financeDao(), db.expenseDao())
            val p = finance.addParticipant("trip", "결제자")
            val q = finance.addParticipant("trip", "부담자")
            db.expenseDao().insert(ExpenseEntity(
                "exp", "trip", "100", "KRW", "2026-11-11T09:00:00",
                "FOOD", "", null, 1L, 1L
            ))
            finance.saveAllocation(
                "trip", "exp", p, "", "", SplitMode.EQUAL,
                listOf(p to "", q to "")
            )
            assertTrue(runCatching { finance.deleteParticipant("trip", p) }.isFailure)
            assertTrue(runCatching { finance.deleteParticipant("trip", q) }.isFailure)

            val repository = BookingRepository(db.bookingDao(), db.tripDao())
            val booking = repository.save(
                "trip", BookingInput(
                    type = BookingType.LODGING, title = "숙소",
                    startAtLocal = "2026-11-11T14:30",
                    referenceNumber = "CONFIDENTIAL-123", note = "예약 정보"
                )
            )
            repository.attachDocument(
                "trip", booking, "content://qa/document/file",
                "ticket.pdf", "application/pdf"
            ) { java.io.ByteArrayInputStream(byteArrayOf(1)) }
            assertEquals(1, repository.attachments(booking).first().size)
            val saved = db.backupDao().snapshot()
            assertEquals(1, saved.bookings.size)
            assertEquals(2, saved.participants.size)
            assertEquals(2, saved.shares.size)
            val decoded = TripBackupCodec.decode(TripBackupCodec.encode(saved))
            assertEquals(saved, decoded)
            assertFalse(TripBackupCodec.encode(decoded).contains("content://qa/document/file"))
            db.backupDao().replaceAll(decoded)
            assertEquals(1, db.bookingDao().observe("trip").first().size)
            assertTrue(db.bookingDao().observeAttachments(booking).first().isEmpty())
            assertEquals(2, db.financeDao().observeTripShares("trip").first().size)
            assertEquals(1, db.tripDao().deleteById("trip"))
            assertTrue(db.financeDao().observeTripShares("trip").first().isEmpty())
            assertTrue(db.backupDao().allTrips().isEmpty())
        } finally { db.close() }
    }

    @Test
    fun percentSplitModeAndEnteredPercentagesSurviveBackup() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        try {
            db.tripDao().insert(trip("trip"))
            val finance = TripFinanceRepository(db.financeDao(), db.expenseDao())
            val first = finance.addParticipant("trip", "첫째")
            val second = finance.addParticipant("trip", "둘째")
            db.expenseDao().insert(ExpenseEntity(
                "ratio", "trip", "101", "KRW",
                "2026-11-11T13:00:00", "FOOD", "", null, 1L, 1L
            ))
            finance.saveAllocation(
                "trip", "ratio", first, "", "", SplitMode.PERCENT,
                listOf(first to "60", second to "40")
            )
            val rows = db.financeDao().observeExpenseShares("ratio").first()
            assertEquals(listOf("PERCENT", "PERCENT"), rows.map { it.splitMode })
            assertEquals(setOf("60", "40"), rows.map { it.enteredValue }.toSet())
            assertEquals(101L, rows.sumOf { it.amountMinor })
            val snapshot = db.backupDao().snapshot()
            val roundTripped = TripBackupCodec.decode(TripBackupCodec.encode(snapshot))
            assertEquals(snapshot, roundTripped)
            val mixed = snapshot.copy(
                shares = rows.mapIndexed { index, row ->
                    if (index == 0) row.copy(splitMode = "AMOUNT") else row
                }
            )
            assertTrue(runCatching { TripBackupCodec.validate(mixed) }.isFailure)
        } finally { db.close() }
    }

    @Test
    fun tripCurrencyCannotInvalidateSavedFinanceAndCanRepairLegacyMismatch() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        try {
            val original = trip("trip")
            db.tripDao().insert(original)
            val trips = TripRepository(db.tripDao())
            val expenses = ExpenseRepository(db.expenseDao(), db.tripDao(), db.placeDao())
            val finance = TripFinanceRepository(db.financeDao(), db.expenseDao())
            val id = expenses.save(
                original.id, ExpenseInput(amount = "10", currencyCode = "USD", date = "2026-11-11", time = "09:30")
            )
            trips.update(original.id, original.toInput().copy(currencyCode = "EUR"))
            val changed = requireNotNull(db.tripDao().findById(original.id))
            assertEquals("EUR", changed.currencyCode)
            assertTrue(runCatching {
                expenses.setBudget(original.id, "10000", "KRW")
            }.isFailure)
            expenses.setBudget(original.id, "100.00", "EUR")
            assertTrue(runCatching {
                trips.update(original.id, changed.toInput().copy(currencyCode = "KRW"))
            }.exceptionOrNull() is TripCurrencyConflictException)
            finance.saveRate(original.id, id, "0.9", "2026-11-11")
            expenses.clearBudget(original.id)
            assertTrue(runCatching {
                trips.update(original.id, changed.toInput().copy(currencyCode = "KRW"))
            }.exceptionOrNull() is TripCurrencyConflictException)
            assertTrue(runCatching {
                finance.saveRate(original.id, id, "1300", "2026-11-11", expectedBaseCurrency = "KRW")
            }.isFailure)
            assertEquals("0.9", db.expenseDao().find(original.id, id)?.rateToBaseDecimal)
            val renamed = changed.copy(title = "제목 수정")
            trips.update(original.id, renamed.toInput())
            assertEquals(renamed.title, db.tripDao().findById(original.id)?.title)

            db.tripDao().update(renamed.copy(currencyCode = "KRW"))
            assertTrue(runCatching { TripBackupCodec.validate(db.backupDao().snapshot()) }.isFailure)
            trips.update(original.id, renamed.toInput())
            TripBackupCodec.validate(db.backupDao().snapshot())
            assertEquals("0.9", db.expenseDao().find(original.id, id)?.rateToBaseDecimal)
        } finally { db.close() }
    }

    @Test
    fun untouchedLegacyEqualSplitKeepsSavedAmountsAndConfirmation() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        try {
            val original = trip("trip")
            db.tripDao().insert(original)
            val expense = ExpenseEntity(
                "odd", original.id, "101", "KRW", "2026-11-11T09:00:00",
                "FOOD", "", null, 1L, 1L,
                payerParticipantId = "p1", baseCurrencyCode = "KRW"
            )
            db.financeDao().addParticipant(TripParticipantEntity("p1", original.id, "민재", 1L, 1L))
            db.financeDao().addParticipant(TripParticipantEntity("p2", original.id, "현지", 2L, 2L))
            db.expenseDao().insert(expense)
            val legacyShares = listOf(
                ExpenseShareEntity("odd", "p1", 50L, "KRW", "EQUAL", ""),
                ExpenseShareEntity("odd", "p2", 51L, "KRW", "EQUAL", "")
            )
            db.financeDao().insertShares(legacyShares)
            val finance = TripFinanceRepository(db.financeDao(), db.expenseDao())
            finance.confirm(original.id)
            finance.saveAllocation(
                original.id, expense.id, "p1", "", "", SplitMode.EQUAL, listOf("p1" to "", "p2" to "")
            )
            assertEquals(legacyShares, db.financeDao().observeExpenseShares(expense.id).first())
            assertEquals(expense, db.expenseDao().find(original.id, expense.id))
            val summary = calculateSettlement(
                "KRW", db.financeDao().getParticipants(original.id), listOf(expense), legacyShares
            )
            assertEquals(summary.fingerprint, db.financeDao().observeConfirmation(original.id).first()?.fingerprint)
        } finally { db.close() }
    }

    @Test
    fun removingObsoleteFinancePreservesTheExpenseAndAllowsACurrencyRepair() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TripDatabase::class.java).build()
        try {
            val oldTrip = trip("trip").copy(currencyCode = "XXX")
            val expense = ExpenseEntity(
                "qa-expense", oldTrip.id, "10.00", "USD", "2026-11-11T09:00:00",
                "FOOD", "", null, 1L, 1L,
                baseCurrencyCode = "XXX", rateToBaseDecimal = "1300",
                rateDate = "2026-11-11", rateSource = "사용자 입력"
            )
            db.tripDao().insert(oldTrip)
            db.expenseDao().insert(expense)
            val legacySnapshot = db.backupDao().snapshot()
            assertEquals(legacySnapshot, TripBackupCodec.decode(TripBackupCodec.encode(legacySnapshot)))
            val trips = TripRepository(db.tripDao())
            val finance = TripFinanceRepository(db.financeDao(), db.expenseDao())
            val corrected = oldTrip.toInput().copy(currencyCode = "KRW")
            assertTrue(runCatching { trips.update(oldTrip.id, corrected) }.exceptionOrNull() is TripCurrencyConflictException)
            finance.clearObsoleteFinance(oldTrip.id, expense.id, "XXX")
            trips.update(oldTrip.id, corrected)
            val kept = requireNotNull(db.expenseDao().find(oldTrip.id, expense.id))
            assertEquals("10.00", kept.amountDecimal)
            assertEquals("USD", kept.currencyCode)
            assertNull(kept.baseCurrencyCode)
            assertNull(kept.rateToBaseDecimal)
            TripBackupCodec.validate(db.backupDao().snapshot())
        } finally { db.close() }
    }

    private fun trip(id: String) = TripEntity(
        id, "QA 제주 여행", "2026-11-10", "2026-11-12", "한국", "제주",
        "Asia/Seoul", "KRW", "", "", 1L, 1L
    )
}
