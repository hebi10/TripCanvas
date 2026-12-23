package com.hebi.tripcanvas.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.hebi.tripcanvas.domain.ExpenseReview
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expenses WHERE tripId = :tripId ORDER BY occurredAtLocal DESC, createdAtMillis DESC, id")
    fun observeForTrip(tripId: String): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses WHERE tripId = :tripId AND id = :id LIMIT 1")
    fun observeById(tripId: String, id: String): Flow<ExpenseEntity?>

    @Query("SELECT * FROM expenses WHERE tripId = :tripId AND id = :id LIMIT 1")
    suspend fun find(tripId: String, id: String): ExpenseEntity?

    @Insert
    suspend fun insert(item: ExpenseEntity)

    @Update
    suspend fun update(item: ExpenseEntity): Int

    @Query("DELETE FROM expense_shares WHERE expenseId = :expenseId")
    suspend fun clearExpenseShares(expenseId: String)

    @Query("SELECT * FROM expense_shares WHERE expenseId = :id ORDER BY participantId")
    suspend fun readShares(id: String): List<ExpenseShareEntity>

    @Query("SELECT * FROM trip_participants WHERE tripId = :tripId ORDER BY createdAtMillis,id")
    suspend fun readParticipants(tripId: String): List<TripParticipantEntity>

    @Insert
    suspend fun insertRevisedShares(shares: List<ExpenseShareEntity>)

    @Transaction
    suspend fun readReview(tripId: String, id: String): ExpenseReview =
        ExpenseReview(
            requireNotNull(find(tripId, id)), requireNotNull(tripCurrency(tripId)),
            readShares(id), readParticipants(tripId)
        )

    @Transaction
    suspend fun updateCurrent(
        previous: ExpenseEntity, item: ExpenseEntity, review: ExpenseReview?, revisedShares: List<ExpenseShareEntity>
    ): Int {
        check(find(item.tripId, item.id) == previous) { "Expense changed while saving" }
        if (review != null) {
            check(review == readReview(item.tripId, item.id)) { "지출 또는 분담 정보가 변경되었습니다. 다시 확인해 주세요." }
        }
        val changed = update(item)
        if (changed == 1 && review != null && review.shares != revisedShares) {
            clearExpenseShares(item.id)
            if (revisedShares.isNotEmpty()) insertRevisedShares(revisedShares)
        }
        return changed
    }

    @Query("DELETE FROM expenses WHERE tripId = :tripId AND id = :id")
    suspend fun delete(tripId: String, id: String): Int

    @Query("SELECT * FROM trip_budgets WHERE tripId = :tripId LIMIT 1")
    fun observeBudget(tripId: String): Flow<TripBudgetEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBudget(budget: TripBudgetEntity)

    @Query("SELECT currencyCode FROM trips WHERE id = :tripId")
    suspend fun tripCurrency(tripId: String): String?

    @Transaction
    suspend fun setBudgetInTripCurrency(budget: TripBudgetEntity) {
        require(tripCurrency(budget.tripId) == budget.currencyCode) {
            "여행 기본 통화가 바뀌었습니다. 다시 열어 예산을 확인해 주세요."
        }
        upsertBudget(budget)
    }

    @Query("DELETE FROM trip_budgets WHERE tripId = :tripId")
    suspend fun clearBudget(tripId: String)
}
