package app.mediapp.medications

import app.mediapp.doses.DoseAction
import app.mediapp.doses.DoseEvent
import app.mediapp.doses.DoseEventSource
import app.mediapp.scheduling.ScheduleRule
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleHistoryTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private val today = LocalDate.of(2026, 12, 5)

    private fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant()

    private fun schedule(id: String, start: String = "2026-12-01") = Schedule(
        id = id, medicationId = "m", startDate = LocalDate.parse(start), doseAmount = 1.0, doseUnit = "tablet",
        rule = ScheduleRule.Daily(listOf(LocalTime.of(8, 0))), createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH,
    )

    private fun event(schedule: Schedule, planned: String, action: DoseAction = DoseAction.Taken) = DoseEvent(
        id = "${schedule.id}-$planned", profileId = "p", medicationId = "m", scheduleId = schedule.id,
        scheduledFor = at(planned), action = action, occurredAt = at(planned), source = DoseEventSource.App,
        createdAt = at(planned),
    )

    @Test
    fun `today's answers come back in time order and undone ones are left out`() {
        val schedule = schedule("a")
        val events = listOf(
            event(schedule, "2026-12-05T20:00", DoseAction.Skipped),
            event(schedule, "2026-12-05T08:00"),
            event(schedule, "2026-12-04T08:00"),
            event(schedule, "2026-12-05T12:00", DoseAction.Undone),
        )

        assertEquals(listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)), recordedTimesOn(schedule, today, events, zone))
    }

    @Test
    fun `a version's start must leave the previous plan its first day`() {
        val previous = schedule("prev", "2026-12-01")
        val current = schedule("cur", "2026-12-03")

        assertFalse(canStartOn(LocalDate.of(2026, 12, 1), current, previous, emptyList(), zone))
        assertTrue(canStartOn(LocalDate.of(2026, 12, 2), current, previous, emptyList(), zone))
        assertTrue(canStartOn(current.startDate, current, previous, emptyList(), zone))
    }

    @Test
    fun `a version's start cannot move over a recorded dose`() {
        val previous = schedule("prev", "2026-12-01")
        val current = schedule("cur", "2026-12-03")
        val takenToday = event(current, "2026-12-03T08:00")
        val takenEarlier = event(previous, "2026-12-02T08:00")

        // Moving later would give the current version's first day to the previous plan.
        assertFalse(canStartOn(LocalDate.of(2026, 12, 4), current, previous, listOf(takenToday), zone))
        // Moving earlier would take a day from the previous plan.
        assertFalse(canStartOn(LocalDate.of(2026, 12, 2), current, previous, listOf(takenEarlier), zone))
        // Days without an answer can change plan.
        assertTrue(canStartOn(LocalDate.of(2026, 12, 4), current, previous, listOf(takenEarlier), zone))
        assertTrue(canStartOn(LocalDate.of(2026, 12, 2), current, previous, listOf(takenToday), zone))
    }

    @Test
    fun `the first schedule can move earlier but not over an answer`() {
        val only = schedule("only", "2026-12-03")
        val taken = event(only, "2026-12-03T08:00")

        assertTrue(canMoveFirstStart(LocalDate.of(2026, 12, 1), only, listOf(taken), zone))
        assertTrue(canMoveFirstStart(LocalDate.of(2026, 12, 5), only, emptyList(), zone))
        assertFalse(canMoveFirstStart(LocalDate.of(2026, 12, 5), only, listOf(taken), zone))
    }

    @Test
    fun `an undone dose does not hold a day in place`() {
        val previous = schedule("prev", "2026-12-01")
        val current = schedule("cur", "2026-12-03")
        val undone = event(current, "2026-12-03T08:00", DoseAction.Undone)

        assertTrue(canStartOn(LocalDate.of(2026, 12, 4), current, previous, listOf(undone), zone))
    }
}
