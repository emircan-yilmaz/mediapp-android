package app.mediapp.doses

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey
import app.mediapp.medications.Medication
import app.mediapp.medications.Schedule
import java.time.Instant

enum class DoseAction { Taken, Skipped, Undone }

enum class DoseEventSource { App, Notification, Widget }

// Mirrors the backend's dose_events. Append-only.
@Entity(
    tableName = "dose_events",
    foreignKeys = [
        ForeignKey(entity = Medication::class, parentColumns = ["id"], childColumns = ["medicationId"]),
        ForeignKey(entity = Schedule::class, parentColumns = ["id"], childColumns = ["scheduleId"]),
    ],
    indices = [
        Index("medicationId"),
        // shortcut: one event per planned dose, so a double tap saves once; drop it when undo and corrections arrive.
        Index(value = ["scheduleId", "scheduledFor"], unique = true),
    ],
)
data class DoseEvent(
    @PrimaryKey val id: String,
    val profileId: String,
    val medicationId: String,
    val scheduleId: String? = null,
    // null for a dose taken outside the plan.
    val scheduledFor: Instant? = null,
    val action: DoseAction,
    // When taken; for other actions, when answered.
    val occurredAt: Instant,
    val previousEventId: String? = null,
    val recordedByUserId: String? = null,
    val source: DoseEventSource,
    val createdAt: Instant,
    @ColumnInfo(defaultValue = "0") val synced: Boolean = false,
)
