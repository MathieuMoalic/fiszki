package pl.fiszki.app.ai

import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.UnknownServiceException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.AiResult

/** What one call needs; read from settings right before each call. */
data class AiConfig(
    val baseUrl: String,
    val model: String,
    val apiKey: String?,
)

data class ChatMessage(val role: String, val content: String) {
    companion object {
        fun system(content: String) = ChatMessage("system", content)
        fun user(content: String) = ChatMessage("user", content)
    }
}

data class ChatOptions(
    val jsonMode: Boolean,
    val maxTokens: Int,
    /**
     * The smallest output budget this request is still worth sending with. A provider that says the
     * balance only covers fewer tokens than [maxTokens] gets one retry with that budget if it is at least this.
     */
    val minTokens: Int = maxTokens,
    val temperature: Double? = null,
    /** False when any 2xx answer will do, even with no text (the connection test). */
    val requireContent: Boolean = true,
)

data class Completion(
    val content: String,
    /** The model id the provider says answered, when it says. */
    val model: String?,
    val finishReason: String?,
)

/**
 * POST {baseUrl}/chat/completions on any OpenAI-compatible provider, mapping every failure to [AiError].
 * Never throws except for coroutine cancellation.
 */
class ChatCompletionsClient(
    private val http: OkHttpClient,
    private val json: Json = AiJson.json,
    /** Request building and parsing a long answer stay off the caller's (often main) thread. */
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    /**
     * Providers that rejected `response_format` or `temperature` with a 400 for a given base URL and model;
     * later calls skip those parameters instead of failing twice.
     */
    private val plainOnly = ConcurrentHashMap.newKeySet<String>()

    /**
     * Providers that want `max_completion_tokens` instead of `max_tokens` (OpenAI's reasoning models
     * reject the latter with a 400).
     */
    private val completionTokens = ConcurrentHashMap.newKeySet<String>()

    /** Output-token limits providers stated in a 400 ("at most 4096"), per base URL and model. */
    private val tokenCaps = ConcurrentHashMap<String, Int>()

    /** Providers that rejected the token parameter without saying what they accept; it is left out. */
    private val noTokenLimit = ConcurrentHashMap.newKeySet<String>()

    suspend fun complete(config: AiConfig, messages: List<ChatMessage>, options: ChatOptions): AiResult<Completion> =
        withContext(dispatcher) { completeHere(config, messages, options) }

    private suspend fun completeHere(config: AiConfig, messages: List<ChatMessage>, options: ChatOptions): AiResult<Completion> {
        val apiKey = ApiKeys.clean(config.apiKey)
        if (apiKey.isEmpty()) return AiResult.Failure(AiError.NoApiKey)
        if (!ApiKeys.isValid(apiKey)) return AiResult.Failure(AiError.InvalidApiKey)
        val url = chatCompletionsUrl(config.baseUrl) ?: return AiResult.Failure(AiError.InvalidBaseUrl)
        val model = config.model.trim()
        val providerKey = "$url|$model"
        val hasOptional = options.jsonMode || options.temperature != null

        var includeOptional = providerKey !in plainOnly
        // Not remembered like tokenCaps: the balance changes with every call and every top-up.
        var affordable: Int? = null
        fun tokens(): TokenLimit = when {
            providerKey in noTokenLimit -> TokenLimit.None
            else -> TokenLimit.Value(
                name = if (providerKey in completionTokens) "max_completion_tokens" else "max_tokens",
                value = listOfNotNull(options.maxTokens, tokenCaps[providerKey], affordable).min(),
            )
        }
        var limit = tokens()
        var attempt = send(url, apiKey, model, messages, options, includeOptional, limit)
        repeat(MAX_RETRIES) {
            if (attempt !is Attempt.Rejected) return attempt.toResult(model)
            val rejected = attempt as Attempt.Rejected
            val sent = limit as? TokenLimit.Value
            val statedCap = rejected.statedTokenCap()
            val canAfford = rejected.affordableTokens()
            when {
                rejected.code == 402 -> if (
                    sent != null && canAfford != null && canAfford < sent.value && canAfford >= options.minTokens
                ) {
                    affordable = canAfford
                } else {
                    return attempt.toResult(model)
                }
                sent != null && statedCap != null && statedCap < sent.value -> tokenCaps[providerKey] = statedCap
                sent != null && rejected.mentions(UNSUPPORTED_MAX_TOKENS_HINT) && providerKey !in completionTokens ->
                    completionTokens += providerKey
                sent != null && rejected.mentions(MAX_TOKENS_HINT) && !rejected.mentions(OPTIONAL_PARAMETER_HINT) ->
                    noTokenLimit += providerKey
                includeOptional && hasOptional && rejected.mentions(OPTIONAL_PARAMETER_HINT) -> {
                    plainOnly += providerKey
                    includeOptional = false
                }
                else -> return attempt.toResult(model)
            }
            limit = tokens()
            attempt = send(url, apiKey, model, messages, options, includeOptional, limit)
        }
        return attempt.toResult(model)
    }

    private sealed interface TokenLimit {
        data object None : TokenLimit
        data class Value(val name: String, val value: Int) : TokenLimit
    }

    /** The output limit a "too large" answer states, e.g. "supports at most 4096" or "9250 > 8192". */
    private fun Attempt.Rejected.statedTokenCap(): Int? {
        if (code != 400 && code != 422 || message == null || !MAX_TOKENS_HINT.containsMatchIn(message)) return null
        return TOKEN_CAP_PATTERNS.firstNotNullOfOrNull { it.find(message)?.groupValues?.get(1)?.toIntOrNull() }
            ?.takeIf { it >= MIN_TOKEN_CAP }
    }

    private fun Attempt.Rejected.affordableTokens(): Int? = if (code == 402) affordableTokens(message) else null

    private sealed interface Attempt {
        data class Ok(val completion: Completion) : Attempt
        data class Rejected(val code: Int, val message: String?) : Attempt
        data class Failed(val error: AiError) : Attempt
    }

    private fun Attempt.Rejected.mentions(hint: Regex): Boolean =
        (code == 400 || code == 422) && message != null && hint.containsMatchIn(message)

    private fun Attempt.toResult(model: String): AiResult<Completion> = when (this) {
        is Attempt.Ok -> AiResult.Success(completion)
        is Attempt.Failed -> AiResult.Failure(error)
        is Attempt.Rejected -> AiResult.Failure(httpError(code, message, model, retryAfterSeconds = null))
    }

    private suspend fun send(
        url: HttpUrl,
        apiKey: String,
        model: String,
        messages: List<ChatMessage>,
        options: ChatOptions,
        includeOptional: Boolean,
        limit: TokenLimit,
    ): Attempt {
        val body = buildJsonObject {
            put("model", model)
            putJsonArray("messages") {
                messages.forEach { m ->
                    addJsonObject {
                        put("role", m.role)
                        put("content", m.content)
                    }
                }
            }
            if (limit is TokenLimit.Value) put(limit.name, limit.value)
            if (includeOptional) {
                options.temperature?.let { put("temperature", it) }
                if (options.jsonMode) putJsonObject("response_format") { put("type", "json_object") }
            }
        }
        val request = try {
            buildRequest(url, apiKey, body)
        } catch (e: IllegalArgumentException) {
            // OkHttp refuses header values outside printable ASCII; ApiKeys.isValid should have caught it.
            return Attempt.Failed(AiError.InvalidApiKey)
        }

        val response = try {
            http.newCall(request).await()
        } catch (e: SocketTimeoutException) {
            return Attempt.Failed(AiError.Timeout)
        } catch (e: InterruptedIOException) {
            // OkHttp's callTimeout surfaces as a bare InterruptedIOException("timeout").
            return Attempt.Failed(AiError.Timeout)
        } catch (e: UnknownServiceException) {
            // What Android's network security policy throws for http:// ("CLEARTEXT communication not permitted").
            return Attempt.Failed(AiError.CleartextBlocked)
        } catch (e: IOException) {
            return Attempt.Failed(AiError.Network(e.javaClass.simpleName))
        }

        if (response.code !in 200..299) {
            val message = providerErrorMessage(response.body)
            // 402 too: OpenRouter checks the balance against max_tokens, and a smaller request may still go through.
            return if (response.code == 400 || response.code == 422 || response.code == 402) {
                Attempt.Rejected(response.code, message)
            } else {
                Attempt.Failed(httpError(response.code, message, model, response.retryAfterSeconds))
            }
        }
        return parseCompletion(response.body, model, options.requireContent)
    }

    private fun buildRequest(url: HttpUrl, apiKey: String, body: JsonObject): Request =
        Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json")
            .apply {
                if (url.host.endsWith("openrouter.ai")) {
                    header("HTTP-Referer", OPENROUTER_REFERER)
                    header("X-Title", OPENROUTER_TITLE)
                }
            }
            .post(json.encodeToString(JsonObject.serializer(), body).toRequestBody(JSON_MEDIA_TYPE))
            .build()

    private fun parseCompletion(text: String, model: String, requireContent: Boolean): Attempt {
        val root = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (e: Exception) {
            null
        } ?: return Attempt.Failed(AiError.BadResponse("réponse non JSON"))

        val choices = root["choices"] as? JsonArray
        if (choices.isNullOrEmpty()) {
            // OpenRouter reports some upstream failures as a 200 with an "error" object.
            val error = root["error"] as? JsonObject
            if (error != null) {
                val code = (error["code"] as? JsonPrimitive)?.intOrNull ?: 502
                return Attempt.Failed(httpError(code, errorText(error), model, retryAfterSeconds = null))
            }
            return Attempt.Failed(AiError.BadResponse("aucun choix dans la réponse"))
        }
        val choice = choices.first() as? JsonObject
        val message = choice?.get("message") as? JsonObject
        val content = contentText(message?.get("content"))
        val finishReason = (choice?.get("finish_reason") as? JsonPrimitive)?.contentOrNull
        val answeredModel = (root["model"] as? JsonPrimitive)?.contentOrNull
        if (content.isNullOrBlank() && requireContent) {
            val refusal = (message?.get("refusal") as? JsonPrimitive)?.contentOrNull
            return Attempt.Failed(AiError.BadResponse(refusal?.take(MAX_DETAIL) ?: "réponse vide"))
        }
        return Attempt.Ok(Completion(content.orEmpty(), answeredModel, finishReason))
    }

    /** Content is a string for most providers, an array of typed parts for a few. */
    private fun contentText(element: JsonElement?): String? = when (element) {
        is JsonPrimitive -> element.contentOrNull
        is JsonArray -> element.mapNotNull { part ->
            ((part as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull
        }.joinToString("").ifEmpty { null }
        else -> null
    }

    private fun providerErrorMessage(text: String): String? {
        val root = try {
            json.parseToJsonElement(text)
        } catch (e: Exception) {
            return null
        }
        if (root !is JsonObject) return null
        return when (val error = root["error"]) {
            is JsonObject -> errorText(error)
            is JsonPrimitive -> error.contentOrNull
            else -> (root["message"] as? JsonPrimitive)?.contentOrNull
                ?: (root["detail"] as? JsonPrimitive)?.contentOrNull
        }?.trim()?.take(MAX_DETAIL)?.ifEmpty { null }
    }

    private fun errorText(error: JsonObject): String? {
        val message = (error["message"] as? JsonPrimitive)?.contentOrNull ?: return null
        // OpenRouter wraps the upstream provider's own message in metadata.raw; it is usually the useful part.
        val raw = ((error["metadata"] as? JsonObject)?.get("raw") as? JsonPrimitive)?.contentOrNull
        return (if (raw != null && raw.length < MAX_DETAIL) "$message ($raw)" else message).take(MAX_DETAIL)
    }

    private fun httpError(code: Int, message: String?, model: String, retryAfterSeconds: Long?): AiError = when {
        code == 401 -> AiError.Unauthorized
        code == 402 -> AiError.InsufficientCredits(affordableTokens(message))
        code == 403 -> AiError.Forbidden
        code == 429 -> AiError.RateLimited(retryAfterSeconds)
        (code == 400 || code == 404 || code == 422) && message != null && MODEL_NOT_FOUND_HINT.containsMatchIn(message) ->
            AiError.ModelNotFound(model)
        code == 404 -> AiError.EndpointNotFound
        else -> AiError.Server(code, message)
    }

    companion object {
        const val OPENROUTER_REFERER = "android-app://pl.fiszki"
        const val OPENROUTER_TITLE = "Fiszki"
        private const val MAX_DETAIL = 300
        private const val MAX_RETRIES = 2
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val OPTIONAL_PARAMETER_HINT =
            Regex("response_format|json_object|json mode|json_schema|temperature", RegexOption.IGNORE_CASE)
        private val MAX_TOKENS_HINT = Regex("max_tokens|max_completion_tokens|max_output_tokens|completion tokens|output tokens", RegexOption.IGNORE_CASE)
        private val UNSUPPORTED_MAX_TOKENS_HINT = Regex(
            "unsupported parameter.{0,40}max_tokens|max_tokens.{0,60}not supported|use .{0,3}max_completion_tokens",
            RegexOption.IGNORE_CASE,
        )
        private val TOKEN_CAP_PATTERNS = listOf(
            Regex("at most (\\d+)", RegexOption.IGNORE_CASE),
            Regex("\\d+\\s*>\\s*(\\d+)"),
            Regex("(?:maximum|max|limit)[^0-9]{0,40}?(?:is|of|:)?\\s*(\\d{3,})", RegexOption.IGNORE_CASE),
        )
        private const val MIN_TOKEN_CAP = 256
        private val AFFORDABLE_PATTERN = Regex("can only afford (\\d+)", RegexOption.IGNORE_CASE)

        private fun affordableTokens(message: String?): Int? =
            message?.let { AFFORDABLE_PATTERN.find(it)?.groupValues?.get(1)?.toIntOrNull() }
        private val MODEL_NOT_FOUND_HINT = Regex(
            "invalid model|unknown model|model.{0,40}(not found|does not exist|not exist|not a valid|not supported|unavailable)|" +
                "not a valid model|no endpoints found|no such model|model_not_found",
            RegexOption.IGNORE_CASE,
        )

        /**
         * Accepts a base URL with or without trailing slash, a pasted full ".../chat/completions" URL,
         * and a bare host (https assumed). Null when it is not an http(s) URL.
         */
        fun chatCompletionsUrl(baseUrl: String): HttpUrl? {
            var base = baseUrl.trim()
            if (base.isEmpty()) return null
            if (!base.contains("://")) base = "https://$base"
            base = base.trimEnd('/').removeSuffix("/chat/completions").trimEnd('/')
            val parsed = base.toHttpUrlOrNull() ?: return null
            if (parsed.host.isBlank()) return null
            return parsed.newBuilder().addPathSegments("chat/completions").build()
        }
    }
}

private class HttpAnswer(val code: Int, val retryAfterSeconds: Long?, val body: String)

/**
 * Runs the call and reads the whole body on OkHttp's own thread: reading it after resuming would put
 * socket I/O on the caller's dispatcher, which is the main thread for a ViewModel.
 */
private suspend fun Call.await(): HttpAnswer = suspendCancellableCoroutine { cont ->
    enqueue(
        object : Callback {
            override fun onResponse(call: Call, response: Response) {
                val answer = try {
                    response.use {
                        HttpAnswer(
                            code = it.code,
                            retryAfterSeconds = it.header("Retry-After")?.trim()?.toLongOrNull()?.takeIf { s -> s >= 0 },
                            body = it.body?.string().orEmpty(),
                        )
                    }
                } catch (e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                    return
                }
                if (cont.isActive) cont.resume(answer) { _, _, _ -> }
            }

            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }
        },
    )
    cont.invokeOnCancellation { runCatching { cancel() } }
}
