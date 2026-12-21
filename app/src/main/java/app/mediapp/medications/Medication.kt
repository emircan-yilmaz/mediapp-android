package app.mediapp.medications

import androidx.room3.Entity
import androidx.room3.PrimaryKey
import java.time.Instant
import java.time.LocalDate

// Mirrors the backend's medications. Deletes are soft.
@Entity(tableName = "medications")
data class Medication(
    @PrimaryKey val id: String,
    val profileId: String,
    val name: String,
    val strength: String? = null,
    val form: MedicationForm,
    val notes: String? = null,
    val color: String? = null,
    val expiryDate: LocalDate? = null,
    val openedOn: LocalDate? = null,
    val discardDaysAfterOpening: Int? = null,
    val archivedAt: Instant? = null,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
    // updatedAt of the copy the server has; while the two differ, an edit waits to be sent.
    val serverUpdatedAt: Instant? = null,
)

enum class MedicationForm { Tablet, Capsule, Syrup, Drops, Spray, Inhaler, Injection, Cream, Patch, Suppository, Other }
