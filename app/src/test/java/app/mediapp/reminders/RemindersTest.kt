package app.mediapp.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.os.PowerManager
import androidx.core.content.edit
import app.mediapp.MediApp
import app.mediapp.appointments.Appointment
import app.mediapp.appointments.AppointmentReminder
import app.mediapp.appointments.ReminderKind
import app.mediapp.appointments.delete
import app.mediapp.doses.DoseAction
import app.mediapp.doses.DoseEventSource
import app.mediapp.medications.Medication
import app.mediapp.medications.MedicationForm
import app.mediapp.medications.Schedule
import app.mediapp.medications.delete
import app.mediapp.scheduling.ScheduleRule
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

// The app's own code against Robolectric's alarm and notification services.
@RunWith(RobolectricTestRunner::class)
@Config(application = MediApp::class)
class RemindersTest {
    private val app = RuntimeEnvironment.getApplication() as MediApp
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val zone = ZoneId.systemDefault()

    // A whole minute, like the times in the form.
    private val due = Instant.now().truncatedTo(ChronoUnit.MINUTES)

    @Before
    fun setUp() {
        // Only the tests sync, or the app's own sync could run in between.
        app.scope.coroutineContext.cancelChildren()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @After
    fun tearDown() {
        unanswered.value = emptyList()
        app.database.close()
    }

    @Test
    fun `the alarm is set for the next reminder, and cleared with its appointment`() = runBlocking {
        val appointment = save(appointment(ReminderKind.Alarm).copy(startsAt = due.plus(3, ChronoUnit.HOURS)))
        syncReminders(app)
        assertEquals(due.plus(2, ChronoUnit.HOURS), alarmAt())

        app.database.appointmentDao().delete(appointment)
        syncReminders(app)
        assertNull(alarmAt())
    }

    @Test
    fun `a notification comes once, and goes when the appointment is moved`() = runBlocking {
        val appointment = save(appointment(ReminderKind.Notification))
        fire()

        val shown = notifications.activeNotifications.single().notification
        assertEquals(AppointmentChannel, shown.channelId)
        assertEquals("Göz kontrolü", shown.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(0, shown.flags and Notification.FLAG_INSISTENT)
        assertEquals(Notification.GROUP_ALERT_ALL, shown.groupAlertBehavior)
        assertEquals(emptyList<Reminder>(), unanswered.value)

        notifications.cancelAll()
        syncReminders(app)
        assertEquals(0, notifications.activeNotifications.size)

        fire()
        save(appointment.copy(startsAt = appointment.startsAt.plus(1, ChronoUnit.DAYS)))
        syncReminders(app)
        assertEquals(0, notifications.activeNotifications.size)
    }

    @Test
    fun `an appointment's alarm rings, rings again after a snooze, and stops`() = runBlocking {
        val appointment = save(appointment(ReminderKind.Alarm))
        fire()
        assertEquals(AlarmService::class.java.name, shadowOf(app).nextStartedService.component?.className)
        assertEquals(listOf(appointment.toReminder(zone)), unanswered.value)

        answerAlarm(app, Answer.Snoozed, setOf(appointment.key), DoseEventSource.App)
        assertEquals(emptyList<Reminder>(), unanswered.value)
        assertTrue(alarmAt()!! in Instant.now().plusSeconds(590)..Instant.now().plusSeconds(600))

        settings().edit(commit = true) { putLong("reminder_snooze_at", due.toEpochMilli()) }
        syncReminders(app)
        assertEquals(listOf(appointment.toReminder(zone)), unanswered.value)

        answerAlarm(app, Answer.Dismissed, setOf(appointment.key), DoseEventSource.App)
        assertEquals(emptyList<Reminder>(), unanswered.value)
        assertNull(alarmAt())
    }

    @Test
    fun `a dose and an appointment ring together, and the answer is the dose's`() = runBlocking {
        saveDose()
        val appointment = save(appointment(ReminderKind.Alarm))
        fire()
        assertEquals(listOf("Beloc", "Göz kontrolü"), unanswered.value.map { it.title })

        answerAlarm(app, Answer.Taken, unanswered.value.map { it.key }.toSet(), DoseEventSource.App)

        val event = app.database.doseEventDao().all().first().single()
        assertEquals(listOf("s", due, DoseAction.Taken), listOf(event.scheduleId, event.scheduledFor, event.action))
        assertEquals(emptyList<Reminder>(), unanswered.value)
        assertEquals(appointment, app.database.appointmentDao().appointment(appointment.id))
    }

    // Android mutes the app's own audio in the background, so the channel plays the alarm's sound and vibration.
    @Test
    fun `a locked alarm rings from the channel with the sound and opens the alarm screen`() = runBlocking {
        shadowOf(app.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        save(appointment(ReminderKind.Alarm))
        fire()
        val service = Robolectric.buildService(AlarmService::class.java, shadowOf(app).nextStartedService).create().startCommand(0, 1)
        val ringing = shadowOf(service.get()).lastForegroundNotification
        assertEquals(ReminderChannel, ringing.channelId)
        assertEquals(Notification.FLAG_INSISTENT, ringing.flags and Notification.FLAG_INSISTENT)
        assertNotNull(ringing.fullScreenIntent)

        // Unanswered for ten minutes: the sound stops, the buttons stay on the silent channel.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(10))
        val quiet = notifications.activeNotifications.single().notification
        assertEquals(AlarmChannel, quiet.channelId)
        assertEquals(0, quiet.flags and Notification.FLAG_INSISTENT)
    }

    @Test
    fun `an alarm while the phone is in use stays a heads-up notification`() = runBlocking {
        save(appointment(ReminderKind.Alarm))
        fire()
        val service = Robolectric.buildService(AlarmService::class.java, shadowOf(app).nextStartedService).create().startCommand(0, 1)
        val ringing = shadowOf(service.get()).lastForegroundNotification
        assertEquals(ReminderChannel, ringing.channelId)
        assertEquals(Notification.FLAG_INSISTENT, ringing.flags and Notification.FLAG_INSISTENT)
        assertNull(ringing.fullScreenIntent)
    }

    // Android mutes an app's second sound within a second, and a later one cuts off a ringing alarm.
    @Test
    fun `a notification that comes with an alarm or while one rings is silent`() = runBlocking {
        saveDose()
        save(appointment(ReminderKind.Notification))
        fire()
        assertEquals(listOf("Beloc"), unanswered.value.map { it.title })
        assertEquals(Notification.GROUP_ALERT_SUMMARY, notifications.activeNotifications.single().notification.groupAlertBehavior)

        // The service's notification stays up while it rings.
        notifications.cancelAll()
        Robolectric.buildService(AlarmService::class.java, shadowOf(app).nextStartedService).create().startCommand(0, 1)
        app.database.medicationDao().delete(app.database.medicationDao().medication("m")!!)
        fire()
        val shown = notifications.activeNotifications.single { it.notification.channelId == AppointmentChannel }.notification
        assertEquals(Notification.GROUP_ALERT_SUMMARY, shown.groupAlertBehavior)
    }

    @Test
    fun `when an appointment's alarm and notification are due together only the alarm comes`() = runBlocking {
        val both = listOf(AppointmentReminder(60, ReminderKind.Notification), AppointmentReminder(60, ReminderKind.Alarm))
        save(appointment(ReminderKind.Alarm).copy(reminders = both))
        fire()

        assertEquals(listOf("Göz kontrolü"), unanswered.value.map { it.title })
        assertEquals(0, notifications.activeNotifications.size)
    }

    @Test
    fun `without the exact alarm permission an alarm still rings as a notification`() = runBlocking {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        save(appointment(ReminderKind.Alarm))
        fire()

        val shown = notifications.activeNotifications.single().notification
        assertEquals(ReminderChannel, shown.channelId)
        assertEquals(Notification.FLAG_INSISTENT, shown.flags and Notification.FLAG_INSISTENT)
    }

    // Starts in an hour and reminds an hour before, so it's due now.
    private fun appointment(kind: ReminderKind) = Appointment(
        id = "a", profileId = "p", title = "Göz kontrolü", startsAt = due.plus(1, ChronoUnit.HOURS),
        reminders = listOf(AppointmentReminder(60, kind)), createdAt = due, updatedAt = due,
    )

    private suspend fun saveDose() {
        val time = due.atZone(zone)
        val medication = Medication(id = "m", profileId = "p", name = "Beloc", form = MedicationForm.Tablet, createdAt = due, updatedAt = due)
        val schedule = Schedule(
            id = "s", medicationId = "m", startDate = time.toLocalDate(), doseAmount = 1.0, doseUnit = "tablet",
            rule = ScheduleRule.Daily(listOf(time.toLocalTime())), createdAt = due, updatedAt = due,
        )
        app.database.medicationDao().upsert(medication, listOf(schedule))
    }

    private suspend fun save(appointment: Appointment) = appointment.also { app.database.appointmentDao().upsert(listOf(it)) }

    private fun settings() = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    // As if the alarm had been set for that time and just went off.
    private suspend fun fire() {
        settings().edit(commit = true) { putLong("reminder_alarm_at", due.toEpochMilli()) }
        syncReminders(app)
    }

    private fun alarmAt(): Instant? =
        shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.singleOrNull()?.triggerAtMs?.let(Instant::ofEpochMilli)
}
