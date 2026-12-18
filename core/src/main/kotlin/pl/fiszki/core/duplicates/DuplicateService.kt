package pl.fiszki.core.duplicates

import kotlinx.coroutines.flow.Flow
import pl.fiszki.core.ports.CardRepository
import pl.fiszki.core.ports.DuplicateDismissalRepository
import pl.fiszki.core.ports.ReviewLogRepository
import pl.fiszki.core.ports.TransactionRunner
import pl.fiszki.core.ports.WordRepository

/** The Doublons screen: suspected pairs across the collection, merge, dismiss. */
class DuplicateService(
    private val words: WordRepository,
    private val cards: CardRepository,
    private val logs: ReviewLogRepository,
    private val dismissals: DuplicateDismissalRepository,
    private val transactions: TransactionRunner,
) {
    /** Pairs from [DuplicateChecker.findPairs] over all words, minus dismissed ones; updates live. */
    fun observePairs(): Flow<List<DuplicatePair>> = TODO("core agent")

    /**
     * Merges the pair in one transaction: keeps the word whose cards have the higher total stability
     * (ties: the older word), unions the decks, keeps per direction the card with the higher stability
     * (moving it to the kept word if needed), moves every review log of the dropped cards onto the
     * kept card of the same direction, fills empty fields of the kept word from the dropped one, fixes
     * statuses so the pair stays coherent (never both locked; FR_PL unlocked if PL_FR is retired),
     * deletes the dropped word and forgets its dismissals.
     */
    suspend fun merge(pair: DuplicatePair): MergeResult = TODO("core agent")

    suspend fun dismiss(pair: DuplicatePair): Unit = TODO("core agent")
}

data class MergeResult(
    val keptWordId: Long,
    val removedWordId: Long,
)
