package pl.fiszki.core.ports

import kotlinx.coroutines.flow.Flow
import pl.fiszki.core.model.ReviewLog

interface ReviewLogRepository {
    suspend fun insert(log: ReviewLog): Long

    suspend fun insert(logs: List<ReviewLog>)

    suspend fun delete(id: Long)

    suspend fun getForCard(cardId: Long): List<ReviewLog>

    /** Logs with reviewedAt >= [fromMillis], oldest first. */
    suspend fun getSince(fromMillis: Long): List<ReviewLog>

    fun observeSince(fromMillis: Long): Flow<List<ReviewLog>>

    suspend fun getAll(): List<ReviewLog>

    /**
     * Cards introduced since [fromMillis]: logs with stateBefore NEW whose card is not
     * [pl.fiszki.core.model.Card.activatedByHandover]. Counts toward the daily new-card limit.
     */
    suspend fun countNewIntroducedSince(fromMillis: Long): Int

    /** Logs with stateBefore REVIEW since [fromMillis]. Counts toward the daily review cap. */
    suspend fun countReviewsSince(fromMillis: Long): Int

    /** Re-points every log of [fromCardId] to [toCardId] (duplicate merge). */
    suspend fun moveLogs(fromCardId: Long, toCardId: Long)

    suspend fun deleteAll()
}
