package pl.fiszki.app.ui.generate

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pl.fiszki.app.R
import pl.fiszki.core.ports.AiError

/** The French message for an [AiError], shared by every AI feature. */
@Composable
fun aiErrorText(error: AiError): String = when (error) {
    AiError.NoApiKey -> stringResource(R.string.ai_error_no_key)
    AiError.Unauthorized -> stringResource(R.string.ai_error_unauthorized)
    is AiError.RateLimited -> error.retryAfterSeconds?.takeIf { it > 0 }
        ?.let { stringResource(R.string.ai_error_rate_limited_seconds, it) }
        ?: stringResource(R.string.ai_error_rate_limited)
    is AiError.ModelNotFound -> stringResource(R.string.ai_error_model_not_found, error.model)
    is AiError.Network -> stringResource(R.string.ai_error_network)
    AiError.Timeout -> stringResource(R.string.ai_error_timeout)
    is AiError.Server -> error.message?.takeIf { it.isNotBlank() }
        ?.let { stringResource(R.string.ai_error_server_detail, error.httpCode, it.take(MAX_DETAIL)) }
        ?: stringResource(R.string.ai_error_server, error.httpCode)
    is AiError.BadResponse -> stringResource(R.string.ai_error_bad_response)
    AiError.InvalidBaseUrl -> stringResource(R.string.ai_error_invalid_url)
}

private const val MAX_DETAIL = 200
