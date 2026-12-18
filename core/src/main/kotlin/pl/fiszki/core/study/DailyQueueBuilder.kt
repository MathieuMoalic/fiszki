package pl.fiszki.core.study

import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.CardWithWord
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.StudySettings

/** What has already been done in the current study day, from the review logs. */
data class TodayCounts(
    /** New cards introduced today, not counting handover-born FR_PL cards. */
    val newIntroduced: Int = 0,
    /** REVIEW-state cards reviewed today. */
    val reviewsDone: Int = 0,
    /** All ratings today, for the home screen. */
    val totalReviews: Int = 0,
)

/**
 * Builds today's queue from ACTIVE cards (pure; no I/O). Each card appears at most once even if the
 * input repeats it (overlapping decks). Order:
 * 1. LEARNING/RELEARNING cards due now (due <= now), by due;
 * 2. REVIEW cards due before the end of the study day, by due, at most reviewCap - reviewsDone;
 * 3. handover-born NEW cards (activatedByHandover), by due then id, outside the new-card limit;
 * 4. other NEW cards by due then card id, at most newPerDay - newIntroduced;
 * 5. LEARNING/RELEARNING cards due within [learnAheadMillis], by due (shown early only when nothing
 *    else is left).
 */
class DailyQueueBuilder(private val learnAheadMillis: Long = DEFAULT_LEARN_AHEAD_MILLIS) {

    fun build(
        cards: List<CardWithWord>,
        nowMillis: Long,
        dayEndMillis: Long,
        settings: StudySettings,
        today: TodayCounts,
    ): DailyQueue {
        val unique = LinkedHashMap<Long, CardWithWord>()
        for (item in cards) {
            if (item.card.status == CardStatus.ACTIVE) unique.putIfAbsent(item.card.id, item)
        }
        val byDue = compareBy<CardWithWord>({ it.card.due }, { it.card.id })
        val learning = unique.values.filter { it.card.state == FsrsState.LEARNING || it.card.state == FsrsState.RELEARNING }
        val learningNow = learning.filter { it.card.due <= nowMillis }.sortedWith(byDue)
        val reviewLimit = (settings.reviewCap - today.reviewsDone).coerceAtLeast(0)
        val reviews = unique.values
            .filter { it.card.state == FsrsState.REVIEW && it.card.due < dayEndMillis }
            .sortedWith(byDue)
            .take(reviewLimit)
        val (handoverNew, plainNew) = unique.values.filter { it.card.state == FsrsState.NEW }.partition { it.card.activatedByHandover }
        val newLimit = (settings.newPerDay - today.newIntroduced).coerceAtLeast(0)
        val news = handoverNew.sortedWith(byDue) + plainNew.sortedWith(byDue).take(newLimit)
        val aheadLimit = nowMillis + learnAheadMillis
        val learningAhead = learning.filter { it.card.due in (nowMillis + 1)..aheadLimit }.sortedWith(byDue)
        val nextLearningDue = learning.filter { it.card.due > aheadLimit }.minOfOrNull { it.card.due }
        return DailyQueue(
            items = learningNow + reviews + news + learningAhead,
            learningCount = learningNow.size + learningAhead.size,
            reviewCount = reviews.size,
            newCount = news.size,
            nextLearningDue = nextLearningDue,
        )
    }

    companion object {
        /**
         * The shortest learning step (1 min). A longer window would show a card on its 10 minute step
         * a minute after it was rated whenever the queue runs short, and FSRS would then graduate it
         * on a rating that tested nothing.
         */
        const val DEFAULT_LEARN_AHEAD_MILLIS: Long = 60 * 1000L
    }
}

/**
 * [items] is the study order. [nextLearningDue] is the earliest due of a (re)learning card that is
 * not in [items] yet (beyond the learn-ahead window), so the UI can say "revenez dans 12 min".
 */
data class DailyQueue(
    val items: List<CardWithWord>,
    val learningCount: Int,
    val reviewCount: Int,
    val newCount: Int,
    val nextLearningDue: Long? = null,
) {
    val isEmpty: Boolean get() = items.isEmpty()
    val size: Int get() = items.size

    companion object {
        val EMPTY = DailyQueue(emptyList(), 0, 0, 0)
    }
}
