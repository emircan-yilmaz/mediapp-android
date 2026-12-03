package app.mediapp.doses

import app.mediapp.medications.Medication
import app.mediapp.medications.MedicationForm
import app.mediapp.medications.Schedule
import app.mediapp.reminders.Dose
import app.mediapp.scheduling.ScheduleRule
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlannedDosesTest {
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

    private fun event(
        id: String,
        medicationId: String,
        scheduleId: String?,
        scheduledFor: Instant?,
        action: DoseAction,
        occurredAt: Instant,
    ) = DoseEvent(
        id = id, profileId = "p", medicationId = medicationId, scheduleId = scheduleId, scheduledFor = scheduledFor,
        action = action, occurredAt = occurredAt, source = DoseEventSource.App, createdAt = occurredAt,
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
                event("1", "m", "m", at("2026-12-02T08:00"), DoseAction.Taken, at("2026-12-02T08:07")),
                event("2", "m", "m", at("2026-12-02T12:00"), DoseAction.Skipped, at("2026-12-02T12:02")),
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
            listOf(event("1", "m", "i", at("2026-12-02T08:00"), DoseAction.Taken, at("2026-12-02T08:30"))),
            now = at("2026-12-02T21:00"),
            zone = zone,
        )

        assertEquals(listOf("08:00", "20:30"), doses.map { it.dose.at.toLocalTime().toString() })
        assertEquals(DoseStatus.Taken, doses.first().status)
        assertEquals(DoseStatus.Unmarked, doses.last().status)
    }

    @Test
    fun `a range keeps every day's doses and their state`() {
        val doses = plannedDoses(
            date.minusDays(1),
            date.plusDays(1),
            listOf(medication("m", "Beloc")),
            listOf(schedule("m", "m", "08:00").copy(startDate = date.minusDays(1))),
            listOf(event("1", "m", "m", at("2026-12-02T08:00"), DoseAction.Taken, at("2026-12-02T08:05"))),
            now = at("2026-12-02T12:00"),
            zone = zone,
        )

        assertEquals(
            listOf(at("2026-12-01T08:00"), at("2026-12-02T08:00"), at("2026-12-03T08:00")),
            doses.map { it.dose.at.toInstant() },
        )
        assertEquals(listOf(DoseStatus.Unmarked, DoseStatus.Taken, DoseStatus.Upcoming), doses.map { it.status })
    }

    @Test
    fun `extra doses are the taken ones outside the plan, in time order`() {
        val extras = extraDoses(
            date,
            date,
            listOf(medication("m", "Parol"), medication("a", "Eski ilaç", archived = true)),
            listOf(
                event("1", "m", null, null, DoseAction.Taken, at("2026-12-02T13:00")),
                event("2", "m", null, null, DoseAction.Taken, at("2026-12-02T09:00")),
                event("3", "m", "s", at("2026-12-02T08:00"), DoseAction.Taken, at("2026-12-02T08:05")),
                event("4", "m", null, null, DoseAction.Skipped, at("2026-12-02T10:00")),
                event("5", "a", null, null, DoseAction.Taken, at("2026-12-02T11:00")),
                event("6", "m", null, null, DoseAction.Taken, at("2026-12-01T23:00")),
            ),
            zone,
        )

        assertEquals(listOf("2", "1"), extras.map { it.event.id })
    }

    @Test
    fun `a day's mark shows the state that needs attention`() {
        fun dose(status: DoseStatus): PlannedDose {
            val schedule = schedule("m", "m", "08:00")
            return PlannedDose(
                medication("m", "Beloc"),
                Dose(schedule, date.atTime(8, 0).atZone(zone)),
                status,
                takenAt = if (status == DoseStatus.Taken) Instant.EPOCH else null,
            )
        }

        assertEquals(DayMark.None, dayMark(emptyList()))
        assertEquals(DayMark.Unmarked, dayMark(listOf(dose(DoseStatus.Taken), dose(DoseStatus.Unmarked))))
        assertEquals(DayMark.Upcoming, dayMark(listOf(dose(DoseStatus.Taken), dose(DoseStatus.Upcoming))))
        assertEquals(DayMark.Taken, dayMark(listOf(dose(DoseStatus.Taken), dose(DoseStatus.Skipped))))
        assertEquals(DayMark.Skipped, dayMark(listOf(dose(DoseStatus.Skipped))))
    }
}
