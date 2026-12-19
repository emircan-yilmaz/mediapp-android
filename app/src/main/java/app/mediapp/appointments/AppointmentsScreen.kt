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
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.launch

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
        appointments?.let { AppointmentList(it, LocalDate.now(), ZoneId.systemDefault(), Modifier.padding(padding), onOpen, dao) }
    }
}

@Composable
private fun AppointmentList(
    appointments: List<Appointment>,
    today: LocalDate,
    zone: ZoneId,
    modifier: Modifier = Modifier,
    onOpen: (String) -> Unit,
    dao: AppointmentDao,
) {
    val active = appointments.active()
    val archived = appointments.filter { it.archivedAt != null }
    val (upcoming, past) = active.partition { it.dayIn(zone) >= today }
    var showPast by rememberSaveable { mutableStateOf(false) }
    var showArchive by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    @Composable
    fun Card(appointment: Appointment) {
        AppointmentCard(
            appointment = appointment,
            time = appointmentTime(appointment.startsAt.atZone(zone), today),
            onClick = { onOpen(appointment.id) },
            canArchive = appointment.dayIn(zone) >= today,
            onArchiveChange = { archived, later ->
                scope.launch { dao.archive(appointment, archived, later) }
            },
            onDelete = { later ->
                scope.launch {
                    if (later && appointment.seriesId != null) {
                        dao.deleteSeriesFrom(appointment.seriesId, appointment.startsAt, Instant.now())
                    } else {
                        dao.delete(appointment)
                    }
                }
            },
        )
    }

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
        if (archived.isNotEmpty()) {
            item {
                TextButton(onClick = { showArchive = !showArchive }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(
                        if (showArchive) stringResource(R.string.hide_archive) else stringResource(R.string.show_appointment_archive, archived.size),
                    )
                }
            }
            if (showArchive) {
                items(archived.asReversed(), key = { it.id }) { Card(it) }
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
                dao = object : AppointmentDao {
                    override fun all(): kotlinx.coroutines.flow.Flow<List<Appointment>> = kotlinx.coroutines.flow.flowOf(emptyList())
                    override suspend fun appointment(id: String): Appointment? = null
                    override suspend fun series(seriesId: String): List<Appointment> = emptyList()
                    override suspend fun upsert(appointments: List<Appointment>) {}
                    override suspend fun deleteSeriesFrom(seriesId: String, from: Instant, now: Instant) {}
                    override suspend fun setArchivedSeriesFrom(seriesId: String, from: Instant, archivedAt: Instant?, now: Instant) {}
                }
            )
        }
    }
}
