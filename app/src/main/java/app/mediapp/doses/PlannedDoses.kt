package app.mediapp.doses

import app.mediapp.medications.Medication
import app.mediapp.medications.Schedule
import app.mediapp.reminders.Dose
import app.mediapp.reminders.dosesBetween
import app.mediapp.reminders.key
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// Same statuses as the backend calendar.
enum class DoseStatus { Upcoming, Unmarked, Taken, Skipped }

val DoseStatus.answered get() = this == DoseStatus.Taken || this == DoseStatus.Skipped

data class PlannedDose(
    val medication: Medication,
    val dose: Dose,
    val status: DoseStatus,
    val takenAt: Instant?,
)

// Archived medications keep the doses before they were archived.
fun plannedDoses(
    from: LocalDate,
    to: LocalDate,
    medications: List<Medication>,
    schedules: List<Schedule>,
    events: List<DoseEvent>,
    now: Instant,
    zone: ZoneId,
): List<PlannedDose> {
    val byId = medications.associateBy { it.id }
    val planned = schedules.filter { it.medicationId in byId }
    val latest = events.latestByDose()
    val start = from.atStartOfDay(zone).toInstant()
    // Stops short of midnight, which belongs to the next day.
    val end = to.plusDays(1).atStartOfDay(zone).toInstant().minusNanos(1)

    return dosesBetween(planned, start, end, zone, events.takenAt())
        .filter { dose ->
            val archivedAt = byId.getValue(dose.schedule.medicationId).archivedAt
            archivedAt == null || dose.at.toInstant() < archivedAt
        }
        .map { dose ->
            val event = latest[dose.schedule.id to dose.at.toInstant()]
            val status = when (event?.action) {
                DoseAction.Taken -> DoseStatus.Taken
                DoseAction.Skipped -> DoseStatus.Skipped
                else -> if (dose.at.toInstant() > now) DoseStatus.Upcoming else DoseStatus.Unmarked
            }
            PlannedDose(
                medication = byId.getValue(dose.schedule.medicationId),
                dose = dose,
                status = status,
                takenAt = event?.occurredAt?.takeIf { status == DoseStatus.Taken },
            )
        }
        .sortedWith(compareBy<PlannedDose> { it.dose.at.toInstant() }.thenBy { it.medication.name })
}

fun dosesOn(
    date: LocalDate,
    medications: List<Medication>,
    schedules: List<Schedule>,
    events: List<DoseEvent>,
    now: Instant,
    zone: ZoneId,
): List<PlannedDose> = plannedDoses(date, date, medications, schedules, events, now, zone)

fun answeringDose(doses: List<PlannedDose>, selected: String?): PlannedDose? {
    val open = doses.filter { !it.status.answered }
    return open.find { it.dose.key == selected } ?: open.lastOrNull { it.status == DoseStatus.Unmarked }
}

fun nextDoses(
    today: LocalDate,
    medications: List<Medication>,
    schedules: List<Schedule>,
    events: List<DoseEvent>,
    now: Instant,
    zone: ZoneId,
): List<PlannedDose> {
    val dueToday = dosesOn(today, medications, schedules, events, now, zone).map { it.medication.id }.toSet()
    // shortcut: a year ahead, so a plan starting later is missed; look from each schedule's start if that comes up.
    return plannedDoses(
        today.plusDays(1), today.plusDays(366), medications, schedules.filter { it.medicationId !in dueToday }, events, now, zone,
    ).distinctBy { it.medication.id }
}

data class ExtraDose(val medication: Medication, val event: DoseEvent)

fun extraDoses(
    from: LocalDate,
    to: LocalDate,
    medications: List<Medication>,
    events: List<DoseEvent>,
    zone: ZoneId,
): List<ExtraDose> {
    val byId = medications.associateBy { it.id }
    val start = from.atStartOfDay(zone).toInstant()
    val end = to.plusDays(1).atStartOfDay(zone).toInstant()
    // shortcut: every taken event is a dose; follow previousEventId when corrections and undo are written.
    return events
        .filter { it.action == DoseAction.Taken && it.scheduledFor == null && it.medicationId in byId }
        .filter { it.occurredAt >= start && it.occurredAt < end }
        .filter { event ->
            val archivedAt = byId.getValue(event.medicationId).archivedAt
            archivedAt == null || event.occurredAt < archivedAt
        }
        .sortedBy { it.occurredAt }
        .map { ExtraDose(byId.getValue(it.medicationId), it) }
}

enum class DayMark { None, Taken, Unmarked, Skipped, Upcoming }

// An unmarked dose matters most, then one still to come.
fun dayMark(doses: List<PlannedDose>): DayMark = when {
    doses.isEmpty() -> DayMark.None
    doses.any { it.status == DoseStatus.Unmarked } -> DayMark.Unmarked
    doses.any { it.status == DoseStatus.Upcoming } -> DayMark.Upcoming
    doses.any { it.status == DoseStatus.Taken } -> DayMark.Taken
    else -> DayMark.Skipped
}
