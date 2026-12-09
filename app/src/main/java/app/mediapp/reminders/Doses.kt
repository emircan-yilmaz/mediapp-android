package app.mediapp.reminders

import app.mediapp.medications.Schedule
import app.mediapp.scheduling.occurrences
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

data class Dose(val schedule: Schedule, val at: ZonedDateTime)

fun dosesBetween(
    schedules: List<Schedule>,
    from: Instant,
    to: Instant,
    zone: ZoneId,
    takenAt: Map<Pair<String, Instant>, Instant> = emptyMap(),
): List<Dose> = schedules.flatMap { s ->
    s.rule.occurrences(
        s.startDate,
        s.endDate,
        zone,
        from.atZone(zone).toLocalDate(),
        to.atZone(zone).toLocalDate(),
        takenAt.forSchedule(s.id),
    )
        .filter { it.toInstant() in from..to }
        .map { Dose(s, it) }
}.sortedBy { it.at.toInstant() }

// Another medication's late dose must not shift this one.
private fun Map<Pair<String, Instant>, Instant>.forSchedule(scheduleId: String): Map<Instant, Instant> =
    mapNotNull { (key, taken) -> if (key.first == scheduleId) key.second to taken else null }.toMap()

// everyNDays allows up to 365 days, so a year ahead holds each schedule's next dose.
private const val LookaheadDays = 366L

fun nextDoseAfter(
    schedules: List<Schedule>,
    after: Instant,
    zone: ZoneId,
    takenAt: Map<Pair<String, Instant>, Instant> = emptyMap(),
): Instant? = schedules.mapNotNull { s ->
    val from = after.atZone(zone).toLocalDate()
    s.rule.occurrences(s.startDate, s.endDate, zone, from, maxOf(from, s.startDate).plusDays(LookaheadDays), takenAt.forSchedule(s.id))
        .firstOrNull { it.toInstant() > after }
        ?.toInstant()
}.minOrNull()

// Stable across restarts: schedule id plus time.
val Dose.key get() = "${schedule.id}@${at.toInstant()}"

fun List<Schedule>.doseFor(key: String, zone: ZoneId): Dose? =
    find { it.id == key.substringBefore('@') }?.let { Dose(it, Instant.parse(key.substringAfter('@')).atZone(zone)) }
