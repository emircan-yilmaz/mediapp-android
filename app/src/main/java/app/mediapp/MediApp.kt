package app.mediapp

import android.app.Application
import androidx.core.content.edit
import androidx.room3.Room
import app.mediapp.data.AppDatabase
import app.mediapp.data.newId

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
}

private const val PROFILE_KEY = "profile_id"
