package app.mediapp.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.mediapp.R
import app.mediapp.doses.DoseEventDao
import app.mediapp.medications.Medication
import app.mediapp.medications.MedicationDao
import app.mediapp.medications.MedicationForm
import app.mediapp.medications.Schedule
import app.mediapp.medications.display
import app.mediapp.medications.formatAmount
import app.mediapp.reminders.Dose
import app.mediapp.reminders.key
import app.mediapp.scheduling.ScheduleRule
import app.mediapp.ui.theme.DoseTaken
import app.mediapp.ui.theme.DoseTakenDark
import app.mediapp.ui.theme.DoseUnmarked
import app.mediapp.ui.theme.DoseUnmarkedDark
import app.mediapp.ui.theme.MediAppTheme
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.delay

/** The planned doses of today and what was answered to each, from the same tables the alarm uses. */
@Composable
fun TodayScreen(medications: MedicationDao, events: DoseEventDao) {
    // remember: without it every redraw would start a new database query.
    val medicationList by remember(medications) { medications.medications() }.collectAsState(initial = null)
    val schedules by remember(medications) { medications.schedules() }.collectAsState(initial = null)
    val doseEvents by remember(events) { events.all() }.collectAsState(initial = null)
    // Past and upcoming change with the clock, not only with the tables; a minute is enough for both.
    val now by produceState(Instant.now()) {
        while (true) {
            delay(30_000)
            value = Instant.now()
        }
    }
    // All three are null until their first query runs: waiting for them avoids showing the doses as unmarked first.
    val loadedMedications = medicationList ?: return
    val loadedSchedules = schedules ?: return
    val loadedEvents = doseEvents ?: return
    val zone = ZoneId.systemDefault()
    val today = now.atZone(zone).toLocalDate()
    TodayList(dosesOn(today, loadedMedications, loadedSchedules, loadedEvents, now, zone), today)
}

@Composable
private fun TodayList(doses: List<TodayDose>, date: LocalDate) {
    val zone = ZoneId.systemDefault()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(Modifier.padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "${date.display()}, ${date.dayOfWeek.display()}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (doses.isNotEmpty()) {
                    Text(
                        stringResource(R.string.today_progress, doses.count { it.status == DoseStatus.Taken }, doses.size),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
        if (doses.isEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.today_empty), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.today_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        items(doses, key = { it.dose.key }) { TodayDoseRow(it, zone) }
    }
}

@Composable
private fun TodayDoseRow(dose: TodayDose, zone: ZoneId) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val color = when (dose.status) {
        DoseStatus.Taken -> if (dark) DoseTakenDark else DoseTaken
        DoseStatus.Unmarked -> if (dark) DoseUnmarkedDark else DoseUnmarked
        DoseStatus.Skipped, DoseStatus.Upcoming -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val icon = when (dose.status) {
        DoseStatus.Taken -> R.drawable.ic_check_circle_fill
        DoseStatus.Skipped -> R.drawable.ic_minus_circle_fill
        DoseStatus.Unmarked -> R.drawable.ic_question_fill
        DoseStatus.Upcoming -> R.drawable.ic_clock_fill
    }
    val label = when (dose.status) {
        DoseStatus.Taken -> R.string.today_dose_taken
        DoseStatus.Skipped -> R.string.today_dose_skipped
        DoseStatus.Unmarked -> R.string.today_dose_unmarked
        DoseStatus.Upcoming -> R.string.today_dose_upcoming
    }
    val details = with(dose.dose.schedule) {
        listOfNotNull("${formatAmount(doseAmount)} $doseUnit", instructions).joinToString(" · ")
    }

    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().heightIn(min = 80.dp).padding(16.dp)) {
            Text(dose.dose.at.toLocalTime().toString(), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    listOfNotNull(dose.medication.name, dose.medication.strength).joinToString(" "),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(details, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
                    Text(
                        if (dose.status == DoseStatus.Taken && dose.takenAt != null) {
                            stringResource(R.string.today_taken_at, dose.takenAt.atZone(zone).toLocalTime().truncatedTo(ChronoUnit.MINUTES).toString())
                        } else {
                            stringResource(label)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = color,
                    )
                }
            }
        }
    }
}

@Preview(name = "Açık")
@Preview(name = "Koyu", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun TodayListPreview() {
    val now = Instant.now()
    fun medication(name: String, strength: String?) =
        Medication(id = name, profileId = "p", name = name, strength = strength, form = MedicationForm.Tablet, createdAt = now, updatedAt = now)
    fun dose(medication: Medication, time: LocalTime, status: DoseStatus, takenAt: Instant? = null): TodayDose {
        val schedule = Schedule(
            id = medication.id + time, medicationId = medication.id, startDate = LocalDate.now(), doseAmount = 1.0,
            doseUnit = "tablet", rule = ScheduleRule.Daily(listOf(time)), createdAt = now, updatedAt = now,
        )
        return TodayDose(medication, Dose(schedule, LocalDate.now().atTime(time).atZone(ZoneId.systemDefault())), status, takenAt)
    }
    MediAppTheme {
        Surface {
            TodayList(
                listOf(
                    dose(medication("Beloc", "50 mg"), LocalTime.of(8, 0), DoseStatus.Taken, now),
                    dose(medication("Parol", "500 mg"), LocalTime.of(12, 0), DoseStatus.Skipped),
                    dose(medication("Augmentin", null), LocalTime.of(14, 0), DoseStatus.Unmarked),
                    dose(medication("Vitamin D", null), LocalTime.of(20, 0), DoseStatus.Upcoming),
                ),
                LocalDate.of(2026, 12, 3),
            )
        }
    }
}
