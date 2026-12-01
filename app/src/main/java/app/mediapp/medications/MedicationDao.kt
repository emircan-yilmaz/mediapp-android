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

    @Upsert
    suspend fun upsert(medication: Medication)

    @Upsert
    suspend fun upsert(schedule: Schedule)
}
