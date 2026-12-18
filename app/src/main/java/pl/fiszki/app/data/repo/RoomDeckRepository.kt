package pl.fiszki.app.data.repo

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import pl.fiszki.app.data.db.DeckDao
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.DeckWithCount
import pl.fiszki.core.ports.DeckRepository

class RoomDeckRepository(private val dao: DeckDao) : DeckRepository {

    override fun observeDecks(): Flow<List<DeckWithCount>> =
        dao.observeWithCounts().map { rows -> rows.map { it.toDomain() }.sortedWith(Sorting.decksByName) }.distinctUntilChanged()

    override fun observeUnassignedCount(): Flow<Int> = dao.observeUnassignedCount().distinctUntilChanged()

    override suspend fun getDecks(): List<Deck> = dao.getAll().map { it.toDomain() }.sortedWith(Sorting.plainDecksByName)

    override suspend fun getDeck(id: Long): Deck? = dao.get(id)?.toDomain()

    override suspend fun findByBuiltinKey(key: String): Deck? = dao.findByBuiltinKey(key)?.toDomain()

    // SQLite's lower() only folds ASCII, which would miss "Écoute" vs "écoute".
    override suspend fun findByName(name: String): Deck? {
        val wanted = name.trim()
        return dao.getAll().map { it.toDomain() }.sortedBy { it.id }.firstOrNull { it.name.trim().equals(wanted, ignoreCase = true) }
    }

    override suspend fun insert(deck: Deck): Long = dao.insert(deck.toEntity())

    override suspend fun rename(id: Long, name: String) = dao.rename(id, name)

    override suspend fun delete(id: Long) = dao.delete(id)

    override suspend fun deleteAll() = dao.deleteAll()
}
