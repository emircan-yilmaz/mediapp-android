package app.mediapp.medications

import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey
import app.mediapp.scheduling.ScheduleRule
import java.time.Instant
import java.time.LocalDate

// Mirrors the backend's schedules. The rule is the same JSON as in fixtures/.
@Entity(
    tableName = "schedules",
    foreignKeys = [ForeignKey(entity = Medication::class, parentColumns = ["id"], childColumns = ["medicationId"])],
    indices = [Index("medicationId")],
)
data class Schedule(
    @PrimaryKey val id: String,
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
