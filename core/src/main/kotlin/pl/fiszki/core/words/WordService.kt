package pl.fiszki.core.words

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.fiszki.core.duplicates.DuplicateCheckResult
import pl.fiszki.core.duplicates.DuplicateChecker
import pl.fiszki.core.duplicates.ExactDuplicate
import pl.fiszki.core.duplicates.NearDuplicate
import pl.fiszki.core.model.Card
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
    /** Where the index over the whole collection is built: off the caller's (UI) thread. */
    private val compute: CoroutineContext = Dispatchers.Default,
) {
    /** Live duplicate feedback for the edit form. [editingWordId] is excluded from the matches. */
    suspend fun checkDuplicates(candidate: WordCandidate, editingWordId: Long? = null): DuplicateCheckResult {
        if (candidate.pl.isBlank() && candidate.fr.isBlank()) return DuplicateCheckResult.CLEAN
        val all = words.getAllWords()
        return withContext(compute) { DuplicateChecker(all).check(candidate, editingWordId) }
    }

    /**
     * Saves a new word unless it is an EXACT duplicate. NEAR duplicates are saved only when
     * [allowNearDuplicates] is true (the user confirmed "Enregistrer quand même").
     *
     * @throws IllegalArgumentException when pl or fr is blank (the form must not allow it).
     */
    suspend fun add(word: Word, deckIds: Set<Long>, allowNearDuplicates: Boolean = false): SaveWordResult {
        val clean = WordSanitizer.clean(word)
        require(WordSanitizer.isComplete(clean)) { "pl and fr are required" }
        return transactions.inTransaction {
            val check = DuplicateChecker(words.getAllWords()).check(clean.toCandidate())
            when {
                check.isExact -> SaveWordResult.BlockedExact(check.exact)
                check.near.isNotEmpty() && !allowNearDuplicates -> SaveWordResult.NeedsConfirmation(check.near)
                else -> {
                    val now = clock.nowMillis()
                    val id = words.insert(clean.copy(id = 0, createdAt = now, updatedAt = now))
                    cards.insert(Card.newPair(id, now))
                    words.setDecks(id, deckIds)
                    SaveWordResult.Saved(id)
                }
            }
        }
    }

    /**
     * Same rules as [add] for the edited word (matching itself is not a duplicate); keeps its cards.
     * Near duplicates the stored word already had (for the same reasons) are not asked about again,
     * so editing a note of a word with a confirmed near duplicate does not prompt every time. Source and createdAt are kept.
     *
     * @throws IllegalArgumentException when the word does not exist or pl/fr is blank.
     */
    suspend fun update(word: Word, deckIds: Set<Long>, allowNearDuplicates: Boolean = false): SaveWordResult {
        val clean = WordSanitizer.clean(word)
        require(WordSanitizer.isComplete(clean)) { "pl and fr are required" }
        return transactions.inTransaction {
            val stored = requireNotNull(words.getWord(word.id)) { "word ${word.id} not found" }
            val checker = DuplicateChecker(words.getAllWords())
            val check = checker.check(clean.toCandidate(), excludeWordId = stored.id)
            val alreadyNear = checker.check(stored.toCandidate(), excludeWordId = stored.id).near
                .associate { it.existing.id to it.reasons }
            val newNear = check.near.filter { !alreadyNear[it.existing.id].orEmpty().containsAll(it.reasons) }
            when {
                check.isExact -> SaveWordResult.BlockedExact(check.exact)
                newNear.isNotEmpty() && !allowNearDuplicates -> SaveWordResult.NeedsConfirmation(newNear)
                else -> {
                    words.update(
                        clean.copy(
                            source = stored.source,
                            builtinKey = stored.builtinKey,
                            createdAt = stored.createdAt,
                            updatedAt = clock.nowMillis(),
                        ),
                    )
                    words.setDecks(stored.id, deckIds)
                    SaveWordResult.Saved(stored.id)
                }
            }
        }
    }

    /** Deletes the word with its cards, review logs and memberships. */
    suspend fun delete(wordId: Long) {
        transactions.inTransaction { words.delete(wordId) }
    }

    /** "Ajouter à ce paquet" from the exact-duplicate message: adds the existing word to [deckId]. */
    suspend fun addExistingToDeck(wordId: Long, deckId: Long) {
        words.addToDecks(wordId, setOf(deckId))
    }

    /** Saves an AI example (or replaces the existing one). */
    suspend fun setExample(wordId: Long, examplePl: String, exampleFr: String) {
        transactions.inTransaction {
            val word = requireNotNull(words.getWord(wordId)) { "word $wordId not found" }
            words.update(
                word.copy(
                    examplePl = examplePl.trim().ifEmpty { null },
                    exampleFr = exampleFr.trim().ifEmpty { null },
                    updatedAt = clock.nowMillis(),
                ),
            )
        }
    }

    /** Appends [text] to the word's note (separated by a blank line), e.g. an AI explanation. */
    suspend fun appendToNote(wordId: Long, text: String) {
        val addition = text.trim()
        if (addition.isEmpty()) return
        transactions.inTransaction {
            val word = requireNotNull(words.getWord(wordId)) { "word $wordId not found" }
            val existing = word.note?.trim().orEmpty()
            val note = if (existing.isEmpty()) addition else "$existing\n\n$addition"
            words.update(word.copy(note = note, updatedAt = clock.nowMillis()))
        }
    }
}

sealed interface SaveWordResult {
    data class Saved(val wordId: Long) : SaveWordResult
    data class BlockedExact(val duplicates: List<ExactDuplicate>) : SaveWordResult
    data class NeedsConfirmation(val duplicates: List<NearDuplicate>) : SaveWordResult
}
