package app.mediapp.scheduling

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

// Mirrors MediApp.Scheduling/Occurrences.cs; both pass the same fixtures.
// DST: a skipped time moves forward by the gap (02:30 → 03:30), a repeated one is taken the first time,
// as ZonedDateTime.of does. takenAt is only used by interval rules with shiftOnLateDose.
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
        // Counted from the schedule's start, not the first day asked about.
        is ScheduleRule.EveryNDays -> atTimes(days.filter { ChronoUnit.DAYS.between(startDate, it) % n == 0L }, times, zone)
        is ScheduleRule.Interval -> every(this, startDate, first, last, zone, takenAt)
        is ScheduleRule.AsNeeded -> emptyList()
    }
}

private fun atTimes(days: Sequence<LocalDate>, times: List<LocalTime>, zone: ZoneId): List<ZonedDateTime> {
    val sorted = times.sorted()
    // Two times can land on the same instant around a DST gap; count it once.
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
    // Real elapsed time, so across DST the clock times move by an hour.
    val step = Duration.ofHours(rule.everyHours.toLong())
    val start = ZonedDateTime.of(startDate, rule.firstDoseAt, zone).toInstant()
    val windowStart = first.atStartOfDay(zone).toInstant()
    val windowEnd = last.plusDays(1).atStartOfDay(zone).toInstant()

    // A daily limit restarts at firstDoseAt each day. The day before is planned too, since its last doses can
    // pass midnight.
    if (rule.maxDosesPerDay != null) {
        return everyDayAtMost(rule, maxOf(first.minusDays(1), startDate), last, zone, windowStart, windowEnd)
    }

    if (rule.shiftOnLateDose && takenAt.isNotEmpty()) return walkFromStart(start, step, windowStart, windowEnd, zone, takenAt)

    // Nothing shifts, so jump straight to the first dose in the window.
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

// Same plan every day: starts at firstDoseAt, stops at the limit.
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

// Each late or early dose sets the next one, so walk from the first dose.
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
        // A dose taken over a whole interval early would move the plan backwards; ignore it.
        at = if (next > at) next else at + step
    }
    return result
}
