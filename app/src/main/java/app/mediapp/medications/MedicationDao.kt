package app.mediapp.medications

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface MedicationDao {
    @Query("SELECT * FROM medications WHERE deletedAt IS NULL ORDER BY name")
    fun medications(): Flow<List<Medication>>

    @Query("SELECT * FROM schedules WHERE deletedAt IS NULL")
    fun schedules(): Flow<List<Schedule>>

    @Query("SELECT * FROM medications WHERE id = :id AND deletedAt IS NULL")
    suspend fun medication(id: String): Medication?

    @Query("SELECT * FROM schedules WHERE medicationId = :medicationId AND deletedAt IS NULL ORDER BY startDate")
    suspend fun schedulesOf(medicationId: String): List<Schedule>

    @Upsert
    suspend fun upsert(medication: Medication)

    @Upsert
    suspend fun upsert(schedule: Schedule)

    /** Both rows in one transaction, so a medication is never saved without its schedule. */
    @Upsert
    suspend fun upsert(medication: Medication, schedule: Schedule)

    /** In one transaction, like the single-schedule version above. */
    @Upsert
    suspend fun upsert(medication: Medication, schedules: List<Schedule>)
}
