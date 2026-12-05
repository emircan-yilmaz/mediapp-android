package app.mediapp.doses

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DoseEventDao {
    /** Every event on this phone, again whenever one is added. It reads the whole history; narrow it when the table grows. */
    @Query("SELECT * FROM dose_events")
    fun all(): Flow<List<DoseEvent>>

    /** Every event of one medication; the edit screen checks them before moving a plan boundary. */
    @Query("SELECT * FROM dose_events WHERE medicationId = :medicationId")
    suspend fun forMedication(medicationId: String): List<DoseEvent>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(events: List<DoseEvent>)
}
