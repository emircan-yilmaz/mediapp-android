package app.mediapp.appointments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mediapp.R
import app.mediapp.medications.dayMonth
import app.mediapp.medications.display
import java.time.LocalDate
import java.time.ZonedDateTime

@Composable
fun AppointmentCard(
    appointment: Appointment,
    time: String,
    onClick: () -> Unit,
    canArchive: Boolean = true,
    onArchiveChange: (archived: Boolean, later: Boolean) -> Unit = { _, _ -> },
    onDelete: (later: Boolean) -> Unit = {},
) {
    val archived = appointment.archivedAt != null
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmArchive by remember { mutableStateOf(false) }
    val danger = MaterialTheme.colorScheme.error

    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Icon(
                    painterResource(R.drawable.ic_calendar_fill),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(appointment.title, style = MaterialTheme.typography.titleMedium)
                Text(time, style = MaterialTheme.typography.bodyMedium)
                appointment.location?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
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
                                if (appointment.seriesId == null) onArchiveChange(!archived, false) else confirmArchive = true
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
    }
    if (confirmDelete) {
        DeleteAppointmentDialog(appointment, onDismiss = { confirmDelete = false }) { later ->
            confirmDelete = false
            onDelete(later)
        }
    }
    if (confirmArchive) {
        SeriesActionDialog(
            title = if (archived) R.string.unarchive_appointment_title else R.string.archive_appointment_title,
            titleArg = appointment.title,
            onlyLabel = if (archived) R.string.unarchive_only_this else R.string.archive_only_this,
            laterLabel = if (archived) R.string.unarchive_this_and_later else R.string.archive_this_and_later,
            confirmLabel = if (archived) R.string.unarchive else R.string.archive,
            onDismiss = { confirmArchive = false },
            onConfirm = { later ->
                confirmArchive = false
                onArchiveChange(!archived, later)
            },
        )
    }
}

// "Yarın · 14:30", "18 Aralık Cuma · 14:30"
@Composable
fun appointmentTime(at: ZonedDateTime, today: LocalDate): String {
    val day = at.toLocalDate()
    val name = when (day) {
        today -> stringResource(R.string.tab_today)
        today.plusDays(1) -> stringResource(R.string.tomorrow)
        else -> "${day.dayMonth()} ${if (day.year == today.year) "" else "${day.year} "}${day.dayOfWeek.display()}"
    }
    return "$name · ${at.toLocalTime().display()}"
}
