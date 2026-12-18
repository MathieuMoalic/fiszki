package pl.fiszki.app.ui.navigation

import kotlinx.serialization.Serializable
import pl.fiszki.core.model.DeckSelection

/** Type-safe routes. In a ViewModel read the arguments with `savedStateHandle.toRoute<StudyRoute>()`. */

const val NO_ID: Long = -1L

@Serializable
data object HomeRoute

/** [deckId] = NO_ID shows every word; [UNASSIGNED_DECK_ID] shows "Sans paquet". */
@Serializable
data class WordsRoute(val deckId: Long = NO_ID) {
    companion object {
        const val UNASSIGNED_DECK_ID: Long = -2L
    }
}

@Serializable
data object StatsRoute

@Serializable
data object SettingsRoute

/** Réglages pushed over another screen (no bottom bar, a back arrow), optionally scrolled to the AI section. */
@Serializable
data class PushedSettingsRoute(val scrollToAi: Boolean = false)

/** Deck ids travel as a comma-separated string; use [selection] / [of] rather than the raw fields. */
@Serializable
data class StudyRoute(
    val all: Boolean = true,
    val deckIds: String = "",
    val includeUnassigned: Boolean = false,
) {
    val selection: DeckSelection
        get() = if (all) {
            DeckSelection.All
        } else {
            DeckSelection.Some(
                deckIds = deckIds.split(',').mapNotNull { it.trim().toLongOrNull() }.toSet(),
                includeUnassigned = includeUnassigned,
            )
        }

    companion object {
        fun of(selection: DeckSelection): StudyRoute = when (selection) {
            DeckSelection.All -> StudyRoute(all = true)
            is DeckSelection.Some -> StudyRoute(
                all = false,
                deckIds = selection.deckIds.sorted().joinToString(","),
                includeUnassigned = selection.includeUnassigned,
            )
        }
    }
}

/** Add when [wordId] = NO_ID; [deckId] pre-selects a deck for a new word. */
@Serializable
data class WordEditRoute(val wordId: Long = NO_ID, val deckId: Long = NO_ID)

@Serializable
data object DecksRoute

/** [deckId] pre-selects the target deck; NO_ID lets the user pick. */
@Serializable
data class GenerateRoute(val deckId: Long = NO_ID)

@Serializable
data object DuplicatesRoute
