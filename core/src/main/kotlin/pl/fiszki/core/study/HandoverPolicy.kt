package pl.fiszki.core.study

import pl.fiszki.core.fsrs.FsrsReview
import pl.fiszki.core.model.Card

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
    fun apply(review: FsrsReview, sibling: Card?, handoverDays: Int, nowMillis: Long): HandoverOutcome =
        TODO("core agent")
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
