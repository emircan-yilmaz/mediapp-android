package app.mediapp.medications

import androidx.room3.Entity
import androidx.room3.PrimaryKey
import java.time.Instant
import java.time.LocalDate

/** Mirrors the backend's medications table. Deleted rows are only marked, never removed. */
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
)

enum class MedicationForm { Tablet, Capsule, Syrup, Drops, Spray, Inhaler, Injection, Cream, Patch, Suppository, Other }
