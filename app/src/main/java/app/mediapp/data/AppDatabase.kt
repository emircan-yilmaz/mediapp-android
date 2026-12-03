package app.mediapp.data

import androidx.room3.AutoMigration
import androidx.room3.ColumnTypeConverter
import androidx.room3.ColumnTypeConverters
import androidx.room3.Database
import androidx.room3.RoomDatabase
import app.mediapp.doses.DoseEvent
import app.mediapp.doses.DoseEventDao
import app.mediapp.medications.Medication
import app.mediapp.medications.MedicationDao
import app.mediapp.medications.Schedule
import app.mediapp.scheduling.ScheduleRule
import app.mediapp.scheduling.scheduleRuleFromJson
import app.mediapp.scheduling.toJson
import java.time.Instant
import java.time.LocalDate
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@Database(
    entities = [Medication::class, Schedule::class, DoseEvent::class],
    version = 2,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
@ColumnTypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun medicationDao(): MedicationDao
    abstract fun doseEventDao(): DoseEventDao
}

/** Instants are stored as epoch milliseconds, dates as "2026-12-01" and the rule as JSON. */
class Converters {
    @ColumnTypeConverter fun fromInstant(value: Instant): Long = value.toEpochMilli()
    @ColumnTypeConverter fun toInstant(value: Long): Instant = Instant.ofEpochMilli(value)
    @ColumnTypeConverter fun fromDate(value: LocalDate): String = value.toString()
    @ColumnTypeConverter fun toDate(value: String): LocalDate = LocalDate.parse(value)
    @ColumnTypeConverter fun fromRule(value: ScheduleRule): String = value.toJson()
    @ColumnTypeConverter fun toRule(value: String): ScheduleRule = scheduleRuleFromJson(value)
}

/** Ids are created on the device as UUIDv7, so records can be made offline. */
@OptIn(ExperimentalUuidApi::class)
fun newId(): String = Uuid.generateV7().toString()
