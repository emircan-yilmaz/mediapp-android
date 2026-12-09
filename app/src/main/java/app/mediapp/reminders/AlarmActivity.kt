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
import androidx.compose.runtime.collectAsState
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
import app.mediapp.medications.Medication
import app.mediapp.medications.MedicationForm
import app.mediapp.medications.Schedule
import app.mediapp.savedThemeMode
import app.mediapp.scheduling.ScheduleRule
import app.mediapp.ui.FailedDialog
import app.mediapp.ui.theme.MediAppTheme
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlinx.coroutines.async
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
        setContent {
            val reminders by unanswered.collectAsState()
            var failed by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            // Answered here, from the notification or by a swipe.
            LaunchedEffect(reminders.isEmpty()) { if (reminders.isEmpty()) finish() }
            AppTheme(themeMode) {
                AlarmScreen(reminders) { answer ->
                    val keys = reminders.map { it.dose.key }.toSet()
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
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.alarm_title), style = MaterialTheme.typography.headlineSmall)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                reminders.forEach {
                    Column {
                        Text(it.title, style = MaterialTheme.typography.headlineMedium)
                        Text(it.details, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            // Big buttons, Aldım most prominent: often read without glasses.
            Button(onClick = { onAnswer(Answer.Taken) }, Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
                Text(stringResource(R.string.taken), style = MaterialTheme.typography.titleLarge)
            }
            FilledTonalButton(onClick = { onAnswer(Answer.Snoozed) }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.snooze, SnoozeFor.toMinutes()), style = MaterialTheme.typography.titleMedium)
            }
            TextButton(onClick = { onAnswer(Answer.Skipped) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.skip), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Preview(name = "Açık")
@Preview(name = "Koyu", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AlarmScreenPreview() {
    val now = Instant.now()
    fun reminder(name: String, strength: String?, instructions: String?) = Reminder(
        Medication(id = name, profileId = "p", name = name, strength = strength, form = MedicationForm.Tablet, createdAt = now, updatedAt = now),
        Dose(
            Schedule(
                id = name, medicationId = name, startDate = LocalDate.now(), doseAmount = 1.0, doseUnit = "tablet", instructions = instructions,
                rule = ScheduleRule.Daily(listOf(LocalTime.of(8, 0))), createdAt = now, updatedAt = now,
            ),
            ZonedDateTime.now().with(LocalTime.of(8, 0)),
        ),
    )
    MediAppTheme {
        AlarmScreen(listOf(reminder("Beloc", "50 mg", "tok karnına"), reminder("Parol", "500 mg", null)), onAnswer = {})
    }
}
