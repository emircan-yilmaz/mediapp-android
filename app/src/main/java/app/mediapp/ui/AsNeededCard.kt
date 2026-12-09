package app.mediapp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.mediapp.R
import app.mediapp.doses.AsNeededMedication
import app.mediapp.medications.display
import app.mediapp.medications.formatAmount
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A medication taken when needed: where its limits stand, and a button that records a dose. Too early, it asks first. */
@Composable
fun AsNeededCard(item: AsNeededMedication, today: LocalDate, zone: ZoneId, saving: Boolean, onTake: () -> Unit) {
    // The earliest time as it was at the tap, so the warning does not change if that time passes while it is open.
    var early by remember { mutableStateOf<Instant?>(null) }
    val take = {
        early = item.status.nextAllowedAt
        if (early == null) onTake()
    }
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        // At the largest text sizes the button goes under the text, or names break mid-word.
        if (LocalDensity.current.fontScale >= 1.3f) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AsNeededInfo(item, today, zone)
                TakeButton(saving, take)
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AsNeededInfo(item, today, zone, Modifier.weight(1f))
                TakeButton(saving, take)
            }
        }
    }
    early?.let { next ->
        AlertDialog(
            onDismissRequest = { early = null },
            title = { Text(stringResource(R.string.as_needed_early_title)) },
            text = { Text(stringResource(R.string.as_needed_early_text, item.medication.name, moment(next, today, zone))) },
            confirmButton = {
                TextButton(onClick = { early = null; onTake() }) { Text(stringResource(R.string.as_needed_take_anyway)) }
            },
            dismissButton = { TextButton(onClick = { early = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun AsNeededInfo(item: AsNeededMedication, today: LocalDate, zone: ZoneId, modifier: Modifier = Modifier) {
    // One element for TalkBack, read as a line.
    Row(
        modifier.semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FormIcon(item.medication.form)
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
    }
}

@Composable
private fun TakeButton(saving: Boolean, onClick: () -> Unit) {
    // Narrower than the default 24 dp sides, so the name keeps more room on small screens.
    Button(
        onClick = onClick,
        enabled = !saving,
        modifier = Modifier.heightIn(min = 52.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(stringResource(R.string.taken), style = MaterialTheme.typography.titleMedium)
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

/** "19:20" today, or "3 Ara 2026 09:00" on another day, so a time never points at the wrong day. */
private fun moment(instant: Instant, today: LocalDate, zone: ZoneId): String {
    val local = instant.atZone(zone)
    val time = local.toLocalTime().display()
    return if (local.toLocalDate() == today) time else "${local.toLocalDate().display()} $time"
}
