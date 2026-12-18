package pl.fiszki.app.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.PlaceholderScreen

@Suppress("UNUSED_PARAMETER")
@Composable
fun HomeScreen(
    onStartStudy: (DeckSelection) -> Unit,
    onOpenDecks: () -> Unit,
    onOpenGenerate: () -> Unit,
    onOpenDuplicates: () -> Unit,
    onAddWord: () -> Unit,
) {
    PlaceholderScreen(title = stringResource(R.string.home_title))
}
