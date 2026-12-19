package app.mediapp.appointments

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppointmentDraftTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val now = Instant.parse("2026-12-01T09:00:00Z")
    private val valid = AppointmentDraft(title = "Alerji aşısı", date = LocalDate.of(2027, 3, 16), time = LocalTime.of(10, 0))

    @Test
    fun `a new draft needs a title, a day and a time`() {
        assertEquals(setOf(AppointmentError.Title, AppointmentError.Date, AppointmentError.Time), AppointmentDraft().errors())
        assertEquals(emptySet<AppointmentError>(), valid.errors())
    }

    @Test
    fun `repeats are checked only when turned on`() {
        val unusable = valid.copy(everyDays = "0", count = "1")

        assertEquals(emptySet<AppointmentError>(), unusable.errors())
        assertEquals(setOf(AppointmentError.EveryDays, AppointmentError.Count), unusable.copy(repeats = true).errors())
        assertNull(unusable.copy(repeats = true).lastDate())
    }

    @Test
    fun `a series keeps the clock time across daylight saving`() {
        val draft = valid.copy(repeats = true, everyDays = "7", count = "3", reminders = mapOf(ReminderKind.Alarm to 120))

        val rows = draft.toRows("p", saved = null, berlin, now)

        // Berlin moves its clocks forward on 28 March 2027.
        assertEquals(
            listOf("2027-03-16T09:00:00Z", "2027-03-23T09:00:00Z", "2027-03-30T08:00:00Z").map(Instant::parse),
            rows.map { it.startsAt },
        )
        assertEquals(List(3) { rows[0].id }, rows.map { it.seriesId })
        assertEquals(3, rows.map { it.id }.toSet().size)
        assertEquals(List(3) { listOf(AppointmentReminder(120, ReminderKind.Alarm)) }, rows.map { it.reminders })
        assertEquals(LocalDate.of(2027, 3, 30), draft.lastDate())
    }

    @Test
    fun `saving an opened appointment changes only what was edited`() {
        val saved = Appointment(
            id = "a", profileId = "p", seriesId = "s", title = "Alerji aşısı", location = "Aile hekimi",
            startsAt = Instant.parse("2027-03-16T09:00:00Z"), createdAt = now, updatedAt = now,
            reminders = listOf(AppointmentReminder(1440, ReminderKind.Notification), AppointmentReminder(60, ReminderKind.Alarm)),
        )
        val later = now.plusSeconds(60)

        assertEquals(listOf(saved.copy(updatedAt = later)), draftOf(saved, berlin).toRows("other", saved, berlin, later))
        assertEquals(
            listOf(saved.copy(location = null, startsAt = Instant.parse("2027-03-18T09:00:00Z"), updatedAt = later)),
            draftOf(saved, berlin).copy(location = " ", date = LocalDate.of(2027, 3, 18)).toRows("other", saved, berlin, later),
        )
    }

    @Test
    fun `editing a series starts from the opened appointment and keeps earlier ones`() {
        fun row(id: String, day: LocalDate) = Appointment(
            id = id, profileId = "p", seriesId = "a1", title = "Alerji aşısı",
            startsAt = day.atTime(10, 0).atZone(berlin).toInstant(), createdAt = now, updatedAt = now,
        )
        val rows = listOf(
            row("a1", LocalDate.of(2027, 3, 16)),
            row("a2", LocalDate.of(2027, 3, 23)),
            row("a3", LocalDate.of(2027, 3, 30)),
            row("a4", LocalDate.of(2027, 4, 6)),
        )
        val opened = rows[1]
        val draft = draftOf(opened, rows, berlin)

        assertEquals(true, draft.repeats)
        assertEquals("7", draft.everyDays)
        assertEquals("3", draft.count)

        val later = now.plusSeconds(60)
        val edited = draft.copy(title = "Kontrol", everyDays = "14", count = "2").toRows("p", opened, berlin, later)
        assertEquals(
            listOf(LocalDate.of(2027, 3, 23), LocalDate.of(2027, 4, 6)).map { it.atTime(10, 0).atZone(berlin).toInstant() },
            edited.map { it.startsAt },
        )
        assertEquals(opened.id, edited[0].id)
        assertEquals(listOf("a1", "a1"), edited.map { it.seriesId })
        assertEquals(listOf("Kontrol", "Kontrol"), edited.map { it.title })
    }

    @Test
    fun `an existing series can keep just the opened appointment`() {
        val one = valid.copy(repeats = true, count = "1")

        assertEquals(setOf(AppointmentError.Count), one.errors())
        assertEquals(emptySet<AppointmentError>(), one.errors(seriesEdit = true))
        assertEquals(valid.date, one.lastDate(seriesEdit = true))

        val saved = Appointment(
            id = "a2", profileId = "p", seriesId = "a1", title = "Alerji aşısı",
            startsAt = valid.date!!.atTime(10, 0).atZone(berlin).toInstant(), createdAt = now, updatedAt = now,
        )
        val rows = one.toRows("p", saved, berlin, now)
        assertEquals(listOf(saved.id), rows.map { it.id })
        assertEquals(listOf("a1"), rows.map { it.seriesId })
    }

    @Test
    fun `a reminder whose time has gone by is noticed only while the appointment is ahead`() {
        val draft = valid.copy(reminders = mapOf(ReminderKind.Alarm to 60))
        fun passedAt(text: String) = draft.reminderPassed(ReminderKind.Alarm, berlin, Instant.parse(text))

        // It starts at 09:00 UTC.
        assertEquals(false, passedAt("2027-03-16T07:59:59Z"))
        assertEquals(true, passedAt("2027-03-16T08:00:00Z"))
        assertEquals(false, passedAt("2027-03-16T09:00:00Z"))
        assertEquals(false, draft.reminderPassed(ReminderKind.Notification, berlin, Instant.parse("2027-03-16T08:30:00Z")))
        assertEquals(false, draft.copy(time = null).reminderPassed(ReminderKind.Alarm, berlin, Instant.parse("2027-03-16T08:30:00Z")))
    }

    @Test
    fun `today shows all of today's appointments, otherwise the next one`() {
        val today = LocalDate.of(2026, 12, 10)
        fun at(title: String, date: LocalDate, hour: Int) = Appointment(
            id = title, profileId = "p", title = title, startsAt = date.atTime(hour, 0).atZone(berlin).toInstant(), createdAt = now, updatedAt = now,
        )
        val past = at("past", today.minusDays(1), 23)
        val morning = at("morning", today, 0)
        val evening = at("evening", today, 23)
        val next = at("next", today.plusDays(3), 9)
        val later = at("later", today.plusDays(9), 9)

        assertEquals(listOf(morning, evening), listOf(past, morning, evening, next).nearest(today, berlin))
        assertEquals(listOf(next), listOf(past, next, later).nearest(today, berlin))
        assertEquals(emptyList<Appointment>(), listOf(past).nearest(today, berlin))
    }
}
