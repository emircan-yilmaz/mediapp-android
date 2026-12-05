package app.mediapp.medications

import app.mediapp.data.newId
import app.mediapp.scheduling.ScheduleRule
import java.io.Serializable
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

enum class RuleKind { Daily, Weekly, EveryNDays, Interval, AsNeeded }

/**
 * What the edit screen holds while the user types. Numbers stay as typed text until saving, and the fields of
 * every rule kind are kept, so switching the kind back and forth loses nothing.
 */
data class MedicationDraft(
    val name: String = "",
    val strength: String = "",
    val form: MedicationForm = MedicationForm.Tablet,
    val kind: RuleKind = RuleKind.Daily,
    /** Sorted, no repeats. */
    val times: List<LocalTime> = listOf(LocalTime.of(8, 0)),
    val weekdays: Set<DayOfWeek> = emptySet(),
    val everyNDays: String = "2",
    val everyHours: String = "8",
    val firstDoseAt: LocalTime = LocalTime.of(8, 0),
    /** Blank means no daily limit: the interval keeps going through the night. */
    val maxDosesPerDay: String = "",
    val shiftOnLateDose: Boolean = true,
    val minHoursBetween: String = "",
    val maxPerDay: String = "",
    val doseAmount: String = "1",
    val doseUnit: String,
    val startDate: LocalDate,
    val endDate: LocalDate? = null,
    /** The day the next schedule version starts; set while editing a schedule that has already begun. */
    val changeDate: LocalDate? = null,
    val instructions: String = "",
) : Serializable

enum class DraftError {
    Name, Times, Weekdays, EveryNDays, EveryHours, MaxDosesPerDay, MinHoursBetween, MaxPerDay, DoseAmount, DoseUnit,
    EndDate, ChangeDate,
}

/** Same limits as the backend, so a saved medication is never rejected there. */
fun MedicationDraft.errors(
    today: LocalDate = LocalDate.now(),
    versioning: Boolean = false,
    earliestChangeDate: LocalDate = today,
): Set<DraftError> = buildSet {
    if (name.isBlank()) add(DraftError.Name)
    if (kind in TimedKinds && times.isEmpty()) add(DraftError.Times)
    if (kind == RuleKind.Weekly && weekdays.isEmpty()) add(DraftError.Weekdays)
    if (kind == RuleKind.EveryNDays && everyNDays.toIntOrNull() !in 2..365) add(DraftError.EveryNDays)
    if (kind == RuleKind.Interval) {
        val hours = everyHours.toIntOrNull()
        if (hours !in 1..72) add(DraftError.EveryHours)
        // A daily limit only makes sense when the interval is a day at most and the doses fit within a day.
        if (maxDosesPerDay.isNotBlank() && hours != null && hours in 1..72) {
            val max = maxDosesPerDay.toIntOrNull()
            if (max == null || max !in 1..24 || hours > 24 || max > 24 / hours) add(DraftError.MaxDosesPerDay)
        }
    }
    if (kind == RuleKind.AsNeeded && minHoursBetween.isNotBlank() && minHoursBetween.toIntOrNull() !in 1..72) {
        add(DraftError.MinHoursBetween)
    }
    if (kind == RuleKind.AsNeeded && maxPerDay.isNotBlank() && maxPerDay.toIntOrNull() !in 1..24) add(DraftError.MaxPerDay)
    if (parseAmount(doseAmount) == null) add(DraftError.DoseAmount)
    if (doseUnit.isBlank()) add(DraftError.DoseUnit)
    if (endDate != null && endDate < startDate) add(DraftError.EndDate)
    if (versioning) {
        // The replacement begins on the first day that no recorded dose depends on.
        if (changeDate == null || changeDate < earliestChangeDate) add(DraftError.ChangeDate)
        if (changeDate != null && endDate != null && endDate < changeDate) add(DraftError.EndDate)
    }
}

val TimedKinds = setOf(RuleKind.Daily, RuleKind.Weekly, RuleKind.EveryNDays)

/** Call only when [errors] is empty. */
fun MedicationDraft.rule(): ScheduleRule = when (kind) {
    RuleKind.Daily -> ScheduleRule.Daily(times)
    RuleKind.Weekly -> ScheduleRule.Weekly(weekdays.sorted(), times)
    RuleKind.EveryNDays -> ScheduleRule.EveryNDays(everyNDays.toInt(), times)
    RuleKind.Interval -> {
        val max = maxDosesPerDay.toIntOrNull()
        ScheduleRule.Interval(everyHours.toInt(), firstDoseAt, shiftOnLateDose && max == null, max)
    }
    RuleKind.AsNeeded -> ScheduleRule.AsNeeded(minHoursBetween.toIntOrNull(), maxPerDay.toIntOrNull())
}

/** A dose in the form's interval preview; [dayOffset] is 1 for a dose after midnight of the first day. */
data class IntervalDose(val dayOffset: Int, val time: LocalTime)

/**
 * The clock times one day's interval plan would use, for the form's preview. With no daily limit the pattern
 * covers the 24 hours from [firstDoseAt], so a dose that falls into the night shows up.
 */
fun MedicationDraft.intervalPattern(): List<IntervalDose> {
    val hours = everyHours.toIntOrNull()?.takeIf { it in 1..72 } ?: return emptyList()
    val max = maxDosesPerDay.toIntOrNull()
    val count = if (maxDosesPerDay.isBlank()) {
        // More than a day between doses has no daily pattern; a "daily doses" preview would mislead.
        if (hours > 24) return emptyList()
        (24 + hours - 1) / hours
    } else {
        if (max == null || max !in 1..24 || hours > 24 || max > 24 / hours) return emptyList()
        max
    }
    val firstMinutes = firstDoseAt.hour * 60 + firstDoseAt.minute
    return (0 until count).map { i ->
        val total = firstMinutes + i * hours * 60
        IntervalDose(total / (24 * 60), LocalTime.of(total / 60 % 24, total % 60))
    }
}

/** Whether the rule or the dose differs from [schedule]; these changes start a new schedule version. */
fun MedicationDraft.planChanged(schedule: Schedule): Boolean =
    errors().isEmpty() &&
        (rule() != schedule.rule || parseAmount(doseAmount) != schedule.doseAmount || doseUnit.trim() != schedule.doseUnit)

/**
 * The rows to save. [medication] and [schedule] are the saved rows when editing and null when adding; their
 * fields that the screen does not show (notes, archive date...) are kept as they are.
 *
 * When the rule or the dose changes on a schedule that has already begun, the old row ends the day before
 * [MedicationDraft.changeDate] and a new row starts on it, so past doses keep the plan they were taken under.
 * Moving the start of a version also moves [previous]'s end, so the two plans stay in order.
 */
fun MedicationDraft.toRows(
    profileId: String,
    medication: Medication?,
    schedule: Schedule?,
    now: Instant,
    previous: Schedule? = null,
): Pair<Medication, List<Schedule>> {
    val rule = rule()
    val amount = parseAmount(doseAmount)!!
    val unit = doseUnit.trim()
    val instructions = instructions.trim().ifEmpty { null }
    val m = medication ?: Medication(id = newId(), profileId = profileId, name = name, form = form, createdAt = now, updatedAt = now)
    val saved = m.copy(name = name.trim(), strength = strength.trim().ifEmpty { null }, form = form, updatedAt = now)

    if (schedule == null) {
        val s = Schedule(
            id = newId(), medicationId = m.id, startDate = startDate, endDate = endDate,
            doseAmount = amount, doseUnit = unit, instructions = instructions, rule = rule,
            createdAt = now, updatedAt = now,
        )
        return saved to listOf(s)
    }

    val planChanged = schedule.rule != rule || schedule.doseAmount != amount || schedule.doseUnit != unit
    val startMoved = schedule.startDate != startDate
    val changed = planChanged || schedule.endDate != endDate || schedule.instructions != instructions || startMoved
    if (!changed) return saved to listOf(schedule)

    if (planChanged && changeDate != null && changeDate > schedule.startDate) {
        // A start move made before the rule change still applies to the days the old plan keeps.
        val oldStart = if (startMoved && startDate < changeDate) startDate else schedule.startDate
        val previousEnd = if (oldStart != schedule.startDate && previous != null) {
            previous.copy(endDate = oldStart.minusDays(1), updatedAt = now)
        } else {
            null
        }
        val ended = schedule.copy(
            startDate = oldStart,
            endDate = schedule.endDate?.let { minOf(it, changeDate.minusDays(1)) } ?: changeDate.minusDays(1),
            updatedAt = now,
        )
        val started = Schedule(
            id = newId(), medicationId = m.id, startDate = changeDate, endDate = endDate,
            doseAmount = amount, doseUnit = unit, instructions = instructions, rule = rule,
            createdAt = now, updatedAt = now,
        )
        return saved to listOfNotNull(previousEnd, ended, started)
    }

    val updated = schedule.copy(
        startDate = if (startMoved) startDate else schedule.startDate,
        endDate = endDate,
        doseAmount = amount,
        doseUnit = unit,
        instructions = instructions,
        rule = rule,
        updatedAt = now,
    )
    val previousEnd = if (startMoved && previous != null) {
        previous.copy(endDate = startDate.minusDays(1), updatedAt = now)
    } else {
        null
    }
    return saved to listOfNotNull(previousEnd, updated)
}

/** Loads the saved schedule into the form. A change to a started schedule begins today, or tomorrow if [recordedToday] has an answer. */
fun draftOf(
    medication: Medication,
    schedule: Schedule,
    today: LocalDate = LocalDate.now(),
    recordedToday: List<LocalTime> = emptyList(),
): MedicationDraft {
    val draft = MedicationDraft(
        name = medication.name,
        strength = medication.strength.orEmpty(),
        form = medication.form,
        doseAmount = formatAmount(schedule.doseAmount),
        doseUnit = schedule.doseUnit,
        startDate = schedule.startDate,
        endDate = schedule.endDate,
        changeDate = if (schedule.startDate <= today) {
            if (recordedToday.isEmpty()) today else today.plusDays(1)
        } else {
            null
        },
        instructions = schedule.instructions.orEmpty(),
    )
    return when (val rule = schedule.rule) {
        is ScheduleRule.Daily -> draft.copy(kind = RuleKind.Daily, times = rule.times.sorted())
        is ScheduleRule.Weekly -> draft.copy(kind = RuleKind.Weekly, weekdays = rule.weekdays.toSet(), times = rule.times.sorted())
        is ScheduleRule.EveryNDays -> draft.copy(kind = RuleKind.EveryNDays, everyNDays = rule.n.toString(), times = rule.times.sorted())
        is ScheduleRule.Interval -> draft.copy(
            kind = RuleKind.Interval,
            everyHours = rule.everyHours.toString(),
            firstDoseAt = rule.firstDoseAt,
            shiftOnLateDose = rule.shiftOnLateDose,
            maxDosesPerDay = rule.maxDosesPerDay?.toString().orEmpty(),
        )
        is ScheduleRule.AsNeeded -> draft.copy(
            kind = RuleKind.AsNeeded,
            minHoursBetween = rule.minHoursBetween?.toString().orEmpty(),
            maxPerDay = rule.maxPerDay?.toString().orEmpty(),
        )
    }
}

/** "0,5" and "0.5" are both accepted; Turkish keyboards type a comma. */
fun parseAmount(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.01..1000.0 }

/** 1.0 → "1", 0.5 → "0,5". */
fun formatAmount(value: Double): String = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString().replace('.', ',')
