package pl.fiszki.app.ui.duplicates

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.PlaceholderScreen

@Suppress("UNUSED_PARAMETER")
@Composable
fun DuplicatesScreen(
    onBack: () -> Unit,
    onOpenWord: (wordId: Long) -> Unit,
) {
    PlaceholderScreen(title = stringResource(R.string.duplicates_title), onBack = onBack)
}
