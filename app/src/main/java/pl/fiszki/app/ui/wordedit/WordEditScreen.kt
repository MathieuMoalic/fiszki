package pl.fiszki.app.ui.wordedit

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.PlaceholderScreen

@Suppress("UNUSED_PARAMETER")
@Composable
fun WordEditScreen(
    onDone: () -> Unit,
    onOpenWord: (wordId: Long) -> Unit,
) {
    PlaceholderScreen(title = stringResource(R.string.word_add_title), onBack = onDone)
}
