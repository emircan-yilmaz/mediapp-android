package app.mediapp.medications

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import app.mediapp.R
import java.time.Instant

/** Archives the medication or brings it back, and returns the saved row. */
suspend fun MedicationDao.setArchived(medication: Medication, archived: Boolean): Medication {
    val now = Instant.now()
    return medication.copy(archivedAt = if (archived) now else null, updatedAt = now).also { upsert(it) }
}

/** Only marks the medication and its schedules as deleted, like the backend does, so sync can tell other devices. */
suspend fun MedicationDao.delete(medication: Medication) {
    val now = Instant.now()
    upsert(medication.copy(deletedAt = now, updatedAt = now), schedulesOf(medication.id).map { it.copy(deletedAt = now, updatedAt = now) })
}

/**
 * The ⋮ button with "archive" and "delete", on the list's cards and in the edit screen's top bar. Rare actions,
 * so they sit behind one button with written labels instead of taking room on every card.
 */
@Composable
fun MedicationMenu(medication: Medication, onArchiveChange: (Boolean) -> Unit, onDelete: () -> Unit) {
    val archived = medication.archivedAt != null
    var open by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val danger = MaterialTheme.colorScheme.error
    // The Box is where the menu opens from.
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_dots_three_vertical_bold), stringResource(R.string.medication_options, medication.name))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(if (archived) R.string.unarchive else R.string.archive), style = MaterialTheme.typography.bodyLarge) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_archive_fill), contentDescription = null) },
                onClick = {
                    open = false
                    onArchiveChange(!archived)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete_medication), style = MaterialTheme.typography.bodyLarge) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_trash_fill), contentDescription = null) },
                colors = MenuDefaults.itemColors(textColor = danger, leadingIconColor = danger),
                onClick = {
                    open = false
                    confirmDelete = true
                },
            )
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_title, medication.name)) },
            text = { Text(stringResource(R.string.delete_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = danger),
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
