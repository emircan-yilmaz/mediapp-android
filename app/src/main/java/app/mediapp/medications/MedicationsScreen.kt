package app.mediapp.medications

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.mediapp.R
import app.mediapp.reminders.ReminderPermissionCard
import app.mediapp.scheduling.ScheduleRule
import app.mediapp.ui.theme.MediAppTheme
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.launch

@Composable
fun MedicationsScreen(dao: MedicationDao, snackbar: SnackbarHostState, onOpen: (String) -> Unit) {
    // remember: without it every redraw would start a new database query.
    val medications by remember(dao) { dao.medications() }.collectAsState(initial = null)
    val schedules by remember(dao) { dao.schedules() }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    // null while the first query runs, so the empty message does not flash before the list.
    val loaded = medications ?: return
    // Permissions for reminders are asked for only once there is a dose to remind.
    val active = loaded.filter { it.archivedAt == null }.map { it.id }.toSet()
    if (schedules.any { it.medicationId in active && it.rule !is ScheduleRule.AsNeeded }) ReminderPermissionCard()
    MedicationList(
        loaded,
        // shortcut: only the newest version is listed; older ones stay as history.
        schedules.groupBy { it.medicationId }.mapValues { (_, versions) -> versions.maxBy { it.startDate } },
        onOpen,
        onArchiveChange = { medication, archived ->
            scope.launch {
                val saved = dao.setArchived(medication, archived)
                // The card moves out of sight, so say where it went and offer to undo a stray tap.
                snackbar.currentSnackbarData?.dismiss()
                val result = snackbar.showSnackbar(
                    resources.getString(if (archived) R.string.archived_message else R.string.unarchived_message, medication.name),
                    actionLabel = resources.getString(R.string.undo),
                    duration = SnackbarDuration.Long,
                )
                if (result == SnackbarResult.ActionPerformed) dao.setArchived(saved, !archived)
            }
        },
        onDelete = { scope.launch { dao.delete(it) } },
    )
}

@Composable
private fun MedicationList(
    medications: List<Medication>,
    schedules: Map<String, Schedule>,
    onOpen: (String) -> Unit,
    onArchiveChange: (Medication, Boolean) -> Unit,
    onDelete: (Medication) -> Unit,
) {
    @Composable
    fun Card(medication: Medication) = MedicationRow(
        medication,
        schedules[medication.id],
        onClick = { onOpen(medication.id) },
        onArchiveChange = { onArchiveChange(medication, it) },
        onDelete = { onDelete(medication) },
    )

    val (active, archived) = medications.partition { it.archivedAt == null }
    var showArchive by rememberSaveable { mutableStateOf(false) }
    // Bottom padding keeps the last row clear of the add button.
    LazyColumn(contentPadding = PaddingValues(top = 16.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (active.isEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.no_medications), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.no_medications_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        items(active, key = { it.id }) { Card(it) }
        if (archived.isNotEmpty()) {
            item {
                TextButton(onClick = { showArchive = !showArchive }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (showArchive) stringResource(R.string.hide_archive) else stringResource(R.string.show_archive, archived.size))
                }
            }
            if (showArchive) {
                items(archived, key = { it.id }) { Card(it) }
            }
        }
    }
}

@Composable
private fun MedicationRow(
    medication: Medication,
    schedule: Schedule?,
    onClick: () -> Unit,
    onArchiveChange: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        // Less padding at the top and right: the menu button brings its own space around the icon.
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .padding(start = 16.dp, top = 4.dp, end = 4.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(medication.form.icon()),
                    contentDescription = stringResource(medication.form.label()),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                // The menu button shares the name's line, so the schedule below gets the card's full width.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        listOfNotNull(medication.name, medication.strength).joinToString(" "),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    MedicationMenu(medication, onArchiveChange, onDelete)
                }
                schedule?.let {
                    Text(it.summary(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (it.startDate > LocalDate.now()) {
                        Text(
                            stringResource(R.string.starts_on, it.startDate.display()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "Açık")
@Preview(name = "Koyu", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun MedicationListPreview() {
    val now = Instant.now()
    fun medication(id: String, name: String, strength: String?) =
        Medication(id = id, profileId = "p", name = name, strength = strength, form = MedicationForm.Tablet, createdAt = now, updatedAt = now)
    fun schedule(medicationId: String, rule: ScheduleRule, unit: String = "tablet") = Schedule(
        id = medicationId + "s", medicationId = medicationId, startDate = LocalDate.now(), doseAmount = 1.0, doseUnit = unit,
        rule = rule, createdAt = now, updatedAt = now,
    )
    MediAppTheme {
        Surface {
            MedicationList(
                listOf(medication("1", "Beloc", "50 mg"), medication("2", "Parol", "500 mg"), medication("3", "Augmentin", null).copy(archivedAt = now)),
                mapOf(
                    "1" to schedule("1", ScheduleRule.Daily(listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)))),
                    "2" to schedule("2", ScheduleRule.AsNeeded(6, 4)),
                    "3" to schedule("3", ScheduleRule.Interval(12, LocalTime.of(9, 0), true), unit = "ml"),
                ),
                onOpen = {}, onArchiveChange = { _, _ -> }, onDelete = {},
            )
        }
    }
}
