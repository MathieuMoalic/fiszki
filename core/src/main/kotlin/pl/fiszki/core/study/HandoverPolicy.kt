package pl.fiszki.core.study

import pl.fiszki.core.fsrs.FsrsReview
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Rating

/**
 * The PL_FR -> FR_PL direction handover:
 * - A PL_FR review that schedules the card >= handoverDays out retires PL_FR. If FR_PL was LOCKED it
 *   becomes ACTIVE as NEW, due now, with activatedByHandover = true (event HANDED_OVER); if FR_PL was
 *   already active (after a reactivation) it is left alone (event PL_FR_RETIRED).
 * - An FR_PL card in REVIEW (stateBefore) rated AGAIN reactivates a RETIRED PL_FR: ACTIVE, due now,
 *   FSRS memory kept (event PL_FR_REACTIVATED). FR_PL keeps relearning; both are active.
 */
class HandoverPolicy {

    /**
     * @param review the scheduler's result for the reviewed card (status not changed yet).
     * @param sibling the other direction's card of the same word, as currently stored.
     */
    fun apply(review: FsrsReview, sibling: Card?, handoverDays: Int, nowMillis: Long): HandoverOutcome {
        val reviewed = review.card
        val unchanged = HandoverOutcome(reviewed, null, null)
        if (sibling == null || reviewed.status != CardStatus.ACTIVE) return unchanged
        return when (reviewed.direction) {
            Direction.PL_FR -> {
                if (review.intervalMillis < handoverDays.toLong() * DAY_MILLIS) return unchanged
                val retired = reviewed.copy(status = CardStatus.RETIRED)
                when (sibling.status) {
                    CardStatus.ACTIVE -> HandoverOutcome(retired, null, HandoverEvent.PL_FR_RETIRED)
                    CardStatus.LOCKED -> HandoverOutcome(
                        retired,
                        unlockedAsNew(sibling, nowMillis),
                        HandoverEvent.HANDED_OVER,
                    )
                    // FR_PL is never retired by the rules; if a restored backup has it so, bring it back as is.
                    CardStatus.RETIRED -> HandoverOutcome(
                        retired,
                        sibling.copy(status = CardStatus.ACTIVE, due = minOf(sibling.due, nowMillis)),
                        HandoverEvent.HANDED_OVER,
                    )
                }
            }
            Direction.FR_PL -> {
                val lapsed = review.stateBefore == FsrsState.REVIEW && review.rating == Rating.AGAIN
                if (!lapsed || sibling.status == CardStatus.ACTIVE) return unchanged
                HandoverOutcome(
                    reviewed,
                    sibling.copy(status = CardStatus.ACTIVE, due = nowMillis),
                    HandoverEvent.PL_FR_REACTIVATED,
                )
            }
        }
    }

    private fun unlockedAsNew(card: Card, nowMillis: Long): Card = card.copy(
        status = CardStatus.ACTIVE,
        state = FsrsState.NEW,
        step = null,
        stability = null,
        difficulty = null,
        due = nowMillis,
        lastReview = null,
        reps = 0,
        lapses = 0,
        scheduledDays = 0,
        activatedByHandover = true,
    )

    private companion object {
        const val DAY_MILLIS = 86_400_000L
    }
}

/** [reviewed] and [sibling] are the cards to store; [sibling] is null when it did not change. */
data class HandoverOutcome(
    val reviewed: Card,
    val sibling: Card?,
    val event: HandoverEvent?,
)

enum class HandoverEvent {
    /** First handover: FR_PL unlocked. */
    HANDED_OVER,
    /** PL_FR retired again after a reactivation. */
    PL_FR_RETIRED,
    /** An FR_PL lapse brought PL_FR back. */
    PL_FR_REACTIVATED,
}
