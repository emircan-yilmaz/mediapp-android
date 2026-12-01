package app.mediapp.scheduling

import java.time.Duration
import java.time.Instant

/**
 * Where a medication taken when needed stands: "last dose 2 h 40 min ago, next at 19:20, 2 of 4".
 *
 * @property lastTakenAt the latest dose at or before the moment asked about.
 * @property nextAllowedAt when the next dose first fits the limits that were entered; null when it fits right away,
 *   and always null when no limit was entered.
 * @property takenInLast24Hours doses in the 24 hours up to the moment asked about.
 * @property canTakeNow whether a dose now stays within the limits. Null when no limit was entered: then there is
 *   nothing to check a dose against, and the app must not say that one is fine.
 */
data class AsNeededStatus(val lastTakenAt: Instant?, val nextAllowedAt: Instant?, val takenInLast24Hours: Int, val canTakeNow: Boolean?)

private val Window = Duration.ofHours(24)

/**
 * The status at [now]. A next dose has to come at least minHoursBetween after the last one, and the 24 hours up to it
 * may hold at most maxPerDay doses, itself included. Only the limits the user entered apply; nothing here recommends a
 * dose. The backend's counterpart is MediApp.Scheduling/AsNeeded.cs.
 */
fun ScheduleRule.AsNeeded.statusAt(takenAt: Iterable<Instant>, now: Instant): AsNeededStatus {
    val past = takenAt.filter { it <= now }.sorted()
    val last = past.lastOrNull()
    val inLast24Hours = past.count { it > now - Window }

    var earliest = now
    if (last != null && minHoursBetween != null) earliest = maxOf(earliest, last + Duration.ofHours(minHoursBetween.toLong()))
    // With the limit reached, wait until the dose that would make one too many leaves the 24 hours.
    if (maxPerDay != null && inLast24Hours >= maxPerDay) earliest = maxOf(earliest, past[past.size - maxPerDay] + Window)

    val next = earliest.takeIf { it > now }
    val canTakeNow = if (minHoursBetween == null && maxPerDay == null) null else next == null
    return AsNeededStatus(last, next, inLast24Hours, canTakeNow)
}
