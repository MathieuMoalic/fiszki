package pl.fiszki.app.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.fiszki.core.model.DeckSelection

class StudyRouteTest {
    @Test
    fun allSelectionRoundTrips() {
        assertEquals(DeckSelection.All, StudyRoute.of(DeckSelection.All).selection)
    }

    @Test
    fun someSelectionRoundTrips() {
        val selection = DeckSelection.Some(deckIds = setOf(3L, 1L, 12L), includeUnassigned = true)
        val route = StudyRoute.of(selection)
        assertEquals("1,3,12", route.deckIds)
        assertEquals(selection, route.selection)
    }
}
