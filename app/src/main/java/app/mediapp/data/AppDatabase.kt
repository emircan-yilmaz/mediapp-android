package app.mediapp.data

import androidx.room3.AutoMigration
import androidx.room3.ColumnTypeConverter
import androidx.room3.ColumnTypeConverters
import androidx.room3.Database
import androidx.room3.RoomDatabase
import app.mediapp.appointments.Appointment
import app.mediapp.appointments.AppointmentDao
import app.mediapp.appointments.AppointmentReminder
import app.mediapp.doses.DoseEvent
import app.mediapp.doses.DoseEventDao
import app.mediapp.medications.Medication
import app.mediapp.medications.MedicationDao
import app.mediapp.medications.Schedule
import app.mediapp.scheduling.ScheduleRule
import app.mediapp.scheduling.scheduleRuleFromJson
import app.mediapp.scheduling.toJson
import app.mediapp.sync.SyncDao
import java.time.Instant
import java.time.LocalDate
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.serialization.json.Json

@Database(
    entities = [Medication::class, Schedule::class, DoseEvent::class, Appointment::class],
    version = 6,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
    ],
)
@ColumnTypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun medicationDao(): MedicationDao
    abstract fun doseEventDao(): DoseEventDao
    abstract fun appointmentDao(): AppointmentDao
    abstract fun syncDao(): SyncDao
}

class Converters {
    @ColumnTypeConverter fun fromInstant(value: Instant): Long = value.toEpochMilli()
    @ColumnTypeConverter fun toInstant(value: Long): Instant = Instant.ofEpochMilli(value)
    @ColumnTypeConverter fun fromDate(value: LocalDate): String = value.toString()
    @ColumnTypeConverter fun toDate(value: String): LocalDate = LocalDate.parse(value)
    @ColumnTypeConverter fun fromRule(value: ScheduleRule): String = value.toJson()
    @ColumnTypeConverter fun toRule(value: String): ScheduleRule = scheduleRuleFromJson(value)
    @ColumnTypeConverter fun fromReminders(value: List<AppointmentReminder>): String = Json.encodeToString(value)
    @ColumnTypeConverter fun toReminders(value: String): List<AppointmentReminder> = Json.decodeFromString(value)
}

// UUIDv7, so records can be created offline.
@OptIn(ExperimentalUuidApi::class)
fun newId(): String = Uuid.generateV7().toString()
