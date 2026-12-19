package app.mediapp.appointments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@Composable
fun AppointmentsScreen(dao: AppointmentDao, onBack: () -> Unit, onAdd: () -> Unit, onOpen: (String) -> Unit) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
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
        AppointmentList(dao, today, zone, Modifier.padding(padding), onOpen)
    }
}

@Composable
private fun AppointmentList(
    dao: AppointmentDao,
    today: LocalDate,
    zone: ZoneId,
    modifier: Modifier = Modifier,
    onOpen: (String) -> Unit,
) {
    val todayStart = today.atStartOfDay(zone).toInstant()
    var upcomingLimit by rememberSaveable { mutableIntStateOf(APPOINTMENT_PAGE_SIZE) }
    var pastLimit by rememberSaveable { mutableIntStateOf(APPOINTMENT_PAGE_SIZE) }
    var archiveLimit by rememberSaveable { mutableIntStateOf(APPOINTMENT_PAGE_SIZE) }
    var showPast by rememberSaveable { mutableStateOf(false) }
    var showArchive by rememberSaveable { mutableStateOf(false) }
    var list by remember { mutableStateOf<AppointmentList?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(dao, todayStart, upcomingLimit, pastLimit, archiveLimit) {
        dao.appointmentList(todayStart, upcomingLimit, pastLimit, archiveLimit).collect { list = it }
    }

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

    list?.let { appointments ->
        // Keeps the last row clear of the add button.
        LazyColumn(
            modifier,
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val upcoming = appointments.upcoming
            if (upcoming.total == 0) {
                item { Text(stringResource(R.string.no_upcoming_appointments), style = MaterialTheme.typography.bodyLarge) }
            }
            items(upcoming.rows, key = { it.id }) { Card(it) }
            if (upcoming.rows.size < upcoming.total) {
                item {
                    MoreButton(upcoming.total - upcoming.rows.size) { upcomingLimit += APPOINTMENT_PAGE_SIZE }
                }
            }
            val past = appointments.past
            if (past.total > 0) {
                item {
                    TextButton(
                        onClick = {
                            showPast = !showPast
                            pastLimit = APPOINTMENT_PAGE_SIZE
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            if (showPast) stringResource(R.string.hide_past_appointments) else stringResource(R.string.show_past_appointments, past.total),
                        )
                    }
                }
                if (showPast) {
                    items(past.rows, key = { it.id }) { Card(it) }
                    if (past.rows.size < past.total) {
                        item {
                            MoreButton(past.total - past.rows.size) { pastLimit += APPOINTMENT_PAGE_SIZE }
                        }
                    }
                }
            }
            val archived = appointments.archived
            if (archived.total > 0) {
                item {
                    TextButton(
                        onClick = {
                            showArchive = !showArchive
                            archiveLimit = APPOINTMENT_PAGE_SIZE
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            if (showArchive) stringResource(R.string.hide_archive) else stringResource(R.string.show_appointment_archive, archived.total),
                        )
                    }
                }
                if (showArchive) {
                    items(archived.rows, key = { it.id }) { Card(it) }
                    if (archived.rows.size < archived.total) {
                        item {
                            MoreButton(archived.total - archived.rows.size) { archiveLimit += APPOINTMENT_PAGE_SIZE }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreButton(remaining: Int, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(stringResource(R.string.show_more_appointments, remaining))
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
    val sample = listOf(
        appointment("Kan tahlili", null, today.minusDays(5)),
        appointment("Göz kontrolü", "Şehir Hastanesi, 2. kat", today.plusDays(1)),
        appointment("Alerji aşısı", "Aile hekimi", today.plusDays(40)),
    )
    val dao = object : AppointmentDao {
        override fun all(): Flow<List<Appointment>> = flowOf(sample)
        override suspend fun appointment(id: String): Appointment? = null
        override suspend fun series(seriesId: String): List<Appointment> = emptyList()
        override suspend fun upsert(appointments: List<Appointment>) {}
        override suspend fun deleteSeriesFrom(seriesId: String, from: Instant, now: Instant) {}
        override suspend fun setArchivedSeriesFrom(seriesId: String, from: Instant, archivedAt: Instant?, now: Instant) {}
        override fun upcoming(todayStart: Instant, limit: Int): Flow<List<Appointment>> =
            flowOf(sample.filter { it.archivedAt == null && it.startsAt >= todayStart })
        override fun upcomingTotal(todayStart: Instant): Flow<Int> =
            flowOf(sample.count { it.archivedAt == null && it.startsAt >= todayStart })
        override fun past(todayStart: Instant, limit: Int): Flow<List<Appointment>> =
            flowOf(sample.filter { it.archivedAt == null && it.startsAt < todayStart }.reversed())
        override fun pastTotal(todayStart: Instant): Flow<Int> =
            flowOf(sample.count { it.archivedAt == null && it.startsAt < todayStart })
        override fun archived(limit: Int): Flow<List<Appointment>> =
            flowOf(sample.filter { it.archivedAt != null })
        override fun archivedTotal(): Flow<Int> =
            flowOf(sample.count { it.archivedAt != null })
    }
    MediAppTheme {
        Surface {
            AppointmentList(dao, today, zone, onOpen = {})
        }
    }
}
