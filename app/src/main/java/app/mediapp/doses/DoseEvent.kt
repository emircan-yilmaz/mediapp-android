package app.mediapp.doses

import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey
import app.mediapp.medications.Medication
import app.mediapp.medications.Schedule
import java.time.Instant

/** What was done to a dose. A correction or undo is a new event, never a change to this one. */
enum class DoseAction { Taken, Skipped, Undone }

/** Where the event was recorded. */
enum class DoseEventSource { App, Notification, Widget }

/** Mirrors the backend's dose_events table. Events are only added, never changed or removed. */
@Entity(
    tableName = "dose_events",
    foreignKeys = [
        ForeignKey(entity = Medication::class, parentColumns = ["id"], childColumns = ["medicationId"]),
        ForeignKey(entity = Schedule::class, parentColumns = ["id"], childColumns = ["scheduleId"]),
    ],
    indices = [
        Index("medicationId"),
        // shortcut: one event per planned dose, so a button tapped twice is saved once; when undo and
        // corrections arrive, more than one event can name the same dose and this rule must change.
        Index(value = ["scheduleId", "scheduledFor"], unique = true),
    ],
)
data class DoseEvent(
    @PrimaryKey val id: String,
    val profileId: String,
    val medicationId: String,
    val scheduleId: String? = null,
    /** The planned dose this event is about; null for a dose taken outside the plan. */
    val scheduledFor: Instant? = null,
    val action: DoseAction,
    /** When the dose was taken; for other actions, when it was answered. */
    val occurredAt: Instant,
    val previousEventId: String? = null,
    val recordedByUserId: String? = null,
    val source: DoseEventSource,
    val createdAt: Instant,
)
