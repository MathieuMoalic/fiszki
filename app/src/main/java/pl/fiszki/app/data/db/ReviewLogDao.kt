package pl.fiszki.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ReviewLogDao {
    @Insert
    suspend fun insert(log: ReviewLogEntity): Long

    @Insert
    suspend fun insert(logs: List<ReviewLogEntity>)

    @Query("DELETE FROM review_logs WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM review_logs WHERE cardId = :cardId ORDER BY reviewedAt, id")
    suspend fun getForCard(cardId: Long): List<ReviewLogEntity>

    @Query("SELECT * FROM review_logs WHERE reviewedAt >= :fromMillis ORDER BY reviewedAt, id")
    suspend fun getSince(fromMillis: Long): List<ReviewLogEntity>

    @Query("SELECT * FROM review_logs WHERE reviewedAt >= :fromMillis ORDER BY reviewedAt, id")
    fun observeSince(fromMillis: Long): Flow<List<ReviewLogEntity>>

    @Query("SELECT * FROM review_logs ORDER BY reviewedAt, id")
    suspend fun getAll(): List<ReviewLogEntity>

    @Query(
        """
        SELECT COUNT(DISTINCT l.cardId) FROM review_logs l
        JOIN cards c ON c.id = l.cardId
        WHERE l.stateBefore = 'NEW' AND l.reviewedAt >= :fromMillis AND c.activatedByHandover = 0
        """,
    )
    suspend fun countNewIntroducedSince(fromMillis: Long): Int

    @Query("SELECT COUNT(*) FROM review_logs WHERE stateBefore = 'REVIEW' AND reviewedAt >= :fromMillis")
    suspend fun countReviewsSince(fromMillis: Long): Int

    @Query("UPDATE review_logs SET cardId = :toCardId WHERE cardId = :fromCardId")
    suspend fun moveLogs(fromCardId: Long, toCardId: Long)

    @Query("DELETE FROM review_logs")
    suspend fun deleteAll()
}
