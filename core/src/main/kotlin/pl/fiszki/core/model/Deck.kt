package pl.fiszki.core.model

/**
 * A named group of words. Words and decks are many-to-many: a word can sit in several decks,
 * and a word in no deck is shown under the virtual "Sans paquet" group.
 *
 * [builtinKey] is the starter-deck id (e.g. "travail") so seeding finds the deck again
 * after the user renames it; null for decks the user created.
 */
data class Deck(
    val id: Long = 0,
    val name: String,
    val builtin: Boolean = false,
    val builtinKey: String? = null,
    val createdAt: Long = 0,
)

data class DeckWithCount(
    val deck: Deck,
    val wordCount: Int,
)

/** Which words a study session or a list draws from. */
sealed interface DeckSelection {
    /** Every word, whatever its decks (including words in no deck). */
    data object All : DeckSelection

    /**
     * Words in ANY of [deckIds]; each word (and card) is taken once even if it sits in several
     * selected decks. [includeUnassigned] adds the words that are in no deck ("Sans paquet").
     */
    data class Some(
        val deckIds: Set<Long>,
        val includeUnassigned: Boolean = false,
    ) : DeckSelection {
        val isEmpty: Boolean get() = deckIds.isEmpty() && !includeUnassigned
    }
}
