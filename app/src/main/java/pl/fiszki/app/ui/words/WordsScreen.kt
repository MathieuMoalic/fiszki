package pl.fiszki.app.ui.words

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.PlaceholderScreen

@Suppress("UNUSED_PARAMETER")
@Composable
fun WordsScreen(
    onAddWord: (deckId: Long?) -> Unit,
    onEditWord: (wordId: Long) -> Unit,
    onOpenDecks: () -> Unit,
    onOpenGenerate: (deckId: Long?) -> Unit,
    onOpenDuplicates: () -> Unit,
) {
    PlaceholderScreen(title = stringResource(R.string.words_title))
}
