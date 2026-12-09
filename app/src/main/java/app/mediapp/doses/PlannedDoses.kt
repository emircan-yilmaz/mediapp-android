package app.mediapp.doses

import app.mediapp.medications.Medication
import app.mediapp.medications.Schedule
import app.mediapp.reminders.Dose
import app.mediapp.reminders.dosesBetween
import app.mediapp.reminders.key
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** How a planned dose stands at the moment asked about. Mirrors the backend calendar's statuses. */
enum class DoseStatus { Upcoming, Unmarked, Taken, Skipped }

val DoseStatus.answered get() = this == DoseStatus.Taken || this == DoseStatus.Skipped

/** A planned dose, with its medication and the answer given to it, if any. */
data class PlannedDose(
    val medication: Medication,
    val dose: Dose,
    val status: DoseStatus,
    /** When it was taken, if it was. */
    val takenAt: Instant?,
)

/**
 * The planned doses from [from] to [to] (both local dates) in time order, with their state at [now].
 * Archived medications are left out, like their doses; the backend calendar does the same.
 */
fun plannedDoses(
    from: LocalDate,
    to: LocalDate,
    medications: List<Medication>,
    schedules: List<Schedule>,
    events: List<DoseEvent>,
    now: Instant,
    zone: ZoneId,
): List<PlannedDose> {
    val active = medications.filter { it.archivedAt == null }.associateBy { it.id }
    val planned = schedules.filter { it.medicationId in active }
    val latest = events.latestByDose()
    val start = from.atStartOfDay(zone).toInstant()
    // The last instant of the last day, so a midnight dose belongs to the day it starts.
    val end = to.plusDays(1).atStartOfDay(zone).toInstant().minusNanos(1)

    return dosesBetween(planned, start, end, zone, events.takenAt())
        .map { dose ->
            val event = latest[dose.schedule.id to dose.at.toInstant()]
            val status = when (event?.action) {
                DoseAction.Taken -> DoseStatus.Taken
                DoseAction.Skipped -> DoseStatus.Skipped
                else -> if (dose.at.toInstant() > now) DoseStatus.Upcoming else DoseStatus.Unmarked
            }
            PlannedDose(
                medication = active.getValue(dose.schedule.medicationId),
                dose = dose,
                status = status,
                takenAt = event?.occurredAt?.takeIf { status == DoseStatus.Taken },
            )
        }
        .sortedWith(compareBy<PlannedDose> { it.dose.at.toInstant() }.thenBy { it.medication.name })
}

/** The planned doses of [date], with their state at [now]. */
fun dosesOn(
    date: LocalDate,
    medications: List<Medication>,
    schedules: List<Schedule>,
    events: List<DoseEvent>,
    now: Instant,
    zone: ZoneId,
): List<PlannedDose> = plannedDoses(date, date, medications, schedules, events, now, zone)

/** The dose to ask about: the one picked from the list while it is unanswered, otherwise the latest unmarked one. */
fun answeringDose(doses: List<PlannedDose>, selected: String?): PlannedDose? {
    val open = doses.filter { !it.status.answered }
    return open.find { it.dose.key == selected } ?: open.lastOrNull { it.status == DoseStatus.Unmarked }
}

/** The next dose of each medication with none on [today], soonest first: one taken weekly, say, or starting later. */
fun nextDoses(
    today: LocalDate,
    medications: List<Medication>,
    schedules: List<Schedule>,
    events: List<DoseEvent>,
    now: Instant,
    zone: ZoneId,
): List<PlannedDose> {
    val dueToday = dosesOn(today, medications, schedules, events, now, zone).map { it.medication.id }.toSet()
    // shortcut: a year ahead, the longest gap a plan allows, so a plan starting later than that is left out; look from
    // each schedule's start if such plans come up.
    return plannedDoses(
        today.plusDays(1), today.plusDays(366), medications, schedules.filter { it.medicationId !in dueToday }, events, now, zone,
    ).distinctBy { it.medication.id }
}

/** A dose taken outside the plan, such as one of a medication taken when needed. */
data class ExtraDose(val medication: Medication, val event: DoseEvent)

/**
 * The doses taken outside the plan from [from] to [to] (both local dates), in time order. Archived medications are
 * left out, like the backend calendar does.
 */
fun extraDoses(
    from: LocalDate,
    to: LocalDate,
    medications: List<Medication>,
    events: List<DoseEvent>,
    zone: ZoneId,
): List<ExtraDose> {
    val active = medications.filter { it.archivedAt == null }.associateBy { it.id }
    val start = from.atStartOfDay(zone).toInstant()
    val end = to.plusDays(1).atStartOfDay(zone).toInstant()
    // shortcut: every taken event is a dose; follow previousEventId when corrections and undo are written.
    return events
        .filter { it.action == DoseAction.Taken && it.scheduledFor == null && it.medicationId in active }
        .filter { it.occurredAt >= start && it.occurredAt < end }
        .sortedBy { it.occurredAt }
        .map { ExtraDose(active.getValue(it.medicationId), it) }
}

/** The single mark a month cell shows for a day's planned doses. */
enum class DayMark { None, Taken, Unmarked, Skipped, Upcoming }

/** What a day's cell says at a glance: a dose left unmarked matters most, then one still to come. */
fun dayMark(doses: List<PlannedDose>): DayMark = when {
    doses.isEmpty() -> DayMark.None
    doses.any { it.status == DoseStatus.Unmarked } -> DayMark.Unmarked
    doses.any { it.status == DoseStatus.Upcoming } -> DayMark.Upcoming
    doses.any { it.status == DoseStatus.Taken } -> DayMark.Taken
    else -> DayMark.Skipped
}
