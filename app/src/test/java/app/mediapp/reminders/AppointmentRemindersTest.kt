package app.mediapp.reminders

import app.mediapp.appointments.Appointment
import app.mediapp.appointments.AppointmentReminder
import app.mediapp.appointments.ReminderKind
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppointmentRemindersTest {
    private fun appointment(startsAt: String, vararg reminders: Pair<Int, ReminderKind>) = Appointment(
        id = "a", profileId = "p", title = "Göz kontrolü", startsAt = Instant.parse(startsAt),
        reminders = reminders.map { (minutes, kind) -> AppointmentReminder(minutes, kind) }, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH,
    )

    private fun at(text: String) = Instant.parse(text)

    private val eye = appointment("2026-12-11T11:30:00Z", 120 to ReminderKind.Alarm, 1440 to ReminderKind.Notification)

    @Test
    fun `a reminder names the day, so it's still right when read later`() {
        val reminder = eye.copy(location = "Şehir Hastanesi, 2. kat", notes = "Aç karnına git").toReminder(ZoneId.of("Europe/Istanbul"))

        assertEquals("Göz kontrolü", reminder.title)
        assertEquals("11 Aralık Cuma · 14:30\nŞehir Hastanesi, 2. kat\nAç karnına git", reminder.details)
    }

    @Test
    fun `the alarm is set for the earliest reminder still to come`() {
        val appointments = listOf(eye, appointment("2026-12-20T09:00:00Z", 60 to ReminderKind.Alarm), appointment("2026-12-10T09:00:00Z"))

        assertEquals(at("2026-12-10T11:30:00Z"), appointments.nextReminderAfter(at("2026-12-10T08:00:00Z")))
        assertEquals(at("2026-12-11T09:30:00Z"), appointments.nextReminderAfter(at("2026-12-10T11:30:00Z")))
        assertEquals(at("2026-12-20T08:00:00Z"), appointments.nextReminderAfter(at("2026-12-11T09:30:00Z")))
        assertNull(appointments.nextReminderAfter(at("2026-12-20T08:00:00Z")))
    }

    @Test
    fun `a due reminder brings its appointment, by kind`() {
        val alarm = at("2026-12-11T09:30:00Z")
        assertEquals(listOf(eye), listOf(eye).remindedBetween(alarm, alarm, ReminderKind.Alarm))
        assertEquals(emptyList<Appointment>(), listOf(eye).remindedBetween(alarm, alarm, ReminderKind.Notification))
        assertEquals(emptyList<Appointment>(), listOf(eye).remindedBetween(alarm.plusMillis(1), at("2026-12-11T11:00:00Z"), ReminderKind.Alarm))
    }

    @Test
    fun `a reminder lost while the phone was off still comes until an hour into the appointment`() {
        val lost = at("2026-12-08T00:00:00Z")
        assertEquals(listOf(eye), listOf(eye).remindedBetween(lost, at("2026-12-11T12:30:00Z"), ReminderKind.Notification))
        assertEquals(emptyList<Appointment>(), listOf(eye).remindedBetween(lost, at("2026-12-11T12:30:01Z"), ReminderKind.Notification))
    }
}
