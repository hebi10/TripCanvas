package com.hebi.tripcanvas.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

sealed interface TripUpdateResult {
    data object Updated : TripUpdateResult
    data object Missing : TripUpdateResult
    data class PeriodConflict(val affectedDates: List<String>) : TripUpdateResult
    data class CurrencyConflict(val savedCurrencies: List<String>) : TripUpdateResult
}

@Dao
interface TripDao {
    @Query("SELECT * FROM trips ORDER BY startDate ASC, createdAtMillis DESC")
    fun observeAll(): Flow<List<TripEntity>>

    @Query("SELECT * FROM trips WHERE id = :tripId LIMIT 1")
    fun observeById(tripId: String): Flow<TripEntity?>

    @Query("SELECT * FROM trips WHERE id = :tripId LIMIT 1")
    suspend fun findById(tripId: String): TripEntity?

    @Query(
        "SELECT date FROM itinerary_items WHERE tripId = :tripId " +
            "AND (date < :startDate OR date > :endDate) ORDER BY date"
    )
    suspend fun outOfRangeDates(tripId: String, startDate: String, endDate: String): List<String>

    @Query(
        "SELECT currencyCode FROM trip_budgets WHERE tripId = :tripId " +
            "UNION SELECT baseCurrencyCode FROM expenses WHERE tripId = :tripId AND baseCurrencyCode IS NOT NULL " +
            "UNION SELECT s.baseCurrencyCode FROM expense_shares s JOIN expenses e ON s.expenseId = e.id " +
            "WHERE e.tripId = :tripId ORDER BY 1"
    )
    suspend fun savedBaseCurrencies(tripId: String): List<String>

    @Insert
    suspend fun insert(trip: TripEntity)

    @Update
    suspend fun update(trip: TripEntity): Int

    @Transaction
    suspend fun updateWithinLimits(trip: TripEntity): TripUpdateResult {
        val current = findById(trip.id) ?: return TripUpdateResult.Missing
        if (trip.startDate != current.startDate || trip.endDate != current.endDate) {
            val outside = outOfRangeDates(trip.id, trip.startDate, trip.endDate)
            if (outside.isNotEmpty()) return TripUpdateResult.PeriodConflict(outside)
        }
        if (trip.currencyCode != current.currencyCode) {
            val saved = savedBaseCurrencies(trip.id)
            if (saved.any { it != trip.currencyCode }) return TripUpdateResult.CurrencyConflict(saved)
        }
        return if (update(trip) == 1) TripUpdateResult.Updated else TripUpdateResult.Missing
    }

    @Query("DELETE FROM trips WHERE id = :tripId")
    suspend fun deleteById(tripId: String): Int
}
