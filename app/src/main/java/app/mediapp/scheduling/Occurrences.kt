package app.mediapp.scheduling

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * Planned dose times from [from] to [to] (inclusive local dates), in time order. The backend's counterpart is
 * MediApp.Scheduling/Occurrences.cs; both pass the same fixtures.
 *
 * A clock time skipped by a daylight saving change moves forward by the length of the gap (02:30 becomes 03:30), and
 * a clock time that happens twice is taken the first time. That is what ZonedDateTime.of does on its own.
 *
 * [takenAt] maps a planned dose's instant to when it was actually taken. Only interval rules with shiftOnLateDose use
 * it: a dose taken late or early moves every dose after it.
 */
fun ScheduleRule.occurrences(
    startDate: LocalDate,
    endDate: LocalDate?,
    zone: ZoneId,
    from: LocalDate,
    to: LocalDate,
    takenAt: Map<Instant, Instant> = emptyMap(),
): List<ZonedDateTime> {
    val first = maxOf(from, startDate)
    val last = if (endDate != null) minOf(to, endDate) else to
    if (first > last) return emptyList()
    val days = generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }

    return when (this) {
        is ScheduleRule.Daily -> atTimes(days, times, zone)
        is ScheduleRule.Weekly -> atTimes(days.filter { it.dayOfWeek in weekdays }, times, zone)
        // Counted from the schedule's start, not from the first day asked about.
        is ScheduleRule.EveryNDays -> atTimes(days.filter { ChronoUnit.DAYS.between(startDate, it) % n == 0L }, times, zone)
        is ScheduleRule.Interval -> every(this, startDate, first, last, zone, takenAt)
        is ScheduleRule.AsNeeded -> emptyList()
    }
}

private fun atTimes(days: Sequence<LocalDate>, times: List<LocalTime>, zone: ZoneId): List<ZonedDateTime> {
    val sorted = times.sorted()
    // Around a daylight saving gap two clock times can land on the same instant: count that dose once.
    return days.flatMap { day -> sorted.map { ZonedDateTime.of(day, it, zone) }.distinctBy { it.toInstant() } }.toList()
}

private fun every(
    rule: ScheduleRule.Interval,
    startDate: LocalDate,
    first: LocalDate,
    last: LocalDate,
    zone: ZoneId,
    takenAt: Map<Instant, Instant>,
): List<ZonedDateTime> {
    // Real elapsed time: across a daylight saving change the clock time of the doses moves by an hour.
    val step = Duration.ofHours(rule.everyHours.toLong())
    val start = ZonedDateTime.of(startDate, rule.firstDoseAt, zone).toInstant()
    val windowStart = first.atStartOfDay(zone).toInstant()
    val windowEnd = last.plusDays(1).atStartOfDay(zone).toInstant()

    // A daily limit restarts the plan at firstDoseAt every day, so one day cannot move the next. The day before the
    // window is planned too, because its last doses can fall after midnight.
    if (rule.maxDosesPerDay != null) {
        return everyDayAtMost(rule, maxOf(first.minusDays(1), startDate), last, zone, windowStart, windowEnd)
    }

    if (rule.shiftOnLateDose && takenAt.isNotEmpty()) return walkFromStart(start, step, windowStart, windowEnd, zone, takenAt)

    // Nothing moves the plan, so jump straight to the first dose inside the window.
    var at = start
    if (windowStart > start) {
        val elapsed = Duration.between(start, windowStart).toNanos()
        val stepLength = step.toNanos()
        at = start + step.multipliedBy((elapsed + stepLength - 1) / stepLength)
    }
    val result = mutableListOf<ZonedDateTime>()
    while (at < windowEnd) {
        result += at.atZone(zone)
        at += step
    }
    return result
}

// The same daily plan whatever happened yesterday: it starts at firstDoseAt and stops after the limit.
private fun everyDayAtMost(
    rule: ScheduleRule.Interval,
    first: LocalDate,
    last: LocalDate,
    zone: ZoneId,
    windowStart: Instant,
    windowEnd: Instant,
): List<ZonedDateTime> {
    val max = rule.maxDosesPerDay!!
    val step = Duration.ofHours(rule.everyHours.toLong())
    val result = mutableListOf<ZonedDateTime>()
    var day = first
    while (day <= last) {
        val cycleStart = ZonedDateTime.of(day, rule.firstDoseAt, zone).toInstant()
        for (i in 0 until max) {
            val at = cycleStart.plus(step.multipliedBy(i.toLong()))
            if (at >= windowEnd) break
            if (at >= windowStart) result += at.atZone(zone)
        }
        day = day.plusDays(1)
    }
    return result
}

// Each dose taken late or early sets the time of the next one, so the plan is walked from the first dose.
private fun walkFromStart(
    start: Instant,
    step: Duration,
    windowStart: Instant,
    windowEnd: Instant,
    zone: ZoneId,
    takenAt: Map<Instant, Instant>,
): List<ZonedDateTime> {
    val result = mutableListOf<ZonedDateTime>()
    var at = start
    while (at < windowEnd) {
        if (at >= windowStart) result += at.atZone(zone)
        val next = (takenAt[at] ?: at) + step
        // A dose taken more than a whole interval early would move the plan backwards: ignore it.
        at = if (next > at) next else at + step
    }
    return result
}
