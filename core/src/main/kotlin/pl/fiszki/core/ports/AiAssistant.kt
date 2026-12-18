package pl.fiszki.core.ports

import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordCandidate
import pl.fiszki.core.model.WordKind

/**
 * The LLM features, over an OpenAI-compatible chat completions API. The adapter reads the base URL,
 * model and key from [SettingsRepository] on every call, so settings changes apply immediately.
 * Implementations never throw for expected failures: they return [AiResult.Failure].
 */
interface AiAssistant {
    suspend fun generateCards(request: GenerateCardsRequest): AiResult<List<AiCardProposal>>

    suspend fun exampleSentence(word: Word): AiResult<ExampleSentence>

    suspend fun explainMistake(request: ExplainMistakeRequest): AiResult<MistakeExplanation>

    /** A tiny request that checks the URL, key and model answer; returns the model id that answered. */
    suspend fun testConnection(): AiResult<String>
}

sealed interface AiResult<out T> {
    data class Success<T>(val value: T) : AiResult<T>
    data class Failure(val error: AiError) : AiResult<Nothing>
}

inline fun <T, R> AiResult<T>.map(transform: (T) -> R): AiResult<R> = when (this) {
    is AiResult.Success -> AiResult.Success(transform(value))
    is AiResult.Failure -> this
}

/** Each case maps to one French message in the app (strings_ai.xml). */
sealed interface AiError {
    /** No API key stored. */
    data object NoApiKey : AiError

    /** 401: key rejected. */
    data object Unauthorized : AiError

    /** 403: the key may not use this model, or the provider's moderation refused the request. */
    data object Forbidden : AiError

    /**
     * 402: the provider account has no credit left for this request. [affordableTokens] is the output
     * budget the provider says the balance still covers (OpenRouter states it), when known.
     */
    data class InsufficientCredits(val affordableTokens: Int? = null) : AiError

    /** The stored key holds characters no HTTP header can carry (e.g. pasted with a zero-width space). */
    data object InvalidApiKey : AiError

    /** 429. */
    data class RateLimited(val retryAfterSeconds: Long? = null) : AiError

    /** The provider says the model id is unknown. */
    data class ModelNotFound(val model: String) : AiError

    /** 404 that is not about the model: usually a base URL without its API path (…/v1). */
    data object EndpointNotFound : AiError

    /** Android refused a plain http:// connection (cleartext traffic is blocked). */
    data object CleartextBlocked : AiError

    /** DNS, connection refused, TLS, no network. */
    data class Network(val detail: String? = null) : AiError

    data object Timeout : AiError

    /** Other non-2xx answers. [message] is the provider's error text when it sent one. */
    data class Server(val httpCode: Int, val message: String? = null) : AiError

    /** 2xx but the content is not the JSON we asked for. */
    data class BadResponse(val detail: String? = null) : AiError

    /** Base URL is not a valid https URL. */
    data object InvalidBaseUrl : AiError
}

data class GenerateCardsRequest(
    val topic: String,
    val count: Int = 15,
    val level: String = "B1+",
    /** Polish forms already in the collection on this topic, so the model avoids repeating them. */
    val avoidPl: List<String> = emptyList(),
)

/** One word proposed by the model, before the user ticks, edits and saves it. */
data class AiCardProposal(
    val pl: String,
    val fr: String,
    val kind: WordKind,
    val gender: Gender? = null,
    val plPerfective: String? = null,
    val examplePl: String? = null,
    val exampleFr: String? = null,
    val note: String? = null,
) {
    fun toCandidate(): WordCandidate = WordCandidate(pl = pl, fr = fr, kind = kind, plPerfective = plPerfective)
}

data class ExampleSentence(
    val pl: String,
    val fr: String,
)

data class ExplainMistakeRequest(
    val word: Word,
    /** The direction the user failed: FR_PL means they could not produce the Polish form. */
    val direction: Direction,
)

data class MistakeExplanation(
    /** Short explanation in French. */
    val explanation: String,
    val mnemonic: String? = null,
    val confusables: List<Confusable> = emptyList(),
) {
    /** Plain-text version saved into [Word.note]. */
    fun toNoteText(): String = buildString {
        append(explanation.trim())
        mnemonic?.takeIf { it.isNotBlank() }?.let { append("\nAstuce : ").append(it.trim()) }
        if (confusables.isNotEmpty()) {
            append("\nÀ ne pas confondre : ")
            append(confusables.joinToString(", ") { "${it.pl} (${it.fr})" })
        }
    }
}

data class Confusable(
    val pl: String,
    val fr: String,
)
