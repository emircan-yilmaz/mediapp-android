package app.mediapp.data

import android.app.Application
import android.database.SQLException
import androidx.room3.Room
import androidx.room3.useReaderConnection
import app.mediapp.appointments.Appointment
import app.mediapp.appointments.AppointmentReminder
import app.mediapp.appointments.ReminderKind
import app.mediapp.appointments.appointmentList
import app.mediapp.appointments.delete
import app.mediapp.doses.DoseAction
import app.mediapp.doses.DoseEvent
import app.mediapp.doses.DoseEventSource
import app.mediapp.medications.Medication
import app.mediapp.medications.MedicationForm
import app.mediapp.medications.Schedule
import app.mediapp.medications.delete
import app.mediapp.scheduling.ScheduleRule
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// Robolectric gives the phone's own SQLite on the computer. A plain Application, so MediApp doesn't set alarms.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AppDatabaseTest {
    private val database = Room.inMemoryDatabaseBuilder<AppDatabase>(RuntimeEnvironment.getApplication()).build()
    private val medications = database.medicationDao()
    private val doseEvents = database.doseEventDao()
    private val appointments = database.appointmentDao()

    @After
    fun close() = database.close()

    @Test
    fun `a medication and its schedule come back as written`() = runBlocking {
        val medication = medication()
        val schedule = schedule(medication.id)
        medications.upsert(medication, listOf(schedule))

        assertEquals(medication, medications.medication(medication.id))
        assertEquals(listOf(schedule), medications.schedulesOf(medication.id))
        // Saved rows keep this form; changing a converter would need a migration.
        assertEquals(
            listOf(
                "2026-12-01",
                """{"kind":"interval","everyHours":8,"firstDoseAt":"12:00","shiftOnLateDose":false,"maxDosesPerDay":3}""",
            ),
            row("SELECT startDate, rule FROM schedules"),
        )
    }

    @Test
    fun `a schedule needs its medication, and a failed save leaves nothing`() = runBlocking {
        val medication = medication()
        assertThrows(SQLException::class.java) {
            runBlocking { medications.upsert(medication, listOf(schedule(of = newId()))) }
        }
        assertNull(medications.medication(medication.id))
    }

    @Test
    fun `deleting only marks the medication and its schedules`() = runBlocking {
        val medication = medication()
        medications.upsert(medication, listOf(schedule(medication.id)))

        medications.delete(medication)

        assertNull(medications.medication(medication.id))
        val (deletedAt, updatedAt) = row("SELECT deletedAt, updatedAt FROM medications")
        assertNotNull(deletedAt)
        assertEquals(deletedAt, updatedAt)
        assertEquals(listOf(deletedAt, deletedAt), row("SELECT deletedAt, updatedAt FROM schedules"))
    }

    @Test
    fun `a dose event comes back as written and a dose is answered once`() = runBlocking {
        val medication = medication()
        val schedule = schedule(medication.id)
        medications.upsert(medication, listOf(schedule))
        val event = DoseEvent(
            id = newId(), profileId = medication.profileId, medicationId = medication.id, scheduleId = schedule.id,
            scheduledFor = now, action = DoseAction.Taken, occurredAt = now.plusSeconds(420), source = DoseEventSource.App,
            createdAt = now.plusSeconds(420),
        )
        doseEvents.insert(listOf(event))
        doseEvents.insert(listOf(event.copy(id = newId(), action = DoseAction.Skipped)))

        assertEquals(listOf(event), doseEvents.forMedication(medication.id))
        // Renaming one of these would break saved rows.
        assertEquals(listOf("Taken", "App"), row("SELECT action, source FROM dose_events"))
    }

    @Test
    fun `appointments are listed by start, and deleting one only marks it`() = runBlocking {
        val later = Appointment(
            id = newId(), profileId = newId(), title = "Göz kontrolü", location = "Şehir Hastanesi", notes = "Gözlüğü götür",
            startsAt = now.plusSeconds(86_400), createdAt = now, updatedAt = now,
            reminders = listOf(AppointmentReminder(120, ReminderKind.Alarm), AppointmentReminder(1440, ReminderKind.Notification)),
        )
        val sooner = later.copy(id = newId(), seriesId = later.id, startsAt = now)
        appointments.upsert(listOf(later, sooner))
        assertEquals(listOf(sooner, later), appointments.all().first())
        // Saved rows keep this form, like a schedule's rule.
        assertEquals(
            listOf("""[{"minutesBefore":120,"kind":"alarm"},{"minutesBefore":1440,"kind":"notification"}]"""),
            row("SELECT reminders FROM appointments"),
        )

        appointments.delete(sooner)

        assertEquals(listOf(later), appointments.all().first())
        assertNull(appointments.appointment(sooner.id))
        val (deletedAt, updatedAt) = row("SELECT deletedAt, updatedAt FROM appointments WHERE id = '${sooner.id}'")
        assertNotNull(deletedAt)
        assertEquals(deletedAt, updatedAt)
    }

    @Test
    fun `the appointment list pages each section in its own order`() = runBlocking {
        val todayStart = Instant.parse("2026-12-10T00:00:00Z")
        val day = 86_400L
        fun appointment(id: String, startsAt: Instant, archivedAt: Instant? = null) = Appointment(
            id = id, profileId = "p", title = id, startsAt = startsAt, archivedAt = archivedAt,
            createdAt = now, updatedAt = now,
        )
        appointments.upsert(
            listOf(
                appointment("u-late", todayStart.plusSeconds(2 * day)),
                appointment("u-soon", todayStart.plusSeconds(day)),
                appointment("u-today", todayStart),
                appointment("u-tie-b", todayStart),
                appointment("p-old", todayStart.minusSeconds(2 * day)),
                appointment("p-tie-b", todayStart.minusSeconds(60)),
                appointment("p-tie-a", todayStart.minusSeconds(60)),
                appointment("p-new", todayStart.minusSeconds(1)),
                appointment("a-newer", todayStart.plusSeconds(30 * day), archivedAt = now.plusSeconds(60)),
                appointment("a-batch-later", todayStart.minusSeconds(10 * day), archivedAt = now.plusSeconds(20)),
                appointment("a-batch-earlier", todayStart.minusSeconds(20 * day), archivedAt = now.plusSeconds(20)),
                appointment("a-older", todayStart.minusSeconds(30 * day), archivedAt = now),
                appointment("gone", todayStart).copy(deletedAt = now),
            ),
        )

        val first = appointments.appointmentList(todayStart, upcomingLimit = 3, pastLimit = 3, archiveLimit = 3).first()
        assertEquals(4, first.upcoming.total)
        assertEquals(listOf("u-tie-b", "u-today", "u-soon"), first.upcoming.rows.map { it.id })
        assertEquals(4, first.past.total)
        assertEquals(listOf("p-new", "p-tie-b", "p-tie-a"), first.past.rows.map { it.id })
        assertEquals(4, first.archived.total)
        assertEquals(listOf("a-newer", "a-batch-earlier", "a-batch-later"), first.archived.rows.map { it.id })

        val all = appointments.appointmentList(todayStart, upcomingLimit = 20, pastLimit = 20, archiveLimit = 20).first()
        assertEquals(listOf("u-tie-b", "u-today", "u-soon", "u-late"), all.upcoming.rows.map { it.id })
        assertEquals(listOf("p-new", "p-tie-b", "p-tie-a", "p-old"), all.past.rows.map { it.id })
        assertEquals(listOf("a-newer", "a-batch-earlier", "a-batch-later", "a-older"), all.archived.rows.map { it.id })
    }

    @Test
    fun `deleting a repeated appointment with the later ones keeps the earlier ones and other series`() = runBlocking {
        val first = Appointment(
            id = "1", profileId = "p", seriesId = "1", title = "Alerji aşısı", startsAt = now, createdAt = now, updatedAt = now,
        )
        val second = first.copy(id = "2", startsAt = now.plusSeconds(86_400))
        val third = first.copy(id = "3", startsAt = now.plusSeconds(2 * 86_400))
        val other = first.copy(id = "4", seriesId = "4", startsAt = now.plusSeconds(3 * 86_400))
        appointments.upsert(listOf(first, second, third, other))

        appointments.deleteSeriesFrom("1", second.startsAt, now.plusSeconds(60))

        assertEquals(listOf(first, other), appointments.all().first())
        assertEquals(
            List(2) { now.plusSeconds(60).toEpochMilli().toString() },
            row("SELECT deletedAt, updatedAt FROM appointments WHERE id = '3'"),
        )
    }

    @Test
    fun `ids are version 7 with the time first`() {
        val id = newId()
        assertEquals(id, id.lowercase())
        assertEquals('7', id[14])
        assertTrue(id[19] in "89ab")
        val milliseconds = id.take(13).replace("-", "").toLong(16)
        assertTrue(Math.abs(milliseconds - System.currentTimeMillis()) < 5_000)
    }

    // The first row as text, to see the stored form.
    private fun row(sql: String): List<String?> = runBlocking {
        database.useReaderConnection { connection ->
            connection.usePrepared(sql) { statement ->
                assertTrue(statement.step())
                List(statement.getColumnCount()) { if (statement.isNull(it)) null else statement.getText(it) }
            }
        }
    }
}

// Whole seconds, since the database keeps milliseconds.
private val now = Instant.ofEpochSecond(1_796_000_000)

private fun medication() = Medication(
    id = newId(), profileId = newId(), name = "Parol", strength = "500 mg", form = MedicationForm.Tablet,
    expiryDate = LocalDate.of(2027, 3, 1), createdAt = now, updatedAt = now,
)

private fun schedule(of: String) = Schedule(
    id = newId(), medicationId = of, startDate = LocalDate.of(2026, 12, 1), doseAmount = 1.0, doseUnit = "tablet",
    instructions = "Tok karnına", rule = ScheduleRule.Interval(8, LocalTime.of(12, 0), shiftOnLateDose = false, maxDosesPerDay = 3),
    createdAt = now, updatedAt = now,
)
