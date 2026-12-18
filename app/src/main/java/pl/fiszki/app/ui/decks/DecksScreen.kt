package pl.fiszki.app.ui.decks

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.PlaceholderScreen

@Suppress("UNUSED_PARAMETER")
@Composable
fun DecksScreen(
    onBack: () -> Unit,
    onOpenDeck: (deckId: Long) -> Unit,
    onGenerate: (deckId: Long) -> Unit,
    onStudyDeck: (DeckSelection) -> Unit,
) {
    PlaceholderScreen(title = stringResource(R.string.decks_title), onBack = onBack)
}
