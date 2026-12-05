package app.mediapp.medications

import app.mediapp.doses.DoseAction
import app.mediapp.doses.DoseEvent
import app.mediapp.doses.latestByDose
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** The local times of the current taken or skipped answers for [schedule] on [date]. */
fun recordedTimesOn(
    schedule: Schedule,
    date: LocalDate,
    events: List<DoseEvent>,
    zone: ZoneId,
): List<LocalTime> {
    val start = date.atStartOfDay(zone).toInstant()
    val end = date.plusDays(1).atStartOfDay(zone).toInstant()
    return events.latestByDose().values
        .filter { event ->
            val at = event.scheduledFor ?: return@filter false
            event.scheduleId == schedule.id && at >= start && at < end && event.action != DoseAction.Undone
        }
        .map { it.scheduledFor!!.atZone(zone).toLocalTime() }
        .sorted()
}

/** Whether [schedule] has a taken or skipped answer between [from] and [to] (both local dates). */
private fun hasRecordedDose(
    schedule: Schedule,
    from: LocalDate,
    to: LocalDate,
    events: List<DoseEvent>,
    zone: ZoneId,
): Boolean {
    if (from > to) return false
    val start = from.atStartOfDay(zone).toInstant()
    val end = to.plusDays(1).atStartOfDay(zone).toInstant()
    return events.latestByDose().values.any { event ->
        val at = event.scheduledFor ?: return@any false
        event.scheduleId == schedule.id && at >= start && at < end && event.action != DoseAction.Undone
    }
}

/**
 * Whether the newest version can start on [start] without moving a day that already has an answer from one
 * plan to the other. The previous version's end moves to the day before [start].
 */
fun canStartOn(
    start: LocalDate,
    schedule: Schedule,
    previous: Schedule,
    events: List<DoseEvent>,
    zone: ZoneId,
): Boolean {
    if (start <= previous.startDate) return false
    if (start == schedule.startDate) return true
    return when {
        start > schedule.startDate ->
            !hasRecordedDose(schedule, schedule.startDate, start.minusDays(1), events, zone)
        else ->
            !hasRecordedDose(previous, start, schedule.startDate.minusDays(1), events, zone)
    }
}

/**
 * Whether the first schedule can start on [start]. Moving it later drops the days before [start] from the
 * plan, so a day with an answer there holds it in place; moving it earlier only adds planned days.
 */
fun canMoveFirstStart(
    start: LocalDate,
    schedule: Schedule,
    events: List<DoseEvent>,
    zone: ZoneId,
): Boolean = start <= schedule.startDate ||
    !hasRecordedDose(schedule, schedule.startDate, start.minusDays(1), events, zone)
