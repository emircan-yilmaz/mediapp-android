package app.mediapp

import android.app.Application
import androidx.core.content.edit
import androidx.room3.Room
import app.mediapp.account.Account
import app.mediapp.data.AppDatabase
import app.mediapp.data.newId
import app.mediapp.reminders.createReminderChannels
import app.mediapp.reminders.syncReminders
import app.mediapp.sync.Sync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MediApp : Application() {
    val database by lazy { Room.databaseBuilder<AppDatabase>(this, "mediapp.db").build() }

    // This phone's profile; sync takes the account's profile from the URL, so the two may differ.
    val profileId: String by lazy {
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        prefs.getString(PROFILE_KEY, null) ?: newId().also { prefs.edit(commit = true) { putString(PROFILE_KEY, it) } }
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val account by lazy { Account(this) }
    val sync by lazy { Sync(this) }

    override fun onCreate() {
        super.onCreate()
        createReminderChannels(this)
        // Emits at start and on every medication or appointment change, wherever it's made.
        val dao = database.medicationDao()
        scope.launch {
            combine(dao.medications(), dao.schedules(), database.appointmentDao().all()) { _, _, _ -> }.collect { syncReminders(this@MediApp) }
        }
        sync.start(scope)
    }
}

private const val PROFILE_KEY = "profile_id"
