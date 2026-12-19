package app.mediapp.appointments

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

@Dao
interface AppointmentDao {
    // All non-deleted appointments (including archived). Filtered in UI like medications.
    @Query("SELECT * FROM appointments WHERE deletedAt IS NULL ORDER BY startsAt")
    fun all(): Flow<List<Appointment>>

    @Query("SELECT * FROM appointments WHERE id = :id AND deletedAt IS NULL")
    suspend fun appointment(id: String): Appointment?

    @Query("SELECT * FROM appointments WHERE deletedAt IS NULL AND archivedAt IS NULL AND startsAt >= :todayStart ORDER BY startsAt, id LIMIT :limit")
    fun upcoming(todayStart: Instant, limit: Int): Flow<List<Appointment>>

    @Query("SELECT COUNT(*) FROM appointments WHERE deletedAt IS NULL AND archivedAt IS NULL AND startsAt >= :todayStart")
    fun upcomingTotal(todayStart: Instant): Flow<Int>

    @Query("SELECT * FROM appointments WHERE deletedAt IS NULL AND archivedAt IS NULL AND startsAt < :todayStart ORDER BY startsAt DESC, id DESC LIMIT :limit")
    fun past(todayStart: Instant, limit: Int): Flow<List<Appointment>>

    @Query("SELECT COUNT(*) FROM appointments WHERE deletedAt IS NULL AND archivedAt IS NULL AND startsAt < :todayStart")
    fun pastTotal(todayStart: Instant): Flow<Int>

    @Query("SELECT * FROM appointments WHERE deletedAt IS NULL AND archivedAt IS NOT NULL ORDER BY archivedAt DESC, startsAt, id LIMIT :limit")
    fun archived(limit: Int): Flow<List<Appointment>>

    @Query("SELECT COUNT(*) FROM appointments WHERE deletedAt IS NULL AND archivedAt IS NOT NULL")
    fun archivedTotal(): Flow<Int>

    @Query("SELECT * FROM appointments WHERE seriesId = :seriesId AND deletedAt IS NULL ORDER BY startsAt")
    suspend fun series(seriesId: String): List<Appointment>

    // One transaction, so a series is never saved halfway.
    @Upsert
    suspend fun upsert(appointments: List<Appointment>)

    // Marks them deleted, like delete() below.
    @Query("UPDATE appointments SET deletedAt = :now, updatedAt = :now WHERE seriesId = :seriesId AND startsAt >= :from AND deletedAt IS NULL")
    suspend fun deleteSeriesFrom(seriesId: String, from: Instant, now: Instant)

    // Archiving hides from calendar but keeps history.
    @Query("UPDATE appointments SET archivedAt = :archivedAt, updatedAt = :now WHERE seriesId = :seriesId AND startsAt >= :from AND deletedAt IS NULL")
    suspend fun setArchivedSeriesFrom(seriesId: String, from: Instant, archivedAt: Instant?, now: Instant)

    @Transaction
    suspend fun replaceSeriesFrom(seriesId: String, from: Instant, rows: List<Appointment>, now: Instant) {
        deleteSeriesFrom(seriesId, from, now)
        upsert(rows)
    }
}

const val APPOINTMENT_PAGE_SIZE = 20

data class AppointmentSection(val rows: List<Appointment>, val total: Int)

data class AppointmentList(val upcoming: AppointmentSection, val past: AppointmentSection, val archived: AppointmentSection)

fun AppointmentDao.appointmentList(
    todayStart: Instant,
    upcomingLimit: Int,
    pastLimit: Int,
    archiveLimit: Int,
): Flow<AppointmentList> = combine(
    combine(upcoming(todayStart, upcomingLimit), upcomingTotal(todayStart), ::AppointmentSection),
    combine(past(todayStart, pastLimit), pastTotal(todayStart), ::AppointmentSection),
    combine(archived(archiveLimit), archivedTotal(), ::AppointmentSection),
) { upcoming, past, archived -> AppointmentList(upcoming, past, archived) }

suspend fun AppointmentDao.delete(appointment: Appointment) {
    val now = Instant.now()
    upsert(listOf(appointment.copy(deletedAt = now, updatedAt = now)))
}

suspend fun AppointmentDao.archive(appointment: Appointment, archived: Boolean, later: Boolean = false): Appointment {
    val now = Instant.now()
    val archivedAt = if (archived) now else null
    if (later && appointment.seriesId != null) {
        setArchivedSeriesFrom(appointment.seriesId, appointment.startsAt, archivedAt, now)
    } else {
        upsert(listOf(appointment.copy(archivedAt = archivedAt, updatedAt = now)))
    }
    return appointment.copy(archivedAt = archivedAt, updatedAt = now)
}
