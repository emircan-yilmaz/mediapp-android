package app.mediapp.scheduling

import java.time.Duration
import java.time.Instant

// nextAllowedAt is null when a dose fits now. canTakeNow is null when no limit was entered: there's nothing
// to check against, so the app must not call a dose fine.
data class AsNeededStatus(val lastTakenAt: Instant?, val nextAllowedAt: Instant?, val takenInLast24Hours: Int, val canTakeNow: Boolean?)

private val Window = Duration.ofHours(24)

// Only the limits the user entered apply; nothing here recommends a dose. Backend: MediApp.Scheduling/AsNeeded.cs.
fun ScheduleRule.AsNeeded.statusAt(takenAt: Iterable<Instant>, now: Instant): AsNeededStatus {
    val past = takenAt.filter { it <= now }.sorted()
    val last = past.lastOrNull()
    val inLast24Hours = past.count { it > now - Window }

    var earliest = now
    if (last != null && minHoursBetween != null) earliest = maxOf(earliest, last + Duration.ofHours(minHoursBetween.toLong()))
    // At the limit, wait until the dose that would make one too many leaves the window.
    if (maxPerDay != null && inLast24Hours >= maxPerDay) earliest = maxOf(earliest, past[past.size - maxPerDay] + Window)

    val next = earliest.takeIf { it > now }
    val canTakeNow = if (minHoursBetween == null && maxPerDay == null) null else next == null
    return AsNeededStatus(last, next, inLast24Hours, canTakeNow)
}
