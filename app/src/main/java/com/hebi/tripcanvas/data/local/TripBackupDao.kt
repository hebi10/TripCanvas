package com.hebi.tripcanvas.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface TripBackupDao {
    @Query("SELECT * FROM trips ORDER BY id")
    suspend fun allTrips(): List<TripEntity>

    @Query("SELECT * FROM places ORDER BY id")
    suspend fun allPlaces(): List<PlaceEntity>

    @Query("SELECT * FROM itinerary_items ORDER BY id")
    suspend fun allItineraries(): List<ItineraryItemEntity>

    @Query("SELECT * FROM expenses ORDER BY id")
    suspend fun allExpenses(): List<ExpenseEntity>

    @Query("SELECT * FROM trip_budgets ORDER BY tripId")
    suspend fun allBudgets(): List<TripBudgetEntity>

    @Query("SELECT * FROM checklist_items ORDER BY id")
    suspend fun allChecklist(): List<ChecklistItemEntity>

    @Query("SELECT * FROM trip_participants ORDER BY id")
    suspend fun allParticipants(): List<TripParticipantEntity>

    @Query("SELECT * FROM expense_shares ORDER BY expenseId, participantId")
    suspend fun allShares(): List<ExpenseShareEntity>

    @Query("SELECT * FROM trip_settlements ORDER BY tripId")
    suspend fun allSettlements(): List<TripSettlementEntity>

    @Query("SELECT * FROM bookings ORDER BY id")
    suspend fun allBookings(): List<BookingEntity>

    @Query("SELECT * FROM booking_attachments ORDER BY id")
    suspend fun allBookingAttachments(): List<BookingAttachmentEntity>

    @Query("SELECT * FROM visit_records ORDER BY id")
    suspend fun allVisits(): List<VisitRecordEntity>

    @Query("SELECT * FROM travel_moments ORDER BY id")
    suspend fun allMoments(): List<TravelMomentEntity>

    // Scope at the query boundary. An unrelated trip's attachment references
    // must never reach the transfer preview or its stream checks.
    @Query("SELECT * FROM trips WHERE id = :tripId ORDER BY id")
    suspend fun scopedTrip(tripId: String): List<TripEntity>

    @Query("SELECT * FROM places WHERE tripId = :tripId ORDER BY id")
    suspend fun scopedPlace(tripId: String): List<PlaceEntity>

    @Query("SELECT * FROM itinerary_items WHERE tripId = :tripId ORDER BY id")
    suspend fun scopedItineraryItem(tripId: String): List<ItineraryItemEntity>

    @Query("SELECT * FROM expenses WHERE tripId = :tripId ORDER BY id")
    suspend fun scopedExpense(tripId: String): List<ExpenseEntity>

    @Query("SELECT * FROM trip_budgets WHERE tripId = :tripId ORDER BY tripId")
    suspend fun scopedTripBudget(tripId: String): List<TripBudgetEntity>

    @Query("SELECT * FROM checklist_items WHERE tripId = :tripId ORDER BY id")
    suspend fun scopedChecklistItem(tripId: String): List<ChecklistItemEntity>

    @Query("SELECT * FROM trip_participants WHERE tripId = :tripId ORDER BY id")
    suspend fun scopedTripParticipant(tripId: String): List<TripParticipantEntity>

    @Query("SELECT * FROM expense_shares WHERE expenseId IN (SELECT id FROM expenses WHERE tripId = :tripId) ORDER BY expenseId, participantId")
    suspend fun scopedExpenseShare(tripId: String): List<ExpenseShareEntity>

    @Query("SELECT * FROM trip_settlements WHERE tripId = :tripId ORDER BY tripId")
    suspend fun scopedTripSettlement(tripId: String): List<TripSettlementEntity>

    @Query("SELECT * FROM bookings WHERE tripId = :tripId ORDER BY id")
    suspend fun scopedBooking(tripId: String): List<BookingEntity>

    @Query("SELECT * FROM visit_records WHERE tripId = :tripId ORDER BY id")
    suspend fun scopedVisitRecord(tripId: String): List<VisitRecordEntity>

    @Query("SELECT * FROM travel_moments WHERE tripId = :tripId ORDER BY id")
    suspend fun scopedTravelMoment(tripId: String): List<TravelMomentEntity>

    @Query("SELECT * FROM booking_attachments WHERE bookingId IN (SELECT id FROM bookings WHERE tripId = :tripId) ORDER BY id")
    suspend fun scopedBookingAttachment(tripId: String): List<BookingAttachmentEntity>

    @Transaction
    suspend fun tripSnapshot(tripId: String): TripBackupSnapshot = TripBackupSnapshot(
        trips = scopedTrip(tripId),
        places = scopedPlace(tripId),
        itineraries = scopedItineraryItem(tripId),
        expenses = scopedExpense(tripId),
        budgets = scopedTripBudget(tripId),
        checklist = scopedChecklistItem(tripId),
        participants = scopedTripParticipant(tripId),
        shares = scopedExpenseShare(tripId),
        settlements = scopedTripSettlement(tripId),
        bookings = scopedBooking(tripId),
        visits = scopedVisitRecord(tripId),
        moments = scopedTravelMoment(tripId)
    )

    @Query("DELETE FROM expense_shares")
    suspend fun deleteAllShares()

    @Query("DELETE FROM trips")
    suspend fun deleteAllTrips()

    @Insert suspend fun insertTrips(items: List<TripEntity>)
    @Insert suspend fun insertPlaces(items: List<PlaceEntity>)
    @Insert suspend fun insertItineraries(items: List<ItineraryItemEntity>)
    @Insert suspend fun insertExpenses(items: List<ExpenseEntity>)
    @Insert suspend fun insertBudgets(items: List<TripBudgetEntity>)
    @Insert suspend fun insertChecklist(items: List<ChecklistItemEntity>)
    @Insert suspend fun insertParticipants(items: List<TripParticipantEntity>)
    @Insert suspend fun insertShares(items: List<ExpenseShareEntity>)
    @Insert suspend fun insertSettlements(items: List<TripSettlementEntity>)
    @Insert suspend fun insertBookings(items: List<BookingEntity>)
    @Insert suspend fun insertBookingAttachments(items: List<BookingAttachmentEntity>)
    @Insert suspend fun insertVisits(items: List<VisitRecordEntity>)
    @Insert suspend fun insertMoments(items: List<TravelMomentEntity>)

    @Transaction
    suspend fun snapshot(): TripBackupSnapshot = TripBackupSnapshot(
        trips = allTrips(),
        places = allPlaces(),
        itineraries = allItineraries(),
        expenses = allExpenses(),
        budgets = allBudgets(),
        checklist = allChecklist(),
        participants = allParticipants(),
        shares = allShares(),
        settlements = allSettlements(),
        bookings = allBookings(),
        visits = allVisits(),
        moments = allMoments()
    )

    @Transaction
    suspend fun replaceAll(snapshot: TripBackupSnapshot) {
        deleteAllShares()
        deleteAllTrips()
        insertSnapshot(snapshot)
    }

    // Default ABORT policy is intentional. A conflicting child ID must roll
    // back the entire addition, never replace an existing trip's row.
    @Transaction
    suspend fun insertSnapshot(snapshot: TripBackupSnapshot) {
        insertTrips(snapshot.trips)
        insertPlaces(snapshot.places)
        insertItineraries(snapshot.itineraries)
        insertExpenses(snapshot.expenses)
        insertBudgets(snapshot.budgets)
        insertChecklist(snapshot.checklist)
        insertParticipants(snapshot.participants)
        insertShares(snapshot.shares)
        insertSettlements(snapshot.settlements)
        insertBookings(snapshot.bookings)
        insertVisits(snapshot.visits)
        insertMoments(snapshot.moments)
    }
}
