package app.mediapp.reminders

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.mediapp.R
import app.mediapp.appointments.ReminderKind

private enum class Missing(
    @StringRes val title: Int,
    @StringRes val text: Int,
    @StringRes val action: Int = R.string.allow,
) {
    Notifications(R.string.notifications_off_title, R.string.notifications_off_text),
    ExactAlarms(R.string.exact_alarms_off_title, R.string.exact_alarms_off_text),
    FullScreen(R.string.full_screen_off_title, R.string.full_screen_off_text),
    Battery(R.string.battery_off_title, R.string.battery_off_text, R.string.open_settings),
}

private val ReminderKind.channels get() = when (this) {
    ReminderKind.Alarm -> listOf(AlarmChannel, ReminderChannel)
    ReminderKind.Notification -> listOf(AppointmentChannel)
}

private fun missing(context: Context, kinds: Set<ReminderKind>): Missing? {
    val notifications = context.getSystemService(NotificationManager::class.java)
    return when {
        // A single channel can be turned off too (long press on a notification).
        !notifications.areNotificationsEnabled() || kinds.flatMap { it.channels }.any {
            notifications.getNotificationChannel(it)?.importance == NotificationManager.IMPORTANCE_NONE
        } -> Missing.Notifications
        Build.VERSION.SDK_INT >= 31 && !context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() -> Missing.ExactAlarms
        Build.VERSION.SDK_INT >= 34 && ReminderKind.Alarm in kinds && !notifications.canUseFullScreenIntent() -> Missing.FullScreen
        // Samsung puts unused apps to sleep, which delays their alarms. Other phones don't need this step.
        Build.MANUFACTURER.equals("samsung", ignoreCase = true) &&
            !context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) -> Missing.Battery
        else -> null
    }
}

// For doses. Notifications are enough to be reminded; the rest only affects timing and the alarm screen.
fun remindersOn(context: Context) = missing(context, setOf(ReminderKind.Alarm)) != Missing.Notifications

// missing() only returns pages the running Android version has.
@SuppressLint("InlinedApi")
private fun Missing.settings(context: Context): Intent {
    val app = Uri.fromParts("package", context.packageName, null)
    return when (this) {
        Missing.Notifications -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        Missing.ExactAlarms -> Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, app)
        Missing.FullScreen -> Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, app)
        Missing.Battery -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)
    }
}

// Shown while something is missing; rechecked on resume since any of it can change in settings.
@Composable
fun ReminderPermissionCard(modifier: Modifier = Modifier, kinds: Set<ReminderKind> = setOf(ReminderKind.Alarm)) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var missing by remember(kinds) { mutableStateOf(missing(context, kinds)) }
    LifecycleResumeEffect(kinds) {
        missing = missing(context, kinds)
        onPauseOrDispose {}
    }
    // One tap walks through every missing page. One left unchanged ends the walk, or it would keep reopening.
    var opened by rememberSaveable { mutableStateOf<Missing?>(null) }
    lateinit var openSettings: ActivityResultLauncher<Intent>
    fun open(page: Missing) {
        opened = page
        openSettings.launch(page.settings(context))
    }
    // Settings pages return no result. Battery waits for its own tap so the card can explain it first.
    openSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        missing(context, kinds)?.takeIf { it != opened && it != Missing.Battery }?.let(::open)
    }
    val askForNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        when {
            // Battery waits for its own tap, see above.
            granted -> missing(context, kinds)?.takeIf { it != Missing.Battery }?.let(::open)
            // After two refusals Android stops asking, so fall back to the settings page.
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == false -> open(Missing.Notifications)
        }
    }
    val page = missing ?: return
    PermissionCard(page.title, page.text, page.action, modifier) {
        val notAsked = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        // Granted but off: turned off in settings, where only the user can turn it back on.
        if (page == Missing.Notifications && notAsked) askForNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) else open(page)
    }
}

@Composable
private fun PermissionCard(@StringRes title: Int, @StringRes text: Int, @StringRes action: Int, modifier: Modifier, onAllow: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = modifier) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onAllow, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(action)) }
        }
    }
}
