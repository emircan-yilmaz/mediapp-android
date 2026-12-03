package app.mediapp.reminders

import app.mediapp.medications.Schedule
import app.mediapp.scheduling.ScheduleRule
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DosesTest {
    private val zone = ZoneId.of("Europe/Istanbul")

    private fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant()

    private fun schedule(rule: ScheduleRule, start: String = "2026-12-01", end: String? = null, id: String = "s") = Schedule(
        id = id, medicationId = "m", startDate = LocalDate.parse(start), endDate = end?.let(LocalDate::parse),
        doseAmount = 1.0, doseUnit = "tablet", rule = rule, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH,
    )

    private fun daily(vararg times: String, start: String = "2026-12-01", end: String? = null) =
        schedule(ScheduleRule.Daily(times.map(LocalTime::parse)), start, end)

    private val twiceADay = daily("08:00", "20:00")

    @Test
    fun `the alarm's own dose is due when it goes off, and the next alarm comes after it`() {
        val eight = at("2026-12-02T08:00")
        assertEquals(listOf(eight), dosesBetween(listOf(twiceADay), eight, eight, zone).map { it.at.toInstant() })
        assertEquals(at("2026-12-02T20:00"), nextDoseAfter(listOf(twiceADay), eight, zone))
    }

    @Test
    fun `a snoozed dose is found again from its key while its schedule is there`() {
        val dose = dosesBetween(listOf(twiceADay), at("2026-12-02T08:00"), at("2026-12-02T08:00"), zone).single()
        assertEquals(dose, listOf(twiceADay).doseFor(dose.key, zone))
        assertNull(emptyList<Schedule>().doseFor(dose.key, zone))
    }

    @Test
    fun `a late alarm brings every dose it missed, in time order`() {
        val doses = dosesBetween(listOf(twiceADay, daily("12:30")), at("2026-12-02T08:00"), at("2026-12-02T21:00"), zone)
        assertEquals(listOf(at("2026-12-02T08:00"), at("2026-12-02T12:30"), at("2026-12-02T20:00")), doses.map { it.at.toInstant() })
    }

    @Test
    fun `the earliest of several schedules sets the alarm`() {
        assertEquals(at("2026-12-02T12:30"), nextDoseAfter(listOf(twiceADay, daily("12:30")), at("2026-12-02T09:00"), zone))
    }

    @Test
    fun `the next dose is found however far away it is`() {
        val yearly = schedule(ScheduleRule.EveryNDays(365, listOf(LocalTime.of(10, 0))), start = "2026-01-01")
        assertEquals(at("2027-01-01T10:00"), nextDoseAfter(listOf(yearly), at("2026-01-01T10:00"), zone))
        val startsLater = daily("09:00", start = "2028-06-01")
        assertEquals(at("2028-06-01T09:00"), nextDoseAfter(listOf(startsLater), at("2026-12-02T12:00"), zone))
    }

    @Test
    fun `an interval dose taken late moves the doses after it`() {
        val antibiotic = schedule(ScheduleRule.Interval(everyHours = 12, firstDoseAt = LocalTime.of(8, 0), shiftOnLateDose = true))
        val takenLate = mapOf(("s" to at("2026-12-02T08:00")) to at("2026-12-02T08:30"))
        // The 20:00 dose moves to 20:30, and the alarm follows it.
        assertEquals(
            listOf(at("2026-12-02T20:30")),
            dosesBetween(listOf(antibiotic), at("2026-12-02T20:00"), at("2026-12-02T21:00"), zone, takenLate).map { it.at.toInstant() },
        )
        assertEquals(at("2026-12-02T20:30"), nextDoseAfter(listOf(antibiotic), at("2026-12-02T12:00"), zone, takenLate))
    }

    @Test
    fun `a late dose of one schedule does not move another`() {
        val antibiotic = schedule(ScheduleRule.Interval(everyHours = 12, firstDoseAt = LocalTime.of(8, 0), shiftOnLateDose = true), id = "a")
        val other = schedule(ScheduleRule.Interval(everyHours = 12, firstDoseAt = LocalTime.of(8, 0), shiftOnLateDose = true), id = "b")
        val takenLate = mapOf(("a" to at("2026-12-02T08:00")) to at("2026-12-02T08:30"))
        assertEquals(
            listOf(at("2026-12-02T20:00"), at("2026-12-02T20:30")),
            dosesBetween(listOf(antibiotic, other), at("2026-12-02T20:00"), at("2026-12-02T21:00"), zone, takenLate).map { it.at.toInstant() },
        )
    }

    @Test
    fun `no alarm for an ended schedule or one taken when needed`() {
        val ended = daily("08:00", end = "2026-12-01")
        assertNull(nextDoseAfter(listOf(ended, schedule(ScheduleRule.AsNeeded())), at("2026-12-02T12:00"), zone))
    }
}
