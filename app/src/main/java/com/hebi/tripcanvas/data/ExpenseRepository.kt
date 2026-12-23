package com.hebi.tripcanvas.data

import com.hebi.tripcanvas.data.local.ExpenseDao
import com.hebi.tripcanvas.data.local.ExpenseEntity
import com.hebi.tripcanvas.data.local.PlaceDao
import com.hebi.tripcanvas.data.local.TripBudgetEntity
import com.hebi.tripcanvas.data.local.TripDao
import com.hebi.tripcanvas.domain.ExpenseInput
import com.hebi.tripcanvas.domain.ValidExpense
import com.hebi.tripcanvas.domain.ExpenseRevision
import com.hebi.tripcanvas.domain.requiresAllocationReview
import com.hebi.tripcanvas.domain.validateExpense
import com.hebi.tripcanvas.domain.validateMoney
import java.time.Clock
import java.util.UUID
import kotlinx.coroutines.flow.Flow

class ExpenseRepository(
    private val dao: ExpenseDao,
    private val trips: TripDao,
    private val places: PlaceDao,
    private val clock: Clock = Clock.systemUTC()
) {
    fun observe(tripId: String): Flow<List<ExpenseEntity>> = dao.observeForTrip(tripId)
    fun observeItem(tripId: String, itemId: String): Flow<ExpenseEntity?> = dao.observeById(tripId, itemId)
    fun observeBudget(tripId: String): Flow<TripBudgetEntity?> = dao.observeBudget(tripId)

    suspend fun review(item: ExpenseEntity) = dao.readReview(item.tripId, item.id).also {
        check(it.expense == item) { "지출이 변경되었습니다. 다시 열어 주세요." }
    }

    suspend fun save(
        tripId: String,
        input: ExpenseInput,
        itemId: String? = null,
        revision: ExpenseRevision? = null
    ): String {
        requireNotNull(trips.findById(tripId)) { "Trip not found" }
        val valid = requireNotNull(validateExpense(input).valid) { "Invalid expense" }
        verifyPlace(tripId, valid)
        val previous = itemId?.let {
            dao.find(tripId, it) ?: throw NoSuchElementException("Expense not found")
        }
        val now = clock.millis()
        if (previous == null) {
            val id = UUID.randomUUID().toString()
            dao.insert(ExpenseEntity(
                id, tripId, valid.amountDecimal, valid.currencyCode,
                valid.occurredAtLocal, valid.category, valid.note, valid.placeId,
                now, now
            ))
            return id
        }
        if (previous.requiresAllocationReview(valid) || revision != null) {
            check(revision?.source?.expense == previous) { "지출이 변경되었습니다. 분담을 다시 확인해 주세요." }
        }
        val edited = previous.copy(
            amountDecimal = valid.amountDecimal,
            currencyCode = valid.currencyCode,
            occurredAtLocal = valid.occurredAtLocal,
            category = valid.category,
            note = valid.note,
            placeId = valid.placeId,
            updatedAtMillis = now
        )
        val updated = revision?.let { it.source.withRate(edited, it.rate, it.date) } ?: edited
        val rows = revision?.let { it.source.recalculate(updated, it.adjustments) }.orEmpty()
        val affected = dao.updateCurrent(previous, updated, revision?.source, rows)
        if (affected != 1) throw NoSuchElementException("Expense was removed")
        return previous.id
    }

    suspend fun delete(tripId: String, itemId: String) {
        if (dao.delete(tripId, itemId) != 1) throw NoSuchElementException("Expense not found")
    }

    suspend fun setBudget(tripId: String, amount: String, currencyCode: String) {
        val valid = requireNotNull(validateMoney(amount, currencyCode)) { "Invalid budget" }
        dao.setBudgetInTripCurrency(TripBudgetEntity(
            tripId = tripId,
            amountDecimal = valid.amountDecimal,
            currencyCode = valid.currencyCode,
            updatedAtMillis = clock.millis()
        ))
    }

    suspend fun clearBudget(tripId: String) {
        requireNotNull(trips.findById(tripId)) { "Trip not found" }
        dao.clearBudget(tripId)
    }

    private suspend fun verifyPlace(tripId: String, expense: ValidExpense) {
        val placeId = expense.placeId ?: return
        requireNotNull(places.findForTrip(tripId, placeId)) {
            "The selected place is not part of this trip"
        }
    }
}
