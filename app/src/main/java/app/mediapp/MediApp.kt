package app.mediapp

import android.app.Application
import androidx.core.content.edit
import androidx.room3.Room
import app.mediapp.data.AppDatabase
import app.mediapp.data.newId
import app.mediapp.reminders.createReminderChannels
import app.mediapp.reminders.syncReminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Lives as long as the app's process, so there is a single database connection for every screen. */
class MediApp : Application() {
    val database by lazy { Room.databaseBuilder<AppDatabase>(this, "mediapp.db").build() }

    /**
     * The person whose medications are kept on this phone. Created once on first use, before any account exists;
     * signing up later will have to move the rows to the profile the backend creates.
     */
    val profileId: String by lazy {
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        prefs.getString(PROFILE_KEY, null) ?: newId().also { prefs.edit(commit = true) { putString(PROFILE_KEY, it) } }
    }

    /** Work that must finish even when no screen is open, such as setting the next reminder. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        createReminderChannels(this)
        // The first values come when the app starts, then one with every change to medications or schedules,
        // wherever it is made: each one sets the reminder alarm again.
        val dao = database.medicationDao()
        scope.launch { combine(dao.medications(), dao.schedules()) { _, _ -> }.collect { syncReminders(this@MediApp) } }
    }
}

private const val PROFILE_KEY = "profile_id"
