package pl.fiszki.app.data.repo

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import pl.fiszki.app.data.db.WordDao
import pl.fiszki.app.data.db.WordDeckEntity
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordWithDecks
import pl.fiszki.core.ports.WordRepository

class RoomWordRepository(
    private val dao: WordDao,
    /** Room only moves the query off the collector's thread; mapping and sorting the whole list run here. */
    private val compute: CoroutineContext = Dispatchers.Default,
) : WordRepository {

    override fun observeWords(selection: DeckSelection): Flow<List<WordWithDecks>> {
        val rows = when (selection) {
            DeckSelection.All -> dao.observeAllWithDecks()
            is DeckSelection.Some -> when {
                selection.isEmpty -> return flowOf(emptyList())
                selection.includeUnassigned -> dao.observeInDecksOrUnassignedWithDecks(selection.deckIds)
                else -> dao.observeInDecksWithDecks(selection.deckIds)
            }
        }
        return rows.map { list -> list.map { it.toDomain() }.sortedWith(Sorting.wordsByPolish) }
            .flowOn(compute)
            .distinctUntilChanged()
    }

    override fun observeWord(id: Long): Flow<WordWithDecks?> =
        dao.observeWithDecks(id).map { it?.toDomain() }.distinctUntilChanged()

    override fun observeCount(): Flow<Int> = dao.observeCount().distinctUntilChanged()

    override suspend fun getWord(id: Long): Word? = dao.get(id)?.toDomain()

    override suspend fun getWordWithDecks(id: Long): WordWithDecks? = dao.getWithDecks(id)?.toDomain()

    override suspend fun getWords(ids: Collection<Long>): List<Word> =
        ids.distinct().chunked(SQL_CHUNK).flatMap { chunk -> dao.getByIds(chunk) }.map { it.toDomain() }

    override suspend fun getAllWords(): List<Word> = dao.getAll().map { it.toDomain() }

    override suspend fun getAllWordsWithDecks(): List<WordWithDecks> = dao.getAllWithDecks().map { it.toDomain() }

    override suspend fun findByBuiltinKey(key: String): Word? = dao.findByBuiltinKey(key)?.toDomain()

    override suspend fun insert(word: Word): Long = dao.insert(word.toEntity())

    override suspend fun update(word: Word) = dao.update(word.toEntity())

    override suspend fun delete(id: Long) = dao.deleteWord(id)

    override suspend fun setDecks(wordId: Long, deckIds: Set<Long>) = dao.setDecks(wordId, deckIds)

    override suspend fun addToDecks(wordId: Long, deckIds: Set<Long>) {
        if (deckIds.isNotEmpty()) dao.insertMemberships(deckIds.map { WordDeckEntity(wordId, it) })
    }

    override suspend fun removeFromDeck(wordId: Long, deckId: Long) = dao.deleteMembership(wordId, deckId)

    override suspend fun getDeckIds(wordId: Long): Set<Long> = dao.getDeckIds(wordId).toSet()

    override suspend fun getAllMemberships(): List<Pair<Long, Long>> =
        dao.getAllMemberships().map { it.wordId to it.deckId }

    override suspend fun deleteAll() = dao.deleteAll()

    private companion object {
        /** Below SQLite's 999 bound-variable limit on older Android versions. */
        const val SQL_CHUNK = 900
    }
}
