package pl.fiszki.app.ui.home

import kotlin.test.assertEquals
import org.junit.Test
import pl.fiszki.core.model.DeckSelection

class DeckSelectionToggleTest {
    @Test
    fun pickingADeckFromAllSelectsOnlyThatDeck() {
        assertEquals(DeckSelection.Some(setOf(3)), DeckSelectionToggle.toggleDeck(DeckSelection.All, 3))
    }

    @Test
    fun decksAddUpAndTheLastOneOffMeansAll() {
        val two = DeckSelectionToggle.toggleDeck(DeckSelection.Some(setOf(3)), 5)
        assertEquals(DeckSelection.Some(setOf(3, 5)), two)
        val one = DeckSelectionToggle.toggleDeck(two, 3)
        assertEquals(DeckSelection.Some(setOf(5)), one)
        assertEquals(DeckSelection.All, DeckSelectionToggle.toggleDeck(one, 5))
    }

    @Test
    fun unassignedCombinesWithDecks() {
        val unassigned = DeckSelectionToggle.toggleUnassigned(DeckSelection.All)
        assertEquals(DeckSelection.Some(emptySet(), includeUnassigned = true), unassigned)
        val withDeck = DeckSelectionToggle.toggleDeck(unassigned, 2)
        assertEquals(DeckSelection.Some(setOf(2), includeUnassigned = true), withDeck)
        assertEquals(DeckSelection.Some(setOf(2)), DeckSelectionToggle.toggleUnassigned(withDeck))
        assertEquals(DeckSelection.All, DeckSelectionToggle.toggleUnassigned(unassigned))
    }

    @Test
    fun deletedDecksAreDropped() {
        assertEquals(
            DeckSelection.Some(setOf(1)),
            DeckSelectionToggle.sanitize(DeckSelection.Some(setOf(1, 9)), existingDeckIds = setOf(1, 2)),
        )
        assertEquals(DeckSelection.All, DeckSelectionToggle.sanitize(DeckSelection.Some(setOf(9)), setOf(1)))
        assertEquals(
            DeckSelection.Some(emptySet(), includeUnassigned = true),
            DeckSelectionToggle.sanitize(DeckSelection.Some(setOf(9), includeUnassigned = true), setOf(1)),
        )
    }
}
