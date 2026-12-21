@file:UseSerializers(InstantIso::class, LocalDateIso::class)

package app.mediapp.sync

import app.mediapp.appointments.Appointment
import app.mediapp.appointments.AppointmentReminder
import app.mediapp.doses.DoseEvent
import app.mediapp.medications.Medication
import app.mediapp.medications.Schedule
import app.mediapp.scheduling.ScheduleRule
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json

// The API's rows (backend: Features/Sync/SyncContracts.cs); the profile comes from the URL.
@Serializable
data class Changes(
    val medications: List<MedicationRow> = emptyList(),
    val schedules: List<ScheduleRow> = emptyList(),
    val doseEvents: List<DoseEventRow> = emptyList(),
    val appointments: List<AppointmentRow> = emptyList(),
    val cursor: Long = 0,
    val hasMore: Boolean = false,
)

@Serializable
data class MedicationRow(
    val id: String,
    val name: String,
    val form: String,
    val strength: String? = null,
    val notes: String? = null,
    val color: String? = null,
    val expiryDate: LocalDate? = null,
    val openedOn: LocalDate? = null,
    val discardDaysAfterOpening: Int? = null,
    val archivedAt: Instant? = null,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
    val serverUpdatedAt: Instant? = null,
)

@Serializable
data class ScheduleRow(
    val id: String,
    val medicationId: String,
    val startDate: LocalDate,
    val endDate: LocalDate? = null,
    val doseAmount: Double,
    val doseUnit: String,
    val instructions: String? = null,
    val rule: ScheduleRule,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
    val serverUpdatedAt: Instant? = null,
)

@Serializable
data class DoseEventRow(
    val id: String,
    val medicationId: String,
    val scheduleId: String? = null,
    val scheduledFor: Instant? = null,
    val action: String,
    val occurredAt: Instant,
    val previousEventId: String? = null,
    val source: String,
    val createdAt: Instant,
)

@Serializable
data class AppointmentRow(
    val id: String,
    val seriesId: String? = null,
    val title: String,
    val location: String? = null,
    val notes: String? = null,
    val startsAt: Instant,
    // No default, so an empty list is still sent; the API requires it.
    val reminders: List<AppointmentReminder>,
    val archivedAt: Instant? = null,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
    val serverUpdatedAt: Instant? = null,
)

val SyncJson = Json {
    // Schedule rules name their type in "kind", as in fixtures/.
    classDiscriminator = "kind"
    ignoreUnknownKeys = true
    explicitNulls = false
}

fun Medication.toRow() = MedicationRow(
    id, name, form.apiName, strength, notes, color, expiryDate, openedOn, discardDaysAfterOpening, archivedAt, createdAt,
    updatedAt, deletedAt, serverUpdatedAt,
)

fun Schedule.toRow() = ScheduleRow(
    id, medicationId, startDate, endDate, doseAmount, doseUnit, instructions, rule, createdAt, updatedAt, deletedAt, serverUpdatedAt,
)

fun DoseEvent.toRow() = DoseEventRow(
    id, medicationId, scheduleId, scheduledFor, action.apiName, occurredAt, previousEventId, source.apiName, createdAt,
)

fun Appointment.toRow() = AppointmentRow(
    id, seriesId, title, location, notes, startsAt, reminders, archivedAt, createdAt, updatedAt, deletedAt, serverUpdatedAt,
)

// A pulled row is the server's copy, so its serverUpdatedAt is its own updatedAt.
fun MedicationRow.toMedication(profileId: String) = Medication(
    id = id, profileId = profileId, name = name, strength = strength, form = enumOf(form), notes = notes, color = color,
    expiryDate = expiryDate, openedOn = openedOn, discardDaysAfterOpening = discardDaysAfterOpening, archivedAt = archivedAt,
    createdAt = createdAt, updatedAt = updatedAt, deletedAt = deletedAt, serverUpdatedAt = updatedAt,
)

fun ScheduleRow.toSchedule() = Schedule(
    id = id, medicationId = medicationId, startDate = startDate, endDate = endDate, doseAmount = doseAmount, doseUnit = doseUnit,
    instructions = instructions, rule = rule, createdAt = createdAt, updatedAt = updatedAt, deletedAt = deletedAt,
    serverUpdatedAt = updatedAt,
)

fun DoseEventRow.toDoseEvent(profileId: String) = DoseEvent(
    id = id, profileId = profileId, medicationId = medicationId, scheduleId = scheduleId, scheduledFor = scheduledFor,
    action = enumOf(action), occurredAt = occurredAt, previousEventId = previousEventId, source = enumOf(source),
    createdAt = createdAt, synced = true,
)

fun AppointmentRow.toAppointment(profileId: String) = Appointment(
    id = id, profileId = profileId, seriesId = seriesId, title = title, location = location, notes = notes, startsAt = startsAt,
    reminders = reminders, createdAt = createdAt, updatedAt = updatedAt, deletedAt = deletedAt, archivedAt = archivedAt,
    serverUpdatedAt = updatedAt,
)

// The API writes enum names in lower case ("tablet", "taken"); the tables keep Kotlin's names ("Tablet", "Taken").
private val Enum<*>.apiName get() = name.lowercase()

private inline fun <reified T : Enum<T>> enumOf(name: String): T = enumValues<T>().first { it.name.equals(name, ignoreCase = true) }

object InstantIso : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("app.mediapp.InstantIso", PrimitiveKind.STRING)

    // Milliseconds, as the tables keep them.
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.truncatedTo(ChronoUnit.MILLIS).toString())

    // The API writes "+00:00", which Instant.parse doesn't accept on every Android version.
    override fun deserialize(decoder: Decoder): Instant = OffsetDateTime.parse(decoder.decodeString()).toInstant()
}

object LocalDateIso : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("app.mediapp.LocalDateIso", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}
