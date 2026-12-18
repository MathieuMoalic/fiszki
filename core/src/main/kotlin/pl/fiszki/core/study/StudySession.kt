package pl.fiszki.core.study

import pl.fiszki.core.fsrs.FsrsParameters
import pl.fiszki.core.fsrs.FsrsReview
import pl.fiszki.core.fsrs.FsrsScheduler
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.StudySettings
import pl.fiszki.core.model.CardWithWord
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Rating
import pl.fiszki.core.model.ReviewLog
import pl.fiszki.core.ports.CardRepository
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.ReviewLogRepository
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.ports.TransactionRunner
import pl.fiszki.core.stats.StatsCalculator
import pl.fiszki.core.time.StudyDay

/**
 * One review session over [selection]. Every rating is written immediately (card(s) + log in one
 * transaction), and [next] rebuilds the queue from the store, so a process death never loses a rating:
 * a new session over the same selection resumes where the old one stopped. The undo history is in
 * memory; a screen keeps [lastUndo] and hands it back with [restoreUndo] after a process death. The scheduler is created from the current [pl.fiszki.core.model.StudySettings]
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
    private val undoStack = ArrayDeque<UndoEntry>()

    /** Set by [undo] so the restored card is shown next even if the queue order would put it later. */
    private var pinnedCardId: Long? = null

    /** The last rating since [next] last ran, so a double tap on a rating button rates only once. */
    private var lastRated: RateOutcome? = null

    /**
     * The word of the latest rating. Its cards go to the back of the queue while anything else is
     * left: a handover-born FR_PL card (or a reactivated PL_FR) shown right after its sibling would
     * be rated with the answer still on screen, which tests nothing and inflates FSRS's first rating.
     */
    private var lastRatedWordId: Long? = null

    /** The card to show now, or [NextCard.Finished]. Also used for the progress counters. */
    suspend fun next(): NextCard {
        lastRated = null
        val context = loadContext()
        val queue = pinFirst(deferLastRatedWord(context.queue))
        val first = queue.items.firstOrNull()
            ?: return NextCard.Finished(context.today, queue.nextDue?.takeIf { it < context.dayEnd }, queue.newHeldBack)
        val scheduler = schedulerFactory(context.settings.desiredRetention)
        return NextCard.Show(
            item = first,
            previews = scheduler.preview(first.card, context.now),
            remaining = queue,
            today = context.today,
        )
    }

    /** Today's counters and queue for the current selection, without starting anything (home screen). */
    suspend fun overview(): SessionOverview {
        val context = loadContext()
        return SessionOverview(
            queue = context.queue,
            today = context.today,
            streakDays = streak(context),
        )
    }

    /**
     * Rates [cardId] (which must be the card [next] returned), applies FSRS and the handover, stores
     * the card(s) and the log atomically, and pushes an undo entry. Rating the same card again before
     * the next [next] call returns the first outcome without rating twice (double tap).
     *
     * @throws IllegalStateException when the card no longer exists or is not ACTIVE (e.g. merged away).
     */
    suspend fun rate(cardId: Long, rating: Rating, durationMs: Long): RateOutcome {
        lastRated?.takeIf { it.card.id == cardId }?.let { return it }
        val now = clock.nowMillis()
        val studySettings = settings.getStudySettings()
        val scheduler = schedulerFactory(studySettings.desiredRetention)
        val outcome = transactions.inTransaction {
            val card = checkNotNull(cards.getCard(cardId)) { "card $cardId not found" }
            check(card.status == CardStatus.ACTIVE) { "card $cardId is ${card.status}, not ACTIVE" }
            val sibling = cards.getCard(card.wordId, card.direction.other())
            val review = scheduler.review(card, rating, now)
            val handed = handover.apply(review, sibling, studySettings.handoverDays, now)
            cards.update(handed.reviewed)
            handed.sibling?.let { cards.update(it) }
            val log = ReviewLog(
                cardId = card.id,
                rating = rating,
                reviewedAt = now,
                elapsedDays = review.elapsedDays,
                scheduledDays = review.scheduledDays,
                stateBefore = review.stateBefore,
                stabilityAfter = handed.reviewed.stability ?: 0.0,
                difficultyAfter = handed.reviewed.difficulty ?: 0.0,
                durationMs = durationMs.coerceAtLeast(0),
            )
            val logId = logs.insert(log)
            RateOutcome(handed.reviewed, log.copy(id = logId), handed.event) to
                UndoEntry(
                    cardBefore = card,
                    siblingBefore = if (handed.sibling != null) sibling else null,
                    logId = logId,
                    cardAfter = handed.reviewed,
                    siblingAfter = handed.sibling,
                )
        }
        undoStack.addLast(outcome.second)
        while (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        pinnedCardId = null
        lastRated = outcome.first
        lastRatedWordId = outcome.first.card.wordId
        return outcome.first
    }

    val canUndo: Boolean get() = undoStack.isNotEmpty()

    /** What [undo] would restore now, small enough to keep in saved state. */
    val lastUndo: UndoEntry? get() = undoStack.lastOrNull()

    /**
     * Puts back an entry kept from an earlier session (process death, screen left and reopened).
     * Accepted only while its log is still the latest of its card and its cards are still exactly as
     * the rating left them: a rating given since, a backup merge or a Doublons merge may have changed
     * them, and undoing would then overwrite that newer progress with the pre-rating snapshot.
     */
    suspend fun restoreUndo(entry: UndoEntry): Boolean {
        if (undoStack.any { it.logId == entry.logId }) return true
        val latest = logs.getForCard(entry.cardBefore.id).maxWithOrNull(compareBy({ it.reviewedAt }, { it.id })) ?: return false
        if (latest.id != entry.logId) return false
        if (!stillAsRated(entry)) return false
        undoStack.addLast(entry)
        return true
    }

    private suspend fun stillAsRated(entry: UndoEntry): Boolean {
        val after = entry.cardAfter ?: return false
        if (cards.getCard(after.id) != after) return false
        val siblingAfter = entry.siblingAfter ?: return true
        return cards.getCard(siblingAfter.id) == siblingAfter
    }

    /** A card with its word as stored now, or null when it is gone. */
    suspend fun cardWithWord(cardId: Long): CardWithWord? = cards.getCardWithWord(cardId)

    /**
     * Shows [cardId] first on the next [next] calls while it is still in the queue, until a rating.
     * A screen restored after process death uses it to come back to the card it was showing, which
     * a learning card falling due in the meantime would otherwise push back.
     */
    fun showFirst(cardId: Long) {
        pinnedCardId = cardId
    }

    /**
     * Restores the cards touched by the last rating and deletes its log; returns the card to show again.
     * Returns null when there is nothing to undo or the card has disappeared since (merged, deleted).
     */
    suspend fun undo(): CardWithWord? {
        val entry = undoStack.removeLastOrNull() ?: return null
        lastRated = null
        lastRatedWordId = null
        val restored = transactions.inTransaction {
            if (!stillAsRated(entry)) return@inTransaction null
            cards.update(entry.cardBefore)
            entry.siblingBefore?.let { cards.update(it) }
            logs.delete(entry.logId)
            cards.getCardWithWord(entry.cardBefore.id)
        }
        pinnedCardId = restored?.card?.id
        return restored
    }

    private suspend fun loadContext(): Context {
        val now = clock.nowMillis()
        val studySettings = settings.getStudySettings()
        val zone = clock.zone()
        val dayStart = StudyDay.startMillis(now, zone, studySettings.dayStartHour)
        val dayEnd = StudyDay.endMillis(now, zone, studySettings.dayStartHour)
        val today = TodayCounts(
            newIntroduced = logs.countNewIntroducedSince(dayStart),
            reviewsDone = logs.countReviewsSince(dayStart),
            totalReviews = logs.getSince(dayStart).size,
        )
        val queue = queueBuilder.build(cards.getActiveCards(selection), now, dayEnd, studySettings, today)
        return Context(now, dayStart, dayEnd, studySettings, today, queue)
    }

    private fun deferLastRatedWord(queue: DailyQueue): DailyQueue {
        val wordId = lastRatedWordId ?: return queue
        val (same, others) = queue.items.partition { it.card.wordId == wordId }
        if (same.isEmpty() || others.isEmpty()) return queue
        return queue.copy(items = others + same)
    }

    private fun pinFirst(queue: DailyQueue): DailyQueue {
        val pinned = pinnedCardId ?: return queue
        val index = queue.items.indexOfFirst { it.card.id == pinned }
        if (index <= 0) return queue
        val items = queue.items.toMutableList()
        items.add(0, items.removeAt(index))
        return queue.copy(items = items)
    }

    /** Looks back in growing windows so a long streak never needs the whole log history at once. */
    private suspend fun streak(context: Context): Int {
        val calculator = StatsCalculator()
        val zone = clock.zone()
        var windowDays = 64L
        while (true) {
            val from = context.dayStart - windowDays * DAY_MILLIS
            val recent = logs.getSince(from)
            val days = calculator.streak(recent, context.now, zone, context.settings.dayStartHour)
            if (days < windowDays - 1 || windowDays > MAX_STREAK_WINDOW_DAYS) return days
            windowDays *= 4
        }
    }

    private data class Context(
        val now: Long,
        val dayStart: Long,
        val dayEnd: Long,
        val settings: StudySettings,
        val today: TodayCounts,
        val queue: DailyQueue,
    )

    private companion object {
        const val MAX_UNDO = 100
        const val DAY_MILLIS = 86_400_000L
        const val MAX_STREAK_WINDOW_DAYS = 40_000L
    }
}

private fun Direction.other(): Direction = if (this == Direction.PL_FR) Direction.FR_PL else Direction.PL_FR

sealed interface NextCard {
    data class Show(
        val item: CardWithWord,
        /** Result of each rating, for the interval under each button. */
        val previews: Map<Rating, FsrsReview>,
        /** Today's queue for the selection, [item] included (it is the first entry). */
        val remaining: DailyQueue,
        val today: TodayCounts,
    ) : NextCard

    /**
     * Nothing to study now. [nextDue] is when a (re)learning card comes back, if any today;
     * [newHeldBack] is how many new cards today's new-card limit keeps back.
     */
    data class Finished(
        val today: TodayCounts,
        val nextDue: Long?,
        val newHeldBack: Int = 0,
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

/**
 * The state before one rating, enough to restore it, and the cards as the rating left them, so a
 * restore can tell whether anything changed them since. [siblingBefore]/[siblingAfter] are set only
 * when the handover changed the sibling. An entry without [cardAfter] (older app version) is refused.
 */
@kotlinx.serialization.Serializable
data class UndoEntry(
    val cardBefore: Card,
    val siblingBefore: Card?,
    val logId: Long,
    val cardAfter: Card? = null,
    val siblingAfter: Card? = null,
) {
    fun encode(): String = Json.encodeToString(serializer(), this)

    companion object {
        private val Json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

        /** Null for anything that is not an encoded entry (e.g. written by another app version). */
        fun decode(text: String): UndoEntry? = runCatching { Json.decodeFromString(serializer(), text) }.getOrNull()
    }
}
