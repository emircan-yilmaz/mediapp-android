package app.mediapp.appointments

import androidx.annotation.StringRes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import app.mediapp.R
import app.mediapp.ui.ChoiceList

@Composable
fun DeleteAppointmentDialog(appointment: Appointment, onDismiss: () -> Unit, onDelete: (later: Boolean) -> Unit) {
    var later by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_title, appointment.title)) },
        text = {
            if (appointment.seriesId == null) {
                Text(stringResource(R.string.delete_appointment_confirm))
            } else {
                ChoiceList(
                    options = listOf(false, true),
                    selected = later,
                    onSelect = { later = it },
                    label = { stringResource(if (it) R.string.delete_this_and_later else R.string.delete_only_this) },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onDelete(later && appointment.seriesId != null) },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.delete)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun SeriesActionDialog(
    @StringRes title: Int,
    titleArg: String,
    @StringRes onlyLabel: Int,
    @StringRes laterLabel: Int,
    @StringRes confirmLabel: Int,
    danger: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (later: Boolean) -> Unit,
) {
    var later by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title, titleArg)) },
        text = {
            ChoiceList(
                options = listOf(false, true),
                selected = later,
                onSelect = { later = it },
                label = { stringResource(if (it) laterLabel else onlyLabel) },
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(later) },
                colors = if (danger) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors(),
            ) { Text(stringResource(confirmLabel)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
