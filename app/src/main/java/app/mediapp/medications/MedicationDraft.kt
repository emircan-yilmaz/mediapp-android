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
    val shiftOnLateDose: Boolean = true,
    val minHoursBetween: String = "",
    val maxPerDay: String = "",
    val doseAmount: String = "1",
    val doseUnit: String,
    val startDate: LocalDate,
    val endDate: LocalDate? = null,
    val instructions: String = "",
) : Serializable

enum class DraftError { Name, Times, Weekdays, EveryNDays, EveryHours, MinHoursBetween, MaxPerDay, DoseAmount, DoseUnit, EndDate }

/** Same limits as the backend, so a saved medication is never rejected there. */
fun MedicationDraft.errors(): Set<DraftError> = buildSet {
    if (name.isBlank()) add(DraftError.Name)
    if (kind in TimedKinds && times.isEmpty()) add(DraftError.Times)
    if (kind == RuleKind.Weekly && weekdays.isEmpty()) add(DraftError.Weekdays)
    if (kind == RuleKind.EveryNDays && everyNDays.toIntOrNull() !in 2..365) add(DraftError.EveryNDays)
    if (kind == RuleKind.Interval && everyHours.toIntOrNull() !in 1..72) add(DraftError.EveryHours)
    if (kind == RuleKind.AsNeeded && minHoursBetween.isNotBlank() && minHoursBetween.toIntOrNull() !in 1..72) {
        add(DraftError.MinHoursBetween)
    }
    if (kind == RuleKind.AsNeeded && maxPerDay.isNotBlank() && maxPerDay.toIntOrNull() !in 1..24) add(DraftError.MaxPerDay)
    if (parseAmount(doseAmount) == null) add(DraftError.DoseAmount)
    if (doseUnit.isBlank()) add(DraftError.DoseUnit)
    if (endDate != null && endDate < startDate) add(DraftError.EndDate)
}

val TimedKinds = setOf(RuleKind.Daily, RuleKind.Weekly, RuleKind.EveryNDays)

/** Call only when [errors] is empty. */
fun MedicationDraft.rule(): ScheduleRule = when (kind) {
    RuleKind.Daily -> ScheduleRule.Daily(times)
    RuleKind.Weekly -> ScheduleRule.Weekly(weekdays.sorted(), times)
    RuleKind.EveryNDays -> ScheduleRule.EveryNDays(everyNDays.toInt(), times)
    RuleKind.Interval -> ScheduleRule.Interval(everyHours.toInt(), firstDoseAt, shiftOnLateDose)
    RuleKind.AsNeeded -> ScheduleRule.AsNeeded(minHoursBetween.toIntOrNull(), maxPerDay.toIntOrNull())
}

/**
 * The rows to save. [medication] and [schedule] are the saved rows when editing and null when adding; their
 * fields that the screen does not show (notes, archive date...) are kept as they are.
 *
 * shortcut: the schedule is changed in place. Once doses are recorded, a change should end this schedule and
 * start a new one from that day, so past doses keep the plan they were taken under.
 */
fun MedicationDraft.toRows(profileId: String, medication: Medication?, schedule: Schedule?, now: Instant): Pair<Medication, Schedule> {
    val rule = rule()
    val amount = parseAmount(doseAmount)!!
    val m = medication ?: Medication(id = newId(), profileId = profileId, name = name, form = form, createdAt = now, updatedAt = now)
    val s = schedule ?: Schedule(
        id = newId(), medicationId = m.id, startDate = startDate, doseAmount = amount, doseUnit = doseUnit, rule = rule,
        createdAt = now, updatedAt = now,
    )
    return m.copy(name = name.trim(), strength = strength.trim().ifEmpty { null }, form = form, updatedAt = now) to s.copy(
        startDate = startDate,
        endDate = endDate,
        doseAmount = amount,
        doseUnit = doseUnit.trim(),
        instructions = instructions.trim().ifEmpty { null },
        rule = rule,
        updatedAt = now,
    )
}

fun draftOf(medication: Medication, schedule: Schedule): MedicationDraft {
    val draft = MedicationDraft(
        name = medication.name,
        strength = medication.strength.orEmpty(),
        form = medication.form,
        doseAmount = formatAmount(schedule.doseAmount),
        doseUnit = schedule.doseUnit,
        startDate = schedule.startDate,
        endDate = schedule.endDate,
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
