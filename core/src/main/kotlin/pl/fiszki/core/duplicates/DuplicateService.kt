package pl.fiszki.core.duplicates

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.ports.Clock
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
    private val clock: Clock = Clock.System,
) {
    /** Pairs from [DuplicateChecker.findPairs] over all words, minus dismissed ones; updates live. */
    fun observePairs(): Flow<List<DuplicatePair>> =
        combine(words.observeWords(DeckSelection.All), dismissals.observeDismissed()) { all, dismissed ->
            DuplicateChecker(all.map { it.word }).findPairs(dismissed)
        }.flowOn(Dispatchers.Default)

    /**
     * Merges the pair in one transaction: keeps the word whose cards have the higher total stability
     * (ties: the older word), unions the decks, keeps per direction the card with the higher stability
     * (moving it to the kept word if needed), moves every review log of the dropped cards onto the
     * kept card of the same direction, fills empty fields of the kept word from the dropped one, fixes
     * statuses so the pair stays coherent (never both locked; FR_PL unlocked if PL_FR is retired),
     * deletes the dropped word and forgets its dismissals.
     */
    suspend fun merge(pair: DuplicatePair): MergeResult = transactions.inTransaction {
        val plan = MergePlanner.plan(side(pair.first.id), side(pair.second.id), clock.nowMillis())
        for ((from, to) in plan.logMoves) logs.moveLogs(from, to)
        plan.cardsToDelete.forEach { cards.delete(it) }
        cards.update(plan.cardsToUpdate)
        words.update(plan.keptWord)
        words.setDecks(plan.keptWord.id, plan.deckIds)
        words.delete(plan.droppedWordId)
        dismissals.forgetWord(plan.droppedWordId)
        MergeResult(keptWordId = plan.keptWord.id, removedWordId = plan.droppedWordId)
    }

    suspend fun dismiss(pair: DuplicatePair) {
        dismissals.dismiss(pair.key)
    }

    private suspend fun side(wordId: Long): MergeSide {
        val word = requireNotNull(words.getWord(wordId)) { "word $wordId not found" }
        return MergeSide(word, cards.getCardsForWord(wordId), words.getDeckIds(wordId))
    }
}

data class MergeResult(
    val keptWordId: Long,
    val removedWordId: Long,
)
