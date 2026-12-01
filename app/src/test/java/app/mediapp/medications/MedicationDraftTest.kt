package app.mediapp.medications

import app.mediapp.scheduling.ScheduleRule
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MedicationDraftTest {
    private val today = LocalDate.of(2026, 12, 1)
    private val now = Instant.parse("2026-12-01T09:00:00Z")
    private val valid = MedicationDraft(name = "Parol", doseUnit = "tablet", startDate = today)

    @Test
    fun `a new draft only needs a name`() {
        assertEquals(setOf(DraftError.Name), valid.copy(name = " ").errors())
        assertEquals(emptySet<DraftError>(), valid.errors())
    }

    @Test
    fun `amounts accept a comma and stay within the backend's range`() {
        assertEquals(0.5, parseAmount("0,5"))
        assertEquals(2.5, parseAmount(" 2.5 "))
        assertNull(parseAmount("0"))
        assertNull(parseAmount("1001"))
        assertNull(parseAmount("bir"))
        assertEquals("0,5", formatAmount(0.5))
        assertEquals("1", formatAmount(1.0))
    }

    @Test
    fun `each kind checks only its own fields`() {
        assertEquals(setOf(DraftError.Weekdays), valid.copy(kind = RuleKind.Weekly).errors())
        assertEquals(setOf(DraftError.Times), valid.copy(times = emptyList()).errors())
        assertEquals(emptySet<DraftError>(), valid.copy(kind = RuleKind.Interval, times = emptyList()).errors())
        assertEquals(setOf(DraftError.EveryNDays), valid.copy(kind = RuleKind.EveryNDays, everyNDays = "1").errors())
        assertEquals(setOf(DraftError.EveryHours), valid.copy(kind = RuleKind.Interval, everyHours = "").errors())
        assertEquals(setOf(DraftError.EndDate), valid.copy(endDate = today.minusDays(1)).errors())
    }

    @Test
    fun `as-needed limits are optional but checked when given`() {
        val asNeeded = valid.copy(kind = RuleKind.AsNeeded)
        assertEquals(emptySet<DraftError>(), asNeeded.errors())
        assertEquals(ScheduleRule.AsNeeded(null, null), asNeeded.rule())
        assertEquals(ScheduleRule.AsNeeded(6, 4), asNeeded.copy(minHoursBetween = "6", maxPerDay = "4").rule())
        assertEquals(setOf(DraftError.MinHoursBetween, DraftError.MaxPerDay), asNeeded.copy(minHoursBetween = "0", maxPerDay = "25").errors())
    }

    @Test
    fun `every kind comes back the same after saving and opening again`() {
        val drafts = listOf(
            valid.copy(times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)), strength = "500 mg", instructions = "Tok karnına"),
            valid.copy(kind = RuleKind.Weekly, weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), endDate = today.plusDays(10)),
            valid.copy(kind = RuleKind.EveryNDays, everyNDays = "3", doseAmount = "0,5"),
            valid.copy(kind = RuleKind.Interval, everyHours = "12", firstDoseAt = LocalTime.of(9, 30), shiftOnLateDose = false),
            valid.copy(kind = RuleKind.AsNeeded, minHoursBetween = "6"),
        )
        for (draft in drafts) {
            val (medication, schedule) = draft.toRows("profile", null, null, now)
            assertEquals(medication.id, schedule.medicationId)
            // Saving the reopened draft over the same rows must change nothing.
            assertEquals(medication to schedule, draftOf(medication, schedule).toRows("profile", medication, schedule, now))
        }
    }

    @Test
    fun `editing keeps the ids and the fields the screen does not show`() {
        val (medication, schedule) = valid.toRows("profile", null, null, now)
        val withNotes = medication.copy(notes = "Buzdolabında", color = "#F4A7B9")
        val later = now.plusSeconds(60)
        val (edited, editedSchedule) = valid.copy(name = "Parol 500").toRows("other", withNotes, schedule, later)
        assertEquals(withNotes.copy(name = "Parol 500", updatedAt = later), edited)
        assertEquals(schedule.copy(updatedAt = later), editedSchedule)
    }
}
