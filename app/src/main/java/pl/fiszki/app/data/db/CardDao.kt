package pl.fiszki.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import pl.fiszki.core.model.Direction

@Dao
interface CardDao {
    @Query("SELECT * FROM cards WHERE id = :id")
    suspend fun get(id: Long): CardEntity?

    @Transaction
    @Query("SELECT * FROM cards WHERE id = :id")
    suspend fun getWithWord(id: Long): CardWithWordRelation?

    @Query("SELECT * FROM cards WHERE wordId = :wordId ORDER BY direction")
    suspend fun getForWord(wordId: Long): List<CardEntity>

    @Query("SELECT * FROM cards WHERE wordId = :wordId AND direction = :direction")
    suspend fun get(wordId: Long, direction: Direction): CardEntity?

    @Transaction
    @Query("SELECT * FROM cards WHERE status = 'ACTIVE' ORDER BY due, id")
    suspend fun getActiveAll(): List<CardWithWordRelation>

    @Transaction
    @Query("SELECT * FROM cards WHERE status = 'ACTIVE' ORDER BY due, id")
    fun observeActiveAll(): Flow<List<CardWithWordRelation>>

    @Transaction
    @Query(ACTIVE_IN_DECKS)
    suspend fun getActiveInDecks(deckIds: Collection<Long>, includeUnassigned: Boolean): List<CardWithWordRelation>

    @Transaction
    @Query(ACTIVE_IN_DECKS)
    fun observeActiveInDecks(deckIds: Collection<Long>, includeUnassigned: Boolean): Flow<List<CardWithWordRelation>>

    @Query("SELECT * FROM cards ORDER BY id")
    fun observeAll(): Flow<List<CardEntity>>

    @Query("SELECT * FROM cards ORDER BY id")
    suspend fun getAll(): List<CardEntity>

    @Query(
        """
        SELECT
            COALESCE(SUM(CASE WHEN status = 'ACTIVE' AND state = 'NEW' THEN 1 ELSE 0 END), 0) AS newCount,
            COALESCE(SUM(CASE WHEN status = 'ACTIVE' AND state = 'LEARNING' THEN 1 ELSE 0 END), 0) AS learningCount,
            COALESCE(SUM(CASE WHEN status = 'ACTIVE' AND state = 'REVIEW' THEN 1 ELSE 0 END), 0) AS reviewCount,
            COALESCE(SUM(CASE WHEN status = 'ACTIVE' AND state = 'RELEARNING' THEN 1 ELSE 0 END), 0) AS relearningCount,
            COALESCE(SUM(CASE WHEN status = 'LOCKED' THEN 1 ELSE 0 END), 0) AS lockedCount,
            COALESCE(SUM(CASE WHEN status = 'RETIRED' THEN 1 ELSE 0 END), 0) AS retiredCount
        FROM cards
        """,
    )
    fun observeStateCounts(): Flow<StateCountsRow>

    @Insert
    suspend fun insert(cards: List<CardEntity>): List<Long>

    @Update
    suspend fun update(card: CardEntity)

    @Update
    suspend fun update(cards: List<CardEntity>)

    @Query("DELETE FROM cards WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM cards")
    suspend fun deleteAll()

    private companion object {
        const val ACTIVE_IN_DECKS = """
            SELECT * FROM cards
            WHERE status = 'ACTIVE'
              AND (wordId IN (SELECT wordId FROM word_deck WHERE deckId IN (:deckIds))
                   OR (:includeUnassigned AND wordId NOT IN (SELECT wordId FROM word_deck)))
            ORDER BY due, id
        """
    }
}
