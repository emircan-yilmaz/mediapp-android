package app.mediapp.reminders

import app.mediapp.appointments.Appointment
import app.mediapp.appointments.AppointmentReminder
import app.mediapp.appointments.ReminderKind
import app.mediapp.medications.dayMonth
import app.mediapp.medications.display
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

// A late reminder is still worth it until this long after the appointment starts.
private val Late = Duration.ofHours(1)

private fun Appointment.timeOf(reminder: AppointmentReminder): Instant = startsAt - Duration.ofMinutes(reminder.minutesBefore.toLong())

fun List<Appointment>.remindedBetween(from: Instant, to: Instant, kind: ReminderKind): List<Appointment> =
    filter { a -> a.startsAt >= to - Late && a.reminders.any { it.kind == kind && a.timeOf(it) in from..to } }

fun List<Appointment>.nextReminderAfter(after: Instant): Instant? =
    flatMap { a -> a.reminders.map(a::timeOf) }.filter { it > after }.minOrNull()

// "11 Aralık Cuma · 14:30", then the place and the notes on their own lines. The date rather than "Yarın", which would
// be wrong when the notification is read a day later.
fun Appointment.toReminder(zone: ZoneId): Reminder {
    val start = startsAt.atZone(zone)
    val time = "${start.toLocalDate().dayMonth()} ${start.dayOfWeek.display()} · ${start.toLocalTime().display()}"
    return Reminder(key, title, details = listOfNotNull(time, location, notes).joinToString("\n"), startsAt, isAppointment = true)
}

// Moving an appointment changes its key, so a snooze for the old time is dropped.
val Appointment.key get() = "$id@$startsAt"
