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
            ChatOptions(jsonMode = true, maxTokens = (count * 220 + 600).coerceAtMost(12_000), temperature = 0.7),
        ) { AiResponseParser.parseCards(it, count) }
    }

    override suspend fun exampleSentence(word: Word): AiResult<ExampleSentence> =
        ask(AiPrompts.exampleSentence(word), ChatOptions(jsonMode = true, maxTokens = 400, temperature = 0.8)) {
            AiResponseParser.parseExample(it)
        }

    override suspend fun explainMistake(request: ExplainMistakeRequest): AiResult<MistakeExplanation> =
        ask(AiPrompts.explainMistake(request), ChatOptions(jsonMode = true, maxTokens = 900, temperature = 0.4)) {
            AiResponseParser.parseExplanation(it)
        }

    override suspend fun testConnection(): AiResult<String> {
        val cfg = safeConfig() ?: return AiResult.Failure(AiError.NoApiKey)
        return when (
            val result = client.complete(
                cfg,
                listOf(ChatMessage.user(AiPrompts.TEST_CONNECTION)),
                ChatOptions(jsonMode = false, maxTokens = 16),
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
}
