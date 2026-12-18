package pl.fiszki.app.ai

import pl.fiszki.core.model.Word
import pl.fiszki.core.ports.AiAssistant
import pl.fiszki.core.ports.AiCardProposal
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.AiResult
import pl.fiszki.core.ports.ExampleSentence
import pl.fiszki.core.ports.ExplainMistakeRequest
import pl.fiszki.core.ports.GenerateCardsRequest
import pl.fiszki.core.ports.MistakeExplanation
import kotlin.coroutines.cancellation.CancellationException

/** [AiAssistant] over any OpenAI-compatible chat completions API; [config] is read before every call. */
class OpenAiCompatibleAssistant(
    private val client: ChatCompletionsClient,
    private val config: suspend () -> AiConfig,
) : AiAssistant {

    override suspend fun generateCards(request: GenerateCardsRequest): AiResult<List<AiCardProposal>> {
        val count = request.count.coerceIn(1, 50)
        return ask(
            AiPrompts.generateCards(request.copy(count = count)),
            ChatOptions(jsonMode = true, maxTokens = generationTokens(count), minTokens = minGenerationTokens(count), temperature = 0.7),
        ) { AiResponseParser.parseCards(it, count) }
    }

    override suspend fun exampleSentence(word: Word): AiResult<ExampleSentence> =
        ask(AiPrompts.exampleSentence(word), ChatOptions(jsonMode = true, maxTokens = 400 + THINKING_ALLOWANCE, minTokens = MIN_EXAMPLE_TOKENS, temperature = 0.8)) {
            AiResponseParser.parseExample(it)
        }

    override suspend fun explainMistake(request: ExplainMistakeRequest): AiResult<MistakeExplanation> =
        ask(AiPrompts.explainMistake(request), ChatOptions(jsonMode = true, maxTokens = 900 + THINKING_ALLOWANCE, minTokens = MIN_EXPLAIN_TOKENS, temperature = 0.4)) {
            AiResponseParser.parseExplanation(it)
        }

    override suspend fun testConnection(): AiResult<String> {
        val cfg = safeConfig() ?: return AiResult.Failure(AiError.NoApiKey)
        return when (
            val result = client.complete(
                cfg,
                listOf(ChatMessage.user(AiPrompts.TEST_CONNECTION)),
                // As much as a default generation asks for: a model whose output limit is lower then
                // fails here (or teaches the client its limit) instead of after a green test. A low
                // balance still passes; the feature that needs more then says how much it covers.
                ChatOptions(
                    jsonMode = false,
                    maxTokens = generationTokens(DEFAULT_GENERATION_COUNT),
                    minTokens = MIN_TEST_TOKENS,
                    requireContent = false,
                ),
            )
        ) {
            is AiResult.Success -> AiResult.Success(result.value.model?.takeIf { it.isNotBlank() } ?: cfg.model.trim())
            is AiResult.Failure -> result
        }
    }

    private suspend fun <T> ask(prompt: String, options: ChatOptions, parse: (String) -> AiResult<T>): AiResult<T> {
        val cfg = safeConfig() ?: return AiResult.Failure(AiError.NoApiKey)
        val messages = listOf(ChatMessage.system(AiPrompts.SYSTEM), ChatMessage.user(prompt))
        return when (val result = client.complete(cfg, messages, options)) {
            is AiResult.Failure -> result
            is AiResult.Success -> when (val parsed = parse(result.value.content)) {
                is AiResult.Failure -> if (result.value.finishReason == "length") {
                    AiResult.Failure(AiError.BadResponse("réponse tronquée"))
                } else {
                    parsed
                }
                is AiResult.Success -> parsed
            }
        }
    }

    /** Settings storage failing (e.g. the Keystore) reads as "no key" rather than crashing a screen. */
    private suspend fun safeConfig(): AiConfig? = try {
        config()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    internal companion object {
        /**
         * Models that think before answering (e.g. Claude with adaptive thinking behind LiteLLM) spend
         * hidden tokens out of max_tokens; without this headroom answers come back cut off.
         */
        private const val THINKING_ALLOWANCE = 4000
        const val DEFAULT_GENERATION_COUNT = 15

        fun generationTokens(count: Int): Int = (count * 350 + THINKING_ALLOWANCE).coerceAtMost(24_000)

        /** Each card's JSON is about 150 tokens; below this the list would come back cut off. */
        fun minGenerationTokens(count: Int): Int = count * 200 + 500

        const val MIN_EXAMPLE_TOKENS = 1_000
        const val MIN_EXPLAIN_TOKENS = 1_500
        const val MIN_TEST_TOKENS = 256
    }
}
