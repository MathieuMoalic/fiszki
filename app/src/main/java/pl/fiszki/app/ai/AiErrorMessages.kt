package pl.fiszki.app.ai

import android.content.res.Resources
import pl.fiszki.app.R
import pl.fiszki.core.ports.AiError

/** The one French sentence shown for each [AiError]. */
fun AiError.message(resources: Resources): String = when (this) {
    AiError.NoApiKey -> resources.getString(R.string.ai_error_no_key)
    AiError.Unauthorized -> resources.getString(R.string.ai_error_unauthorized)
    AiError.Forbidden -> resources.getString(R.string.ai_error_forbidden)
    is AiError.InsufficientCredits -> affordableTokens
        ?.let { resources.getString(R.string.ai_error_insufficient_credits_tokens, it) }
        ?: resources.getString(R.string.ai_error_insufficient_credits)
    is AiError.RateLimited -> retryAfterSeconds?.takeIf { it in 1..3600 }
        ?.let { resources.getString(R.string.ai_error_rate_limited_seconds, it.toInt()) }
        ?: resources.getString(R.string.ai_error_rate_limited)
    is AiError.ModelNotFound -> resources.getString(R.string.ai_error_model_not_found, model)
    is AiError.Network -> resources.getString(R.string.ai_error_network)
    AiError.Timeout -> resources.getString(R.string.ai_error_timeout)
    is AiError.Server -> message?.takeIf { it.isNotBlank() }
        ?.let { resources.getString(R.string.ai_error_server_detail, httpCode, it) }
        ?: resources.getString(R.string.ai_error_server, httpCode)
    is AiError.BadResponse -> resources.getString(R.string.ai_error_bad_response)
    AiError.InvalidBaseUrl -> resources.getString(R.string.ai_error_invalid_base_url)
    AiError.InvalidApiKey -> resources.getString(R.string.ai_error_invalid_api_key)
    AiError.EndpointNotFound -> resources.getString(R.string.ai_error_endpoint_not_found)
    AiError.CleartextBlocked -> resources.getString(R.string.ai_error_cleartext)
}
