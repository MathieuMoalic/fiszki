package pl.fiszki.app.data.repo

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import pl.fiszki.app.data.db.DismissalDao
import pl.fiszki.app.data.db.DuplicateDismissalEntity
import pl.fiszki.core.duplicates.WordPair
import pl.fiszki.core.ports.DuplicateDismissalRepository

class RoomDuplicateDismissalRepository(private val dao: DismissalDao) : DuplicateDismissalRepository {

    override fun observeDismissed(): Flow<Set<WordPair>> =
        dao.observeAll().map { rows -> rows.map { it.toPair() }.toSet() }.distinctUntilChanged()

    override suspend fun getDismissed(): Set<WordPair> = dao.getAll().map { it.toPair() }.toSet()

    override suspend fun dismiss(pair: WordPair) = dao.insert(DuplicateDismissalEntity(pair.lowId, pair.highId))

    override suspend fun forgetWord(wordId: Long) = dao.forgetWord(wordId)

    override suspend fun deleteAll() = dao.deleteAll()

    private fun DuplicateDismissalEntity.toPair() = WordPair.of(lowWordId, highWordId)
}
