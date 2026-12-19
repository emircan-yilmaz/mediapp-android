package app.mediapp.today

import android.database.SQLException
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.mediapp.MediApp
import app.mediapp.R
import app.mediapp.appointments.Appointment
import app.mediapp.appointments.AppointmentCard
import app.mediapp.appointments.AppointmentDao
import app.mediapp.appointments.active
import app.mediapp.appointments.appointmentTime
import app.mediapp.appointments.dayIn
import app.mediapp.appointments.nearest
import app.mediapp.appointments.archive
import app.mediapp.appointments.delete
import app.mediapp.data.newId
import app.mediapp.doses.AsNeededMedication
import app.mediapp.doses.DoseEventDao
import app.mediapp.doses.DoseStatus
import app.mediapp.doses.PlannedDose
import app.mediapp.doses.answered
import app.mediapp.doses.asNeededDose
import app.mediapp.doses.asNeededMedications
import app.mediapp.doses.answeringDose
import app.mediapp.doses.dosesOn
import app.mediapp.doses.nextDoses
import app.mediapp.medications.Medication
import app.mediapp.medications.MedicationDao
import app.mediapp.medications.MedicationForm
import app.mediapp.medications.Schedule
import app.mediapp.medications.dayAndTime
import app.mediapp.medications.dayMonth
import app.mediapp.medications.display
import app.mediapp.medications.doseDetails
import app.mediapp.reminders.Answer
import app.mediapp.reminders.Dose
import app.mediapp.reminders.answerInApp
import app.mediapp.reminders.key
import app.mediapp.reminders.remindersOn
import app.mediapp.scheduling.AsNeededStatus
import app.mediapp.scheduling.ScheduleRule
import app.mediapp.ui.AsNeededCard
import app.mediapp.ui.DoseRow
import app.mediapp.ui.FailedDialog
import app.mediapp.ui.FormIcon
import app.mediapp.ui.color
import app.mediapp.ui.icon
import app.mediapp.ui.theme.MediAppTheme
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun TodayScreen(
    medications: MedicationDao,
    events: DoseEventDao,
    appointments: AppointmentDao,
    snackbar: SnackbarHostState,
    onOpenAppointment: (String) -> Unit,
    onAllAppointments: () -> Unit,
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
    val context = LocalContext.current
    val app = context.applicationContext as MediApp
    // Recheck on resume; notifications may have been turned off in settings.
    var reminded by remember { mutableStateOf(remindersOn(context)) }
    LifecycleResumeEffect(Unit) {
        reminded = remindersOn(context)
        onPauseOrDispose {}
    }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val zone = ZoneId.systemDefault()
    val today = now.atZone(zone).toLocalDate()

    TodayHeader(today)
    // Wait for all of them, or doses would briefly show as unmarked.
    val loadedMedications = medicationList ?: return
    val loadedSchedules = schedules ?: return
    val loadedEvents = doseEvents ?: return
    val loadedAppointments = appointmentList ?: return
    val activeMedications = loadedMedications.filter { it.archivedAt == null }
    TodayList(
        dosesOn(today, activeMedications, loadedSchedules, loadedEvents, now, zone),
        asNeededMedications(today, activeMedications, loadedSchedules, loadedEvents, now),
        nextDoses(today, activeMedications, loadedSchedules, loadedEvents, now, zone),
        loadedAppointments,
        today,
        zone,
        selected,
        reminded,
        saving,
        scroll,
        onSelect = { planned ->
            selected = planned.dose.key
            scope.launch { scroll.animateScrollTo(0) }
        },
        onAnswer = { planned, answer ->
            selected = null
            val saved = if (answer == Answer.Taken) R.string.dose_taken_saved else R.string.dose_skipped_saved
            val text = resources.getString(saved, planned.medication.name, planned.dose.at.toLocalTime().display())
            scope.launch {
                try {
                    // App scope, so leaving the tab doesn't cancel the write.
                    app.scope.async { answerInApp(app, answer, planned.dose.key) }.await()
                } catch (_: SQLException) {
                    failed = true
                    return@launch
                }
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(text)
            }
        },
        onTake = { item ->
            val at = Instant.now()
            // So the new dose counts toward the limits right away.
            now = at
            saving = item.schedule.id
            val text = resources.getString(R.string.as_needed_saved, item.medication.name)
            scope.launch {
                try {
                    app.scope.async {
                        events.insert(listOf(asNeededDose(newId(), app.profileId, item.medication.id, item.schedule.id, at)))
                    }.await()
                } catch (_: SQLException) {
                    failed = true
                    return@launch
                } finally {
                    saving = null
                }
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(text)
            }
        },
        onOpenAppointment,
        onAllAppointments,
        appointmentDao = appointments,
        scope = scope,
    )
    if (failed) FailedDialog { failed = false }
}

@Composable
private fun TodayHeader(date: LocalDate) {
    Text(
        "${date.dayOfWeek.display()}, ${date.dayMonth()}",
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(stringResource(R.string.tab_today), style = MaterialTheme.typography.headlineMedium)
}

@Composable
private fun TodayList(
    doses: List<PlannedDose>,
    asNeeded: List<AsNeededMedication>,
    next: List<PlannedDose>,
    appointments: List<Appointment>,
    today: LocalDate,
    zone: ZoneId,
    selected: String?,
    reminded: Boolean,
    saving: String?,
    scroll: ScrollState,
    onSelect: (PlannedDose) -> Unit,
    onAnswer: (PlannedDose, Answer) -> Unit,
    onTake: (AsNeededMedication) -> Unit,
    onOpenAppointment: (String) -> Unit,
    onAllAppointments: () -> Unit,
    appointmentDao: AppointmentDao,
    scope: kotlinx.coroutines.CoroutineScope,
) {
    val asking = answeringDose(doses, selected)
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        asking?.let { dose -> AnswerCard(dose) { onAnswer(dose, it) } }
        if (doses.isEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.today_empty), style = MaterialTheme.typography.bodyLarge)
                if (asNeeded.isEmpty() && next.isEmpty()) {
                    Text(
                        stringResource(R.string.today_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle(R.string.today_doses)
                Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column {
                        doses.forEachIndexed { i, planned ->
                            if (i > 0) HorizontalDivider()
                            val pick = if (planned.status.answered) {
                                Modifier
                            } else {
                                Modifier.clickable(onClickLabel = stringResource(R.string.answer_on_card)) { onSelect(planned) }
                            }
                            DoseRow(planned, zone, pick, reminded)
                        }
                    }
                }
            }
        }
        if (asNeeded.isNotEmpty() || next.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                asNeeded.forEach { item ->
                    // Keyed so an open warning stays with its card.
                    key(item.schedule.id) { AsNeededCard(item, today, zone, saving == item.schedule.id) { onTake(item) } }
                }
                next.forEach { NextDoseCard(it, today) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle(R.string.appointments)
            val activeAppointments = appointments.active()
            val shown = activeAppointments.nearest(today, zone)
            if (shown.isEmpty()) Text(stringResource(R.string.no_upcoming_appointments), style = MaterialTheme.typography.bodyLarge)
            shown.forEach { appointment ->
                AppointmentCard(
                    appointment = appointment,
                    time = appointmentTime(appointment.startsAt.atZone(zone), today),
                    onClick = { onOpenAppointment(appointment.id) },
                    canArchive = appointment.dayIn(zone) >= today,
                    onArchiveChange = { archived, later ->
                        scope.launch { appointmentDao.archive(appointment, archived, later) }
                    },
                    onDelete = { later ->
                        scope.launch {
                            if (later && appointment.seriesId != null) {
                                appointmentDao.deleteSeriesFrom(appointment.seriesId, appointment.startsAt, Instant.now())
                            } else {
                                appointmentDao.delete(appointment)
                            }
                        }
                    },
                )
            }
            OutlinedButton(onClick = onAllAppointments, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(stringResource(R.string.all_appointments))
            }
        }
    }
}

@Composable
private fun SectionTitle(@StringRes text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun AnswerCard(dose: PlannedDose, onAnswer: (Answer) -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FormIcon(dose.medication.form, 48.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val color = dose.status.color()
                        Icon(painterResource(dose.status.icon()), contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
                        Text(
                            stringResource(
                                if (dose.status == DoseStatus.Unmarked) R.string.answer_unmarked else R.string.answer_upcoming,
                                dose.dose.at.toLocalTime().display(),
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = color,
                        )
                    }
                    Text(
                        listOfNotNull(dose.medication.name, dose.medication.strength).joinToString(" "),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        dose.dose.schedule.doseDetails,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(stringResource(R.string.answer_question), style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onAnswer(Answer.Taken) }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Icon(painterResource(R.drawable.ic_check_circle_fill), contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.taken), style = MaterialTheme.typography.titleMedium)
                }
                // Wider than default so Atla is easier to hit.
                FilledTonalButton(
                    onClick = { onAnswer(Answer.Skipped) },
                    modifier = Modifier.heightIn(min = 52.dp),
                    contentPadding = PaddingValues(horizontal = 32.dp, vertical = 8.dp),
                ) {
                    Text(stringResource(R.string.skip), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun NextDoseCard(dose: PlannedDose, today: LocalDate) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        // Read as one item by TalkBack.
        Row(
            Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FormIcon(dose.medication.form)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    listOfNotNull(dose.medication.name, dose.medication.strength).joinToString(" "),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    dayAndTime(dose.dose.at, today, stringResource(R.string.tomorrow)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Preview(name = "Açık")
@Preview(name = "Koyu", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun TodayPreview() {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.of(2026, 12, 9)
    val now = today.atTime(15, 0).atZone(zone).toInstant()
    fun medication(name: String, strength: String?) =
        Medication(id = name, profileId = "p", name = name, strength = strength, form = MedicationForm.Tablet, createdAt = now, updatedAt = now)
    fun dose(medication: Medication, time: LocalTime, status: DoseStatus, takenAt: Instant? = null, date: LocalDate = today): PlannedDose {
        val schedule = Schedule(
            id = medication.id + time, medicationId = medication.id, startDate = today, doseAmount = 1.0,
            doseUnit = "tablet", instructions = "tok karnına".takeIf { time.hour == 13 }, rule = ScheduleRule.Daily(listOf(time)),
            createdAt = now, updatedAt = now,
        )
        return PlannedDose(medication, Dose(schedule, date.atTime(time).atZone(zone)), status, takenAt)
    }
    val parol = medication("Parol", "500 mg")
    val asNeeded = Schedule(
        id = "as-needed", medicationId = parol.id, startDate = today, doseAmount = 1.0, doseUnit = "tablet",
        rule = ScheduleRule.AsNeeded(6, 4), createdAt = now, updatedAt = now,
    )
    MediAppTheme {
        Surface {
            Column(Modifier.padding(16.dp)) {
                TodayHeader(today)
                TodayList(
                    listOf(
                        dose(medication("Levotiroksin", "50 mcg"), LocalTime.of(8, 0), DoseStatus.Taken, now),
                        dose(medication("Beloc", "50 mg"), LocalTime.of(12, 0), DoseStatus.Skipped),
                        dose(medication("Amoksisilin", "1000 mg"), LocalTime.of(13, 0), DoseStatus.Unmarked),
                        dose(medication("Amoksisilin", "1000 mg"), LocalTime.of(21, 0), DoseStatus.Upcoming),
                    ),
                    listOf(
                        AsNeededMedication(
                            parol, asNeeded, asNeeded.rule as ScheduleRule.AsNeeded,
                            AsNeededStatus(lastTakenAt = now.minusSeconds(3600), nextAllowedAt = now.plusSeconds(5 * 3600), takenInLast24Hours = 2, canTakeNow = false),
                        ),
                    ),
                    listOf(dose(medication("B12 iğnesi", null), LocalTime.of(10, 30), DoseStatus.Upcoming, date = today.plusDays(1))),
                    listOf(
                        Appointment(
                            id = "a", profileId = "p", title = "Göz kontrolü", location = "Şehir Hastanesi",
                            startsAt = today.plusDays(1).atTime(14, 30).atZone(zone).toInstant(), createdAt = now, updatedAt = now,
                        ),
                    ),
                    today,
                    zone,
                    selected = null,
                    reminded = true,
                    saving = null,
                    rememberScrollState(),
                    onSelect = {},
                    onAnswer = { _, _ -> },
                    onTake = {},
                    onOpenAppointment = {},
                    onAllAppointments = {},
                    appointmentDao = object : AppointmentDao {
                        override fun all(): kotlinx.coroutines.flow.Flow<List<Appointment>> = kotlinx.coroutines.flow.flowOf(emptyList())
                        override suspend fun appointment(id: String): Appointment? = null
                        override suspend fun series(seriesId: String): List<Appointment> = emptyList()
                        override suspend fun upsert(appointments: List<Appointment>) {}
                        override suspend fun deleteSeriesFrom(seriesId: String, from: Instant, now: Instant) {}
                        override suspend fun setArchivedSeriesFrom(seriesId: String, from: Instant, archivedAt: Instant?, now: Instant) {}
                        override fun upcoming(todayStart: Instant, limit: Int): kotlinx.coroutines.flow.Flow<List<Appointment>> =
                            kotlinx.coroutines.flow.flowOf(emptyList())
                        override fun upcomingTotal(todayStart: Instant): kotlinx.coroutines.flow.Flow<Int> =
                            kotlinx.coroutines.flow.flowOf(0)
                        override fun past(todayStart: Instant, limit: Int): kotlinx.coroutines.flow.Flow<List<Appointment>> =
                            kotlinx.coroutines.flow.flowOf(emptyList())
                        override fun pastTotal(todayStart: Instant): kotlinx.coroutines.flow.Flow<Int> =
                            kotlinx.coroutines.flow.flowOf(0)
                        override fun archived(limit: Int): kotlinx.coroutines.flow.Flow<List<Appointment>> =
                            kotlinx.coroutines.flow.flowOf(emptyList())
                        override fun archivedTotal(): kotlinx.coroutines.flow.Flow<Int> =
                            kotlinx.coroutines.flow.flowOf(0)
                    },
                    scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main),
                )
            }
        }
    }
}
