package com.hebi.tripcanvas.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TravelJournalDao {
    @Query("SELECT * FROM visit_records WHERE tripId = :tripId ORDER BY visitAtUtcMillis DESC, id")
    fun observeVisits(tripId: String): Flow<List<VisitRecordEntity>>

    @Query("SELECT * FROM travel_moments WHERE tripId = :tripId ORDER BY createdAtUtcMillis DESC, id")
    fun observeMoments(tripId: String): Flow<List<TravelMomentEntity>>

    @Query("SELECT * FROM visit_records WHERE tripId = :tripId AND itineraryItemId = :itemId LIMIT 1")
    suspend fun findVisit(tripId: String, itemId: String): VisitRecordEntity?

    @Query("SELECT * FROM visit_records WHERE tripId = :tripId AND id = :visitId LIMIT 1")
    suspend fun findVisitById(tripId: String, visitId: String): VisitRecordEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertVisit(record: VisitRecordEntity): Long

    @Insert
    suspend fun insertMoment(record: TravelMomentEntity)

    @Query("UPDATE travel_moments SET photoUri = :photoUri WHERE tripId = :tripId AND id = :momentId")
    suspend fun replaceMomentPhoto(tripId: String, momentId: String, photoUri: String): Int

    @Query("""UPDATE travel_moments SET caption = :caption, photoUri = :photo
        WHERE tripId = :tripId AND id = :id AND caption = :previousCaption AND photoUri IS :previousPhoto""")
    suspend fun editMoment(
        tripId: String, id: String, previousCaption: String, previousPhoto: String?,
        caption: String, photo: String?
    ): Int

    @Query("""DELETE FROM travel_moments
        WHERE tripId = :tripId AND id = :id AND caption = :previousCaption AND photoUri IS :previousPhoto""")
    suspend fun deleteMoment(tripId: String, id: String, previousCaption: String, previousPhoto: String?): Int

    @Query("UPDATE visit_records SET visitAtUtcMillis = :visitAtUtcMillis WHERE tripId = :tripId AND id = :visitId")
    suspend fun updateVisitTime(tripId: String, visitId: String, visitAtUtcMillis: Long): Int

    @Query("DELETE FROM visit_records WHERE tripId = :tripId AND id = :visitId")
    suspend fun deleteVisit(tripId: String, visitId: String): Int

    @Query("UPDATE travel_moments SET visitId = NULL WHERE tripId = :tripId AND visitId = :visitId")
    suspend fun unlinkMoments(tripId: String, visitId: String)

    @Transaction
    suspend fun deleteVisitKeepingMemories(tripId: String, visitId: String): Boolean {
        unlinkMoments(tripId, visitId)
        return deleteVisit(tripId, visitId) == 1
    }
}
