package pl.fiszki.core.ports

import kotlinx.coroutines.flow.Flow
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordWithDecks

/**
 * Words and their deck membership. Inserting a word does NOT create its cards: use
 * [pl.fiszki.core.words.WordService], which also runs duplicate detection.
 * Deleting a word also deletes its cards, their review logs and its memberships.
 */
interface WordRepository {
    /** Words in [selection] with their decks, ordered by Polish form (case-insensitive). */
    fun observeWords(selection: DeckSelection = DeckSelection.All): Flow<List<WordWithDecks>>

    fun observeWord(id: Long): Flow<WordWithDecks?>

    fun observeCount(): Flow<Int>

    suspend fun getWord(id: Long): Word?

    suspend fun getWordWithDecks(id: Long): WordWithDecks?

    suspend fun getWords(ids: Collection<Long>): List<Word>

    suspend fun getAllWords(): List<Word>

    suspend fun getAllWordsWithDecks(): List<WordWithDecks>

    suspend fun findByBuiltinKey(key: String): Word?

    /** Inserts [word] and returns its id. A non-zero [Word.id] is kept as is (used by backup restore). */
    suspend fun insert(word: Word): Long

    suspend fun update(word: Word)

    suspend fun delete(id: Long)

    /** Replaces the word's memberships with exactly [deckIds]. */
    suspend fun setDecks(wordId: Long, deckIds: Set<Long>)

    suspend fun addToDecks(wordId: Long, deckIds: Set<Long>)

    suspend fun removeFromDeck(wordId: Long, deckId: Long)

    suspend fun getDeckIds(wordId: Long): Set<Long>

    /** All (wordId, deckId) memberships, for backup. */
    suspend fun getAllMemberships(): List<Pair<Long, Long>>

    suspend fun deleteAll()
}
