package app.mediapp.sync

import android.app.Application
import androidx.room3.Room
import app.mediapp.appointments.Appointment
import app.mediapp.data.AppDatabase
import app.mediapp.doses.DoseAction
import app.mediapp.doses.DoseEvent
import app.mediapp.doses.DoseEventSource
import app.mediapp.medications.Medication
import app.mediapp.medications.MedicationForm
import app.mediapp.medications.Schedule
import app.mediapp.scheduling.ScheduleRule
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SyncDaoTest {
    private val database = Room.inMemoryDatabaseBuilder<AppDatabase>(RuntimeEnvironment.getApplication()).build()
    private val sync = database.syncDao()
    private val medications = database.medicationDao()
    private val doseEvents = database.doseEventDao()
    private val ten = Instant.parse("2026-12-20T10:00:00Z")
    private val eleven = Instant.parse("2026-12-20T11:00:00Z")
    private val noon = Instant.parse("2026-12-20T12:00:00Z")

    @After
    fun close() = database.close()

    @Test
    fun `a new or edited row waits to be sent until the server's copy comes back`() = runBlocking {
        val parol = medication("m", "Parol", updatedAt = ten)
        medications.upsert(parol)
        assertEquals(listOf("m"), sync.unsentMedications().map { it.id })

        sync.apply(Changes(medications = listOf(parol.toRow())), "p", noon)
        assertEquals(emptyList<Medication>(), sync.unsentMedications())

        medications.upsert(medications.medication("m")!!.copy(name = "Parol 500", updatedAt = eleven))
        assertEquals(listOf("Parol 500"), sync.unsentMedications().map { it.name })
        assertEquals(1, sync.unsentCount().first())
    }

    @Test
    fun `a pulled row lands unless the phone's unsent edit is newer`() = runBlocking {
        medications.upsert(medication("sent", "Phone", updatedAt = ten, serverUpdatedAt = ten))
        medications.upsert(medication("unsent", "Phone", updatedAt = noon, serverUpdatedAt = ten))

        sync.apply(
            Changes(medications = listOf(medication("sent", "Server", eleven).toRow(), medication("unsent", "Server", eleven).toRow())),
            "p",
            noon,
        )

        assertEquals("Server", medications.medication("sent")!!.name)
        val unsent = medications.medication("unsent")!!
        // Sent again next time, now against the server's newer copy.
        assertEquals("Phone" to eleven, unsent.name to unsent.serverUpdatedAt)
    }

    @Test
    fun `a dose another phone marked first replaces this phone's unsent mark`() = runBlocking {
        val parol = medication("m", "Parol", updatedAt = ten, serverUpdatedAt = ten)
        val schedule = Schedule(
            id = "s", medicationId = "m", startDate = LocalDate.parse("2026-12-01"), doseAmount = 1.0, doseUnit = "tablet",
            rule = ScheduleRule.AsNeeded(), createdAt = ten, updatedAt = ten, serverUpdatedAt = ten,
        )
        medications.upsert(parol, listOf(schedule))
        doseEvents.insert(listOf(mark("here", DoseAction.Skipped)))

        sync.apply(Changes(doseEvents = listOf(mark("there", DoseAction.Taken).toRow())), "p", noon)

        val kept = doseEvents.all().first().single()
        assertEquals("there" to true, kept.id to kept.synced)
    }

    @Test
    fun `another account's records leave the phone`() = runBlocking {
        medications.upsert(medication("m", "Parol", updatedAt = ten))
        database.appointmentDao().upsert(
            listOf(Appointment(id = "a", profileId = "p", title = "Diş", startsAt = ten, createdAt = ten, updatedAt = ten)),
        )

        sync.deleteAll()

        assertFalse(sync.hasRecords())
    }

    private fun medication(id: String, name: String, updatedAt: Instant, serverUpdatedAt: Instant? = null) = Medication(
        id = id, profileId = "p", name = name, form = MedicationForm.Tablet, createdAt = ten, updatedAt = updatedAt,
        serverUpdatedAt = serverUpdatedAt,
    )

    private fun mark(id: String, action: DoseAction) = DoseEvent(
        id = id, profileId = "p", medicationId = "m", scheduleId = "s", scheduledFor = ten, action = action, occurredAt = ten,
        source = DoseEventSource.App, createdAt = ten,
    )
}
