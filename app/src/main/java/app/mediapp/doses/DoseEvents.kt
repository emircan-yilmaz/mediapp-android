package app.mediapp.doses

import java.time.Instant

/**
 * The current event of each planned dose, keyed by its schedule and planned time. A dose's history is a single
 * line, so a later event replaces an earlier answer.
 *
 * shortcut: the newest event by createdAt is taken as the current one; follow previousEventId when corrections
 * and undo are written.
 */
fun List<DoseEvent>.latestByDose(): Map<Pair<String, Instant>, DoseEvent> = mapNotNull { event ->
    val scheduleId = event.scheduleId ?: return@mapNotNull null
    val scheduledFor = event.scheduledFor ?: return@mapNotNull null
    (scheduleId to scheduledFor) to event
}.groupBy({ it.first }, { it.second })
    .mapValues { (_, events) -> events.maxBy { it.createdAt } }

/**
 * When each planned dose was taken, keyed by its schedule and planned time, for interval rules that move their next
 * doses after a late one. The schedule is part of the key so one medication's late dose does not move another's.
 */
fun Collection<DoseEvent>.takenAt(): Map<Pair<String, Instant>, Instant> = mapNotNull { event ->
    if (event.action != DoseAction.Taken) return@mapNotNull null
    val scheduleId = event.scheduleId ?: return@mapNotNull null
    val scheduledFor = event.scheduledFor ?: return@mapNotNull null
    (scheduleId to scheduledFor) to event.occurredAt
}.toMap()
