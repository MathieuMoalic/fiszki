package pl.fiszki.app.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.PlaceholderScreen

@Suppress("UNUSED_PARAMETER")
@Composable
fun SettingsScreen(
    onOpenDuplicates: () -> Unit,
    onOpenDecks: () -> Unit,
) {
    PlaceholderScreen(title = stringResource(R.string.settings_title))
}
