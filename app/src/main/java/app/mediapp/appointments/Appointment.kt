package app.mediapp.appointments

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ReminderKind {
    @SerialName("alarm") Alarm,
    @SerialName("notification") Notification,
}

// Stored as JSON, in the same form as the backend.
@Serializable
data class AppointmentReminder(val minutesBefore: Int, val kind: ReminderKind)

// Mirrors the backend's appointments. Deletes are soft.
@Entity(tableName = "appointments")
data class Appointment(
    @PrimaryKey val id: String,
    val profileId: String,
    // The id of the series' first appointment; null outside a series.
    val seriesId: String? = null,
    val title: String,
    val location: String? = null,
    val notes: String? = null,
    val startsAt: Instant,
    @ColumnInfo(defaultValue = "[]") val reminders: List<AppointmentReminder> = emptyList(),
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
    // Archived appointments leave the calendar but keep their history.
    val archivedAt: Instant? = null,
    val serverUpdatedAt: Instant? = null,
)

fun Appointment.dayIn(zone: ZoneId): LocalDate = startsAt.atZone(zone).toLocalDate()

fun List<Appointment>.active(): List<Appointment> = filter { it.archivedAt == null }

// All of today's, so one that just started stays in view; without any, the next one.
fun List<Appointment>.nearest(today: LocalDate, zone: ZoneId): List<Appointment> {
    val upcoming = filter { it.dayIn(zone) >= today }
    return upcoming.filter { it.dayIn(zone) == today }.ifEmpty { upcoming.take(1) }
}
