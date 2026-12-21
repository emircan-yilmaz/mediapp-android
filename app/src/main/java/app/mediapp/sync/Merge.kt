package app.mediapp.sync

import app.mediapp.medications.Schedule
import java.time.Instant
import java.time.LocalDate

// The pulled copy wins unless the phone has an unsent deletion or a newer unsent edit; a pulled deletion always wins.
fun keepsLocal(updatedAt: Instant, serverUpdatedAt: Instant?, deletedAt: Instant?, pulledUpdatedAt: Instant, pulledDeletedAt: Instant?) =
    serverUpdatedAt != updatedAt && pulledDeletedAt == null && (deletedAt != null || updatedAt > pulledUpdatedAt)

// A plan changed on two phones leaves two open versions: the newest holds from its start, older ones end before it.
fun tidyPlans(schedules: List<Schedule>, now: Instant): List<Schedule> =
    schedules.filter { it.deletedAt == null }.groupBy { it.medicationId }.values.flatMap { versions ->
        var newerStart: LocalDate? = null
        versions.sortedWith(compareByDescending<Schedule> { it.createdAt }.thenByDescending { it.id }).mapNotNull { schedule ->
            val limit = newerStart
            newerStart = if (limit == null) schedule.startDate else minOf(limit, schedule.startDate)
            when {
                limit == null -> null
                schedule.startDate >= limit -> schedule.copy(deletedAt = now, updatedAt = now)
                schedule.endDate == null || schedule.endDate >= limit -> schedule.copy(endDate = limit.minusDays(1), updatedAt = now)
                else -> null
            }
        }
    }
