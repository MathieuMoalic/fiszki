package pl.fiszki.core.words

import pl.fiszki.core.duplicates.DuplicateCheckResult
import pl.fiszki.core.duplicates.ExactDuplicate
import pl.fiszki.core.duplicates.NearDuplicate
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordCandidate
import pl.fiszki.core.ports.CardRepository
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.TransactionRunner
import pl.fiszki.core.ports.WordRepository

/**
 * Adding, editing and deleting words. Adding creates the card pair ([pl.fiszki.core.model.Card.newPair])
 * in the same transaction. Text fields are trimmed; for non-verbs plPerfective is cleared, for
 * non-nouns gender is cleared; blank optional fields become null. createdAt/updatedAt come from [clock].
 */
class WordService(
    private val words: WordRepository,
    private val cards: CardRepository,
    private val transactions: TransactionRunner,
    private val clock: Clock,
) {
    /** Live duplicate feedback for the edit form. [editingWordId] is excluded from the matches. */
    suspend fun checkDuplicates(candidate: WordCandidate, editingWordId: Long? = null): DuplicateCheckResult =
        TODO("core agent")

    /**
     * Saves a new word unless it is an EXACT duplicate. NEAR duplicates are saved only when
     * [allowNearDuplicates] is true (the user confirmed "Enregistrer quand même").
     */
    suspend fun add(word: Word, deckIds: Set<Long>, allowNearDuplicates: Boolean = false): SaveWordResult =
        TODO("core agent")

    /** Same rules as [add] for the edited word (matching itself is not a duplicate); keeps its cards. */
    suspend fun update(word: Word, deckIds: Set<Long>, allowNearDuplicates: Boolean = false): SaveWordResult =
        TODO("core agent")

    suspend fun delete(wordId: Long): Unit = TODO("core agent")

    /** "Ajouter à ce paquet" from the exact-duplicate message: adds the existing word to [deckId]. */
    suspend fun addExistingToDeck(wordId: Long, deckId: Long): Unit = TODO("core agent")

    /** Saves an AI example (or replaces the existing one). */
    suspend fun setExample(wordId: Long, examplePl: String, exampleFr: String): Unit = TODO("core agent")

    /** Appends [text] to the word's note (separated by a blank line), e.g. an AI explanation. */
    suspend fun appendToNote(wordId: Long, text: String): Unit = TODO("core agent")
}

sealed interface SaveWordResult {
    data class Saved(val wordId: Long) : SaveWordResult
    data class BlockedExact(val duplicates: List<ExactDuplicate>) : SaveWordResult
    data class NeedsConfirmation(val duplicates: List<NearDuplicate>) : SaveWordResult
}
