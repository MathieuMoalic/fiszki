package pl.fiszki.core.ports

import kotlinx.coroutines.flow.Flow
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.DeckWithCount

interface DeckRepository {
    /** Decks ordered by name, each with its number of words. */
    fun observeDecks(): Flow<List<DeckWithCount>>

    /** Number of words that are in no deck ("Sans paquet"). */
    fun observeUnassignedCount(): Flow<Int>

    suspend fun getDecks(): List<Deck>

    suspend fun getDeck(id: Long): Deck?

    suspend fun findByBuiltinKey(key: String): Deck?

    /** Case-insensitive exact name match, for "a deck with this name already exists". */
    suspend fun findByName(name: String): Deck?

    /** Inserts [deck] and returns its id. A non-zero [Deck.id] is kept as is (used by backup restore). */
    suspend fun insert(deck: Deck): Long

    suspend fun rename(id: Long, name: String)

    /** Deletes the deck and its memberships only; its words stay (in other decks or in "Sans paquet"). */
    suspend fun delete(id: Long)

    suspend fun deleteAll()
}
