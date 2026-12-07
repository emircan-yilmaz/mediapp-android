package app.mediapp.calendar

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.mediapp.R
import app.mediapp.data.newId
import app.mediapp.doses.DayMark
import app.mediapp.doses.DoseEventDao
import app.mediapp.doses.DoseStatus
import app.mediapp.doses.ExtraDose
import app.mediapp.doses.PlannedDose
import app.mediapp.doses.dayMark
import app.mediapp.doses.extraDoses
import app.mediapp.doses.plannedDoses
import app.mediapp.medications.Medication
import app.mediapp.medications.MedicationDao
import app.mediapp.medications.MedicationForm
import app.mediapp.medications.Schedule
import app.mediapp.medications.display
import app.mediapp.medications.formatAmount
import app.mediapp.reminders.Dose
import app.mediapp.reminders.key
import app.mediapp.scheduling.AsNeededStatus
import app.mediapp.scheduling.ScheduleRule
import app.mediapp.ui.DoseRow
import app.mediapp.ui.theme.DoseTaken
import app.mediapp.ui.theme.DoseTakenDark
import app.mediapp.ui.theme.DoseUnmarked
import app.mediapp.ui.theme.DoseUnmarkedDark
import app.mediapp.ui.theme.MediAppTheme
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The calendar tab: a month at a glance, the chosen day's planned and off-plan doses, and the medications taken when
 * needed. Its data comes from the same tables the alarm uses.
 */
@Composable
fun CalendarScreen(profileId: String, medications: MedicationDao, events: DoseEventDao, snackbar: SnackbarHostState) {
    // remember: without it every redraw would start a new database query.
    val medicationList by remember(medications) { medications.medications() }.collectAsState(initial = null)
    val schedules by remember(medications) { medications.schedules() }.collectAsState(initial = null)
    val doseEvents by remember(events) { events.all() }.collectAsState(initial = null)
    // Past and upcoming change with the clock, not only with the tables; a minute is enough for both.
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = Instant.now()
        }
    }
    // All three are null until their first query runs: waiting for them avoids showing the doses as unmarked first.
    val loadedMedications = medicationList ?: return
    val loadedSchedules = schedules ?: return
    val loadedEvents = doseEvents ?: return

    val zone = ZoneId.systemDefault()
    val today = now.atZone(zone).toLocalDate()
    var monthText by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    var selectedText by rememberSaveable { mutableStateOf(today.toString()) }
    val month = YearMonth.parse(monthText)
    val selected = LocalDate.parse(selectedText)

    // The grid shows whole weeks around the month, so it always starts on a Monday.
    val gridStart = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val gridEnd = gridStart.plusDays(41)
    val dosesByDay = plannedDoses(gridStart, gridEnd, loadedMedications, loadedSchedules, loadedEvents, now, zone)
        .groupBy { it.dose.at.toLocalDate() }
    val extrasByDay = extraDoses(gridStart, gridEnd, loadedMedications, loadedEvents, zone)
        .groupBy { it.event.occurredAt.atZone(zone).toLocalDate() }
    val asNeeded = asNeededMedications(today, loadedMedications, loadedSchedules, loadedEvents, now)

    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    var saving by remember { mutableStateOf<String?>(null) }
    var early by remember { mutableStateOf<AsNeededMedication?>(null) }

    fun take(item: AsNeededMedication) {
        scope.launch {
            saving = item.schedule.id
            val at = Instant.now()
            now = at
            events.insert(listOf(asNeededDose(newId(), profileId, item.medication.id, item.schedule.id, at)))
            saving = null
            snackbar.showSnackbar(resources.getString(R.string.as_needed_saved, item.medication.name))
        }
    }

    CalendarList(
        month = month,
        selected = selected,
        today = today,
        dosesByDay = dosesByDay,
        extrasByDay = extrasByDay,
        asNeeded = asNeeded,
        zone = zone,
        saving = saving,
        onMonth = { delta ->
            val next = month.plusMonths(delta)
            monthText = next.toString()
            selectedText = (if (YearMonth.from(today) == next) today else next.atDay(1)).toString()
        },
        onSelect = { date ->
            selectedText = date.toString()
            monthText = YearMonth.from(date).toString()
        },
        onTake = { item -> if (item.status.nextAllowedAt != null) early = item else take(item) },
    )

    early?.let { item ->
        val next = moment(item.status.nextAllowedAt!!, today, zone)
        AlertDialog(
            onDismissRequest = { early = null },
            title = { Text(stringResource(R.string.as_needed_early_title)) },
            text = { Text(stringResource(R.string.as_needed_early_text, item.medication.name, next)) },
            confirmButton = {
                TextButton(onClick = { early = null; take(item) }) {
                    Text(stringResource(R.string.as_needed_take_anyway))
                }
            },
            dismissButton = {
                TextButton(onClick = { early = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun CalendarList(
    month: YearMonth,
    selected: LocalDate,
    today: LocalDate,
    dosesByDay: Map<LocalDate, List<PlannedDose>>,
    extrasByDay: Map<LocalDate, List<ExtraDose>>,
    asNeeded: List<AsNeededMedication>,
    zone: ZoneId,
    saving: String?,
    onMonth: (Long) -> Unit,
    onSelect: (LocalDate) -> Unit,
    onTake: (AsNeededMedication) -> Unit,
) {
    val doses = dosesByDay[selected].orEmpty()
    val extras = extrasByDay[selected].orEmpty()
    val gridStart = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { MonthHeader(month, onMonth) }
        item { WeekdayHeader() }
        items(6) { row ->
            Row(Modifier.fillMaxWidth()) {
                for (column in 0 until 7) {
                    val date = gridStart.plusDays((row * 7 + column).toLong())
                    DayCell(
                        date = date,
                        inMonth = YearMonth.from(date) == month,
                        isToday = date == today,
                        isSelected = date == selected,
                        mark = dayMark(dosesByDay[date].orEmpty()),
                        hasExtra = extrasByDay[date].orEmpty().isNotEmpty(),
                        onClick = { onSelect(date) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        item { DayHeader(selected, doses, today) }
        if (doses.isEmpty() && extras.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.calendar_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(doses, key = { it.dose.key }) { DoseRow(it, zone) }
        if (extras.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.calendar_extra_doses)) }
            items(extras, key = { it.event.id }) { ExtraDoseRow(it, zone) }
        }
        if (selected == today && asNeeded.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.as_needed_title)) }
            items(asNeeded, key = { it.schedule.id }) {
                AsNeededCard(it, today, zone, saving == it.schedule.id) { onTake(it) }
            }
        }
    }
}

@Composable
private fun MonthHeader(month: YearMonth, onMonth: (Long) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(month.display(), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        IconButton(onClick = { onMonth(-1) }) {
            Icon(painterResource(R.drawable.ic_arrow_left_bold), contentDescription = stringResource(R.string.calendar_previous_month))
        }
        IconButton(onClick = { onMonth(1) }) {
            Icon(
                painterResource(R.drawable.ic_arrow_left_bold),
                contentDescription = stringResource(R.string.calendar_next_month),
                modifier = Modifier.rotate(180f),
            )
        }
    }
}

@Composable
private fun WeekdayHeader() {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        DayOfWeek.entries.forEach {
            Text(
                it.display(short = true),
                Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    inMonth: Boolean,
    isToday: Boolean,
    isSelected: Boolean,
    mark: DayMark,
    hasExtra: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    // TalkBack reads the whole date and the day's state, not only the number: "7 Ara 2026, bugün, İşaretlenmedi".
    val markLabel = when (mark) {
        DayMark.Taken -> R.string.today_dose_taken
        DayMark.Unmarked -> R.string.today_dose_unmarked
        DayMark.Skipped -> R.string.today_dose_skipped
        DayMark.Upcoming -> R.string.today_dose_upcoming
        DayMark.None -> null
    }
    val description = listOfNotNull(
        date.display(),
        stringResource(R.string.calendar_today).takeIf { isToday },
        markLabel?.let { stringResource(it) },
        stringResource(R.string.calendar_extra_dose_mark).takeIf { hasExtra },
    ).joinToString(", ")
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp).semantics {
            contentDescription = description
            selected = isSelected
        },
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        border = if (isToday && !isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(
            // The description above already says the number; without this TalkBack would read it twice.
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 4.dp).clearAndSetSemantics {},
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                date.dayOfMonth.toString(),
                style = MaterialTheme.typography.bodyLarge,
                color = when {
                    isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
                    !inMonth -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    isToday -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurface
                },
                fontWeight = if (isToday) FontWeight.SemiBold else null,
            )
            // The space is kept even without a mark so the day numbers line up.
            Box(Modifier.height(18.dp), contentAlignment = Alignment.Center) {
                val color = when (mark) {
                    DayMark.Taken -> if (dark) DoseTakenDark else DoseTaken
                    DayMark.Unmarked -> if (dark) DoseUnmarkedDark else DoseUnmarked
                    DayMark.Skipped, DayMark.Upcoming -> MaterialTheme.colorScheme.onSurfaceVariant
                    DayMark.None -> MaterialTheme.colorScheme.primary
                }
                when {
                    mark != DayMark.None -> Icon(
                        painterResource(markIcon(mark)),
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(16.dp),
                    )
                    // A day with only doses taken outside the plan still gets a mark.
                    hasExtra -> Icon(
                        painterResource(R.drawable.ic_pill_fill),
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@DrawableRes
private fun markIcon(mark: DayMark) = when (mark) {
    DayMark.Taken -> R.drawable.ic_check_circle_fill
    DayMark.Unmarked -> R.drawable.ic_question_fill
    DayMark.Skipped -> R.drawable.ic_minus_circle_fill
    DayMark.Upcoming -> R.drawable.ic_clock_fill
    DayMark.None -> R.drawable.ic_pill_fill
}

@Composable
private fun DayHeader(date: LocalDate, doses: List<PlannedDose>, today: LocalDate) {
    Column(Modifier.padding(top = 12.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("${date.display()}, ${date.dayOfWeek.display()}", style = MaterialTheme.typography.titleMedium)
        if (doses.isNotEmpty()) {
            Text(
                if (date > today) {
                    stringResource(R.string.calendar_planned, doses.size)
                } else {
                    stringResource(R.string.today_progress, doses.count { it.status == DoseStatus.Taken }, doses.size)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
}

@Composable
private fun ExtraDoseRow(extra: ExtraDose, zone: ZoneId) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val color = if (dark) DoseTakenDark else DoseTaken
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().heightIn(min = 80.dp).padding(16.dp)) {
            Text(
                extra.event.occurredAt.atZone(zone).toLocalTime().truncatedTo(ChronoUnit.MINUTES).toString(),
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    listOfNotNull(extra.medication.name, extra.medication.strength).joinToString(" "),
                    style = MaterialTheme.typography.titleMedium,
                )
                Row(
                    Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_check_circle_fill), contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
                    Text(stringResource(R.string.calendar_extra_dose_taken), style = MaterialTheme.typography.labelLarge, color = color)
                }
            }
        }
    }
}

@Composable
private fun AsNeededCard(item: AsNeededMedication, today: LocalDate, zone: ZoneId, saving: Boolean, onTake: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    listOfNotNull(item.medication.name, item.medication.strength).joinToString(" "),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(asNeededStatus(item, today, zone), style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${formatAmount(item.schedule.doseAmount)} ${item.schedule.doseUnit} · ${lastDose(item, today, zone)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Button(onClick = onTake, enabled = !saving, modifier = Modifier.heightIn(min = 52.dp)) {
                Text(stringResource(R.string.taken))
            }
        }
    }
}

@Composable
private fun asNeededStatus(item: AsNeededMedication, today: LocalDate, zone: ZoneId): String {
    val count = item.status.takenInLast24Hours
    val max = item.rule.maxPerDay
    val next = item.status.nextAllowedAt?.let { moment(it, today, zone) }
    return when {
        item.rule.minHoursBetween == null && max == null -> stringResource(R.string.as_needed_count, count)
        next != null && max != null -> stringResource(R.string.as_needed_earliest_count, next, count, max)
        next != null -> stringResource(R.string.as_needed_earliest, next)
        max != null -> stringResource(R.string.as_needed_now_count, count, max)
        else -> stringResource(R.string.as_needed_now)
    }
}

@Composable
private fun lastDose(item: AsNeededMedication, today: LocalDate, zone: ZoneId): String {
    val last = item.status.lastTakenAt ?: return stringResource(R.string.as_needed_never)
    return stringResource(R.string.as_needed_last, moment(last, today, zone))
}

/** "19:20" today, or "3 Ara 09:00" on another day, so a time never points at the wrong day. */
private fun moment(instant: Instant, today: LocalDate, zone: ZoneId): String {
    val local = instant.atZone(zone)
    val time = local.toLocalTime().truncatedTo(ChronoUnit.MINUTES).toString()
    return if (local.toLocalDate() == today) time else "${local.toLocalDate().display()} $time"
}

@Preview(name = "Açık")
@Preview(name = "Koyu", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CalendarListPreview() {
    val now = Instant.now()
    val zone = ZoneId.systemDefault()
    val date = LocalDate.of(2026, 12, 3)
    fun medication(name: String, strength: String?) =
        Medication(id = name, profileId = "p", name = name, strength = strength, form = MedicationForm.Tablet, createdAt = now, updatedAt = now)
    fun planned(medication: Medication, time: LocalTime, status: DoseStatus): PlannedDose {
        val schedule = Schedule(
            id = medication.id + time, medicationId = medication.id, startDate = date, doseAmount = 1.0, doseUnit = "tablet",
            rule = ScheduleRule.Daily(listOf(time)), createdAt = now, updatedAt = now,
        )
        return PlannedDose(medication, Dose(schedule, date.atTime(time).atZone(zone)), status, now.takeIf { status == DoseStatus.Taken })
    }
    val beloc = medication("Beloc", "50 mg")
    val parol = medication("Parol", "500 mg")
    val asNeededSchedule = Schedule(
        id = "as-needed", medicationId = parol.id, startDate = date, doseAmount = 1.0, doseUnit = "tablet",
        rule = ScheduleRule.AsNeeded(6, 4), createdAt = now, updatedAt = now,
    )
    MediAppTheme {
        Surface {
            CalendarList(
                month = YearMonth.of(2026, 12),
                selected = date,
                today = date,
                dosesByDay = mapOf(
                    date to listOf(
                        planned(beloc, LocalTime.of(8, 0), DoseStatus.Taken),
                        planned(beloc, LocalTime.of(20, 0), DoseStatus.Upcoming),
                    ),
                ),
                extrasByDay = mapOf(date to listOf(ExtraDose(parol, asNeededDose("e", "p", parol.id, asNeededSchedule.id, now)))),
                asNeeded = listOf(
                    AsNeededMedication(
                        parol,
                        asNeededSchedule,
                        asNeededSchedule.rule as ScheduleRule.AsNeeded,
                        AsNeededStatus(lastTakenAt = now.minusSeconds(3600), nextAllowedAt = now.plusSeconds(5 * 3600), takenInLast24Hours = 2, canTakeNow = false),
                    ),
                ),
                zone = zone,
                saving = null,
                onMonth = { _ -> },
                onSelect = { _ -> },
                onTake = { _ -> },
            )
        }
    }
}
