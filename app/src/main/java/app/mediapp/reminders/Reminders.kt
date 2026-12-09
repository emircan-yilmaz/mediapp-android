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
import app.mediapp.doses.DoseAction
import app.mediapp.doses.DoseEventSource
import app.mediapp.doses.latestByDose
import app.mediapp.doses.takenAt
import app.mediapp.medications.Medication
import app.mediapp.medications.display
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
const val AlarmChannel = "alarm"

/** How long a snoozed dose waits before it rings again. */
val SnoozeFor: Duration = Duration.ofMinutes(10)

/** Plays like an alarm clock: at alarm volume, so it is heard on silent and vibrate too, and through Do Not Disturb wherever alarms are allowed. */
val AlarmAudio: AudioAttributes =
    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

private const val AlarmKey = "reminder_alarm_at"
private const val SnoozedKey = "reminder_snoozed"
private const val SnoozeAtKey = "reminder_snooze_at"

// A dose missed while the phone was off or the app was stopped is still shown if it is this recent.
private val CatchUp = Duration.ofHours(12)

// The alarm, the app starting, a change to medications and an answer can all ask for a sync at the same moment.
private val lock = Mutex()

private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

/** A dose and its medication: what an alarm or a notification shows. */
data class Reminder(val medication: Medication, val dose: Dose) {
    /** "Beloc 50 mg" */
    val title get() = listOfNotNull(medication.name, medication.strength).joinToString(" ")

    /** "08:00 · 1 tablet · tok karnına". The time is written out, since a late reminder comes after it. */
    val details get() = with(dose.schedule) {
        listOfNotNull(dose.at.toLocalTime().display(), "${formatAmount(doseAmount)} $doseUnit", instructions).joinToString(" · ")
    }
}

/**
 * Rings for each dose that has come due and sets the alarm for the next one. There is a single alarm, always at the
 * next dose or snooze. Runs when that alarm goes off, when the app starts, whenever medications change and after an
 * answer, since a dose taken late moves the next ones.
 */
suspend fun syncReminders(app: MediApp) = lock.withLock {
    val dao = app.database.medicationDao()
    val medications = dao.medications().first().filter { it.archivedAt == null }.associateBy { it.id }
    val schedules = dao.schedules().first().filter { it.medicationId in medications }
    val events = app.database.doseEventDao().all().first()
    // An interval dose taken late moves the doses after it; the engine walks the plan from the first dose.
    val takenAt = events.takenAt()
    // A dose already marked on this phone does not ring again, whether its alarm was left behind or it was snoozed.
    val marked = events.latestByDose().filterValues { it.action != DoseAction.Undone }.keys
    fun unmarked(doses: List<Dose>) = doses.filter { (it.schedule.id to it.at.toInstant()) !in marked }
    val zone = ZoneId.systemDefault()
    val now = Instant.now()
    val prefs = prefs(app)
    fun saved(key: String) = prefs.getLong(key, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)
    val alarmAt = saved(AlarmKey)
    val snoozeAt = saved(SnoozeAtKey)

    // The alarm set last time is due: it is going off now, or it came late, or it was lost while the app was stopped.
    // It was set for the first dose after the previous sync, so the doses from its time until now are the ones to ring.
    // When it is not due yet, nothing is waiting, and a past dose of a medication added just now is not reminded.
    val due = if (alarmAt != null && alarmAt <= now) {
        unmarked(dosesBetween(schedules, maxOf(alarmAt, now - CatchUp), now, zone, takenAt))
    } else emptyList()
    // Snoozed doses ring again at their time, or along with any dose that rings before it.
    val ringSnoozed = snoozeAt != null && (snoozeAt <= now || due.isNotEmpty())
    val snoozed = if (ringSnoozed) unmarked(prefs.getStringSet(SnoozedKey, null).orEmpty().mapNotNull { schedules.doseFor(it, zone) }) else emptyList()
    val reminders = (snoozed + due).map { Reminder(medications.getValue(it.schedule.medicationId), it) }
    if (reminders.isNotEmpty()) ring(app, reminders)
    val next = listOfNotNull(nextDoseAfter(schedules, now, zone, takenAt), snoozeAt?.takeUnless { ringSnoozed }).minOrNull()
    setAlarm(app, next)
    prefs.edit {
        if (ringSnoozed) remove(SnoozedKey).remove(SnoozeAtKey)
        if (next == null) remove(AlarmKey) else putLong(AlarmKey, next.toEpochMilli())
    }
}

/** Rings for the doses [keys] name again after [SnoozeFor], or sooner along with any dose that rings before then. */
suspend fun snooze(app: MediApp, keys: Set<String>) {
    lock.withLock {
        prefs(app).edit { putStringSet(SnoozedKey, keys).putLong(SnoozeAtKey, (Instant.now() + SnoozeFor).toEpochMilli()) }
    }
    syncReminders(app)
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

/** A dose as a notification that rings until it is seen: what is left when the alarm screen may not be used. */
fun ringByNotification(context: Context, reminder: Reminder) {
    // From Android 13 on, notifications need the permission that the medications screen asks for.
    if (Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
        return
    }
    val notification = Notification.Builder(context, ReminderChannel)
        .setSmallIcon(R.drawable.ic_pill_fill)
        .setColor(LightColors.primary.toArgb())
        .setContentTitle(reminder.title)
        .setContentText(reminder.details)
        .setWhen(reminder.dose.at.toInstant().toEpochMilli())
        // Android keeps the channel's alarm sound only for the alarm category; any other is played as a plain notification.
        .setCategory(Notification.CATEGORY_ALARM)
        .setContentIntent(openApp(context))
        .setAutoCancel(true)
        .build()
        // Rings again and again until the notification is tapped, swiped away or seen in the pulled-down notification shade.
        // shortcut: no time limit, so a phone left alone keeps ringing; acceptable while this only stands in for the alarm screen.
        .apply { flags = flags or Notification.FLAG_INSISTENT }
    // One notification per dose. The tag names the dose, so showing the same dose again replaces it.
    context.getSystemService(NotificationManager::class.java).notify(reminder.dose.key, 0, notification)
}

/** Opens the app like its icon does: brings it forward if it is open instead of starting a second copy. */
fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
    context,
    0,
    Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    PendingIntent.FLAG_IMMUTABLE,
)

/** The kinds of notification the phone's settings list for the app. Creating them again changes nothing. */
fun createReminderChannels(context: Context) {
    val reminders = NotificationChannel(ReminderChannel, context.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_HIGH)
    reminders.description = context.getString(R.string.reminder_channel_description)
    reminders.setSound(Settings.System.DEFAULT_ALARM_ALERT_URI, AlarmAudio)
    reminders.enableVibration(true)
    // The alarm screen's sound and vibration come from its service, so its notification makes none.
    val alarm = NotificationChannel(AlarmChannel, context.getString(R.string.alarm_channel), NotificationManager.IMPORTANCE_HIGH)
    alarm.description = context.getString(R.string.alarm_channel_description)
    alarm.setSound(null, null)
    context.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(reminders, alarm))
}

/** Woken by the alarm, by the buttons on the alarm's notification, by Android after a restart or a clock change, and when the exact alarm permission is granted. */
class ReminderReceiver : BroadcastReceiver() {
    // Not exported, so only the app and the system reach it; anything but an answer leads to a sync.
    @SuppressLint("UnsafeProtectedBroadcastReceiver")
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as MediApp
        val answer = Answer.entries.find { it.name == intent.action }
        // A receiver is done when onReceive returns; this keeps the app running until the work ends.
        val pending = goAsync()
        app.scope.launch {
            try {
                if (answer == null) {
                    syncReminders(app)
                } else {
                    answerAlarm(app, answer, intent.getStringArrayExtra(KeysExtra).orEmpty().toSet(), DoseEventSource.Notification)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
