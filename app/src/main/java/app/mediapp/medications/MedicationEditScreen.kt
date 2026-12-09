package app.mediapp.medications

import android.database.SQLException
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.mediapp.R
import app.mediapp.doses.DoseEvent
import app.mediapp.doses.DoseEventDao
import app.mediapp.ui.ChoiceList
import app.mediapp.ui.FailedDialog
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.launch

private typealias Change = (MedicationDraft) -> MedicationDraft

private class DatePick(
    val initial: LocalDate,
    val selectable: (LocalDate) -> Boolean,
    val onPick: (LocalDate) -> Unit,
)

@Composable
fun MedicationEditScreen(
    dao: MedicationDao,
    doseEventDao: DoseEventDao,
    profileId: String,
    medicationId: String?,
    onDone: () -> Unit,
) {
    val units = MedicationForm.entries.associateWith { stringResource(it.defaultUnit()) }
    fun newDraft(form: MedicationForm = MedicationForm.Tablet) =
        MedicationDraft(form = form, doseUnit = units.getValue(form), startDate = LocalDate.now())
    // Saveable, so typed values survive rotation and process death.
    var draft by rememberSaveable { mutableStateOf(if (medicationId == null) newDraft() else null) }
    // What the form opened with, to ask before leaving with changes.
    var opened by rememberSaveable { mutableStateOf(draft) }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    // null when adding, and while loading.
    var saved by remember { mutableStateOf<Medication?>(null) }
    var savedSchedule by remember { mutableStateOf<Schedule?>(null) }
    var previous by remember { mutableStateOf<Schedule?>(null) }
    var events by remember { mutableStateOf<List<DoseEvent>>(emptyList()) }
    val today = LocalDate.now()
    val zone = ZoneId.systemDefault()
    LaunchedEffect(medicationId) {
        if (medicationId == null) return@LaunchedEffect
        val medication = dao.medication(medicationId) ?: return@LaunchedEffect onDone()
        saved = medication
        // shortcut: only the newest schedule is edited; older versions stay as history.
        val schedules = dao.schedulesOf(medicationId)
        val schedule = schedules.maxByOrNull { it.startDate }
        val savedEvents = doseEventDao.forMedication(medicationId)
        savedSchedule = schedule
        previous = schedules.filter { it.id != schedule?.id }.maxByOrNull { it.startDate }
        events = savedEvents
        // After rotation the draft is already restored.
        if (draft != null) return@LaunchedEffect
        draft = schedule?.let { draftOf(medication, it, today, recordedTimesOn(it, today, savedEvents, zone)) }
            ?: newDraft(medication.form).copy(name = medication.name, strength = medication.strength.orEmpty())
        opened = draft
    }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val current = draft
    // Only rule or dose changes start a version, and only on a started plan whose start wasn't moved past today.
    val versioning = current != null &&
        savedSchedule?.let { it.startDate <= today && current.startDate <= today && current.planChanged(it) } == true
    val recordedToday = savedSchedule?.let { recordedTimesOn(it, today, events, zone) }.orEmpty()
    // Today stays on the old plan if it has an answer.
    val earliestChangeDate = if (recordedToday.isEmpty()) today else today.plusDays(1)
    val errors = current?.errors(versioning = versioning, earliestChangeDate = earliestChangeDate).orEmpty()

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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (medicationId == null) R.string.add_medication else R.string.edit_medication)) },
                navigationIcon = {
                    IconButton(onClick = ::leave) { Icon(painterResource(R.drawable.ic_arrow_left_bold), stringResource(R.string.back)) }
                },
                actions = {
                    saved?.let { m ->
                        // Stays open; the note at the top shows it's archived.
                        MedicationMenu(
                            m,
                            onArchiveChange = { on ->
                                scope.launch {
                                    try {
                                        saved = dao.setArchived(m, on)
                                    } catch (_: SQLException) {
                                        failed = R.string.failed
                                    }
                                }
                            },
                            onDelete = { finish(R.string.failed) { dao.delete(m) } },
                        )
                    }
                },
            )
        },
        bottomBar = {
            if (current != null) {
                SaveBar(showErrors && errors.isNotEmpty(), enabled = !busy) {
                    if (errors.isNotEmpty()) {
                        showErrors = true
                        return@SaveBar
                    }
                    finish(R.string.save_failed) {
                        val medication = medicationId?.let { dao.medication(it) }
                        val (m, schedules) = current.toRows(profileId, medication, savedSchedule, Instant.now(), previous)
                        dao.upsert(m, schedules)
                    }
                }
            }
        },
    ) { padding ->
        if (current != null) {
            DraftForm(
                current, showErrors, versioning, savedSchedule, previous, events, recordedToday, earliestChangeDate,
                units, archived = saved?.archivedAt != null, Modifier.padding(padding),
            ) { change ->
                draft = draft?.let(change)
            }
        }
    }
    failed?.let { FailedDialog(it) { failed = null } }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(stringResource(R.string.leave_title)) },
            text = { Text(stringResource(R.string.leave_text)) },
            confirmButton = {
                TextButton(onClick = onDone, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text(stringResource(R.string.leave))
                }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.keep_editing)) } },
        )
    }
}

@Composable
private fun DraftForm(
    draft: MedicationDraft,
    showErrors: Boolean,
    versioning: Boolean,
    schedule: Schedule?,
    previous: Schedule?,
    events: List<DoseEvent>,
    recordedToday: List<LocalTime>,
    earliestChangeDate: LocalDate,
    units: Map<MedicationForm, String>,
    archived: Boolean,
    modifier: Modifier = Modifier,
    update: (Change) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val errors = if (showErrors) draft.errors(versioning = versioning, earliestChangeDate = earliestChangeDate) else emptySet()
    fun error(e: DraftError) = if (e in errors) e.message() else null
    var pickTime by remember { mutableStateOf<Pair<LocalTime, (LocalTime) -> Unit>?>(null) }
    var pickDate by remember { mutableStateOf<DatePick?>(null) }

    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        if (archived) ArchivedNote()
        Section(R.string.section_medication) {
            Field(
                draft.name, { v -> update { it.copy(name = v.take(100)) } }, R.string.medication_name,
                error = error(DraftError.Name), capitalize = true,
            )
            Field(
                draft.strength, { v -> update { it.copy(strength = v.take(50)) } }, R.string.medication_strength,
                placeholder = R.string.medication_strength_example,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MedicationForm.entries.forEach { form ->
                    FilterChip(
                        selected = draft.form == form,
                        onClick = {
                            update {
                                // The unit follows the form unless the user typed their own.
                                val typed = it.doseUnit.isNotBlank() && it.doseUnit != units[it.form]
                                it.copy(form = form, doseUnit = if (typed) it.doseUnit else units.getValue(form))
                            }
                        },
                        label = { Text(stringResource(form.label())) },
                    )
                }
            }
        }

        Section(R.string.section_frequency) {
            ChoiceList(RuleKind.entries, draft.kind, { kind -> update { it.copy(kind = kind) } }) { stringResource(it.label()) }
            when (draft.kind) {
                RuleKind.Daily -> {}
                RuleKind.Weekly -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DayOfWeek.entries.forEach { day ->
                            FilterChip(
                                selected = day in draft.weekdays,
                                onClick = { update { it.copy(weekdays = if (day in it.weekdays) it.weekdays - day else it.weekdays + day) } },
                                label = { Text(day.display()) },
                            )
                        }
                    }
                    ErrorText(error(DraftError.Weekdays))
                }
                RuleKind.EveryNDays -> Field(
                    draft.everyNDays, { v -> update { it.copy(everyNDays = v.digits(3)) } }, R.string.every_n_days,
                    error = error(DraftError.EveryNDays), keyboardType = KeyboardType.Number, hint = R.string.every_n_days_hint,
                )
                RuleKind.Interval -> {
                    Field(
                        draft.everyHours, { v -> update { it.copy(everyHours = v.digits(2)) } }, R.string.every_hours,
                        error = error(DraftError.EveryHours), keyboardType = KeyboardType.Number,
                    )
                    PickerRow(R.string.first_dose_at, draft.firstDoseAt.toString()) {
                        pickTime = draft.firstDoseAt to { t -> update { it.copy(firstDoseAt = t) } }
                    }
                    Field(
                        draft.maxDosesPerDay, { v -> update { it.copy(maxDosesPerDay = v.digits(2)) } },
                        R.string.max_doses_per_day, error = error(DraftError.MaxDosesPerDay),
                        keyboardType = KeyboardType.Number, hint = R.string.max_doses_per_day_hint,
                    )
                    IntervalPreview(draft)
                    // A daily limit fixes the times, so no shifting.
                    if (draft.maxDosesPerDay.isBlank()) {
                        SwitchRow(R.string.shift_on_late_dose, R.string.shift_on_late_dose_hint, draft.shiftOnLateDose) { on ->
                            update { it.copy(shiftOnLateDose = on) }
                        }
                    }
                }
                RuleKind.AsNeeded -> {
                    Text(
                        stringResource(R.string.as_needed_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Field(
                        draft.minHoursBetween, { v -> update { it.copy(minHoursBetween = v.digits(2)) } }, R.string.min_hours_between,
                        error = error(DraftError.MinHoursBetween), keyboardType = KeyboardType.Number,
                    )
                    Field(
                        draft.maxPerDay, { v -> update { it.copy(maxPerDay = v.digits(2)) } }, R.string.max_per_day,
                        error = error(DraftError.MaxPerDay), keyboardType = KeyboardType.Number,
                    )
                }
            }
        }

        if (draft.kind in TimedKinds) {
            Section(R.string.section_times) {
                TimeList(
                    draft.times,
                    onEdit = { old -> pickTime = old to { new -> update { it.copy(times = (it.times - old + new).distinct().sorted()) } } },
                    onRemove = { old -> update { it.copy(times = it.times - old) } },
                )
                ErrorText(error(DraftError.Times))
                if (draft.times.size < 12) {
                    OutlinedButton(
                        onClick = {
                            val next = draft.times.lastOrNull()?.plusHours(4) ?: LocalTime.of(8, 0)
                            pickTime = next to { t -> update { it.copy(times = (it.times + t).distinct().sorted()) } }
                        },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) {
                        Icon(painterResource(R.drawable.ic_plus_bold), contentDescription = null)
                        Text(stringResource(R.string.add_time), modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }

        Section(R.string.section_dose) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Field(
                    draft.doseAmount, { v -> update { it.copy(doseAmount = v.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(7)) } },
                    R.string.dose_amount, error = error(DraftError.DoseAmount), keyboardType = KeyboardType.Decimal, modifier = Modifier.weight(1f),
                )
                Field(
                    draft.doseUnit, { v -> update { it.copy(doseUnit = v.take(32)) } }, R.string.dose_unit, error = error(DraftError.DoseUnit),
                    modifier = Modifier.weight(1.4f),
                )
            }
        }

        Section(R.string.section_dates) {
            val changeDate = draft.changeDate
            // Moving a version's start also moves the previous version's end.
            val startSelectable: (LocalDate) -> Boolean = { d ->
                val saved = schedule
                if (saved == null || (draft.endDate != null && d > draft.endDate)) {
                    false
                } else {
                    val before = previous
                    if (before != null) canStartOn(d, saved, before, events, zone) else canMoveFirstStart(d, saved, events, zone)
                }
            }
            when {
                versioning && changeDate != null -> {
                    PickerRow(R.string.change_date, changeDate.display()) {
                        pickDate = DatePick(changeDate, { it >= earliestChangeDate }) { d -> update { it.copy(changeDate = d) } }
                    }
                    if (recordedToday.isNotEmpty()) {
                        Text(
                            stringResource(R.string.recorded_dose_note, recordedToday.joinToString(", ")),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        stringResource(R.string.change_date_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ErrorText(error(DraftError.ChangeDate))
                }
                schedule != null -> {
                    PickerRow(R.string.start_date, draft.startDate.display()) {
                        pickDate = DatePick(draft.startDate, startSelectable) { d -> update { it.copy(startDate = d) } }
                    }
                    if (previous != null) {
                        Text(
                            stringResource(R.string.start_date_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    PickerRow(R.string.start_date, draft.startDate.display()) {
                        pickDate = DatePick(draft.startDate, { true }) { d -> update { it.copy(startDate = d) } }
                    }
                }
            }
            val endMin = if (versioning) changeDate ?: draft.startDate else draft.startDate
            PickerRow(
                R.string.end_date,
                draft.endDate?.display() ?: stringResource(R.string.no_end_date),
                onClear = if (draft.endDate != null) ({ update { it.copy(endDate = null) } }) else null,
            ) {
                pickDate = DatePick(draft.endDate ?: maxOf(endMin, LocalDate.now()), { it >= endMin }) { d -> update { it.copy(endDate = d) } }
            }
            ErrorText(error(DraftError.EndDate))
        }

        Field(
            draft.instructions, { v -> update { it.copy(instructions = v.take(200)) } }, R.string.instructions,
            placeholder = R.string.instructions_example, capitalize = true,
        )
    }

    pickTime?.let { (initial, onPick) ->
        TimeDialog(initial, onDismiss = { pickTime = null }) { onPick(it); pickTime = null }
    }
    pickDate?.let { pick ->
        DateDialog(pick.initial, onDismiss = { pickDate = null }, selectable = pick.selectable) {
            pick.onPick(it)
            pickDate = null
        }
    }
}

// "Günlük dozlar: 12:00, 20:00, ertesi gün 04:00", so night doses show before saving
@Composable
private fun IntervalPreview(draft: MedicationDraft) {
    val pattern = draft.intervalPattern()
    if (pattern.isEmpty()) return
    val shown = pattern.take(6)
    val times = shown.map {
        if (it.dayOffset == 0) it.time.toString() else stringResource(R.string.next_day_time, it.time.toString())
    }
    val suffix = if (pattern.size > shown.size) ", …" else ""
    Text(
        stringResource(R.string.interval_preview, times.joinToString(", ") + suffix),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (draft.maxDosesPerDay.isBlank() && pattern.any { it.time.hour < 6 }) {
        Text(
            stringResource(R.string.interval_night_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ArchivedNote() {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_archive_fill), contentDescription = null)
            Text(stringResource(R.string.archived_note), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp))
        }
    }
}

@Composable
private fun Section(@StringRes title: Int, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() },
        )
        content()
    }
}

@Composable
private fun Field(
    value: String,
    onValueChange: (String) -> Unit,
    @StringRes label: Int,
    modifier: Modifier = Modifier,
    @StringRes error: Int? = null,
    @StringRes placeholder: Int? = null,
    @StringRes hint: Int? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalize: Boolean = false,
) {
    val supporting = error ?: hint
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(stringResource(label)) },
        placeholder = placeholder?.let { { Text(stringResource(it)) } },
        supportingText = supporting?.let { { Text(stringResource(it)) } },
        isError = error != null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = if (capitalize) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
            keyboardType = keyboardType,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun ErrorText(@StringRes error: Int?) {
    if (error != null) {
        Text(stringResource(error), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun PickerRow(@StringRes label: Int, value: String, onClear: (() -> Unit)? = null, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = if (onClear == null) 16.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            if (onClear != null) {
                IconButton(onClick = onClear) { Icon(painterResource(R.drawable.ic_x_bold), stringResource(R.string.clear_end_date)) }
            }
        }
    }
}

@Composable
private fun SwitchRow(@StringRes label: Int, @StringRes hint: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun TimeList(times: List<LocalTime>, onEdit: (LocalTime) -> Unit, onRemove: (LocalTime) -> Unit) {
    if (times.isEmpty()) return
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column {
            times.forEachIndexed { i, time ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Surface(onClick = { onEdit(time) }, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(time.toString(), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onRemove(time) }) {
                            Icon(painterResource(R.drawable.ic_x_bold), stringResource(R.string.remove_time, time.toString()))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SaveBar(showFixErrors: Boolean, enabled: Boolean, onSave: () -> Unit) {
    Surface {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ErrorText(if (showFixErrors) R.string.fix_errors else null)
            Button(onClick = onSave, enabled = enabled, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(stringResource(R.string.save), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun TimeDialog(initial: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)
    TimePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.pick_time)) },
    ) {
        TimePicker(state)
    }
}

@Composable
private fun DateDialog(
    initial: LocalDate,
    onDismiss: () -> Unit,
    selectable: (LocalDate) -> Boolean,
    onPick: (LocalDate) -> Unit,
) {
    // The picker uses UTC millis; converting through UTC both ways keeps the day.
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = selectable(utcDate(utcTimeMillis))
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            val selected = state.selectedDateMillis
            TextButton(
                onClick = { if (selected == null) onDismiss() else onPick(utcDate(selected)) },
                enabled = selected != null && selectable(utcDate(selected)),
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) {
        DatePicker(state)
    }
}

private fun utcDate(millis: Long) = Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate()

private fun String.digits(max: Int) = filter(Char::isDigit).take(max)

private fun DraftError.message() = when (this) {
    DraftError.Name -> R.string.error_name
    DraftError.Times -> R.string.error_times
    DraftError.Weekdays -> R.string.error_weekdays
    DraftError.EveryNDays -> R.string.error_every_n_days
    DraftError.EveryHours -> R.string.error_every_hours
    DraftError.MaxDosesPerDay -> R.string.error_max_doses_per_day
    DraftError.MinHoursBetween -> R.string.error_min_hours
    DraftError.MaxPerDay -> R.string.error_max_per_day
    DraftError.DoseAmount -> R.string.error_dose_amount
    DraftError.DoseUnit -> R.string.error_dose_unit
    DraftError.EndDate -> R.string.error_end_date
    DraftError.ChangeDate -> R.string.error_change_date
}
