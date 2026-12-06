package app.mediapp.medications

import app.mediapp.scheduling.ScheduleRule
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun `a daily limit must fit the interval and turns the shift off`() {
        val interval = valid.copy(kind = RuleKind.Interval, everyHours = "8", maxDosesPerDay = "2")

        assertEquals(emptySet<DraftError>(), interval.errors())
        assertEquals(ScheduleRule.Interval(8, LocalTime.of(8, 0), false, 2), interval.rule())
        assertEquals(setOf(DraftError.MaxDosesPerDay), interval.copy(maxDosesPerDay = "4").errors())
        assertEquals(setOf(DraftError.MaxDosesPerDay), interval.copy(maxDosesPerDay = "0").errors())
        assertEquals(setOf(DraftError.MaxDosesPerDay), interval.copy(everyHours = "25", maxDosesPerDay = "1").errors())
        assertEquals(emptySet<DraftError>(), interval.copy(maxDosesPerDay = "").errors())
        assertEquals(emptySet<DraftError>(), interval.copy(everyHours = "25", maxDosesPerDay = "").errors())
    }

    @Test
    fun `the interval preview shows the night dose and the daily limit removes it`() {
        val interval = valid.copy(kind = RuleKind.Interval, everyHours = "8", firstDoseAt = LocalTime.of(12, 0))

        assertEquals(
            listOf(IntervalDose(0, LocalTime.of(12, 0)), IntervalDose(0, LocalTime.of(20, 0)), IntervalDose(1, LocalTime.of(4, 0))),
            interval.intervalPattern(),
        )
        assertEquals(
            listOf(IntervalDose(0, LocalTime.of(12, 0)), IntervalDose(0, LocalTime.of(20, 0))),
            interval.copy(maxDosesPerDay = "2").intervalPattern(),
        )
        assertEquals(emptyList<IntervalDose>(), interval.copy(maxDosesPerDay = "4").intervalPattern())
        assertEquals(emptyList<IntervalDose>(), interval.copy(everyHours = "25").intervalPattern())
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
            valid.copy(kind = RuleKind.Interval, everyHours = "8", firstDoseAt = LocalTime.of(12, 0), maxDosesPerDay = "2"),
            valid.copy(kind = RuleKind.AsNeeded, minHoursBetween = "6"),
        )
        for (draft in drafts) {
            val (medication, schedules) = draft.toRows("profile", null, null, now)
            val schedule = schedules.single()
            assertEquals(medication.id, schedule.medicationId)
            // Saving the reopened draft over the same rows must change nothing.
            assertEquals(
                medication to listOf(schedule),
                draftOf(medication, schedule, today).toRows("profile", medication, schedule, now),
            )
        }
    }

    @Test
    fun `editing keeps the ids and the fields the screen does not show`() {
        val (medication, schedules) = valid.toRows("profile", null, null, now)
        val schedule = schedules.single()
        val withNotes = medication.copy(notes = "Buzdolabında", color = "#F4A7B9")
        val later = now.plusSeconds(60)
        val (edited, editedSchedules) = valid.copy(name = "Parol 500").toRows("other", withNotes, schedule, later)
        assertEquals(withNotes.copy(name = "Parol 500", updatedAt = later), edited)
        // Only the medication changed; its schedule is left untouched.
        assertEquals(listOf(schedule), editedSchedules)
    }

    @Test
    fun `only a rule or dose change starts a new version`() {
        val (medication, schedules) = valid.toRows("profile", null, null, now)
        val schedule = schedules.single()
        val draft = draftOf(medication, schedule, today)
        assertFalse(draft.copy(name = "Parol 500", instructions = "Tok karnına").planChanged(schedule))
        assertTrue(draft.copy(doseAmount = "2").planChanged(schedule))
        assertTrue(draft.copy(times = listOf(LocalTime.of(9, 0))).planChanged(schedule))
    }

    @Test
    fun `a dose change ends the old schedule and starts a new one today`() {
        val (medication, saved) = valid.toRows("profile", null, null, now)
        val started = saved.single().copy(startDate = today.minusDays(10))
        val draft = draftOf(medication, started, today)
        assertEquals(today, draft.changeDate)

        val later = now.plusSeconds(60)
        val (_, schedules) = draft.copy(doseAmount = "2").toRows("profile", medication, started, later)

        assertEquals(2, schedules.size)
        val (ended, startedNew) = schedules
        assertEquals(started.copy(endDate = today.minusDays(1), updatedAt = later), ended)
        assertEquals(today, startedNew.startDate)
        assertEquals(2.0, startedNew.doseAmount, 0.0)
        assertNotEquals(started.id, startedNew.id)
    }

    @Test
    fun `an answer today moves the default change to tomorrow`() {
        val (medication, saved) = valid.toRows("profile", null, null, now)
        val started = saved.single().copy(startDate = today.minusDays(10))

        val draft = draftOf(medication, started, today, recordedToday = listOf(LocalTime.of(8, 0)))

        assertEquals(today.plusDays(1), draft.changeDate)
    }

    @Test
    fun `a schedule that started today changes in place when no answer was recorded`() {
        val (medication, saved) = valid.toRows("profile", null, null, now)
        val started = saved.single()
        val draft = draftOf(medication, started, today)
        assertEquals(today, draft.changeDate)

        val later = now.plusSeconds(60)
        val (_, schedules) = draft.copy(doseAmount = "2").toRows("profile", medication, started, later)

        assertEquals(listOf(started.copy(doseAmount = 2.0, updatedAt = later)), schedules)
    }

    @Test
    fun `a time change starts a new version too`() {
        val (medication, saved) = valid.toRows("profile", null, null, now)
        val started = saved.single().copy(startDate = today.minusDays(10))
        val later = now.plusSeconds(60)
        val (_, schedules) = draftOf(medication, started, today)
            .copy(times = listOf(LocalTime.of(9, 0)))
            .toRows("profile", medication, started, later)

        assertEquals(ScheduleRule.Daily(listOf(LocalTime.of(8, 0))), schedules.first().rule)
        assertEquals(ScheduleRule.Daily(listOf(LocalTime.of(9, 0))), schedules.last().rule)
    }

    @Test
    fun `changing the end date or instructions stays on the same schedule`() {
        val (medication, saved) = valid.toRows("profile", null, null, now)
        val started = saved.single().copy(startDate = today.minusDays(10))
        val later = now.plusSeconds(60)
        val (_, schedules) = draftOf(medication, started, today)
            .copy(endDate = today.plusDays(20), instructions = "Tok karnına")
            .toRows("profile", medication, started, later)

        assertEquals(
            listOf(started.copy(endDate = today.plusDays(20), instructions = "Tok karnına", updatedAt = later)),
            schedules,
        )
    }

    @Test
    fun `a schedule that has not started changes in place`() {
        val (medication, saved) = valid.toRows("profile", null, null, now)
        val future = saved.single().copy(startDate = today.plusDays(5))
        val draft = draftOf(medication, future, today)
        assertNull(draft.changeDate)

        val later = now.plusSeconds(60)
        val (_, schedules) = draft.copy(startDate = today.plusDays(6), doseAmount = "2")
            .toRows("profile", medication, future, later)

        assertEquals(
            listOf(future.copy(startDate = today.plusDays(6), doseAmount = 2.0, updatedAt = later)),
            schedules,
        )
    }

    @Test
    fun `moving the only schedule's start changes the same row`() {
        val (medication, saved) = valid.toRows("profile", null, null, now)
        val started = saved.single().copy(startDate = today.minusDays(10))
        val draft = draftOf(medication, started, today)
        val later = now.plusSeconds(60)
        val (_, schedules) = draft.copy(startDate = today.minusDays(5))
            .toRows("profile", medication, started, later)

        assertEquals(listOf(started.copy(startDate = today.minusDays(5), updatedAt = later)), schedules)
    }

    @Test
    fun `moving a version's start shifts the previous end`() {
        val (medication, saved) = valid.toRows("profile", null, null, now)
        val first = saved.single().copy(startDate = today.minusDays(10))
        val second = first.copy(
            id = "second",
            startDate = today.minusDays(2),
            rule = ScheduleRule.Daily(listOf(LocalTime.of(9, 0))),
            doseAmount = 2.0,
        )
        val draft = draftOf(medication, second, today)
        val later = now.plusSeconds(60)
        val (_, schedules) = draft.copy(startDate = today.plusDays(1))
            .toRows("profile", medication, second, later, previous = first)

        assertEquals(
            listOf(
                first.copy(endDate = today, updatedAt = later),
                second.copy(startDate = today.plusDays(1), updatedAt = later),
            ),
            schedules,
        )
    }

    @Test
    fun `moving a version's start back shifts the previous end back too`() {
        val (medication, saved) = valid.toRows("profile", null, null, now)
        val first = saved.single().copy(startDate = today.minusDays(10))
        val second = first.copy(id = "second", startDate = today.minusDays(2), doseAmount = 2.0)
        val draft = draftOf(medication, second, today)
        val earlier = today.minusDays(5)
        val later = now.plusSeconds(60)
        val (_, schedules) = draft.copy(startDate = earlier)
            .toRows("profile", medication, second, later, previous = first)

        assertEquals(
            listOf(
                first.copy(endDate = earlier.minusDays(1), updatedAt = later),
                second.copy(startDate = earlier, updatedAt = later),
            ),
            schedules,
        )
    }

    @Test
    fun `a start move and a rule change are saved together`() {
        val (medication, saved) = valid.toRows("profile", null, null, now)
        val first = saved.single().copy(startDate = today.minusDays(10))
        val second = first.copy(id = "second", startDate = today.minusDays(2), doseAmount = 2.0)
        val draft = draftOf(medication, second, today)
        val later = now.plusSeconds(60)
        val newStart = today.minusDays(4)
        val (_, schedules) = draft.copy(startDate = newStart, doseAmount = "3")
            .toRows("profile", medication, second, later, previous = first)

        assertEquals(3, schedules.size)
        assertEquals(first.copy(endDate = newStart.minusDays(1), updatedAt = later), schedules[0])
        assertEquals(
            second.copy(startDate = newStart, endDate = today.minusDays(1), updatedAt = later),
            schedules[1],
        )
        assertEquals(today, schedules[2].startDate)
        assertEquals(3.0, schedules[2].doseAmount, 0.0)
    }

    @Test
    fun `a start moved past the change moves the whole plan`() {
        val (medication, saved) = valid.toRows("profile", null, null, now)
        val started = saved.single().copy(startDate = today.minusDays(10))
        val later = now.plusSeconds(60)
        val (_, schedules) = draftOf(medication, started, today)
            .copy(startDate = today.plusDays(1), doseAmount = "2")
            .toRows("profile", medication, started, later)

        // No day before the new start keeps a plan, so nothing is left for an old version.
        assertEquals(listOf(started.copy(startDate = today.plusDays(1), doseAmount = 2.0, updatedAt = later)), schedules)
    }

    @Test
    fun `a change starts on the earliest day no answer depends on`() {
        assertEquals(emptySet<DraftError>(), valid.copy(changeDate = today).errors(today, versioning = true))
        assertEquals(setOf(DraftError.ChangeDate), valid.copy(changeDate = today.minusDays(1)).errors(today, versioning = true))
        assertEquals(
            setOf(DraftError.ChangeDate),
            valid.copy(changeDate = today).errors(today, versioning = true, earliestChangeDate = today.plusDays(1)),
        )
        // Without a new version the date is not used, so it is not checked.
        assertEquals(emptySet<DraftError>(), valid.copy(changeDate = today).errors(today))
    }

    @Test
    fun `a new version cannot end before it starts`() {
        val draft = valid.copy(changeDate = today.plusDays(2), endDate = today.plusDays(1))
        assertEquals(setOf(DraftError.EndDate), draft.errors(today, versioning = true))
    }
}
