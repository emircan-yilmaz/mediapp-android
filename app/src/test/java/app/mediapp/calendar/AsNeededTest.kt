package app.mediapp.calendar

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

class AsNeededTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private val date = LocalDate.parse("2026-12-02")

    private fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant()

    private fun medication(id: String, name: String, archived: Boolean = false) = Medication(
        id = id, profileId = "p", name = name, form = MedicationForm.Tablet, archivedAt = if (archived) Instant.EPOCH else null,
        createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH,
    )

    private fun schedule(
        id: String,
        medicationId: String,
        rule: ScheduleRule,
        start: LocalDate = date,
        end: LocalDate? = null,
    ) = Schedule(
        id = id, medicationId = medicationId, startDate = start, endDate = end, doseAmount = 1.0, doseUnit = "tablet",
        rule = rule, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH,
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
    fun `limits count every taken dose of the medication, planned or not`() {
        val cards = asNeededMedications(
            date,
            listOf(medication("m", "Parol")),
            listOf(
                schedule("d", "m", ScheduleRule.Daily(listOf(LocalTime.of(8, 0)))),
                schedule("a", "m", ScheduleRule.AsNeeded(minHoursBetween = 6, maxPerDay = 4)),
            ),
            listOf(
                event("1", "m", "d", at("2026-12-02T08:00"), DoseAction.Taken, at("2026-12-02T08:05")),
                event("2", "m", "a", null, DoseAction.Taken, at("2026-12-02T13:00")),
            ),
            now = at("2026-12-02T15:00"),
        )

        val card = cards.single()
        assertEquals(2, card.status.takenInLast24Hours)
        assertEquals(at("2026-12-02T13:00"), card.status.lastTakenAt)
        assertEquals(at("2026-12-02T19:00"), card.status.nextAllowedAt)
        assertEquals(false, card.status.canTakeNow)
    }

    @Test
    fun `without limits there is no earliest time to promise`() {
        val cards = asNeededMedications(
            date,
            listOf(medication("m", "Parol")),
            listOf(schedule("a", "m", ScheduleRule.AsNeeded())),
            emptyList(),
            now = at("2026-12-02T15:00"),
        )

        val card = cards.single()
        assertEquals(0, card.status.takenInLast24Hours)
        assertNull(card.status.lastTakenAt)
        assertNull(card.status.nextAllowedAt)
        assertNull(card.status.canTakeNow)
    }

    @Test
    fun `archived medications and schedules outside their dates are left out`() {
        val now = at("2026-12-02T15:00")
        val asNeeded = ScheduleRule.AsNeeded()
        assertEquals(
            emptyList<AsNeededMedication>(),
            asNeededMedications(date, listOf(medication("m", "Parol", archived = true)), listOf(schedule("a", "m", asNeeded)), emptyList(), now),
        )
        assertEquals(
            emptyList<AsNeededMedication>(),
            asNeededMedications(date, listOf(medication("m", "Parol")), listOf(schedule("a", "m", asNeeded, start = date.plusDays(1))), emptyList(), now),
        )
        assertEquals(
            emptyList<AsNeededMedication>(),
            asNeededMedications(date, listOf(medication("m", "Parol")), listOf(schedule("a", "m", asNeeded, end = date.minusDays(1))), emptyList(), now),
        )
    }

    @Test
    fun `a dose taken when needed has no planned time`() {
        val event = asNeededDose("e", "p", "m", "s", at("2026-12-02T15:00"))

        assertNull(event.scheduledFor)
        assertEquals("s", event.scheduleId)
        assertEquals(DoseAction.Taken, event.action)
        assertEquals(DoseEventSource.App, event.source)
    }
}
