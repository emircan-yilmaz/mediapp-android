package app.mediapp.calendar

import android.database.SQLException
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import app.mediapp.appointments.Appointment
import app.mediapp.appointments.AppointmentCard
import app.mediapp.appointments.AppointmentDao
import app.mediapp.appointments.active
import app.mediapp.appointments.archive
import app.mediapp.appointments.dayIn
import app.mediapp.appointments.delete
import app.mediapp.data.newId
import app.mediapp.doses.AsNeededMedication
import app.mediapp.doses.DayMark
import app.mediapp.doses.DoseEventDao
import app.mediapp.doses.DoseStatus
import app.mediapp.doses.ExtraDose
import app.mediapp.doses.PlannedDose
import app.mediapp.doses.asNeededDose
import app.mediapp.doses.asNeededMedications
import app.mediapp.doses.dayMark
import app.mediapp.doses.extraDoses
import app.mediapp.doses.plannedDoses
import app.mediapp.medications.Medication
import app.mediapp.medications.MedicationDao
import app.mediapp.medications.MedicationForm
import app.mediapp.medications.Schedule
import app.mediapp.medications.display
import app.mediapp.reminders.Dose
import app.mediapp.reminders.ReminderPermissionCard
import app.mediapp.reminders.key
import app.mediapp.scheduling.AsNeededStatus
import app.mediapp.scheduling.ScheduleRule
import app.mediapp.ui.AsNeededCard
import app.mediapp.ui.DoseRow
import app.mediapp.ui.FailedDialog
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
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun CalendarScreen(
    profileId: String,
    medications: MedicationDao,
    events: DoseEventDao,
    appointments: AppointmentDao,
    snackbar: SnackbarHostState,
    selectedDay: LocalDate?,
    onSelect: (LocalDate) -> Unit,
    onOpenAppointment: (String) -> Unit,
) {
    // Without remember, every recomposition would start a new query.
    val medicationList by remember(medications) { medications.medications() }.collectAsState(initial = null)
    val schedules by remember(medications) { medications.schedules() }.collectAsState(initial = null)
    val doseEvents by remember(events) { events.all() }.collectAsState(initial = null)
    val appointmentList by remember(appointments) { appointments.all() }.collectAsState(initial = null)
    // Statuses also change with the clock; 30 s is close enough.
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = Instant.now()
        }
    }
    // Wait for all of them, or doses would briefly show as unmarked.
    val loadedMedications = medicationList ?: return
    val loadedSchedules = schedules ?: return
    val loadedEvents = doseEvents ?: return
    val loadedAppointments = appointmentList ?: return

    val zone = ZoneId.systemDefault()
    val today = now.atZone(zone).toLocalDate()
    var monthText by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val month = YearMonth.parse(monthText)
    val selected = selectedDay ?: today

    // Whole weeks, starting on Monday.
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
    var failed by remember { mutableStateOf(false) }

    fun take(item: AsNeededMedication) {
        scope.launch {
            saving = item.schedule.id
            val at = Instant.now()
            now = at
            try {
                events.insert(listOf(asNeededDose(newId(), profileId, item.medication.id, item.schedule.id, at)))
            } catch (_: SQLException) {
                failed = true
                return@launch
            } finally {
                saving = null
            }
            snackbar.showSnackbar(resources.getString(R.string.as_needed_saved, item.medication.name))
        }
    }

    // Ask for reminder permissions only once there's one to come.
    val reminderKinds = loadedAppointments.active().filter { it.startsAt > now }.flatMap { it.reminders }.map { it.kind }.toSet()
    if (reminderKinds.isNotEmpty()) ReminderPermissionCard(Modifier.padding(top = 16.dp), reminderKinds)
    CalendarList(
        month = month,
        selected = selected,
        today = today,
        dosesByDay = dosesByDay,
        extrasByDay = extrasByDay,
        appointmentsByDay = loadedAppointments.active().groupBy { it.dayIn(zone) },
        asNeeded = asNeeded,
        zone = zone,
        saving = saving,
        onMonth = { delta ->
            val next = month.plusMonths(delta)
            monthText = next.toString()
            onSelect(if (YearMonth.from(today) == next) today else next.atDay(1))
        },
        onSelect = { date ->
            onSelect(date)
            monthText = YearMonth.from(date).toString()
        },
        onTake = { take(it) },
        onOpenAppointment = onOpenAppointment,
        onArchiveChange = { appointment, archived, later ->
            scope.launch {
                try {
                    appointments.archive(appointment, archived, later)
                } catch (_: SQLException) {
                    failed = true
                }
            }
        },
        onDelete = { appointment, later ->
            scope.launch {
                try {
                    if (later && appointment.seriesId != null) {
                        appointments.deleteSeriesFrom(appointment.seriesId, appointment.startsAt, Instant.now())
                    } else {
                        appointments.delete(appointment)
                    }
                } catch (_: SQLException) {
                    failed = true
                }
            }
        },
    )
    if (failed) FailedDialog { failed = false }
}

@Composable
private fun CalendarList(
    month: YearMonth,
    selected: LocalDate,
    today: LocalDate,
    dosesByDay: Map<LocalDate, List<PlannedDose>>,
    extrasByDay: Map<LocalDate, List<ExtraDose>>,
    appointmentsByDay: Map<LocalDate, List<Appointment>>,
    asNeeded: List<AsNeededMedication>,
    zone: ZoneId,
    saving: String?,
    onMonth: (Long) -> Unit,
    onSelect: (LocalDate) -> Unit,
    onTake: (AsNeededMedication) -> Unit,
    onOpenAppointment: (String) -> Unit,
    onArchiveChange: (Appointment, Boolean, Boolean) -> Unit,
    onDelete: (Appointment, Boolean) -> Unit,
) {
    val doses = dosesByDay[selected].orEmpty()
    val extras = extrasByDay[selected].orEmpty()
    val gridStart = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    LazyColumn(
        Modifier.fillMaxSize(),
        // Keeps the last row clear of the add button.
        contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp),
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
                        hasAppointment = date in appointmentsByDay,
                        onClick = { onSelect(date) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        item { DayHeader(selected, doses, today) }
        // Above the doses, so a marked day shows it without scrolling.
        items(appointmentsByDay[selected].orEmpty(), key = { it.id }) { appointment ->
            AppointmentCard(
                appointment,
                appointment.startsAt.atZone(zone).toLocalTime().display(),
                onClick = { onOpenAppointment(appointment.id) },
                canArchive = appointment.dayIn(zone) >= today,
                onArchiveChange = { archived, later -> onArchiveChange(appointment, archived, later) },
                onDelete = { later -> onDelete(appointment, later) },
            )
        }
        if (doses.isEmpty() && extras.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.calendar_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(doses, key = { it.dose.key }) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) { DoseRow(it, zone) }
        }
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
    // Day cells read their full date, so TalkBack skips these.
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp).clearAndSetSemantics {}) {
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
    hasAppointment: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    // TalkBack: "7 Ara 2026, bugün, İşaretlenmedi" rather than just the number.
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
        stringResource(R.string.calendar_appointment_mark).takeIf { hasAppointment },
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
            // Already in the description; TalkBack would read it twice.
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
            // Space kept even without a mark so the numbers line up.
            Row(Modifier.height(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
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
                    // Off-plan doses alone still get a mark.
                    hasExtra -> Icon(
                        painterResource(R.drawable.ic_pill_fill),
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(16.dp),
                    )
                }
                if (hasAppointment) {
                    Icon(
                        painterResource(R.drawable.ic_calendar_fill),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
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
                extra.event.occurredAt.atZone(zone).toLocalTime().display(),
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
                appointmentsByDay = mapOf(
                    date to listOf(
                        Appointment(
                            id = "a", profileId = "p", title = "Göz kontrolü", location = "Şehir Hastanesi",
                            startsAt = date.atTime(14, 30).atZone(zone).toInstant(), createdAt = now, updatedAt = now,
                        ),
                    ),
                ),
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
                onOpenAppointment = { _ -> },
                onArchiveChange = { _, _, _ -> },
                onDelete = { _, _ -> },
            )
        }
    }
}
