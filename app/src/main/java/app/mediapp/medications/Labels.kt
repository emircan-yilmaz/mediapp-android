package app.mediapp.medications

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.mediapp.R
import app.mediapp.scheduling.ScheduleRule
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

// The app's text is Turkish only, so dates and day names are too, whatever the phone's language is.
private val Turkish = Locale.forLanguageTag("tr")
private val DateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Turkish)

/** "1 Ara 2026". */
fun LocalDate.display(): String = format(DateFormat)

/** "9 Aralık". */
fun LocalDate.dayMonth(): String = format(DateTimeFormatter.ofPattern("d MMMM", Turkish))

/** "Aralık 2026". */
fun YearMonth.display(): String = format(DateTimeFormatter.ofPattern("MMMM yyyy", Turkish))

/** "Pazartesi", or "Pzt" when [short]. */
fun DayOfWeek.display(short: Boolean = false): String = getDisplayName(if (short) TextStyle.SHORT else TextStyle.FULL, Turkish)

/** "08:00". A dose moved by one taken late keeps the seconds it was taken at, which are not shown. */
fun LocalTime.display(): String = truncatedTo(ChronoUnit.MINUTES).toString()

private fun List<LocalTime>.display() = joinToString(", ") { it.display() }

/** "Yarın 10:30", the weekday within the week ("Cuma 10:30"), later the date ("16 Aralık 10:30"). */
fun dayAndTime(at: ZonedDateTime, today: LocalDate, tomorrow: String): String {
    val day = at.toLocalDate()
    val name = when (ChronoUnit.DAYS.between(today, day)) {
        1L -> tomorrow
        in 2L..6L -> day.dayOfWeek.display()
        else -> if (day.year == today.year) day.dayMonth() else "${day.dayMonth()} ${day.year}"
    }
    return "$name ${at.toLocalTime().display()}"
}

/** "1 tablet · tok karnına". */
val Schedule.doseDetails get() = listOfNotNull("${formatAmount(doseAmount)} $doseUnit", instructions).joinToString(" · ")

/** "1 tablet · Her gün · 08:00, 20:00". */
@Composable
fun Schedule.summary(): String {
    val plan = when (val rule = rule) {
        is ScheduleRule.Daily -> stringResource(R.string.summary_daily, rule.times.display())
        is ScheduleRule.Weekly -> rule.weekdays.sorted().joinToString(", ") { it.display(short = true) } + " · " + rule.times.display()
        is ScheduleRule.EveryNDays -> stringResource(R.string.summary_every_n_days, rule.n, rule.times.display())
        is ScheduleRule.Interval -> rule.maxDosesPerDay?.let {
            stringResource(R.string.summary_interval_daily, rule.everyHours, it, rule.firstDoseAt.toString())
        } ?: stringResource(R.string.summary_interval, rule.everyHours, rule.firstDoseAt.toString())
        is ScheduleRule.AsNeeded -> listOfNotNull(
            stringResource(R.string.kind_as_needed),
            rule.minHoursBetween?.let { stringResource(R.string.summary_min_hours, it) },
            rule.maxPerDay?.let { stringResource(R.string.summary_max_per_day, it) },
        ).joinToString(" · ")
    }
    return "${formatAmount(doseAmount)} $doseUnit · $plan"
}

fun MedicationForm.label() = when (this) {
    MedicationForm.Tablet -> R.string.form_tablet
    MedicationForm.Capsule -> R.string.form_capsule
    MedicationForm.Syrup -> R.string.form_syrup
    MedicationForm.Drops -> R.string.form_drops
    MedicationForm.Spray -> R.string.form_spray
    MedicationForm.Inhaler -> R.string.form_inhaler
    MedicationForm.Injection -> R.string.form_injection
    MedicationForm.Cream -> R.string.form_cream
    MedicationForm.Patch -> R.string.form_patch
    MedicationForm.Suppository -> R.string.form_suppository
    MedicationForm.Other -> R.string.form_other
}

/** The list's icon for the form. Tablet and capsule are both swallowed, but their shapes differ. */
fun MedicationForm.icon() = when (this) {
    MedicationForm.Tablet -> R.drawable.ic_tablet_fill
    MedicationForm.Capsule -> R.drawable.ic_pill_fill
    MedicationForm.Syrup -> R.drawable.ic_syrup_fill
    MedicationForm.Drops -> R.drawable.ic_drop_fill
    MedicationForm.Spray -> R.drawable.ic_spray_fill
    MedicationForm.Inhaler -> R.drawable.ic_inhaler_fill
    MedicationForm.Injection -> R.drawable.ic_syringe_fill
    MedicationForm.Cream -> R.drawable.ic_cream_fill
    MedicationForm.Patch -> R.drawable.ic_bandaid_fill
    MedicationForm.Suppository -> R.drawable.ic_suppository_fill
    MedicationForm.Other -> R.drawable.ic_question_fill
}

fun MedicationForm.defaultUnit() = when (this) {
    MedicationForm.Tablet -> R.string.unit_tablet
    MedicationForm.Capsule -> R.string.unit_capsule
    MedicationForm.Syrup -> R.string.unit_syrup
    MedicationForm.Drops -> R.string.unit_drops
    MedicationForm.Spray -> R.string.unit_spray
    MedicationForm.Inhaler -> R.string.unit_inhaler
    MedicationForm.Injection -> R.string.unit_injection
    MedicationForm.Cream -> R.string.unit_cream
    MedicationForm.Patch -> R.string.unit_patch
    MedicationForm.Suppository -> R.string.unit_suppository
    MedicationForm.Other -> R.string.unit_other
}

fun RuleKind.label() = when (this) {
    RuleKind.Daily -> R.string.kind_daily
    RuleKind.Weekly -> R.string.kind_weekly
    RuleKind.EveryNDays -> R.string.kind_every_n_days
    RuleKind.Interval -> R.string.kind_interval
    RuleKind.AsNeeded -> R.string.kind_as_needed
}
