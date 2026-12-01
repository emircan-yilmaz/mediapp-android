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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.mediapp.R
import app.mediapp.scheduling.ScheduleRule
import app.mediapp.ui.theme.MediAppTheme
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

@Composable
fun MedicationsScreen(dao: MedicationDao, onOpen: (String) -> Unit) {
    // remember: without it every redraw would start a new database query.
    val medications by remember(dao) { dao.medications() }.collectAsState(initial = null)
    val schedules by remember(dao) { dao.schedules() }.collectAsState(initial = emptyList())
    // null while the first query runs, so the empty message does not flash before the list.
    MedicationList(medications ?: return, schedules.groupBy { it.medicationId }, onOpen)
}

@Composable
private fun MedicationList(medications: List<Medication>, schedules: Map<String, List<Schedule>>, onOpen: (String) -> Unit) {
    if (medications.isEmpty()) {
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.no_medications), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.no_medications_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    // Bottom padding keeps the last row clear of the add button.
    LazyColumn(contentPadding = PaddingValues(top = 16.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(medications, key = { it.id }) { medication ->
            MedicationRow(medication, schedules[medication.id].orEmpty()) { onOpen(medication.id) }
        }
    }
}

@Composable
private fun MedicationRow(medication: Medication, schedules: List<Schedule>, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_pill_fill), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    listOfNotNull(medication.name, medication.strength).joinToString(" "),
                    style = MaterialTheme.typography.titleMedium,
                )
                schedules.forEach {
                    Text(it.summary(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                listOf(medication("1", "Beloc", "50 mg"), medication("2", "Parol", "500 mg"), medication("3", "Augmentin", null)),
                mapOf(
                    "1" to listOf(schedule("1", ScheduleRule.Daily(listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))))),
                    "2" to listOf(schedule("2", ScheduleRule.AsNeeded(6, 4))),
                    "3" to listOf(schedule("3", ScheduleRule.Interval(12, LocalTime.of(9, 0), true), unit = "ml")),
                ),
            ) {}
        }
    }
}
