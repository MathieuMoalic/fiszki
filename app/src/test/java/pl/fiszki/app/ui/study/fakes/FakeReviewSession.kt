package pl.fiszki.app.ui.study.fakes

import pl.fiszki.app.ui.study.ReviewSession
import pl.fiszki.core.fsrs.FsrsReview
import pl.fiszki.core.model.CardWithWord
import pl.fiszki.core.model.Rating
import pl.fiszki.core.model.ReviewLog
import pl.fiszki.core.study.DailyQueue
import pl.fiszki.core.study.HandoverEvent
import pl.fiszki.core.study.NextCard
import pl.fiszki.core.study.RateOutcome
import pl.fiszki.core.study.TodayCounts

/**
 * A queue that behaves like the persisted session: ratings are "stored" (kept in [rated]) and a new
 * [FakeReviewSession] built over the same [Store] resumes where the previous one stopped.
 */
class FakeReviewSession(private val store: Store) : ReviewSession {
    class Store(initial: List<CardWithWord>) {
        val queue: ArrayDeque<CardWithWord> = ArrayDeque(initial)
        val known: Map<Long, CardWithWord> = initial.associateBy { it.card.id }
        val rated = mutableListOf<RateCall>()
        var nextDue: Long? = null
        var events: Map<Long, HandoverEvent> = emptyMap()
        var failNext = false
        var failRate = false
    }

    data class RateCall(val cardId: Long, val rating: Rating, val durationMs: Long)

    private val undoStack = ArrayDeque<CardWithWord>()
    private var pinned: Long? = null
    var nextCalls = 0
        private set

    override suspend fun next(): NextCard {
        nextCalls++
        if (store.failNext) throw IllegalStateException("boom")
        pinned?.let { id ->
            store.queue.firstOrNull { it.card.id == id }?.let { store.queue.remove(it); store.queue.addFirst(it) }
        }
        val head = store.queue.firstOrNull()
            ?: return NextCard.Finished(TodayCounts(totalReviews = store.rated.size), store.nextDue)
        val previews = Rating.entries.associateWith { rating ->
            FsrsReview(
                card = head.card,
                rating = rating,
                reviewedAt = 0,
                stateBefore = head.card.state,
                elapsedDays = 0,
                scheduledDays = 0,
                intervalMillis = INTERVALS.getValue(rating),
            )
        }
        val queue = DailyQueue(items = store.queue.toList(), learningCount = 0, reviewCount = 0, newCount = store.queue.size)
        return NextCard.Show(head, previews, queue, TodayCounts(totalReviews = store.rated.size))
    }

    override suspend fun rate(cardId: Long, rating: Rating, durationMs: Long): RateOutcome {
        if (store.failRate) throw IllegalStateException("disk full")
        pinned = null
        val head = store.queue.removeFirst()
        check(head.card.id == cardId) { "rated $cardId but the head is ${head.card.id}" }
        store.rated += RateCall(cardId, rating, durationMs)
        undoStack.addLast(head)
        val log = ReviewLog(
            cardId = cardId, rating = rating, reviewedAt = 0, elapsedDays = 0, scheduledDays = 0,
            stateBefore = head.card.state, stabilityAfter = 1.0, difficultyAfter = 5.0, durationMs = durationMs,
        )
        return RateOutcome(head.card, log, store.events[cardId])
    }

    override val canUndo: Boolean get() = undoStack.isNotEmpty()

    override fun showFirst(cardId: Long) {
        pinned = cardId
    }

    override fun undoToken(): String? = undoStack.lastOrNull()?.card?.id?.toString()

    override suspend fun restoreUndo(token: String): Boolean {
        val id = token.toLongOrNull() ?: return false
        if (store.rated.lastOrNull()?.cardId != id) return false
        undoStack.addLast(store.known[id] ?: return false)
        return true
    }

    override suspend fun cardWithWord(cardId: Long): CardWithWord? = store.known[cardId]

    override suspend fun undo(): CardWithWord? {
        val last = undoStack.removeLastOrNull() ?: return null
        store.rated.removeAt(store.rated.lastIndex)
        store.queue.addFirst(last)
        pinned = last.card.id
        return last
    }

    companion object {
        val INTERVALS = mapOf(
            Rating.AGAIN to 60_000L,
            Rating.HARD to 6 * 60_000L,
            Rating.GOOD to 10 * 60_000L,
            Rating.EASY to 8 * 86_400_000L,
        )
    }
}
