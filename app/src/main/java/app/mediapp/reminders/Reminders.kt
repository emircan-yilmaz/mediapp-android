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
import android.database.SQLException
import android.media.AudioAttributes
import android.os.Build
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import app.mediapp.MainActivity
import app.mediapp.MediApp
import app.mediapp.R
import app.mediapp.appointments.ReminderKind
import app.mediapp.doses.DoseAction
import app.mediapp.doses.DoseEventSource
import app.mediapp.doses.latestByDose
import app.mediapp.doses.takenAt
import app.mediapp.medications.Medication
import app.mediapp.medications.display
import app.mediapp.medications.doseDetails
import app.mediapp.ui.theme.LightColors
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Android keeps a channel's first sound, so a new sound needs a new id.
const val ReminderChannel = "dose_alarms"
const val AlarmChannel = "alarm"
const val AppointmentChannel = "appointments"

val SnoozeFor: Duration = Duration.ofMinutes(10)

// Alarm volume: heard on silent and vibrate, and through Do Not Disturb when alarms are allowed.
val AlarmAudio: AudioAttributes =
    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

private const val AlarmKey = "reminder_alarm_at"
private const val SnoozedKey = "reminder_snoozed"
private const val SnoozeAtKey = "reminder_snooze_at"

// A dose missed while the phone was off still rings if it's this recent.
private val CatchUp = Duration.ofHours(12)

// Alarm, app start, medication and appointment changes and answers can all sync at once.
private val lock = Mutex()

private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

// A dose or an appointment, as it's shown when it rings.
data class Reminder(val key: String, val title: String, val details: String, val at: Instant, val isAppointment: Boolean = false)

@get:StringRes
val Reminder.alarmTitle get() = if (isAppointment) R.string.appointment_alarm_title else R.string.alarm_title

// "Beloc 50 mg", "08:00 · 1 tablet · tok karnına". The time is shown since a reminder can come late.
fun Dose.toReminder(medication: Medication) = Reminder(
    key,
    title = listOfNotNull(medication.name, medication.strength).joinToString(" "),
    details = "${at.toLocalTime().display()} · ${schedule.doseDetails}",
    at.toInstant(),
)

// One alarm at a time, always at the next dose, appointment reminder or snooze.
suspend fun syncReminders(app: MediApp) = lock.withLock {
    val dao = app.database.medicationDao()
    val medications = dao.medications().first().filter { it.archivedAt == null }.associateBy { it.id }
    val schedules = dao.schedules().first().filter { it.medicationId in medications }
    val appointments = app.database.appointmentDao().all().first().filter { it.archivedAt == null }
    val events = app.database.doseEventDao().all().first()
    // Late interval doses shift the ones after them.
    val takenAt = events.takenAt()
    // Marked doses don't ring, whether left behind or snoozed.
    val marked = events.latestByDose().filterValues { it.action != DoseAction.Undone }.keys
    fun unmarked(doses: List<Dose>) = doses.filter { (it.schedule.id to it.at.toInstant()) !in marked }
    val zone = ZoneId.systemDefault()
    val now = Instant.now()
    val prefs = prefs(app)
    fun saved(key: String) = prefs.getLong(key, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)
    val snoozeAt = saved(SnoozeAtKey)

    // The last alarm is due (firing now, late, or lost while the app was stopped), so ring what came between its time
    // and now. If it isn't due, a past dose of a medication added just now isn't rung.
    val from = saved(AlarmKey)?.takeIf { it <= now }
    val doses = if (from == null) emptyList() else unmarked(dosesBetween(schedules, maxOf(from, now - CatchUp), now, zone, takenAt))
    fun reminded(kind: ReminderKind) = if (from == null) emptyList() else appointments.remindedBetween(from, now, kind)
    fun reminder(dose: Dose) = dose.toReminder(medications.getValue(dose.schedule.medicationId))
    val alarms = reminded(ReminderKind.Alarm)
    val due = doses.map(::reminder) + alarms.map { it.toReminder(zone) }
    // Snoozed ones ring at their time, or along with anything that rings before it.
    val ringSnoozed = snoozeAt != null && (snoozeAt <= now || due.isNotEmpty())
    val keys = if (ringSnoozed) prefs.getStringSet(SnoozedKey, null).orEmpty() else emptySet()
    val snoozed = unmarked(keys.mapNotNull { schedules.doseFor(it, zone) }).map(::reminder) +
        appointments.filter { it.key in keys }.map { it.toReminder(zone) }
    val reminders = snoozed + due
    if (reminders.isNotEmpty()) ring(app, reminders)
    val notifications = app.getSystemService(NotificationManager::class.java)
    val shown = notifications.activeNotifications
    // Notifications of moved and deleted appointments still show the old time.
    shown.filter { it.notification.channelId == AppointmentChannel && appointments.none { a -> a.key == it.tag } }
        .forEach { notifications.cancel(it.tag, it.id) }
    // Android mutes an app's second sound within a second, and a later one cuts off a ringing alarm. Only that is ongoing.
    val ringing = reminders.isNotEmpty() || shown.any { it.isOngoing }
    (reminded(ReminderKind.Notification) - alarms).forEach { notify(app, it.toReminder(zone), ReminderKind.Notification, silent = ringing) }
    val next = listOfNotNull(
        nextDoseAfter(schedules, now, zone, takenAt),
        appointments.nextReminderAfter(now),
        snoozeAt?.takeUnless { ringSnoozed },
    ).minOrNull()
    setAlarm(app, next)
    prefs.edit {
        if (ringSnoozed) remove(SnoozedKey).remove(SnoozeAtKey)
        if (next == null) remove(AlarmKey) else putLong(AlarmKey, next.toEpochMilli())
    }
}

// Rings again after SnoozeFor, or sooner with anything that rings before then.
suspend fun snooze(app: MediApp, keys: Set<String>) {
    lock.withLock {
        prefs(app).edit { putStringSet(SnoozedKey, keys).putLong(SnoozeAtKey, (Instant.now() + SnoozeFor).toEpochMilli()) }
    }
    syncReminders(app)
}

private fun setAlarm(context: Context, at: Instant?) {
    val alarms = context.getSystemService(AlarmManager::class.java)
    // Same intent every time, so a new alarm replaces the old one.
    val intent = PendingIntent.getBroadcast(context, 0, Intent(context, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
    when {
        at == null -> alarms.cancel(intent)
        // Android 12+: exact alarms need permission, otherwise they may come late.
        Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms() ->
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), intent)
        else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), intent)
    }
}

// The alarm kind is the fallback for when the alarm screen can't be used; it keeps ringing. The other comes once.
fun notify(context: Context, reminder: Reminder, kind: ReminderKind, silent: Boolean = false) {
    // Android 13+: needs the permission the reminder card asks for.
    if (Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
        return
    }
    val alarm = kind == ReminderKind.Alarm
    val builder = Notification.Builder(context, if (alarm) ReminderChannel else AppointmentChannel)
        .setSmallIcon(if (reminder.isAppointment) R.drawable.ic_calendar_fill else R.drawable.ic_pill_fill)
        .setColor(LightColors.primary.toArgb())
        .setContentTitle(reminder.title)
        .setContentText(reminder.details)
        .setStyle(Notification.BigTextStyle())
        .setWhen(reminder.at.toEpochMilli())
        // Only the alarm category keeps the channel's alarm sound.
        .setCategory(if (alarm) Notification.CATEGORY_ALARM else Notification.CATEGORY_REMINDER)
        .setContentIntent(openApp(context))
        .setAutoCancel(true)
    // What NotificationCompat's setSilent does.
    if (silent) builder.setGroup("silent").setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
    val notification = builder.build()
    // Rings until tapped, swiped or seen in the shade.
    // shortcut: no time limit, so an unattended phone keeps ringing; fine while this is only a fallback.
    if (alarm) notification.flags = notification.flags or Notification.FLAG_INSISTENT
    // One per dose or appointment; the tag is its key, so showing it again replaces it.
    context.getSystemService(NotificationManager::class.java).notify(reminder.key, 0, notification)
}

// Like the launcher icon: brings an open app forward instead of starting another.
fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
    context,
    0,
    Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    PendingIntent.FLAG_IMMUTABLE,
)

// Creating a channel again only updates its name and description.
fun createReminderChannels(context: Context) {
    val reminders = NotificationChannel(ReminderChannel, context.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_HIGH)
    reminders.description = context.getString(R.string.reminder_channel_description)
    reminders.setSound(Settings.System.DEFAULT_ALARM_ALERT_URI, AlarmAudio)
    reminders.enableVibration(true)
    // The ringing notification is on ReminderChannel, which plays the sound; this one is for after it goes quiet.
    val alarm = NotificationChannel(AlarmChannel, context.getString(R.string.alarm_channel), NotificationManager.IMPORTANCE_HIGH)
    alarm.description = context.getString(R.string.alarm_channel_description)
    alarm.setSound(null, null)
    val appointments = NotificationChannel(AppointmentChannel, context.getString(R.string.appointment_channel), NotificationManager.IMPORTANCE_HIGH)
    appointments.description = context.getString(R.string.appointment_channel_description)
    appointments.enableVibration(true)
    context.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(reminders, alarm, appointments))
}

// Alarm, notification buttons, boot, clock changes and the exact alarm permission all land here.
class ReminderReceiver : BroadcastReceiver() {
    // Not exported. Anything but an answer leads to a sync.
    @SuppressLint("UnsafeProtectedBroadcastReceiver")
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as MediApp
        val answer = Answer.entries.find { it.name == intent.action }
        // Keeps the process alive past onReceive until the work ends.
        val pending = goAsync()
        app.scope.launch {
            try {
                if (answer == null) {
                    syncReminders(app)
                } else {
                    try {
                        answerAlarm(app, answer, intent.getStringArrayExtra(KeysExtra).orEmpty().toSet(), DoseEventSource.Notification)
                    } catch (_: SQLException) {
                        // Not saved; the alarm keeps ringing, so it can be answered again.
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
