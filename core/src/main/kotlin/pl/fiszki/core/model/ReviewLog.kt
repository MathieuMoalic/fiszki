package pl.fiszki.core.model

/**
 * One rating given to a card. [elapsedDays] is the whole days since the card's previous review
 * (0 for the first one), [scheduledDays] the interval this review set, [stateBefore] the card's
 * FSRS state when it was shown, [durationMs] the time from showing the prompt to rating it.
 */
data class ReviewLog(
    val id: Long = 0,
    val cardId: Long,
    val rating: Rating,
    val reviewedAt: Long,
    val elapsedDays: Int,
    val scheduledDays: Int,
    val stateBefore: FsrsState,
    val stabilityAfter: Double,
    val difficultyAfter: Double,
    val durationMs: Long,
)
