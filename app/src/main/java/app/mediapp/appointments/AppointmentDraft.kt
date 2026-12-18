package app.mediapp.appointments

import app.mediapp.data.newId
import java.io.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

// Numbers stay as typed text until saving.
data class AppointmentDraft(
    val title: String = "",
    val location: String = "",
    val notes: String = "",
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val repeats: Boolean = false,
    val everyDays: String = "7",
    val count: String = "4",
    // Minutes before the appointment.
    // shortcut: one of each kind, so saving would drop any others; list them once something else can add more.
    val reminders: Map<ReminderKind, Int> = emptyMap(),
) : Serializable

enum class AppointmentError { Title, Date, Time, EveryDays, Count }

// Same limits as the backend.
fun AppointmentDraft.errors(): Set<AppointmentError> = buildSet {
    if (title.isBlank()) add(AppointmentError.Title)
    if (date == null) add(AppointmentError.Date)
    if (time == null) add(AppointmentError.Time)
    if (repeats && everyDays.toIntOrNull() !in 1..365) add(AppointmentError.EveryDays)
    if (repeats && count.toIntOrNull() !in 2..100) add(AppointmentError.Count)
}

// null until the fields it needs are filled in.
fun AppointmentDraft.lastDate(): LocalDate? {
    if (date == null || AppointmentError.EveryDays in errors() || AppointmentError.Count in errors()) return null
    return date.plusDays((count.toLong() - 1) * everyDays.toLong())
}

// null until both are picked.
fun AppointmentDraft.start(zone: ZoneId): ZonedDateTime? = if (date == null || time == null) null else date.atTime(time).atZone(zone)

// The appointment is still ahead, but its reminder's time has gone by.
fun AppointmentDraft.reminderPassed(kind: ReminderKind, zone: ZoneId, now: Instant): Boolean {
    val start = start(zone) ?: return false
    val minutes = reminders[kind] ?: return false
    return start.toInstant() > now && start.minusMinutes(minutes.toLong()).toInstant() <= now
}

// Only call when errors is empty. A series is saved as separate appointments, like on the backend.
fun AppointmentDraft.toRows(profileId: String, saved: Appointment?, zone: ZoneId, now: Instant): List<Appointment> {
    val start = date!!.atTime(time!!)
    val first = Appointment(
        id = saved?.id ?: newId(),
        profileId = saved?.profileId ?: profileId,
        seriesId = saved?.seriesId,
        title = title.trim(),
        location = location.trim().ifEmpty { null },
        notes = notes.trim().ifEmpty { null },
        startsAt = start.atZone(zone).toInstant(),
        reminders = reminders.map { (kind, minutes) -> AppointmentReminder(minutes, kind) },
        createdAt = saved?.createdAt ?: now,
        updatedAt = now,
    )
    if (!repeats) return listOf(first)
    return List(count.toInt()) { i ->
        first.copy(
            id = if (i == 0) first.id else newId(),
            seriesId = first.id,
            // Days are added to the local time, so 10:00 stays 10:00 across daylight saving.
            startsAt = start.plusDays(i * everyDays.toLong()).atZone(zone).toInstant(),
        )
    }
}

fun draftOf(appointment: Appointment, zone: ZoneId): AppointmentDraft {
    val start = appointment.startsAt.atZone(zone)
    return AppointmentDraft(
        title = appointment.title,
        location = appointment.location.orEmpty(),
        notes = appointment.notes.orEmpty(),
        date = start.toLocalDate(),
        time = start.toLocalTime(),
        reminders = appointment.reminders.associate { it.kind to it.minutesBefore },
    )
}
