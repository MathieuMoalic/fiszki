package pl.fiszki.app.ui.generate

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.PlaceholderScreen

@Suppress("UNUSED_PARAMETER")
@Composable
fun GenerateScreen(
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    PlaceholderScreen(title = stringResource(R.string.generate_title), onBack = onBack)
}
