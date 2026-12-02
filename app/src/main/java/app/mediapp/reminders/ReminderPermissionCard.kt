package app.mediapp.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.mediapp.R

/** What keeps reminders from working as they should, the more serious first. */
private enum class Missing { Notifications, ExactAlarms }

private fun missing(context: Context): Missing? {
    val notifications = context.getSystemService(NotificationManager::class.java)
    return when {
        // The channel alone can be turned off too: a long press on one of its notifications offers that.
        !notifications.areNotificationsEnabled() ||
            notifications.getNotificationChannel(ReminderChannel)?.importance == NotificationManager.IMPORTANCE_NONE -> Missing.Notifications
        Build.VERSION.SDK_INT >= 31 && !context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() -> Missing.ExactAlarms
        else -> null
    }
}

private fun notificationSettings(context: Context) =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

/**
 * Asks for what reminders need, one thing at a time: notifications, then (from Android 12 on) alarms on the minute.
 * Shown only while something is missing. Both can be changed in the phone's settings, so they are checked again
 * each time the app comes back to the screen.
 */
@Composable
fun ReminderPermissionCard() {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var missing by remember { mutableStateOf(missing(context)) }
    LifecycleResumeEffect(Unit) {
        missing = missing(context)
        onPauseOrDispose {}
    }
    // Opened as soon as notifications are on. Left to a second tap, the card only changed its words and the first tap
    // looked like it did nothing.
    fun askForExactAlarms() {
        if (Build.VERSION.SDK_INT >= 31 && missing(context) == Missing.ExactAlarms) {
            context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null)))
        }
    }
    // The settings page returns no result: the callback only says the user is back.
    val openNotificationSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { askForExactAlarms() }
    val askForNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        when {
            granted -> askForExactAlarms()
            // After two refusals Android stops asking and refuses on its own; then only the settings page is left.
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == false ->
                openNotificationSettings.launch(notificationSettings(context))
        }
    }
    when (missing) {
        Missing.Notifications -> PermissionCard(R.string.notifications_off_title, R.string.notifications_off_text) {
            val granted = Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            // Granted but still off means notifications were turned off in settings, where only the user can turn them on.
            if (granted) openNotificationSettings.launch(notificationSettings(context)) else askForNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        Missing.ExactAlarms -> PermissionCard(R.string.exact_alarms_off_title, R.string.exact_alarms_off_text) { askForExactAlarms() }
        null -> {}
    }
}

@Composable
private fun PermissionCard(@StringRes title: Int, @StringRes text: Int, onAllow: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.padding(top = 16.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onAllow, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.allow)) }
        }
    }
}
