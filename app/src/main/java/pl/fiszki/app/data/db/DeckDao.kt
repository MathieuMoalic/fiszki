package pl.fiszki.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DeckDao {
    @Query(
        """
        SELECT d.id, d.name, d.builtin, d.builtinKey, d.createdAt,
               (SELECT COUNT(*) FROM word_deck wd WHERE wd.deckId = d.id) AS wordCount
        FROM decks d
        """,
    )
    fun observeWithCounts(): Flow<List<DeckWithCountRow>>

    @Query("SELECT COUNT(*) FROM words WHERE id NOT IN (SELECT wordId FROM word_deck)")
    fun observeUnassignedCount(): Flow<Int>

    @Query("SELECT * FROM decks")
    suspend fun getAll(): List<DeckEntity>

    @Query("SELECT * FROM decks WHERE id = :id")
    suspend fun get(id: Long): DeckEntity?

    @Query("SELECT * FROM decks WHERE builtinKey = :key ORDER BY id LIMIT 1")
    suspend fun findByBuiltinKey(key: String): DeckEntity?

    @Insert
    suspend fun insert(deck: DeckEntity): Long

    @Query("UPDATE decks SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM decks WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM decks")
    suspend fun deleteAll()
}
