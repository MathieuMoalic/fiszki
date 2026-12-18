package pl.fiszki.app.ui.home

import pl.fiszki.core.model.DeckSelection

/** Chip logic of the home deck picker: "Tous" is exclusive; unselecting the last deck means "Tous" again. */
object DeckSelectionToggle {
    fun toggleDeck(current: DeckSelection, deckId: Long): DeckSelection = when (current) {
        DeckSelection.All -> DeckSelection.Some(setOf(deckId))
        is DeckSelection.Some -> normalize(
            current.copy(deckIds = if (deckId in current.deckIds) current.deckIds - deckId else current.deckIds + deckId),
        )
    }

    fun toggleUnassigned(current: DeckSelection): DeckSelection = when (current) {
        DeckSelection.All -> DeckSelection.Some(emptySet(), includeUnassigned = true)
        is DeckSelection.Some -> normalize(current.copy(includeUnassigned = !current.includeUnassigned))
    }

    /** Drops decks that no longer exist (deleted since the selection was saved). */
    fun sanitize(selection: DeckSelection, existingDeckIds: Set<Long>): DeckSelection = when (selection) {
        DeckSelection.All -> DeckSelection.All
        is DeckSelection.Some -> normalize(selection.copy(deckIds = selection.deckIds intersect existingDeckIds))
    }

    private fun normalize(selection: DeckSelection.Some): DeckSelection =
        if (selection.isEmpty) DeckSelection.All else selection
}
