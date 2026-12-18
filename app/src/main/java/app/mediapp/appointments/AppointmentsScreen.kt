package app.mediapp.appointments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.mediapp.R
import app.mediapp.ui.AddButton
import app.mediapp.ui.theme.MediAppTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun AppointmentsScreen(dao: AppointmentDao, onBack: () -> Unit, onAdd: () -> Unit, onOpen: (String) -> Unit) {
    val appointments by remember(dao) { dao.all() }.collectAsState(initial = null)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.appointments)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_left_bold), stringResource(R.string.back)) }
                },
            )
        },
        floatingActionButton = { AddButton(R.string.add_appointment, onAdd) },
    ) { padding ->
        // null until the first query returns, so the empty message doesn't flash.
        appointments?.let { AppointmentList(it, LocalDate.now(), ZoneId.systemDefault(), Modifier.padding(padding), onOpen) }
    }
}

@Composable
private fun AppointmentList(
    appointments: List<Appointment>,
    today: LocalDate,
    zone: ZoneId,
    modifier: Modifier = Modifier,
    onOpen: (String) -> Unit,
) {
    val (upcoming, past) = appointments.partition { it.dayIn(zone) >= today }
    var showPast by rememberSaveable { mutableStateOf(false) }

    @Composable
    fun Card(appointment: Appointment) =
        AppointmentCard(appointment, appointmentTime(appointment.startsAt.atZone(zone), today)) { onOpen(appointment.id) }

    // Keeps the last row clear of the add button.
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (upcoming.isEmpty()) {
            item { Text(stringResource(R.string.no_upcoming_appointments), style = MaterialTheme.typography.bodyLarge) }
        }
        items(upcoming, key = { it.id }) { Card(it) }
        if (past.isNotEmpty()) {
            item {
                TextButton(onClick = { showPast = !showPast }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(
                        if (showPast) stringResource(R.string.hide_past_appointments) else stringResource(R.string.show_past_appointments, past.size),
                    )
                }
            }
            if (showPast) {
                items(past.asReversed(), key = { it.id }) { Card(it) }
            }
        }
    }
}

@Preview(name = "Açık")
@Preview(name = "Koyu", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AppointmentListPreview() {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.of(2026, 12, 10)
    fun appointment(title: String, location: String?, date: LocalDate) = Appointment(
        id = title, profileId = "p", title = title, location = location, startsAt = date.atTime(14, 30).atZone(zone).toInstant(),
        createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH,
    )
    MediAppTheme {
        Surface {
            AppointmentList(
                listOf(
                    appointment("Kan tahlili", null, today.minusDays(5)),
                    appointment("Göz kontrolü", "Şehir Hastanesi, 2. kat", today.plusDays(1)),
                    appointment("Alerji aşısı", "Aile hekimi", today.plusDays(40)),
                ),
                today,
                zone,
                onOpen = {},
            )
        }
    }
}
