package pl.fiszki.core.study

import pl.fiszki.core.fsrs.FsrsParameters
import pl.fiszki.core.fsrs.FsrsReview
import pl.fiszki.core.fsrs.FsrsScheduler
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardWithWord
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Rating
import pl.fiszki.core.model.ReviewLog
import pl.fiszki.core.ports.CardRepository
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.ReviewLogRepository
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.ports.TransactionRunner

/**
 * One review session over [selection]. Every rating is written immediately (card(s) + log in one
 * transaction), and [next] rebuilds the queue from the store, so a process death never loses a rating:
 * a new session over the same selection resumes where the old one stopped. Only the undo history is
 * in memory. The scheduler is created from the current [pl.fiszki.core.model.StudySettings]
 * (desiredRetention) at each rating. Not thread-safe: call from one coroutine at a time.
 */
class StudySession(
    val selection: DeckSelection,
    private val cards: CardRepository,
    private val logs: ReviewLogRepository,
    private val settings: SettingsRepository,
    private val transactions: TransactionRunner,
    private val clock: Clock,
    private val queueBuilder: DailyQueueBuilder = DailyQueueBuilder(),
    private val handover: HandoverPolicy = HandoverPolicy(),
    private val schedulerFactory: (desiredRetention: Double) -> FsrsScheduler = { FsrsScheduler(FsrsParameters(desiredRetention = it)) },
) {
    /** The card to show now, or [NextCard.Finished]. Also used for the progress counters. */
    suspend fun next(): NextCard = TODO("core agent")

    /** Today's counters and queue for the current selection, without starting anything (home screen). */
    suspend fun overview(): SessionOverview = TODO("core agent")

    /**
     * Rates [cardId] (which must be the card [next] returned), applies FSRS and the handover, stores
     * the card(s) and the log atomically, and pushes an undo entry.
     */
    suspend fun rate(cardId: Long, rating: Rating, durationMs: Long): RateOutcome = TODO("core agent")

    val canUndo: Boolean get() = TODO("core agent")

    /** Restores the cards touched by the last rating and deletes its log; returns the card to show again. */
    suspend fun undo(): CardWithWord? = TODO("core agent")
}

sealed interface NextCard {
    data class Show(
        val item: CardWithWord,
        /** Result of each rating, for the interval under each button. */
        val previews: Map<Rating, FsrsReview>,
        val remaining: DailyQueue,
        val today: TodayCounts,
    ) : NextCard

    /** Nothing to study now. [nextDue] is when a (re)learning card comes back, if any today. */
    data class Finished(
        val today: TodayCounts,
        val nextDue: Long?,
    ) : NextCard
}

data class RateOutcome(
    val card: Card,
    val log: ReviewLog,
    val event: HandoverEvent?,
)

data class SessionOverview(
    val queue: DailyQueue,
    val today: TodayCounts,
    /** Consecutive study days with at least one review, ending today (or yesterday if not studied yet today). */
    val streakDays: Int,
)

/** The state before one rating, enough to restore it. */
data class UndoEntry(
    val cardBefore: Card,
    val siblingBefore: Card?,
    val logId: Long,
)
