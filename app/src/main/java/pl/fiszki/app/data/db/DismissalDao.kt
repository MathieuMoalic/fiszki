package pl.fiszki.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DismissalDao {
    @Query("SELECT * FROM duplicate_dismissals")
    fun observeAll(): Flow<List<DuplicateDismissalEntity>>

    @Query("SELECT * FROM duplicate_dismissals")
    suspend fun getAll(): List<DuplicateDismissalEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(dismissal: DuplicateDismissalEntity)

    @Query("DELETE FROM duplicate_dismissals WHERE lowWordId = :wordId OR highWordId = :wordId")
    suspend fun forgetWord(wordId: Long)

    @Query("DELETE FROM duplicate_dismissals")
    suspend fun deleteAll()
}
