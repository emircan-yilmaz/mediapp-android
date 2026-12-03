package app.mediapp.reminders

import app.mediapp.medications.Schedule
import app.mediapp.scheduling.occurrences
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** One planned dose of a schedule. */
data class Dose(val schedule: Schedule, val at: ZonedDateTime)

/** The planned doses from [from] to [to], both included, in time order. */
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

// Each interval schedule only follows its own doses: another medication's late dose must not move it.
private fun Map<Pair<String, Instant>, Instant>.forSchedule(scheduleId: String): Map<Instant, Instant> =
    mapNotNull { (key, taken) -> if (key.first == scheduleId) key.second to taken else null }.toMap()

// The longest gap a schedule allows is 365 days (every n days), so a year ahead always holds the next dose.
private const val LookaheadDays = 366L

/** When the first planned dose after [after] is due; null when no schedule has one left. */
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

/** Names the dose across restarts, by its schedule and its moment. */
val Dose.key get() = "${schedule.id}@${at.toInstant()}"

/** The dose [key] names, if its schedule is one of these. */
fun List<Schedule>.doseFor(key: String, zone: ZoneId): Dose? =
    find { it.id == key.substringBefore('@') }?.let { Dose(it, Instant.parse(key.substringAfter('@')).atZone(zone)) }
