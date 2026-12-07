package app.mediapp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mediapp.R
import app.mediapp.doses.DoseStatus
import app.mediapp.doses.PlannedDose
import app.mediapp.medications.formatAmount
import app.mediapp.ui.theme.DoseTaken
import app.mediapp.ui.theme.DoseTakenDark
import app.mediapp.ui.theme.DoseUnmarked
import app.mediapp.ui.theme.DoseUnmarkedDark
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** A planned dose as a card: its time, medication, amount and instructions, and the answer given to it. */
@Composable
fun DoseRow(dose: PlannedDose, zone: ZoneId) {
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
            // Equal-width digits ("tnum"), so the names line up whatever the time is.
            Text(dose.dose.at.toLocalTime().toString(), style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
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
