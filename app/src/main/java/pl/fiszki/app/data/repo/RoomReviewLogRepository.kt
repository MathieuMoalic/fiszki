package pl.fiszki.app.data.repo

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import pl.fiszki.app.data.db.ReviewLogDao
import pl.fiszki.core.model.ReviewLog
import pl.fiszki.core.ports.ReviewLogRepository

class RoomReviewLogRepository(private val dao: ReviewLogDao) : ReviewLogRepository {

    override suspend fun insert(log: ReviewLog): Long = dao.insert(log.toEntity())

    override suspend fun insert(logs: List<ReviewLog>) {
        if (logs.isNotEmpty()) dao.insert(logs.map { it.toEntity() })
    }

    override suspend fun delete(id: Long) = dao.delete(id)

    override suspend fun getForCard(cardId: Long): List<ReviewLog> = dao.getForCard(cardId).map { it.toDomain() }

    override suspend fun getSince(fromMillis: Long): List<ReviewLog> = dao.getSince(fromMillis).map { it.toDomain() }

    override fun observeSince(fromMillis: Long): Flow<List<ReviewLog>> =
        dao.observeSince(fromMillis).map { list -> list.map { it.toDomain() } }.distinctUntilChanged()

    override suspend fun getAll(): List<ReviewLog> = dao.getAll().map { it.toDomain() }

    override suspend fun countNewIntroducedSince(fromMillis: Long): Int = dao.countNewIntroducedSince(fromMillis)

    override suspend fun countReviewsSince(fromMillis: Long): Int = dao.countReviewsSince(fromMillis)

    override suspend fun moveLogs(fromCardId: Long, toCardId: Long) = dao.moveLogs(fromCardId, toCardId)

    override suspend fun deleteAll() = dao.deleteAll()
}
