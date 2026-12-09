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

/** What keeps reminders from working as they should, the more serious first. */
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

private fun missing(context: Context): Missing? {
    val notifications = context.getSystemService(NotificationManager::class.java)
    return when {
        // A single kind of notification can be turned off too: a long press on one of them offers that.
        !notifications.areNotificationsEnabled() ||
            notifications.notificationChannels.any { it.importance == NotificationManager.IMPORTANCE_NONE } -> Missing.Notifications
        Build.VERSION.SDK_INT >= 31 && !context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() -> Missing.ExactAlarms
        Build.VERSION.SDK_INT >= 34 && !notifications.canUseFullScreenIntent() -> Missing.FullScreen
        // Samsung puts unused apps to sleep, and a sleeping app's alarm can come late. Other phones leave exact alarms
        // alone, so the extra step would only be noise there.
        Build.MANUFACTURER.equals("samsung", ignoreCase = true) &&
            !context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) -> Missing.Battery
        else -> null
    }
}

/** Whether a reminder reaches the user at all: notifications are on, though without the rest it may come late or without its screen. */
fun remindersOn(context: Context) = missing(context) != Missing.Notifications

// Each page is opened only on the Android versions that have it, as missing() decides.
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

/**
 * Asks for what reminders need: notifications, then (from Android 12 on) alarms on the minute, then (from Android 14 on)
 * the alarm screen, and on Samsung the battery setting that keeps the app out of sleep. Shown only while something is
 * missing. All can be changed in the phone's settings, so they are checked again each time the app comes back to the
 * screen.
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
    // One tap goes through everything missing: each settings page is followed by the next one. A page left without
    // its permission ends the walk, or it would open again and again. Left to more taps, the card only changes its
    // words, and a tap looks like it did nothing.
    var opened by rememberSaveable { mutableStateOf<Missing?>(null) }
    lateinit var openSettings: ActivityResultLauncher<Intent>
    fun open(page: Missing) {
        opened = page
        openSettings.launch(page.settings(context))
    }
    // The settings pages return no result: the callback only says the user is back. The battery page is left to a tap
    // of its own, so the card can explain what to change there before it opens.
    openSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        missing(context)?.takeIf { it != opened && it != Missing.Battery }?.let(::open)
    }
    val askForNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        when {
            // The battery page waits for a tap of its own, like the settings callback above.
            granted -> missing(context)?.takeIf { it != Missing.Battery }?.let(::open)
            // After two refusals Android stops asking and refuses on its own; then only the settings page is left.
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == false -> open(Missing.Notifications)
        }
    }
    val page = missing ?: return
    PermissionCard(page.title, page.text, page.action) {
        val notAsked = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        // Granted but still off means notifications were turned off in settings, where only the user can turn them on.
        if (page == Missing.Notifications && notAsked) askForNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) else open(page)
    }
}

@Composable
private fun PermissionCard(@StringRes title: Int, @StringRes text: Int, @StringRes action: Int, onAllow: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.padding(top = 16.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onAllow, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(action)) }
        }
    }
}
