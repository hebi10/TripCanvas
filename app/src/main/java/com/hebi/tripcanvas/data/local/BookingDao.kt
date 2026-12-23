package com.hebi.tripcanvas.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BookingDao {
    @Query("SELECT * FROM bookings WHERE tripId = :tripId ORDER BY startAtLocal,id")
    fun observe(tripId: String): Flow<List<BookingEntity>>

    @Query("SELECT * FROM bookings WHERE tripId = :tripId AND id = :id LIMIT 1")
    suspend fun find(tripId: String, id: String): BookingEntity?

    @Query("SELECT * FROM bookings WHERE tripId = :tripId AND id = :id LIMIT 1")
    fun observeItem(tripId: String, id: String): Flow<BookingEntity?>

    @Insert
    suspend fun insert(item: BookingEntity)

    @Update
    suspend fun update(item: BookingEntity): Int

    @Query("DELETE FROM bookings WHERE tripId = :tripId AND id = :id")
    suspend fun delete(tripId: String, id: String): Int

    @Query("SELECT * FROM booking_attachments WHERE bookingId = :id ORDER BY addedAtMillis,id")
    fun observeAttachments(id: String): Flow<List<BookingAttachmentEntity>>

    @Insert
    suspend fun addAttachment(item: BookingAttachmentEntity)

    @Transaction
    suspend fun insertWithAttachments(item: BookingEntity, documents: List<BookingAttachmentEntity>) {
        insert(item)
        documents.forEach {
            require(it.bookingId == item.id)
            addAttachment(it)
        }
    }

    @Query("""UPDATE booking_attachments SET uriString = :uri, displayName = :name, mimeType = :mime,
        addedAtMillis = :addedAt WHERE id = :id AND bookingId = :bookingId AND uriString = :previousUri""")
    suspend fun replaceAttachment(
        id: String, bookingId: String, previousUri: String, uri: String, name: String, mime: String, addedAt: Long
    ): Int

    @Query("DELETE FROM booking_attachments WHERE id = :id AND bookingId = :bookingId")
    suspend fun deleteAttachment(bookingId: String, id: String): Int
}
