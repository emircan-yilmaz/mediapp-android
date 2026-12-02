package app.mediapp.reminders

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.os.Build
import android.provider.Settings
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import app.mediapp.MainActivity
import app.mediapp.MediApp
import app.mediapp.R
import app.mediapp.medications.Medication
import app.mediapp.medications.formatAmount
import app.mediapp.ui.theme.LightColors
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Android keeps a channel's sound as it was first created, so a new sound needs a new id.
const val ReminderChannel = "dose_alarms"

private const val AlarmKey = "reminder_alarm_at"

// A dose missed while the phone was off or the app was stopped is still shown if it is this recent.
private val CatchUp = Duration.ofHours(12)

// The alarm, the app starting and a change to medications can all ask for a sync at the same moment.
private val lock = Mutex()

/**
 * Shows a notification for each dose that has come due and sets the alarm for the next one. There is a single alarm,
 * always at the next dose. Runs when that alarm goes off, when the app starts and whenever medications change.
 */
suspend fun syncReminders(app: MediApp) = lock.withLock {
    val dao = app.database.medicationDao()
    val medications = dao.medications().first().filter { it.archivedAt == null }.associateBy { it.id }
    val schedules = dao.schedules().first().filter { it.medicationId in medications }
    val zone = ZoneId.systemDefault()
    val now = Instant.now()
    val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val alarmAt = prefs.getLong(AlarmKey, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)

    // The alarm set last time is due: it is going off now, or it came late, or it was lost while the app was stopped.
    // It was set for the first dose after the previous sync, so the doses from its time until now are the ones to show.
    // When it is not due yet, nothing is waiting, and a past dose of a medication added just now is not reminded.
    if (alarmAt != null && alarmAt <= now) {
        for (dose in dosesBetween(schedules, maxOf(alarmAt, now - CatchUp), now, zone)) {
            notify(app, medications.getValue(dose.schedule.medicationId), dose)
        }
    }
    val next = nextDoseAfter(schedules, now, zone)
    setAlarm(app, next)
    prefs.edit { if (next == null) remove(AlarmKey) else putLong(AlarmKey, next.toEpochMilli()) }
}

private fun setAlarm(context: Context, at: Instant?) {
    val alarms = context.getSystemService(AlarmManager::class.java)
    // Always the same intent, so setting an alarm replaces the previous one.
    val intent = PendingIntent.getBroadcast(context, 0, Intent(context, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
    when {
        at == null -> alarms.cancel(intent)
        // From Android 12 on, an alarm on the minute needs the user's permission; without it Android may deliver it late.
        Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms() ->
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), intent)
        else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), intent)
    }
}

private fun notify(context: Context, medication: Medication, dose: Dose) {
    // From Android 13 on, notifications need the permission that the medications screen asks for.
    if (Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
        return
    }
    val schedule = dose.schedule
    // Like tapping the app's icon: brings the app forward if it is open instead of starting a second copy.
    val open = Intent(context, MainActivity::class.java)
        .setAction(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val notification = Notification.Builder(context, ReminderChannel)
        .setSmallIcon(R.drawable.ic_pill_fill)
        .setColor(LightColors.primary.toArgb())
        .setContentTitle(listOfNotNull(medication.name, medication.strength).joinToString(" "))
        // "08:00 · 1 tablet · tok karnına". The time is written out, since a late notification comes after it.
        .setContentText(
            listOfNotNull(dose.at.toLocalTime().toString(), "${formatAmount(schedule.doseAmount)} ${schedule.doseUnit}", schedule.instructions)
                .joinToString(" · "),
        )
        .setWhen(dose.at.toInstant().toEpochMilli())
        // Android keeps the channel's alarm sound only for the alarm category; any other is played as a plain notification.
        .setCategory(Notification.CATEGORY_ALARM)
        .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE))
        .setAutoCancel(true)
        .build()
        // Rings again and again until the notification is tapped, swiped away or seen in the pulled-down notification shade.
        // shortcut: no time limit, so a phone left alone keeps ringing; stop it after a few minutes once doses can be snoozed.
        .apply { flags = flags or Notification.FLAG_INSISTENT }
    // One notification per dose. The tag names the dose, so showing the same dose again replaces it.
    context.getSystemService(NotificationManager::class.java).notify("${schedule.id}@${dose.at.toInstant()}", 0, notification)
}

/** The channel the phone's settings list for these notifications. Creating it again changes nothing. */
fun createReminderChannel(context: Context) {
    val channel = NotificationChannel(ReminderChannel, context.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_HIGH)
    channel.description = context.getString(R.string.reminder_channel_description)
    // Like an alarm clock: the phone's alarm sound at alarm volume, so it is heard on silent and vibrate too.
    // Android also lets it through Do Not Disturb wherever alarms are allowed.
    channel.setSound(
        Settings.System.DEFAULT_ALARM_ALERT_URI,
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
    )
    channel.enableVibration(true)
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
}

/** Woken by the alarm, and by Android when the exact alarm permission is granted. Both only need a sync. */
class ReminderReceiver : BroadcastReceiver() {
    // Not exported, and whatever arrives only leads to a sync, so the action is not checked.
    @SuppressLint("UnsafeProtectedBroadcastReceiver")
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as MediApp
        // A receiver is done when onReceive returns; this keeps the app running until the sync ends.
        val pending = goAsync()
        app.scope.launch {
            try {
                syncReminders(app)
            } finally {
                pending.finish()
            }
        }
    }
}
