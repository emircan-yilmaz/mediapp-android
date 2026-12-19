package app.mediapp.doses

import app.mediapp.medications.Medication
import app.mediapp.medications.MedicationForm
import app.mediapp.medications.Schedule
import app.mediapp.medications.display
import app.mediapp.reminders.Dose
import app.mediapp.scheduling.ScheduleRule
import java.time.DayOfWeek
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

    private fun schedule(id: String, medicationId: String, rule: ScheduleRule, start: LocalDate = date) = Schedule(
        id = id, medicationId = medicationId, startDate = start, doseAmount = 1.0, doseUnit = "tablet",
        rule = rule, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH,
    )

    private fun schedule(id: String, medicationId: String, vararg times: String) =
        schedule(id, medicationId, ScheduleRule.Daily(times.map(LocalTime::parse)))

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
            listOf(event("1", "m", "i", at("2026-12-02T08:00"), DoseAction.Taken, at("2026-12-02T08:30:41"))),
            now = at("2026-12-02T21:00"),
            zone = zone,
        )

        // The shifted dose keeps the seconds; only minutes are shown.
        assertEquals(listOf("08:00", "20:30"), doses.map { it.dose.at.toLocalTime().display() })
        assertEquals(DoseStatus.Taken, doses.first().status)
        assertEquals(DoseStatus.Unmarked, doses.last().status)
    }

    @Test
    fun `the answer card asks about the picked dose, or else the latest unmarked one`() {
        val doses = dosesOn(
            date,
            listOf(medication("m", "Beloc")),
            listOf(schedule("m", "m", "08:00", "12:00", "14:00", "20:00")),
            listOf(event("1", "m", "m", at("2026-12-02T08:00"), DoseAction.Taken, at("2026-12-02T08:07"))),
            now = at("2026-12-02T15:00"),
            zone = zone,
        )
        fun asking(picked: String?) =
            answeringDose(doses, picked?.let { "m@${at(it)}" })?.dose?.at?.toLocalTime()?.toString()

        assertEquals("14:00", asking(null))
        assertEquals("12:00", asking("2026-12-02T12:00"))
        assertEquals("20:00", asking("2026-12-02T20:00"))
        // An answered dose is not asked about again.
        assertEquals("14:00", asking("2026-12-02T08:00"))
        assertNull(answeringDose(doses.filter { it.status != DoseStatus.Unmarked }, null))
    }

    @Test
    fun `the look-ahead shows only the next dose of medications with none today`() {
        val next = nextDoses(
            date,
            listOf(
                medication("d", "Beloc"), medication("w", "Alerji aşısı"), medication("e", "B12 iğnesi"),
                medication("l", "Yeni ilaç"), medication("a", "Parol"), medication("x", "Eski ilaç", archived = true),
            ),
            listOf(
                schedule("d", "d", "08:00"),
                schedule("w", "w", ScheduleRule.Weekly(listOf(DayOfWeek.THURSDAY), listOf(LocalTime.of(10, 30)))),
                schedule("e", "e", ScheduleRule.EveryNDays(15, listOf(LocalTime.of(9, 0))), start = date.minusDays(1)),
                schedule("l", "l", ScheduleRule.Daily(listOf(LocalTime.of(9, 0))), start = LocalDate.parse("2026-12-14")),
                schedule("a", "a", ScheduleRule.AsNeeded(minHoursBetween = 6, maxPerDay = 4)),
                schedule("x", "x", ScheduleRule.Weekly(listOf(DayOfWeek.FRIDAY), listOf(LocalTime.of(9, 0)))),
            ),
            emptyList(),
            now = at("2026-12-02T15:00"),
            zone = zone,
        )

        assertEquals(listOf("Alerji aşısı", "Yeni ilaç", "B12 iğnesi"), next.map { it.medication.name })
        assertEquals(
            listOf(at("2026-12-03T10:30"), at("2026-12-14T09:00"), at("2026-12-16T09:00")),
            next.map { it.dose.at.toInstant() },
        )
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
    fun `archiving a medication keeps only the doses from before it was archived`() {
        val archived = medication("a", "Eski ilaç").copy(archivedAt = at("2026-12-02T12:00"))
        val doses = plannedDoses(
            date.minusDays(1),
            date.plusDays(1),
            listOf(archived),
            listOf(schedule("a", "a", "08:00", "14:00").copy(startDate = date.minusDays(1))),
            emptyList(),
            now = at("2026-12-03T12:00"),
            zone = zone,
        )

        assertEquals(
            listOf(at("2026-12-01T08:00"), at("2026-12-01T14:00"), at("2026-12-02T08:00")),
            doses.map { it.dose.at.toInstant() },
        )

        val extras = extraDoses(
            date,
            date,
            listOf(archived),
            listOf(
                event("1", "a", null, null, DoseAction.Taken, at("2026-12-02T09:00")),
                event("2", "a", null, null, DoseAction.Taken, at("2026-12-02T13:00")),
            ),
            zone,
        )
        assertEquals(listOf("1"), extras.map { it.event.id })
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
