package app.mediapp.reminders

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.ServiceCompat
import app.mediapp.MediApp
import app.mediapp.R
import app.mediapp.data.newId
import app.mediapp.doses.DoseAction
import app.mediapp.doses.DoseEvent
import app.mediapp.doses.DoseEventSource
import app.mediapp.ui.theme.LightColors
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/** Doses whose alarm went off and has not been answered yet. The alarm screen shows them; a new alarm adds to them. */
val unanswered = MutableStateFlow<List<Reminder>>(emptyList())

/** What the user said to an alarm. Dismissed is swiping its notification away. */
enum class Answer { Taken, Snoozed, Skipped, Dismissed }

/** The doses an answer from the notification is for, as dose keys. */
const val KeysExtra = "keys"

private const val AlarmNotification = 1

// Like an alarm clock left alone: after this the alarm goes quiet, and its notification stays.
private val RingFor = Duration.ofMinutes(10)

/**
 * Rings for [reminders] as an alarm clock does: the screen turns on over the lock screen, and the sound lasts until an
 * answer, since the app plays it itself. The service that does it may start in the background only for an exact alarm,
 * so without that permission each dose comes as a ringing notification instead.
 */
fun ring(app: MediApp, reminders: List<Reminder>) {
    val notifications = app.getSystemService(NotificationManager::class.java)
    // The alarm can only be stopped from its notification or its screen, so it never rings without them.
    val canRing = notifications.areNotificationsEnabled() &&
        notifications.getNotificationChannel(AlarmChannel)?.importance != NotificationManager.IMPORTANCE_NONE &&
        (Build.VERSION.SDK_INT < 31 || app.getSystemService(AlarmManager::class.java).canScheduleExactAlarms())
    if (canRing) {
        unanswered.update { old -> (old + reminders).distinctBy { it.dose.key } }
        // The alarm's own wake lock ends with its broadcast; this one lasts until the service has started ringing.
        app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mediapp:alarm").acquire(10_000)
        try {
            app.startForegroundService(Intent(app, AlarmService::class.java))
            return
        } catch (e: IllegalStateException) {
            unanswered.update { it - reminders.toSet() }
        }
    }
    reminders.forEach { ringByNotification(app, it) }
}

/** Ends the alarm with the user's answer; a snoozed one rings again later. */
suspend fun answerAlarm(app: MediApp, answer: Answer, keys: Set<String>, source: DoseEventSource) {
    unanswered.value = emptyList()
    app.stopService(Intent(app, AlarmService::class.java))
    app.getSystemService(NotificationManager::class.java).cancel(AlarmNotification)
    when (answer) {
        Answer.Taken, Answer.Skipped -> {
            recordAnswer(app, answer, keys, source)
            // A dose taken late moves an interval's next doses, so the alarm is set again from the new plan.
            syncReminders(app)
        }
        Answer.Snoozed -> snooze(app, keys)
        // Swiping the notification only closes the alarm; the dose stays unmarked.
        Answer.Dismissed -> Unit
    }
}

/** Saves what was answered as dose events. A dose whose schedule is gone, such as a deleted medication's, is skipped. */
private suspend fun recordAnswer(app: MediApp, answer: Answer, keys: Set<String>, source: DoseEventSource) {
    val schedules = app.database.medicationDao().schedules().first()
    val zone = ZoneId.systemDefault()
    val now = Instant.now()
    val events = keys.mapNotNull { schedules.doseFor(it, zone) }.map { dose ->
        DoseEvent(
            id = newId(),
            profileId = app.profileId,
            medicationId = dose.schedule.medicationId,
            scheduleId = dose.schedule.id,
            scheduledFor = dose.at.toInstant(),
            action = if (answer == Answer.Taken) DoseAction.Taken else DoseAction.Skipped,
            occurredAt = now,
            source = source,
            createdAt = now,
        )
    }
    if (events.isNotEmpty()) app.database.doseEventDao().insert(events)
}

/** Keeps the alarm ringing with the app's own sound and vibration, which looking at the phone does not stop. */
class AlarmService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val vibrator by lazy { getSystemService(Vibrator::class.java) }
    private var ringtone: Ringtone? = null
    private var ringing = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Comes again with each new alarm while ringing: the notification then lists every unanswered dose.
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0
        ServiceCompat.startForeground(this, AlarmNotification, alarmNotification(this, unanswered.value, ringing = true), type)
        if (unanswered.value.isEmpty()) {
            // Answered before the service got here.
            stopSelf()
        } else {
            // Only now: from Android 17 on, an app in the background plays sound only from a service in the foreground.
            if (!ringing) startRinging()
            // A new alarm rings for the full time again.
            handler.removeCallbacksAndMessages(null)
            handler.postDelayed(::quiet, RingFor.toMillis())
        }
        return START_NOT_STICKY
    }

    private fun startRinging() {
        ringing = true
        ringtone = RingtoneManager.getRingtone(this, Settings.System.DEFAULT_ALARM_ALERT_URI)?.apply {
            audioAttributes = AlarmAudio
            // shortcut: Android 8 cannot loop a ringtone, so there it plays once; loop it with MediaPlayer if those phones matter.
            if (Build.VERSION.SDK_INT >= 28) isLooping = true
            play()
        }
        val buzz = VibrationEffect.createWaveform(longArrayOf(0, 800, 800), 0)
        if (Build.VERSION.SDK_INT >= 33) {
            vibrator.vibrate(buzz, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(buzz, AlarmAudio)
        }
    }

    // Nobody answered: the alarm goes quiet, and its notification stays with its buttons until one is pressed.
    private fun quiet() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        getSystemService(NotificationManager::class.java).notify(AlarmNotification, alarmNotification(this, unanswered.value, ringing = false))
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        ringtone?.stop()
        vibrator.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

/** While [ringing], the notification opens the alarm screen, over the lock screen too; afterwards it opens the app. */
private fun alarmNotification(context: Context, reminders: List<Reminder>, ringing: Boolean): Notification {
    val keys = reminders.map { it.dose.key }.toTypedArray()
    fun reply(answer: Answer) = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, ReminderReceiver::class.java).setAction(answer.name).putExtra(KeysExtra, keys),
        // Extras do not tell two pending intents apart, so the keys of the last alarm must be replaced.
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    fun button(label: String, answer: Answer) = Notification.Action.Builder(null, label, reply(answer)).build()
    val screen = PendingIntent.getActivity(
        context, 0, Intent(context, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE,
    )
    val one = reminders.singleOrNull()
    return Notification.Builder(context, AlarmChannel)
        .setSmallIcon(R.drawable.ic_pill_fill)
        .setColor(LightColors.primary.toArgb())
        .setContentTitle(one?.title ?: context.getString(R.string.alarm_title))
        .setContentText(one?.details ?: reminders.joinToString("\n") { "${it.title} · ${it.details}" })
        .setStyle(Notification.BigTextStyle())
        .setCategory(Notification.CATEGORY_ALARM)
        .setOnlyAlertOnce(true)
        .setOngoing(ringing)
        .setContentIntent(if (ringing) screen else openApp(context))
        .apply { if (ringing) setFullScreenIntent(screen, true) }
        .setDeleteIntent(reply(Answer.Dismissed))
        .addAction(button(context.getString(R.string.taken), Answer.Taken))
        .addAction(button(context.getString(R.string.snooze, SnoozeFor.toMinutes()), Answer.Snoozed))
        .addAction(button(context.getString(R.string.skip), Answer.Skipped))
        .build()
}
