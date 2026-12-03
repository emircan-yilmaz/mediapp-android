package app.mediapp.today

import app.mediapp.doses.DoseAction
import app.mediapp.doses.DoseEvent
import app.mediapp.doses.latestByDose
import app.mediapp.doses.takenAt
import app.mediapp.medications.Medication
import app.mediapp.medications.Schedule
import app.mediapp.reminders.Dose
import app.mediapp.reminders.dosesBetween
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** How a planned dose stands today. Mirrors the backend calendar's statuses. */
enum class DoseStatus { Upcoming, Unmarked, Taken, Skipped }

/** A planned dose of the day, with its medication and the answer given to it, if any. */
data class TodayDose(
    val medication: Medication,
    val dose: Dose,
    val status: DoseStatus,
    /** When it was taken, if it was. */
    val takenAt: Instant?,
)

/**
 * The planned doses of [date] in time order, with their state at [now]. Archived medications are left out, like
 * their doses; the backend calendar does the same.
 */
fun dosesOn(
    date: LocalDate,
    medications: List<Medication>,
    schedules: List<Schedule>,
    events: List<DoseEvent>,
    now: Instant,
    zone: ZoneId,
): List<TodayDose> {
    val active = medications.filter { it.archivedAt == null }.associateBy { it.id }
    val planned = schedules.filter { it.medicationId in active }
    val latest = events.latestByDose()
    val from = date.atStartOfDay(zone).toInstant()
    // The last instant of the day, so a midnight dose belongs to the day it starts, not the one before.
    val to = date.plusDays(1).atStartOfDay(zone).toInstant().minusNanos(1)

    return dosesBetween(planned, from, to, zone, events.takenAt())
        .map { dose ->
            val event = latest[dose.schedule.id to dose.at.toInstant()]
            val status = when (event?.action) {
                DoseAction.Taken -> DoseStatus.Taken
                DoseAction.Skipped -> DoseStatus.Skipped
                else -> if (dose.at.toInstant() > now) DoseStatus.Upcoming else DoseStatus.Unmarked
            }
            TodayDose(
                medication = active.getValue(dose.schedule.medicationId),
                dose = dose,
                status = status,
                takenAt = event?.occurredAt?.takeIf { status == DoseStatus.Taken },
            )
        }
        .sortedWith(compareBy<TodayDose> { it.dose.at.toInstant() }.thenBy { it.medication.name })
}
