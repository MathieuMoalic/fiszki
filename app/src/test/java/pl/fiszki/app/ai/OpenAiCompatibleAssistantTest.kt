package pl.fiszki.app.ai

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.ports.AiCardProposal
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.AiResult
import pl.fiszki.core.ports.ExampleSentence
import pl.fiszki.core.ports.ExplainMistakeRequest
import pl.fiszki.core.ports.GenerateCardsRequest
import pl.fiszki.core.ports.MistakeExplanation

class OpenAiCompatibleAssistantTest {
    private lateinit var server: MockWebServer
    private var apiKey: String? = "sk-test-123"
    private var baseUrl: String = ""
    private val model = "anthropic/claude-sonnet-4.5"
    private var http = OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build()

    private val word = Word(id = 7, pl = "robić", fr = "faire", kind = WordKind.VERB, plPerfective = "zrobić")

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/api/v1").toString()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun assistant() = OpenAiCompatibleAssistant(ChatCompletionsClient(http)) { AiConfig(baseUrl, model, apiKey) }

    private fun completion(content: String, finishReason: String = "stop", answeredModel: String = model): MockResponse {
        val body = buildJsonObject {
            put("id", "gen-1")
            put("model", answeredModel)
            put(
                "choices",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("index", 0)
                            put("finish_reason", finishReason)
                            put("message", buildJsonObject {
                                put("role", "assistant")
                                put("content", content)
                            })
                        },
                    )
                },
            )
        }
        return MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(body.toString())
    }

    private fun error(code: Int, message: String) = MockResponse()
        .setResponseCode(code)
        .setHeader("Content-Type", "application/json")
        .setBody("""{"error":{"message":${JsonPrimitive(message)},"code":$code}}""")

    private fun RecordedRequest.json(): JsonObject = AiJson.json.parseToJsonElement(body.readUtf8()).jsonObject

    private val cardsJson = """
        {"cards": [
          {"pl": "spotkanie", "fr": "réunion", "kind": "NOUN", "gender": "N", "plPerfective": null,
           "examplePl": "Spotkanie zaczyna się o dziewiątej.", "exampleFr": "La réunion commence à neuf heures.", "note": null},
          {"pl": "załatwiać", "fr": "régler", "kind": "VERB", "gender": null, "plPerfective": "załatwić",
           "examplePl": "Muszę to dziś załatwić.", "exampleFr": "Je dois régler ça aujourd'hui.", "note": "familier"}
        ]}
    """.trimIndent()

    @Test
    fun generateCardsSendsAnOpenAiRequestAndParsesCards() = runTest {
        server.enqueue(completion(cardsJson))

        val result = assistant().generateCards(GenerateCardsRequest(topic = "Bureau", count = 2, avoidPl = listOf("biurko")))

        assertEquals(
            AiResult.Success(
                listOf(
                    AiCardProposal(
                        pl = "spotkanie", fr = "réunion", kind = WordKind.NOUN, gender = Gender.N,
                        examplePl = "Spotkanie zaczyna się o dziewiątej.", exampleFr = "La réunion commence à neuf heures.",
                    ),
                    AiCardProposal(
                        pl = "załatwiać", fr = "régler", kind = WordKind.VERB, plPerfective = "załatwić",
                        examplePl = "Muszę to dziś załatwić.", exampleFr = "Je dois régler ça aujourd'hui.", note = "familier",
                    ),
                ),
            ),
            result,
        )
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/chat/completions", request.path)
        assertEquals("Bearer sk-test-123", request.getHeader("Authorization"))
        assertNull("OpenRouter headers only go to openrouter.ai", request.getHeader("X-Title"))
        val body = request.json()
        assertEquals(model, body["model"]!!.jsonPrimitive.content)
        assertEquals("json_object", body["response_format"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        val messages = body["messages"]!!.jsonArray
        assertEquals("system", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
        val prompt = messages[1].jsonObject["content"]!!.jsonPrimitive.content
        assertTrue(prompt.contains("« Bureau »"))
        assertTrue(prompt.contains("biurko"))
    }

    @Test
    fun fencedJsonWithProseIsAccepted() = runTest {
        server.enqueue(completion("Voici les cartes :\n```json\n$cardsJson\n```\nBonne étude !"))

        val result = assistant().generateCards(GenerateCardsRequest(topic = "Bureau", count = 5))

        assertEquals(listOf("spotkanie", "załatwiać"), (result as AiResult.Success).value.map { it.pl })
    }

    @Test
    fun exampleSentenceIsParsed() = runTest {
        server.enqueue(completion("""{"pl": "Muszę zrobić zakupy.", "fr": "Je dois faire les courses."}"""))

        val result = assistant().exampleSentence(word)

        assertEquals(AiResult.Success(ExampleSentence("Muszę zrobić zakupy.", "Je dois faire les courses.")), result)
        assertTrue(server.takeRequest().json().toString().contains("robić / zrobić"))
    }

    @Test
    fun explanationIsParsed() = runTest {
        server.enqueue(
            completion(
                """{"explanation": "Robić est l'imperfectif.", "mnemonic": "Un robot fait tout.",
                   "confusables": [{"pl": "robota", "fr": "travail"}, {"pl": "", "fr": "vide"}]}""",
            ),
        )

        val result = assistant().explainMistake(ExplainMistakeRequest(word, Direction.FR_PL))

        val explanation = (result as AiResult.Success<MistakeExplanation>).value
        assertEquals("Robić est l'imperfectif.", explanation.explanation)
        assertEquals("Un robot fait tout.", explanation.mnemonic)
        assertEquals(listOf("robota"), explanation.confusables.map { it.pl })
    }

    @Test
    fun testConnectionReturnsTheModelThatAnswered() = runTest {
        server.enqueue(completion("OK", answeredModel = "anthropic/claude-4.5-sonnet-20250929"))

        assertEquals(AiResult.Success("anthropic/claude-4.5-sonnet-20250929"), assistant().testConnection())
        val body = server.takeRequest().json()
        assertFalse("the connection test is plain text", body.containsKey("response_format"))
    }

    @Test
    fun unauthorizedMapsTo401Error() = runTest {
        server.enqueue(error(401, "No auth credentials found"))

        assertEquals(AiResult.Failure(AiError.Unauthorized), assistant().testConnection())
    }

    @Test
    fun forbiddenHasItsOwnError() = runTest {
        server.enqueue(error(403, "Input flagged by moderation"))

        assertEquals(AiResult.Failure(AiError.Forbidden), assistant().exampleSentence(word))
    }

    @Test
    fun paymentRequiredMeansNoCredit() = runTest {
        server.enqueue(error(402, "This request requires more credits, or fewer max_tokens. You requested up to 9250 tokens, but can only afford 1200"))

        assertEquals(
            "1200 tokens cannot hold 15 cards, so no retry",
            AiResult.Failure(AiError.InsufficientCredits(1200)),
            assistant().generateCards(GenerateCardsRequest(topic = "la banque")),
        )
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aLowBalanceIsRetriedWithTheBudgetItStillCovers() = runTest {
        server.enqueue(error(402, "This request requires more credits, or fewer max_tokens. You requested up to 4400 tokens, but can only afford 3000. To increase, visit https://openrouter.ai/settings/credits"))
        server.enqueue(completion("""{"pl": "Robię kawę.", "fr": "Je fais du café."}"""))
        server.enqueue(error(402, "This request requires more credits, or fewer max_tokens. You requested up to 4400 tokens, but can only afford 3000."))
        server.enqueue(completion("""{"pl": "Robię kawę.", "fr": "Je fais du café."}"""))
        val assistant = assistant()

        assertTrue(assistant.exampleSentence(word) is AiResult.Success)
        assertEquals(4400, server.takeRequest().json()["max_tokens"]!!.jsonPrimitive.int)
        assertEquals(3000, server.takeRequest().json()["max_tokens"]!!.jsonPrimitive.int)

        assertTrue(assistant.exampleSentence(word) is AiResult.Success)
        assertEquals("a balance is not a model limit: not remembered", 4400, server.takeRequest().json()["max_tokens"]!!.jsonPrimitive.int)
    }

    @Test
    fun aTooLargeMaxTokensIsLoweredToTheStatedLimitAndRemembered() = runTest {
        server.enqueue(error(400, "max_tokens is too large: 9250. This model supports at most 4096 completion tokens, whereas you provided 9250."))
        server.enqueue(completion(cardsJson))
        server.enqueue(completion("""{"pl": "Robię kawę.", "fr": "Je fais du café."}"""))
        val assistant = assistant()

        assertTrue(assistant.generateCards(GenerateCardsRequest(topic = "le travail")) is AiResult.Success)
        assertTrue(assistant.exampleSentence(word) is AiResult.Success)

        val first = server.takeRequest().json()
        val retry = server.takeRequest().json()
        val example = server.takeRequest().json()
        assertEquals(9250, first["max_tokens"]!!.jsonPrimitive.int)
        assertEquals(4096, retry["max_tokens"]!!.jsonPrimitive.int)
        assertFalse("too large is not unsupported", retry.containsKey("max_completion_tokens"))
        assertEquals("4400 is over the remembered limit too", 4096, example["max_tokens"]!!.jsonPrimitive.int)
    }

    @Test
    fun anthropicStyleLimitIsUnderstood() = runTest {
        server.enqueue(error(400, "max_tokens: 9250 > 8192, which is the maximum allowed number of output tokens for claude-3-5-sonnet"))
        server.enqueue(completion("OK"))

        assertTrue(assistant().testConnection() is AiResult.Success)
        server.takeRequest()
        assertEquals(8192, server.takeRequest().json()["max_tokens"]!!.jsonPrimitive.int)
    }

    @Test
    fun aTokenComplaintWithoutALimitDropsTheParameter() = runTest {
        server.enqueue(error(400, "Invalid value for max_tokens"))
        server.enqueue(completion("OK"))

        assertTrue(assistant().testConnection() is AiResult.Success)
        server.takeRequest()
        val retry = server.takeRequest().json()
        assertFalse(retry.containsKey("max_tokens"))
        assertFalse(retry.containsKey("max_completion_tokens"))
    }

    @Test
    fun connectionTestAsksForAsManyTokensAsADefaultGeneration() = runTest {
        server.enqueue(completion("OK"))
        assistant().testConnection()
        val sent = server.takeRequest().json()["max_tokens"]!!.jsonPrimitive.int
        assertEquals(OpenAiCompatibleAssistant.generationTokens(GenerateCardsRequest(topic = "x").count), sent)
    }

    @Test
    fun rateLimitCarriesRetryAfter() = runTest {
        server.enqueue(error(429, "Rate limit exceeded").setHeader("Retry-After", "30"))

        assertEquals(AiResult.Failure(AiError.RateLimited(30)), assistant().exampleSentence(word))
    }

    @Test
    fun rateLimitWithoutRetryAfter() = runTest {
        server.enqueue(error(429, "slow down"))

        assertEquals(AiResult.Failure(AiError.RateLimited(null)), assistant().exampleSentence(word))
    }

    @Test
    fun readTimeoutMapsToTimeout() = runTest {
        http = OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        assertEquals(AiResult.Failure(AiError.Timeout), assistant().exampleSentence(word))
    }

    @Test
    fun callTimeoutMapsToTimeout() = runTest {
        http = OkHttpClient.Builder().callTimeout(300, TimeUnit.MILLISECONDS).build()
        server.enqueue(completion("{}").setBodyDelay(2, TimeUnit.SECONDS))

        assertEquals(AiResult.Failure(AiError.Timeout), assistant().exampleSentence(word))
    }

    @Test
    fun malformedContentIsABadResponse() = runTest {
        server.enqueue(completion("Désolé, je ne peux pas répondre en JSON."))

        val result = assistant().generateCards(GenerateCardsRequest(topic = "x"))

        assertTrue((result as AiResult.Failure).error is AiError.BadResponse)
    }

    @Test
    fun malformedEnvelopeIsABadResponse() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>proxy</html>"))

        val result = assistant().exampleSentence(word)

        assertTrue((result as AiResult.Failure).error is AiError.BadResponse)
    }

    @Test
    fun cardsWithoutRequiredFieldsAreABadResponse() = runTest {
        server.enqueue(completion("""{"cards": [{"pl": "", "fr": "rien"}, {"fr": "sans polonais"}]}"""))

        val result = assistant().generateCards(GenerateCardsRequest(topic = "x"))

        assertTrue((result as AiResult.Failure).error is AiError.BadResponse)
    }

    @Test
    fun truncatedAnswerSaysSo() = runTest {
        server.enqueue(completion("""{"cards": [{"pl": "spotkanie", "fr": "réu""", finishReason = "length"))

        val result = assistant().generateCards(GenerateCardsRequest(topic = "x"))

        assertEquals(AiResult.Failure(AiError.BadResponse("réponse tronquée")), result)
    }

    @Test
    fun emptyContentIsABadResponse() = runTest {
        server.enqueue(completion(""))

        assertTrue((assistant().exampleSentence(word) as AiResult.Failure).error is AiError.BadResponse)
    }

    @Test
    fun rejectedResponseFormatIsRetriedWithoutItAndRemembered() = runTest {
        server.enqueue(error(400, "response_format json_object is not supported by this model"))
        server.enqueue(completion("""{"pl": "Robię kawę.", "fr": "Je fais du café."}"""))
        server.enqueue(completion("""{"pl": "Zrobię to jutro.", "fr": "Je le ferai demain."}"""))
        val assistant = assistant()

        assertEquals(AiResult.Success(ExampleSentence("Robię kawę.", "Je fais du café.")), assistant.exampleSentence(word))
        assertEquals(AiResult.Success(ExampleSentence("Zrobię to jutro.", "Je le ferai demain.")), assistant.exampleSentence(word))

        val first = server.takeRequest().json()
        val retry = server.takeRequest().json()
        val next = server.takeRequest().json()
        assertTrue(first.containsKey("response_format"))
        assertFalse(retry.containsKey("response_format"))
        assertFalse(retry.containsKey("temperature"))
        assertFalse("remembered for this provider and model", next.containsKey("response_format"))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun rejectedMaxTokensSwitchesToMaxCompletionTokensAndKeepsJsonMode() = runTest {
        server.enqueue(
            error(400, "Unsupported parameter: 'max_tokens' is not supported with this model. Use 'max_completion_tokens' instead."),
        )
        server.enqueue(completion("""{"pl": "Robię kawę.", "fr": "Je fais du café."}"""))
        server.enqueue(completion("""{"pl": "Zrobię to jutro.", "fr": "Je le ferai demain."}"""))
        val assistant = assistant()

        assertEquals(AiResult.Success(ExampleSentence("Robię kawę.", "Je fais du café.")), assistant.exampleSentence(word))
        assistant.exampleSentence(word)

        val first = server.takeRequest().json()
        val retry = server.takeRequest().json()
        val next = server.takeRequest().json()
        assertTrue(first.containsKey("max_tokens"))
        assertFalse(retry.containsKey("max_tokens"))
        assertTrue(retry.containsKey("max_completion_tokens"))
        assertTrue("JSON mode is not blamed for max_tokens", retry.containsKey("response_format"))
        assertTrue("remembered for this provider and model", next.containsKey("max_completion_tokens"))
        assertTrue(next.containsKey("response_format"))
    }

    @Test
    fun keyWithInvisibleCharactersIsCleanedAndAKeyWithOthersIsRefused() = runTest {
        apiKey = "sk-test\u200b-123\n"
        server.enqueue(completion("OK"))
        assertTrue(assistant().testConnection() is AiResult.Success)
        assertEquals("Bearer sk-test-123", server.takeRequest().getHeader("Authorization"))

        apiKey = "sk-tést"
        assertEquals(AiResult.Failure(AiError.InvalidApiKey), assistant().testConnection())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun cleartextRefusalHasItsOwnError() = runTest {
        http = OkHttpClient.Builder()
            .addInterceptor { throw java.net.UnknownServiceException("CLEARTEXT communication not permitted by network security policy") }
            .build()

        assertEquals(AiResult.Failure(AiError.CleartextBlocked), assistant().testConnection())
    }

    @Test
    fun otherBadRequestsAreNotRetried() = runTest {
        server.enqueue(error(400, "messages: field required"))

        assertEquals(AiResult.Failure(AiError.Server(400, "messages: field required")), assistant().exampleSentence(word))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun unknownModelMapsToModelNotFound() = runTest {
        server.enqueue(error(400, "foo/bar is not a valid model ID"))
        server.enqueue(error(404, "The model `foo/bar` does not exist"))

        assertEquals(AiResult.Failure(AiError.ModelNotFound(model)), assistant().exampleSentence(word))
        assertEquals(AiResult.Failure(AiError.ModelNotFound(model)), assistant().testConnection())
    }

    @Test
    fun aPlain404PointsAtTheBaseUrl() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("<html><body>Not Found</body></html>"))
        server.enqueue(error(404, "Not found"))

        assertEquals(AiResult.Failure(AiError.EndpointNotFound), assistant().testConnection())
        assertEquals(AiResult.Failure(AiError.EndpointNotFound), assistant().testConnection())
    }

    @Test
    fun serverErrorKeepsTheProviderMessage() = runTest {
        server.enqueue(error(502, "Upstream provider error"))

        assertEquals(AiResult.Failure(AiError.Server(502, "Upstream provider error")), assistant().exampleSentence(word))
    }

    @Test
    fun errorObjectInA200IsMapped() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"error":{"message":"Rate limited upstream","code":429}}"""))

        assertEquals(AiResult.Failure(AiError.RateLimited(null)), assistant().exampleSentence(word))
    }

    @Test
    fun missingKeyFailsWithoutCallingTheServer() = runTest {
        apiKey = "  "

        assertEquals(AiResult.Failure(AiError.NoApiKey), assistant().generateCards(GenerateCardsRequest(topic = "x")))
        assertEquals(AiResult.Failure(AiError.NoApiKey), assistant().testConnection())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun settingsFailureReadsAsNoKey() = runTest {
        val broken = OpenAiCompatibleAssistant(ChatCompletionsClient(http)) { error("Keystore unavailable") }

        assertEquals(AiResult.Failure(AiError.NoApiKey), broken.testConnection())
    }

    @Test
    fun invalidBaseUrlFailsWithoutCallingTheServer() = runTest {
        baseUrl = "ftp://example.com/v1"

        assertEquals(AiResult.Failure(AiError.InvalidBaseUrl), assistant().testConnection())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun unreachableServerIsANetworkError() = runTest {
        server.shutdown()

        val result = assistant().testConnection()

        assertTrue((result as AiResult.Failure).error is AiError.Network)
    }

    @Test
    fun contentAsTypedPartsIsJoined() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"model":"m","choices":[{"message":{"role":"assistant","content":[
                   {"type":"text","text":"{\"pl\": \"Robię to.\","},{"type":"text","text":" \"fr\": \"Je le fais.\"}"}]}}]}""",
            ),
        )

        assertEquals(AiResult.Success(ExampleSentence("Robię to.", "Je le fais.")), assistant().exampleSentence(word))
    }

    @Test
    fun chatCompletionsUrlAcceptsCommonForms() {
        fun url(base: String) = ChatCompletionsClient.chatCompletionsUrl(base)?.toString()
        assertEquals("https://openrouter.ai/api/v1/chat/completions", url("https://openrouter.ai/api/v1"))
        assertEquals("https://openrouter.ai/api/v1/chat/completions", url(" https://openrouter.ai/api/v1/ "))
        assertEquals("https://openrouter.ai/api/v1/chat/completions", url("https://openrouter.ai/api/v1/chat/completions"))
        assertEquals("https://llm.example.com/v1/chat/completions", url("llm.example.com/v1"))
        assertEquals("http://10.0.2.2:4000/v1/chat/completions", url("http://10.0.2.2:4000/v1"))
        assertNull(url(""))
        assertNull(url("ftp://example.com"))
        assertNull(url("https://"))
    }

    @Test
    fun openRouterGetsAttributionHeaders() = runTest {
        // Route an openrouter.ai URL to the mock server to see the headers it would get.
        http = OkHttpClient.Builder()
            .dns(object : okhttp3.Dns { override fun lookup(hostname: String) = listOf(java.net.InetAddress.getByName(server.hostName)) })
            .build()
        baseUrl = "http://openrouter.ai:${server.port}/api/v1"
        server.enqueue(completion("OK"))

        assistant().testConnection()

        val request = server.takeRequest()
        assertEquals("Fiszki", request.getHeader("X-Title"))
        assertEquals(ChatCompletionsClient.OPENROUTER_REFERER, request.getHeader("HTTP-Referer"))
    }

    @Test
    fun responseBodyIsNotReadOnTheCallersThread() {
        val readers = mutableListOf<Thread>()
        http = OkHttpClient.Builder()
            .eventListener(object : okhttp3.EventListener() {
                override fun responseBodyEnd(call: okhttp3.Call, byteCount: Long) {
                    synchronized(readers) { readers += Thread.currentThread() }
                }
            })
            .build()
        server.enqueue(completion("OK"))

        val caller = Thread.currentThread()
        val result = kotlinx.coroutines.runBlocking { assistant().testConnection() }

        assertTrue(result is AiResult.Success)
        assertEquals(1, readers.size)
        assertTrue("socket reads stay off the caller (the main thread in the app)", readers.single() != caller)
    }
}
