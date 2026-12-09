package app.mediapp.reminders

import android.app.AlarmManager
import android.app.KeyguardManager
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
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update

// Rung but unanswered. The alarm screen shows these; a new alarm adds to them.
val unanswered = MutableStateFlow<List<Reminder>>(emptyList())

// Dismissed means the notification was swiped away.
enum class Answer { Taken, Snoozed, Skipped, Dismissed }

const val KeysExtra = "keys"

// Phone was in use, so the notification plays the sound.
const val SoundFromNotificationExtra = "sound_from_notification"

private const val AlarmNotification = 1

// After this the alarm goes quiet; its notification stays.
private val RingFor = Duration.ofMinutes(10)

// The service can only start in the background for an exact alarm; without it, a ringing notification.
fun ring(app: MediApp, reminders: List<Reminder>) {
    val notifications = app.getSystemService(NotificationManager::class.java)
    // Only its notification or screen can stop it, so never ring without them.
    val canRing = notifications.areNotificationsEnabled() &&
        notifications.getNotificationChannel(AlarmChannel)?.importance != NotificationManager.IMPORTANCE_NONE &&
        (Build.VERSION.SDK_INT < 31 || app.getSystemService(AlarmManager::class.java).canScheduleExactAlarms())
    if (canRing) {
        unanswered.update { old -> (old + reminders).distinctBy { it.dose.key } }
        // Android 17 mutes an app's own audio in the background. In use, the notification's channel plays the sound;
        // locked, the alarm screen is in front and the service plays it.
        val inUse = app.getSystemService(PowerManager::class.java).isInteractive &&
            !app.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        // The broadcast's wake lock ends with onReceive; hold one until the alarm is shown.
        app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mediapp:alarm").acquire(10_000)
        try {
            app.startForegroundService(Intent(app, AlarmService::class.java).putExtra(SoundFromNotificationExtra, inUse))
            return
        } catch (e: IllegalStateException) {
            unanswered.update { it - reminders.toSet() }
        }
    }
    reminders.forEach { ringByNotification(app, it) }
}

suspend fun answerAlarm(app: MediApp, answer: Answer, keys: Set<String>, source: DoseEventSource) {
    when (answer) {
        Answer.Taken, Answer.Skipped -> {
            // Recorded first, so a failed write leaves the alarm ringing for another try.
            recordAnswer(app, answer, keys, source)
            endAlarm(app)
            // A late interval dose shifts the next ones, so reset the alarm.
            syncReminders(app)
        }
        Answer.Snoozed -> {
            endAlarm(app)
            snooze(app, keys)
        }
        // Swiping only closes the alarm; the dose stays unmarked.
        Answer.Dismissed -> endAlarm(app)
    }
}

// No alarm reset needed: marked doses are skipped when it fires. Ends the alarm unless another dose rings with it.
suspend fun answerInApp(app: MediApp, answer: Answer, key: String) {
    recordAnswer(app, answer, setOf(key), DoseEventSource.App)
    val ringing = unanswered.getAndUpdate { reminders -> reminders.filterNot { it.dose.key == key } }
    if (ringing.singleOrNull()?.dose?.key == key) endAlarm(app)
}

private fun endAlarm(app: MediApp) {
    unanswered.value = emptyList()
    app.stopService(Intent(app, AlarmService::class.java))
    app.getSystemService(NotificationManager::class.java).cancel(AlarmNotification)
}

// Skips doses whose schedule is gone, like a deleted medication's.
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

class AlarmService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val vibrator by lazy { getSystemService(Vibrator::class.java) }
    private var ringtone: Ringtone? = null
    private var ringing = false
    private var soundFromNotification = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Called again for each new alarm while ringing; the notification lists every unanswered dose.
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0
        val notifications = getSystemService(NotificationManager::class.java)
        if (!ringing) {
            // Clear the earlier alarm's notification so this one alerts again.
            notifications.cancel(AlarmNotification)
            soundFromNotification = intent?.getBooleanExtra(SoundFromNotificationExtra, false) == true
        }
        ServiceCompat.startForeground(
            this, AlarmNotification, alarmNotification(this, unanswered.value, ringing = true, soundFromNotification), type,
        )
        if (unanswered.value.isEmpty()) {
            // Answered before the service got here.
            stopSelf()
        } else {
            if (!ringing) {
                ringing = true
                // Android 17 only allows background audio from a foreground service.
                if (!soundFromNotification) startRinging()
            }
            // A new alarm rings for the full time again.
            handler.removeCallbacksAndMessages(null)
            handler.postDelayed(::quiet, RingFor.toMillis())
        }
        return START_NOT_STICKY
    }

    private fun startRinging() {
        ringtone = RingtoneManager.getRingtone(this, Settings.System.DEFAULT_ALARM_ALERT_URI)?.apply {
            audioAttributes = AlarmAudio
            // shortcut: Android 8 can't loop a ringtone, so it plays once; use MediaPlayer if those phones matter.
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

    // Unanswered: go quiet, keep the notification and its buttons.
    private fun quiet() {
        // Switch to the silent channel; the screen's ringtone stops with the service.
        val stop = if (soundFromNotification) ServiceCompat.STOP_FOREGROUND_REMOVE else ServiceCompat.STOP_FOREGROUND_DETACH
        ServiceCompat.stopForeground(this, stop)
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

// While ringing it opens the alarm screen, over the lock screen too; afterwards the app.
private fun alarmNotification(
    context: Context,
    reminders: List<Reminder>,
    ringing: Boolean,
    soundFromNotification: Boolean = false,
): Notification {
    val keys = reminders.map { it.dose.key }.toTypedArray()
    fun reply(answer: Answer) = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, ReminderReceiver::class.java).setAction(answer.name).putExtra(KeysExtra, keys),
        // Extras don't make pending intents distinct, so replace the last alarm's keys.
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    fun button(label: String, answer: Answer) = Notification.Action.Builder(null, label, reply(answer)).build()
    val screen = PendingIntent.getActivity(
        context, 0, Intent(context, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE,
    )
    val one = reminders.singleOrNull()
    val builder = Notification.Builder(context, if (soundFromNotification) ReminderChannel else AlarmChannel)
        .setSmallIcon(R.drawable.ic_pill_fill)
        .setColor(LightColors.primary.toArgb())
        .setContentTitle(one?.title ?: context.getString(R.string.alarm_title))
        .setContentText(one?.details ?: reminders.joinToString("\n") { "${it.title} · ${it.details}" })
        .setStyle(Notification.BigTextStyle())
        .setCategory(Notification.CATEGORY_ALARM)
        // Must alert on every alarm, even if an earlier one is still shown.
        .setOnlyAlertOnce(!soundFromNotification)
        .setOngoing(ringing)
        .setContentIntent(if (ringing) screen else openApp(context))
        .setDeleteIntent(reply(Answer.Dismissed))
        .addAction(button(context.getString(R.string.taken), Answer.Taken))
        .addAction(button(context.getString(R.string.snooze, SnoozeFor.toMinutes()), Answer.Snoozed))
        .addAction(button(context.getString(R.string.skip), Answer.Skipped))
    // The alarm screen puts the app in front, where its own sound is allowed.
    if (ringing && !soundFromNotification) builder.setFullScreenIntent(screen, true)
    return builder.build().apply {
        // shortcut: pulling down the shade stops the sound before an answer; fine while the phone is in hand.
        if (ringing && soundFromNotification) flags = flags or Notification.FLAG_INSISTENT
    }
}
