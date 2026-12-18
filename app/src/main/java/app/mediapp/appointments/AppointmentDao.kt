package app.mediapp.appointments

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import java.time.Instant
import kotlinx.coroutines.flow.Flow

@Dao
interface AppointmentDao {
    @Query("SELECT * FROM appointments WHERE deletedAt IS NULL ORDER BY startsAt")
    fun all(): Flow<List<Appointment>>

    @Query("SELECT * FROM appointments WHERE id = :id AND deletedAt IS NULL")
    suspend fun appointment(id: String): Appointment?

    // One transaction, so a series is never saved halfway.
    @Upsert
    suspend fun upsert(appointments: List<Appointment>)

    // Marks them deleted, like delete() below.
    @Query("UPDATE appointments SET deletedAt = :now, updatedAt = :now WHERE seriesId = :seriesId AND startsAt >= :from AND deletedAt IS NULL")
    suspend fun deleteSeriesFrom(seriesId: String, from: Instant, now: Instant)
}

suspend fun AppointmentDao.delete(appointment: Appointment) {
    val now = Instant.now()
    upsert(listOf(appointment.copy(deletedAt = now, updatedAt = now)))
}
