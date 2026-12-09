package app.mediapp.doses

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DoseEventDao {
    // shortcut: reads the whole history; narrow it when the table grows.
    @Query("SELECT * FROM dose_events")
    fun all(): Flow<List<DoseEvent>>

    @Query("SELECT * FROM dose_events WHERE medicationId = :medicationId")
    suspend fun forMedication(medicationId: String): List<DoseEvent>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(events: List<DoseEvent>)
}
