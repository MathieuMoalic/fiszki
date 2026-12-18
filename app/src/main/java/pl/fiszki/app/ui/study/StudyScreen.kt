package pl.fiszki.app.ui.study

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.PlaceholderScreen

@Suppress("UNUSED_PARAMETER")
@Composable
fun StudyScreen(
    onExit: () -> Unit,
    onEditWord: (wordId: Long) -> Unit,
) {
    PlaceholderScreen(title = stringResource(R.string.study_title), onBack = onExit)
}
