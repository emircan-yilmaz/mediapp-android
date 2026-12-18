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

class MediApp : Application() {
    val database by lazy { Room.databaseBuilder<AppDatabase>(this, "mediapp.db").build() }

    // Created before any account exists; sign-up will have to move the rows to the backend's profile.
    val profileId: String by lazy {
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        prefs.getString(PROFILE_KEY, null) ?: newId().also { prefs.edit(commit = true) { putString(PROFILE_KEY, it) } }
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        createReminderChannels(this)
        // Emits at start and on every medication or appointment change, wherever it's made.
        val dao = database.medicationDao()
        scope.launch {
            combine(dao.medications(), dao.schedules(), database.appointmentDao().all()) { _, _, _ -> }.collect { syncReminders(this@MediApp) }
        }
    }
}

private const val PROFILE_KEY = "profile_id"
