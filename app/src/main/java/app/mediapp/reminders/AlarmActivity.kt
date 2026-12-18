package app.mediapp.reminders

import android.database.SQLException
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.mediapp.AppTheme
import app.mediapp.MediApp
import app.mediapp.R
import app.mediapp.doses.DoseEventSource
import app.mediapp.savedThemeMode
import app.mediapp.ui.FailedDialog
import app.mediapp.ui.theme.MediAppTheme
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        // So the screen is on when the phone is picked up.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val app = application as MediApp
        val themeMode = savedThemeMode(this)
        var reminders by mutableStateOf(unanswered.value)
        setContent {
            var failed by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            // Closes once answered here, from the notification or by a swipe. The last ones stay on screen meanwhile.
            LaunchedEffect(Unit) {
                unanswered.takeWhile { it.isNotEmpty() }.collect { reminders = it }
                finish()
            }
            AppTheme(themeMode) {
                AlarmScreen(reminders) { answer ->
                    val keys = reminders.map { it.key }.toSet()
                    scope.launch {
                        try {
                            // App scope, so the screen closing as the alarm ends doesn't cancel the work.
                            app.scope.async { answerAlarm(app, answer, keys, DoseEventSource.App) }.await()
                        } catch (_: SQLException) {
                            failed = true
                        }
                    }
                }
                if (failed) FailedDialog { failed = false }
            }
        }
    }
}

@Composable
private fun AlarmScreen(reminders: List<Reminder>, onAnswer: (Answer) -> Unit) {
    val hasDose = reminders.any { !it.isAppointment }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // Doses first; the buttons are about them.
                reminders.sortedBy { it.isAppointment }.groupBy { it.alarmTitle }.forEach { (title, group) ->
                    Text(stringResource(title), style = MaterialTheme.typography.headlineSmall)
                    group.forEach {
                        Column {
                            Text(it.title, style = MaterialTheme.typography.headlineMedium)
                            Text(it.details, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            // Big buttons, Aldım most prominent: often read without glasses.
            Button(onClick = { onAnswer(if (hasDose) Answer.Taken else Answer.Dismissed) }, Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
                Text(stringResource(if (hasDose) R.string.taken else R.string.ok), style = MaterialTheme.typography.titleLarge)
            }
            FilledTonalButton(onClick = { onAnswer(Answer.Snoozed) }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.snooze, SnoozeFor.toMinutes()), style = MaterialTheme.typography.titleMedium)
            }
            if (hasDose) {
                TextButton(onClick = { onAnswer(Answer.Skipped) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.skip), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Preview(name = "Açık")
@Preview(name = "Koyu", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AlarmScreenPreview() {
    MediAppTheme {
        AlarmScreen(
            listOf(
                Reminder("1", "Beloc 50 mg", "08:00 · 1 tablet · tok karnına", Instant.EPOCH),
                Reminder("2", "Göz kontrolü", "11 Aralık Cuma · 10:00\nŞehir Hastanesi", Instant.EPOCH, isAppointment = true),
            ),
            onAnswer = {},
        )
    }
}
