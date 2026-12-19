package app.mediapp.appointments

import android.database.SQLException
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.mediapp.R
import app.mediapp.medications.display
import app.mediapp.reminders.ReminderPermissionCard
import app.mediapp.ui.ChoiceList
import app.mediapp.ui.DateDialog
import app.mediapp.ui.ErrorText
import app.mediapp.ui.FailedDialog
import app.mediapp.ui.Field
import app.mediapp.ui.LeaveDialog
import app.mediapp.ui.PickerRow
import app.mediapp.ui.SaveBar
import app.mediapp.ui.Section
import app.mediapp.ui.SwitchRow
import app.mediapp.ui.TimeDialog
import app.mediapp.ui.digits
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.launch

@Composable
fun AppointmentEditScreen(dao: AppointmentDao, profileId: String, appointmentId: String?, date: LocalDate?, onDone: () -> Unit) {
    // Saveable, so typed values survive rotation and process death.
    var draft by rememberSaveable { mutableStateOf(if (appointmentId == null) AppointmentDraft(date = date) else null) }
    // What the form opened with, to ask before leaving with changes.
    var opened by rememberSaveable { mutableStateOf(draft) }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmArchive by remember { mutableStateOf(false) }
    var showUpdateChoice by remember { mutableStateOf(false) }
    var confirmStopRepeat by remember { mutableStateOf(false) }
    // null when adding, and while loading.
    var saved by remember { mutableStateOf<Appointment?>(null) }
    var seriesRows by remember { mutableStateOf<List<Appointment>>(emptyList()) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val zone = ZoneId.systemDefault()
    LaunchedEffect(appointmentId) {
        if (appointmentId == null) return@LaunchedEffect
        val appointment = dao.appointment(appointmentId) ?: return@LaunchedEffect onDone()
        val rows = appointment.seriesId?.let { dao.series(it) }.orEmpty()
        seriesRows = rows
        saved = appointment
        // After rotation the draft is already restored.
        if (draft != null) return@LaunchedEffect
        draft = draftOf(appointment, rows, zone)
        opened = draft
    }

    fun leave() {
        if (draft != opened) confirmLeave = true else onDone()
    }
    BackHandler(enabled = draft != opened) { confirmLeave = true }

    // A second tap while saving does nothing, so a double tap can't save twice.
    fun finish(@StringRes failure: Int, change: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                change()
                onDone()
            } catch (_: SQLException) {
                busy = false
                failed = failure
            }
        }
    }

    val current = draft
    val seriesEdit = saved?.seriesId != null
    val errors = current?.errors(seriesEdit).orEmpty()

    fun stopRepeat(form: AppointmentDraft, appointment: Appointment) {
        val seriesId = appointment.seriesId ?: return
        finish(R.string.save_failed) {
            val now = Instant.now()
            val row = form.toRow(profileId, appointment, zone, now).copy(seriesId = null)
            dao.replaceSeriesFrom(seriesId, appointment.startsAt, listOf(row), now)
        }
    }

    fun saveUpdate(later: Boolean) {
        val form = draft ?: return
        val appointment = saved ?: return
        val seriesId = appointment.seriesId ?: return
        finish(R.string.save_failed) {
            val now = Instant.now()
            if (later) {
                dao.replaceSeriesFrom(seriesId, appointment.startsAt, form.toRows(profileId, appointment, zone, now), now)
            } else {
                dao.upsert(listOf(form.toRow(profileId, appointment, zone, now)))
            }
        }
    }

    fun save() {
        val form = draft ?: return
        if (errors.isNotEmpty()) {
            showErrors = true
            return
        }
        if (appointmentId == null) {
            finish(R.string.save_failed) {
                dao.upsert(form.toRows(profileId, null, zone, Instant.now()))
            }
            return
        }
        val appointment = saved ?: return
        val seriesId = appointment.seriesId
        val repeatChanged = opened?.let { it.everyDays != form.everyDays || it.count != form.count } ?: false
        when {
            seriesId == null -> finish(R.string.save_failed) {
                dao.upsert(form.toRows(profileId, appointment, zone, Instant.now()))
            }
            !form.repeats -> {
                if (seriesRows.any { it.startsAt > appointment.startsAt }) confirmStopRepeat = true else stopRepeat(form, appointment)
            }
            repeatChanged -> saveUpdate(later = true)
            else -> showUpdateChoice = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (appointmentId == null) R.string.add_appointment else R.string.edit_appointment)) },
                navigationIcon = {
                    IconButton(onClick = ::leave) { Icon(painterResource(R.drawable.ic_arrow_left_bold), stringResource(R.string.back)) }
                },
                actions = {
                    saved?.let { appointment ->
                        val archived = appointment.archivedAt != null
                        val canArchive = appointment.dayIn(zone) >= LocalDate.now(zone)
                        val danger = MaterialTheme.colorScheme.error
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(painterResource(R.drawable.ic_dots_three_vertical_bold), stringResource(R.string.medication_options, appointment.title))
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                if (archived || canArchive) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(if (archived) R.string.unarchive else R.string.archive), style = MaterialTheme.typography.bodyLarge) },
                                        leadingIcon = { Icon(painterResource(R.drawable.ic_archive_fill), contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            if (appointment.seriesId == null) {
                                                scope.launch {
                                                    try {
                                                        saved = dao.archive(appointment, !archived)
                                                    } catch (_: SQLException) {
                                                        failed = R.string.failed
                                                    }
                                                }
                                            } else {
                                                confirmArchive = true
                                            }
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.delete_appointment), style = MaterialTheme.typography.bodyLarge) },
                                    leadingIcon = { Icon(painterResource(R.drawable.ic_trash_fill), contentDescription = null) },
                                    colors = MenuDefaults.itemColors(textColor = danger, leadingIconColor = danger),
                                    onClick = {
                                        menuOpen = false
                                        confirmDelete = true
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (current != null) {
                SaveBar(showErrors && errors.isNotEmpty(), enabled = !busy && (appointmentId == null || saved != null)) {
                    save()
                }
            }
        },
    ) { padding ->
        if (current != null) {
            DraftForm(
                current,
                if (showErrors) errors else emptySet(),
                seriesEdit,
                saved,
                Modifier.padding(padding),
            ) { change -> draft = draft?.let(change) }
        }
    }
    failed?.let { FailedDialog(it) { failed = null } }
    if (confirmLeave) LeaveDialog(onDismiss = { confirmLeave = false }, onLeave = onDone)
    saved?.let { appointment ->
        if (confirmDelete) {
            DeleteAppointmentDialog(appointment, onDismiss = { confirmDelete = false }) { later ->
                confirmDelete = false
                finish(R.string.failed) {
                    if (later && appointment.seriesId != null) {
                        dao.deleteSeriesFrom(appointment.seriesId, appointment.startsAt, Instant.now())
                    } else {
                        dao.delete(appointment)
                    }
                }
            }
        }
        if (confirmArchive) {
            val archived = appointment.archivedAt != null
            SeriesActionDialog(
                title = if (archived) R.string.unarchive_appointment_title else R.string.archive_appointment_title,
                titleArg = appointment.title,
                onlyLabel = if (archived) R.string.unarchive_only_this else R.string.archive_only_this,
                laterLabel = if (archived) R.string.unarchive_this_and_later else R.string.archive_this_and_later,
                confirmLabel = if (archived) R.string.unarchive else R.string.archive,
                onDismiss = { confirmArchive = false },
                onConfirm = { later ->
                    confirmArchive = false
                    scope.launch {
                        try {
                            saved = dao.archive(appointment, !archived, later)
                        } catch (_: SQLException) {
                            failed = R.string.failed
                        }
                    }
                },
            )
        }
        if (showUpdateChoice) {
            SeriesActionDialog(
                title = R.string.update_appointment_title,
                titleArg = appointment.title,
                onlyLabel = R.string.update_only_this,
                laterLabel = R.string.update_this_and_later,
                confirmLabel = R.string.save,
                onDismiss = { showUpdateChoice = false },
                onConfirm = { later ->
                    showUpdateChoice = false
                    saveUpdate(later)
                },
            )
        }
        if (confirmStopRepeat) {
            AlertDialog(
                onDismissRequest = { confirmStopRepeat = false },
                title = { Text(stringResource(R.string.stop_repeat_title)) },
                text = { Text(stringResource(R.string.stop_repeat_text)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmStopRepeat = false
                            draft?.let { stopRepeat(it, appointment) }
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text(stringResource(R.string.stop_repeat)) }
                },
                dismissButton = { TextButton(onClick = { confirmStopRepeat = false }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }
}

@Composable
private fun DraftForm(
    draft: AppointmentDraft,
    errors: Set<AppointmentError>,
    seriesEdit: Boolean,
    saved: Appointment?,
    modifier: Modifier = Modifier,
    update: ((AppointmentDraft) -> AppointmentDraft) -> Unit,
) {
    fun error(e: AppointmentError) = if (e in errors) e.message(seriesEdit) else null
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var pickReminder by remember { mutableStateOf<ReminderKind?>(null) }
    val zone = ZoneId.systemDefault()

    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        if (saved?.archivedAt != null) {
            ArchivedNote()
        }
        if (saved?.seriesId != null) {
            Text(
                stringResource(R.string.series_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Section(R.string.section_appointment) {
            Field(
                draft.title, { v -> update { it.copy(title = v.take(100)) } }, R.string.appointment_title,
                error = error(AppointmentError.Title), placeholder = R.string.appointment_title_example, capitalize = true,
            )
            Field(
                draft.location, { v -> update { it.copy(location = v.take(200)) } }, R.string.appointment_location,
                placeholder = R.string.appointment_location_example, capitalize = true,
            )
            Field(
                draft.notes, { v -> update { it.copy(notes = v.take(500)) } }, R.string.appointment_notes,
                placeholder = R.string.appointment_notes_example, capitalize = true, singleLine = false,
            )
        }
        Section(R.string.section_appointment_time) {
            val pick = stringResource(R.string.pick)
            PickerRow(R.string.appointment_date, draft.date?.let { "${it.display()}, ${it.dayOfWeek.display()}" } ?: pick) { pickDate = true }
            ErrorText(error(AppointmentError.Date))
            PickerRow(R.string.appointment_time, draft.time?.display() ?: pick) { pickTime = true }
            ErrorText(error(AppointmentError.Time))
            SwitchRow(R.string.appointment_repeats, R.string.appointment_repeats_hint, draft.repeats) { on -> update { it.copy(repeats = on) } }
            if (draft.repeats) {
                Field(
                    draft.everyDays, { v -> update { it.copy(everyDays = v.digits(3)) } }, R.string.every_n_days,
                    error = error(AppointmentError.EveryDays), keyboardType = KeyboardType.Number, hint = R.string.appointment_every_days_hint,
                )
                Field(
                    draft.count, { v -> update { it.copy(count = v.digits(3)) } }, R.string.appointment_count,
                    error = error(AppointmentError.Count), keyboardType = KeyboardType.Number,
                )
                draft.lastDate(seriesEdit)?.let {
                    Text(
                        stringResource(R.string.appointment_last, it.display()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Section(R.string.section_reminder) {
            ReminderKind.entries.forEach { kind ->
                val label = if (kind == ReminderKind.Alarm) R.string.reminder_alarm else R.string.reminder_notification
                PickerRow(label, before(draft.reminders[kind], draft.start(zone))) { pickReminder = kind }
                ErrorText(R.string.reminder_passed.takeIf { draft.reminderPassed(kind, zone, Instant.now()) })
            }
            Text(
                stringResource(R.string.reminder_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (draft.reminders.isNotEmpty()) ReminderPermissionCard(kinds = draft.reminders.keys)
        }
    }

    if (pickDate) {
        DateDialog(draft.date ?: LocalDate.now(), onDismiss = { pickDate = false }) { picked ->
            update { it.copy(date = picked) }
            pickDate = false
        }
    }
    if (pickTime) {
        TimeDialog(draft.time ?: LocalTime.of(10, 0), onDismiss = { pickTime = false }) { picked ->
            update { it.copy(time = picked) }
            pickTime = false
        }
    }
    pickReminder?.let { kind ->
        ReminderDialog(kind, draft.reminders[kind], draft.start(zone), onDismiss = { pickReminder = null }) { minutes ->
            update { it.copy(reminders = if (minutes == null) it.reminders - kind else it.reminders + (kind to minutes)) }
            pickReminder = null
        }
    }
}

// Minutes; null for no reminder.
private val ReminderChoices = listOf(null, 15, 30, 60, 2 * 60, 3 * 60, 6 * 60, 12 * 60, 24 * 60)

// "2 saat önce · 12:30". The clock time shows that six hours before nine is the middle of the night.
@Composable
private fun before(minutes: Int?, start: ZonedDateTime?): String {
    val before = when {
        minutes == null -> return stringResource(R.string.reminder_none)
        minutes % (24 * 60) == 0 -> stringResource(R.string.days_before, minutes / (24 * 60))
        minutes % 60 == 0 -> stringResource(R.string.hours_before, minutes / 60)
        else -> stringResource(R.string.minutes_before, minutes)
    }
    return listOfNotNull(before, start?.minusMinutes(minutes.toLong())?.toLocalTime()?.display()).joinToString(" · ")
}

@Composable
private fun ReminderDialog(kind: ReminderKind, selected: Int?, start: ZonedDateTime?, onDismiss: () -> Unit, onPick: (Int?) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (kind == ReminderKind.Alarm) R.string.pick_alarm else R.string.pick_notification)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ChoiceList(
                    options = ReminderChoices,
                    selected = selected,
                    onSelect = onPick,
                    label = { before(it, start) }
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun AppointmentError.message(seriesEdit: Boolean = false) = when (this) {
    AppointmentError.Title -> R.string.error_appointment_title
    AppointmentError.Date -> R.string.error_appointment_date
    AppointmentError.Time -> R.string.error_appointment_time
    AppointmentError.EveryDays -> R.string.error_appointment_every_days
    AppointmentError.Count -> if (seriesEdit) R.string.error_appointment_count_series else R.string.error_appointment_count
}

@Composable
private fun ArchivedNote() {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_archive_fill), contentDescription = null)
            Text(stringResource(R.string.archived_appointment_note), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp))
        }
    }
}
