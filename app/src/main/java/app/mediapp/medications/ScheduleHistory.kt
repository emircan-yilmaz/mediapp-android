package app.mediapp.medications

import app.mediapp.doses.DoseAction
import app.mediapp.doses.DoseEvent
import app.mediapp.doses.latestByDose
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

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

// An answered day must not change plans when the boundary between versions moves.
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

// Moving the start later drops days, so an answered day before it holds the start in place.
fun canMoveFirstStart(
    start: LocalDate,
    schedule: Schedule,
    events: List<DoseEvent>,
    zone: ZoneId,
): Boolean = start <= schedule.startDate ||
    !hasRecordedDose(schedule, schedule.startDate, start.minusDays(1), events, zone)
