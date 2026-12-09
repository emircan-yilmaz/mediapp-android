package app.mediapp.doses

import java.time.Instant

// shortcut: newest createdAt wins; follow previousEventId when corrections and undo are written.
fun List<DoseEvent>.latestByDose(): Map<Pair<String, Instant>, DoseEvent> = mapNotNull { event ->
    val scheduleId = event.scheduleId ?: return@mapNotNull null
    val scheduledFor = event.scheduledFor ?: return@mapNotNull null
    (scheduleId to scheduledFor) to event
}.groupBy({ it.first }, { it.second })
    .mapValues { (_, events) -> events.maxBy { it.createdAt } }

// Keyed by schedule too, so one medication's late dose doesn't shift another's.
fun Collection<DoseEvent>.takenAt(): Map<Pair<String, Instant>, Instant> = mapNotNull { event ->
    if (event.action != DoseAction.Taken) return@mapNotNull null
    val scheduleId = event.scheduleId ?: return@mapNotNull null
    val scheduledFor = event.scheduledFor ?: return@mapNotNull null
    (scheduleId to scheduledFor) to event.occurredAt
}.toMap()
