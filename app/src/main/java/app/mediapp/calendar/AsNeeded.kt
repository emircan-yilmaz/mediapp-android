package app.mediapp.calendar

import app.mediapp.doses.DoseAction
import app.mediapp.doses.DoseEvent
import app.mediapp.doses.DoseEventSource
import app.mediapp.medications.Medication
import app.mediapp.medications.Schedule
import app.mediapp.scheduling.AsNeededStatus
import app.mediapp.scheduling.ScheduleRule
import app.mediapp.scheduling.statusAt
import java.time.Instant
import java.time.LocalDate

/** A medication taken when needed, with the limits entered and where it stands at the moment asked about. */
data class AsNeededMedication(
    val medication: Medication,
    val schedule: Schedule,
    val rule: ScheduleRule.AsNeeded,
    val status: AsNeededStatus,
)

/**
 * The medications taken when needed that are in use on [today], with their state at [now]. Every dose of a medication
 * counts towards its limits, planned or not, like the backend does. Archived medications are left out.
 */
fun asNeededMedications(
    today: LocalDate,
    medications: List<Medication>,
    schedules: List<Schedule>,
    events: List<DoseEvent>,
    now: Instant,
): List<AsNeededMedication> {
    val active = medications.filter { it.archivedAt == null }.associateBy { it.id }
    // shortcut: every taken event counts; follow previousEventId when corrections and undo are written.
    val taken = events.filter { it.action == DoseAction.Taken }.groupBy { it.medicationId }
    return schedules
        .filter { it.medicationId in active && it.rule is ScheduleRule.AsNeeded }
        .filter { it.startDate <= today && (it.endDate == null || it.endDate >= today) }
        .map { schedule ->
            val medication = active.getValue(schedule.medicationId)
            val rule = schedule.rule as ScheduleRule.AsNeeded
            val takenAt = taken[medication.id].orEmpty().map { it.occurredAt }
            AsNeededMedication(medication, schedule, rule, rule.statusAt(takenAt, now))
        }
        .sortedWith(compareBy({ it.medication.name }, { it.schedule.startDate }))
}

/** A dose of a medication taken when needed: it is not tied to a planned time. */
fun asNeededDose(id: String, profileId: String, medicationId: String, scheduleId: String, at: Instant) = DoseEvent(
    id = id,
    profileId = profileId,
    medicationId = medicationId,
    scheduleId = scheduleId,
    scheduledFor = null,
    action = DoseAction.Taken,
    occurredAt = at,
    source = DoseEventSource.App,
    createdAt = at,
)
