package app.mediapp.today

import app.mediapp.doses.DoseAction
import app.mediapp.doses.DoseEvent
import app.mediapp.doses.DoseEventSource
import app.mediapp.medications.Medication
import app.mediapp.medications.MedicationForm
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

class TodayTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private val date = LocalDate.parse("2026-12-02")

    private fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant()

    private fun medication(id: String, name: String, archived: Boolean = false) = Medication(
        id = id, profileId = "p", name = name, form = MedicationForm.Tablet, archivedAt = if (archived) Instant.EPOCH else null,
        createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH,
    )

    private fun schedule(id: String, medicationId: String, vararg times: String) = Schedule(
        id = id, medicationId = medicationId, startDate = date, doseAmount = 1.0, doseUnit = "tablet",
        rule = ScheduleRule.Daily(times.map(LocalTime::parse)), createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH,
    )

    private fun event(id: String, scheduleId: String, scheduledFor: Instant, action: DoseAction, occurredAt: Instant) = DoseEvent(
        id = id, profileId = "p", medicationId = "m", scheduleId = scheduleId, scheduledFor = scheduledFor, action = action,
        occurredAt = occurredAt, source = DoseEventSource.App, createdAt = occurredAt,
    )

    @Test
    fun `today's doses show taken, skipped, unmarked and upcoming in time order`() {
        val doses = dosesOn(
            date,
            listOf(medication("m", "Beloc"), medication("a", "Eski ilaç", archived = true)),
            listOf(
                schedule("m", "m", "08:00", "12:00", "14:00", "20:00"),
                schedule("a", "a", "09:00"),
            ),
            listOf(
                event("1", "m", at("2026-12-02T08:00"), DoseAction.Taken, at("2026-12-02T08:07")),
                event("2", "m", at("2026-12-02T12:00"), DoseAction.Skipped, at("2026-12-02T12:02")),
            ),
            now = at("2026-12-02T15:00"),
            zone = zone,
        )

        assertEquals(listOf("08:00", "12:00", "14:00", "20:00"), doses.map { it.dose.at.toLocalTime().toString() })
        assertEquals(
            listOf(DoseStatus.Taken, DoseStatus.Skipped, DoseStatus.Unmarked, DoseStatus.Upcoming),
            doses.map { it.status },
        )
        assertEquals(at("2026-12-02T08:07"), doses.first().takenAt)
        assertNull(doses[1].takenAt)
    }

    @Test
    fun `an interval dose taken late moves the doses shown today`() {
        val antibiotic = Schedule(
            id = "i", medicationId = "m", startDate = date, doseAmount = 1.0, doseUnit = "tablet",
            rule = ScheduleRule.Interval(everyHours = 12, firstDoseAt = LocalTime.of(8, 0), shiftOnLateDose = true),
            createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH,
        )
        val doses = dosesOn(
            date,
            listOf(medication("m", "Antibiyotik")),
            listOf(antibiotic),
            listOf(event("1", "i", at("2026-12-02T08:00"), DoseAction.Taken, at("2026-12-02T08:30"))),
            now = at("2026-12-02T21:00"),
            zone = zone,
        )

        assertEquals(listOf("08:00", "20:30"), doses.map { it.dose.at.toLocalTime().toString() })
        assertEquals(DoseStatus.Taken, doses.first().status)
        assertEquals(DoseStatus.Unmarked, doses.last().status)
    }
}
