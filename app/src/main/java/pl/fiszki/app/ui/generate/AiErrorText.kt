package pl.fiszki.app.ui.generate

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import pl.fiszki.app.ai.message
import pl.fiszki.core.ports.AiError

/** The French message for an [AiError] (strings_ai_errors.xml), with long provider details cut short. */
@Composable
@ReadOnlyComposable
fun aiErrorText(error: AiError): String {
    // Read like stringResource does, so the text follows configuration changes.
    LocalConfiguration.current
    val shown = if (error is AiError.Server) error.copy(message = error.message?.take(MAX_DETAIL)) else error
    return shown.message(LocalContext.current.resources)
}

private const val MAX_DETAIL = 200
