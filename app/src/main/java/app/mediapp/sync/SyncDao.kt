package app.mediapp.sync

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import app.mediapp.appointments.Appointment
import app.mediapp.doses.DoseEvent
import app.mediapp.medications.Medication
import app.mediapp.medications.Schedule
import java.time.Instant
import kotlinx.coroutines.flow.Flow

private const val UNSENT = "serverUpdatedAt IS NULL OR serverUpdatedAt != updatedAt"

@Dao
interface SyncDao {
    @Query("SELECT * FROM medications WHERE $UNSENT")
    suspend fun unsentMedications(): List<Medication>

    @Query("SELECT * FROM schedules WHERE $UNSENT")
    suspend fun unsentSchedules(): List<Schedule>

    @Query("SELECT * FROM appointments WHERE $UNSENT")
    suspend fun unsentAppointments(): List<Appointment>

    @Query("SELECT * FROM dose_events WHERE synced = 0 ORDER BY createdAt")
    suspend fun unsentDoseEvents(): List<DoseEvent>

    @Query(
        "SELECT (SELECT COUNT(*) FROM medications WHERE $UNSENT) + (SELECT COUNT(*) FROM schedules WHERE $UNSENT) + " +
            "(SELECT COUNT(*) FROM appointments WHERE $UNSENT) + (SELECT COUNT(*) FROM dose_events WHERE synced = 0)",
    )
    fun unsentCount(): Flow<Int>

    @Query("SELECT EXISTS(SELECT 1 FROM medications) OR EXISTS(SELECT 1 FROM appointments) OR EXISTS(SELECT 1 FROM dose_events)")
    suspend fun hasRecords(): Boolean

    // Deleted rows too, so a pulled copy never adds a row the phone already has.
    @Query("SELECT * FROM medications")
    suspend fun medications(): List<Medication>

    @Query("SELECT * FROM schedules")
    suspend fun schedules(): List<Schedule>

    @Query("SELECT * FROM appointments")
    suspend fun appointments(): List<Appointment>

    @Query("SELECT * FROM dose_events")
    suspend fun doseEvents(): List<DoseEvent>

    @Upsert
    suspend fun upsertMedications(rows: List<Medication>)

    @Upsert
    suspend fun upsertSchedules(rows: List<Schedule>)

    @Upsert
    suspend fun upsertAppointments(rows: List<Appointment>)

    @Upsert
    suspend fun upsertDoseEvents(rows: List<DoseEvent>)

    @Query("DELETE FROM dose_events WHERE id IN (:ids)")
    suspend fun deleteDoseEvents(ids: List<String>)

    @Query("DELETE FROM dose_events")
    suspend fun deleteAllDoseEvents()

    @Query("DELETE FROM schedules")
    suspend fun deleteAllSchedules()

    @Query("DELETE FROM medications")
    suspend fun deleteAllMedications()

    @Query("DELETE FROM appointments")
    suspend fun deleteAllAppointments()

    @Transaction
    suspend fun deleteAll() {
        deleteAllDoseEvents()
        deleteAllSchedules()
        deleteAllMedications()
        deleteAllAppointments()
    }

    // Parents first, as the foreign keys check each row; rows whose parent the phone lacks are left out.
    @Transaction
    suspend fun apply(changes: Changes, profileId: String, now: Instant) {
        val medications = medications().associateBy { it.id }
        upsertMedications(
            changes.medications.map { row ->
                val local = medications[row.id]
                if (local != null && keepsLocal(local.updatedAt, local.serverUpdatedAt, local.deletedAt, row.updatedAt, row.deletedAt)) {
                    local.copy(serverUpdatedAt = row.updatedAt)
                } else {
                    row.toMedication(profileId)
                }
            },
        )
        val medicationIds = medications.keys + changes.medications.map { it.id }

        val schedules = schedules().associateBy { it.id }
        val pulledSchedules = changes.schedules.filter { it.medicationId in medicationIds }
        upsertSchedules(
            pulledSchedules.map { row ->
                val local = schedules[row.id]
                if (local != null && keepsLocal(local.updatedAt, local.serverUpdatedAt, local.deletedAt, row.updatedAt, row.deletedAt)) {
                    local.copy(serverUpdatedAt = row.updatedAt)
                } else {
                    row.toSchedule()
                }
            },
        )
        val scheduleIds = schedules.keys + pulledSchedules.map { it.id }

        val appointments = appointments().associateBy { it.id }
        upsertAppointments(
            changes.appointments.map { row ->
                val local = appointments[row.id]
                if (local != null && keepsLocal(local.updatedAt, local.serverUpdatedAt, local.deletedAt, row.updatedAt, row.deletedAt)) {
                    local.copy(serverUpdatedAt = row.updatedAt)
                } else {
                    row.toAppointment(profileId)
                }
            },
        )

        val events = doseEvents()
        val eventsById = events.associateBy { it.id }
        val eventsByDose = events.filter { it.scheduledFor != null }.associateBy { it.scheduleId to it.scheduledFor }
        val rejected = mutableListOf<String>()
        // The phone keeps one mark per dose, so corrections stay on the server.
        val pulledEvents = changes.doseEvents
            .filter { it.previousEventId == null && it.medicationId in medicationIds && (it.scheduleId == null || it.scheduleId in scheduleIds) }
            .mapNotNull { row ->
                val same = eventsById[row.id]
                val rival = row.scheduledFor?.let { eventsByDose[row.scheduleId to it] }
                when {
                    same != null -> if (same.synced) null else same.copy(synced = true)
                    rival == null -> row.toDoseEvent(profileId)
                    // Another phone's mark reached the server first; this phone's never will.
                    !rival.synced -> row.toDoseEvent(profileId).also { rejected += rival.id }
                    else -> null
                }
            }
        deleteDoseEvents(rejected)
        upsertDoseEvents(pulledEvents)

        upsertSchedules(tidyPlans(schedules(), now))
    }
}
