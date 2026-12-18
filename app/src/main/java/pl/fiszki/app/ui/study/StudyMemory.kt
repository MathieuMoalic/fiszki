package pl.fiszki.app.ui.study

import pl.fiszki.core.model.DeckSelection

/** The last rating of any review session in this process, for the next [StudyViewModel]. */
class StudyMemory {
    @Volatile var last: LastRating? = null

    /**
     * [selection] is the deck selection the rating was given under: only a session over the same
     * selection may offer its undo, since another one may not show the card that comes back.
     */
    data class LastRating(
        val undoToken: String,
        val failedCardId: Long?,
        val selection: DeckSelection,
    )
}
