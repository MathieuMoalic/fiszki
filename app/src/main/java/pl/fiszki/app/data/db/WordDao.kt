package pl.fiszki.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface WordDao {
    @Transaction
    @Query("SELECT * FROM words")
    fun observeAllWithDecks(): Flow<List<WordWithDeckIdsRelation>>

    @Transaction
    @Query("SELECT * FROM words WHERE id IN (SELECT wordId FROM word_deck WHERE deckId IN (:deckIds))")
    fun observeInDecksWithDecks(deckIds: Collection<Long>): Flow<List<WordWithDeckIdsRelation>>

    @Transaction
    @Query(
        """
        SELECT * FROM words
        WHERE id IN (SELECT wordId FROM word_deck WHERE deckId IN (:deckIds))
           OR id NOT IN (SELECT wordId FROM word_deck)
        """,
    )
    fun observeInDecksOrUnassignedWithDecks(deckIds: Collection<Long>): Flow<List<WordWithDeckIdsRelation>>

    @Transaction
    @Query("SELECT * FROM words WHERE id = :id")
    fun observeWithDecks(id: Long): Flow<WordWithDeckIdsRelation?>

    @Query("SELECT COUNT(*) FROM words")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM words WHERE id = :id")
    suspend fun get(id: Long): WordEntity?

    @Transaction
    @Query("SELECT * FROM words WHERE id = :id")
    suspend fun getWithDecks(id: Long): WordWithDeckIdsRelation?

    @Query("SELECT * FROM words WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<WordEntity>

    @Query("SELECT * FROM words")
    suspend fun getAll(): List<WordEntity>

    @Transaction
    @Query("SELECT * FROM words")
    suspend fun getAllWithDecks(): List<WordWithDeckIdsRelation>

    @Query("SELECT * FROM words WHERE builtinKey = :key ORDER BY id LIMIT 1")
    suspend fun findByBuiltinKey(key: String): WordEntity?

    @Insert
    suspend fun insert(word: WordEntity): Long

    @Update
    suspend fun update(word: WordEntity)

    @Query("DELETE FROM words WHERE id = :id")
    suspend fun deleteRow(id: Long)

    @Query("DELETE FROM duplicate_dismissals WHERE lowWordId = :wordId OR highWordId = :wordId")
    suspend fun deleteDismissalsOf(wordId: Long)

    /** Cards, their logs and memberships go by foreign-key cascade; dismissals have no foreign key. */
    @Transaction
    suspend fun deleteWord(id: Long) {
        deleteDismissalsOf(id)
        deleteRow(id)
    }

    @Query("DELETE FROM words")
    suspend fun deleteAllRows()

    @Query("DELETE FROM duplicate_dismissals")
    suspend fun deleteAllDismissals()

    @Transaction
    suspend fun deleteAll() {
        deleteAllDismissals()
        deleteAllRows()
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMemberships(memberships: List<WordDeckEntity>)

    @Query("DELETE FROM word_deck WHERE wordId = :wordId AND deckId = :deckId")
    suspend fun deleteMembership(wordId: Long, deckId: Long)

    @Query("DELETE FROM word_deck WHERE wordId = :wordId")
    suspend fun deleteMembershipsOf(wordId: Long)

    @Transaction
    suspend fun setDecks(wordId: Long, deckIds: Set<Long>) {
        deleteMembershipsOf(wordId)
        insertMemberships(deckIds.map { WordDeckEntity(wordId, it) })
    }

    @Query("SELECT deckId FROM word_deck WHERE wordId = :wordId")
    suspend fun getDeckIds(wordId: Long): List<Long>

    @Query("SELECT * FROM word_deck ORDER BY wordId, deckId")
    suspend fun getAllMemberships(): List<WordDeckEntity>
}
