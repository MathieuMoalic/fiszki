package pl.fiszki.core.fsrs

import pl.fiszki.core.model.Card
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Rating

/**
 * FSRS-6 scheduler with the same behaviour as py-fsrs v6 `Scheduler.review_card` (fuzz off).
 * It only touches the FSRS fields of a card (state, step, stability, difficulty, due, lastReview,
 * reps, lapses, scheduledDays); [Card.status] is the [pl.fiszki.core.study.HandoverPolicy]'s business.
 * A NEW card is scheduled like py-fsrs's fresh Learning card at step 0.
 */
class FsrsScheduler(val parameters: FsrsParameters = FsrsParameters()) {

    /** Applies [rating] at [nowMillis] and returns the updated card plus what to log. */
    fun review(card: Card, rating: Rating, nowMillis: Long): FsrsReview = TODO("core agent")

    /** What each rating would do right now, for the interval labels on the four buttons. */
    fun preview(card: Card, nowMillis: Long): Map<Rating, FsrsReview> = TODO("core agent")

    /** Probability of recall at [nowMillis]; null for a card that has never been reviewed. */
    fun retrievability(card: Card, nowMillis: Long): Double? = TODO("core agent")
}

/**
 * The outcome of one review. [intervalMillis] = card.due - reviewedAt (the handover rule compares it
 * to handoverDays). [elapsedDays] and [scheduledDays] go to the review log.
 */
data class FsrsReview(
    val card: Card,
    val rating: Rating,
    val reviewedAt: Long,
    val stateBefore: FsrsState,
    val elapsedDays: Int,
    val scheduledDays: Int,
    val intervalMillis: Long,
)
