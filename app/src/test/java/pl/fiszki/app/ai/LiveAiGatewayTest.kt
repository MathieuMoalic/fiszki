package pl.fiszki.app.ai

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import pl.fiszki.core.model.AiSettings
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.AiResult
import pl.fiszki.core.ports.ExplainMistakeRequest
import pl.fiszki.core.ports.GenerateCardsRequest

/**
 * Calls a real provider; skipped unless FISZKI_LIVE_KEY and FISZKI_LIVE_BASE_URL are set.
 * FISZKI_LIVE_MODEL picks the model. Answers go to app/build/live-ai/ for reading; the key is never
 * written anywhere.
 *
 *   FISZKI_LIVE_BASE_URL=https://openrouter.ai/api/v1 FISZKI_LIVE_KEY=... \
 *     ./gradlew :app:testDebugUnitTest --tests '*LiveAiGatewayTest' --rerun
 */
class LiveAiGatewayTest {
    companion object {
        private val key: String? = System.getenv("FISZKI_LIVE_KEY")?.takeIf { it.isNotBlank() }
        private val baseUrl: String = System.getenv("FISZKI_LIVE_BASE_URL")?.takeIf { it.isNotBlank() }.orEmpty()
        private val model = System.getenv("FISZKI_LIVE_MODEL") ?: AiSettings.DEFAULT_MODEL
        private val out = File("build/live-ai").apply { mkdirs() }

        @BeforeClass
        @JvmStatic
        fun requireKey() {
            assumeTrue("FISZKI_LIVE_KEY not set", key != null)
            assumeTrue("FISZKI_LIVE_BASE_URL not set", baseUrl.isNotEmpty())
        }
    }

    private val client = ChatCompletionsClient(AiModule.defaultHttpClient())

    private fun assistant(modelId: String = model) =
        OpenAiCompatibleAssistant(client) { AiConfig(baseUrl, modelId, key) }

    private fun save(name: String, value: Any) {
        File(out, "$name.txt").writeText(value.toString().replace("), ", "),\n  "))
    }

    @Test
    fun connection() = runBlocking {
        val result = assistant().testConnection()
        save("connection", result)
        assertTrue(result.toString(), result is AiResult.Success)
    }

    @Test
    fun unknownModelIsReportedAsSuch() = runBlocking {
        val result = assistant("fiszki-no-such-model").testConnection()
        save("unknown-model", result)
        assertTrue(result.toString(), result is AiResult.Failure)
    }

    @Test
    fun wrongKeyIsUnauthorized() = runBlocking {
        val result = OpenAiCompatibleAssistant(client) { AiConfig(baseUrl, model, "sk-wrong") }.testConnection()
        save("wrong-key", result)
        assertTrue(result.toString(), result == AiResult.Failure(AiError.Unauthorized))
    }

    @Test
    fun generateCards() = runBlocking {
        val topics = listOf(
            "Au bureau et réunions" to listOf("biurko", "praca", "szef"),
            "Santé et chez le médecin" to emptyList(),
            "Émotions et caractère" to emptyList(),
        )
        for ((index, topicAndAvoid) in topics.withIndex()) {
            val (topic, avoid) = topicAndAvoid
            val started = System.currentTimeMillis()
            val result = assistant().generateCards(GenerateCardsRequest(topic = topic, count = 15, avoidPl = avoid))
            save("generate-$index", "$topic (${System.currentTimeMillis() - started} ms)\n$result")
            assertTrue(result.toString(), result is AiResult.Success)
            val cards = (result as AiResult.Success).value
            assertTrue("got ${cards.size}", cards.size >= 12)
            assertTrue("aspect pairs", cards.count { it.kind == WordKind.VERB && it.plPerfective != null } >= 3)
            assertTrue("nouns have a gender", cards.filter { it.kind == WordKind.NOUN }.all { it.gender != null })
            assertTrue("avoided words stay out", cards.none { it.pl in avoid })
        }
    }

    @Test
    fun exampleSentences() = runBlocking {
        val words = listOf(
            Word(pl = "załatwiać", fr = "régler (une affaire)", kind = WordKind.VERB, plPerfective = "załatwić"),
            Word(pl = "pożyczka", fr = "prêt", kind = WordKind.NOUN, gender = Gender.F),
            Word(pl = "uciążliwy", fr = "pénible", kind = WordKind.ADJ),
            Word(pl = "mieć na myśli", fr = "vouloir dire", kind = WordKind.PHRASE),
        )
        val results = words.map { it.plDisplay to assistant().exampleSentence(it) }
        save("examples", results.joinToString("\n"))
        results.forEach { (_, r) -> assertTrue(r.toString(), r is AiResult.Success) }
    }

    @Test
    fun explainMistakes() = runBlocking {
        val cases = listOf(
            ExplainMistakeRequest(Word(pl = "zapominać", fr = "oublier", kind = WordKind.VERB, plPerfective = "zapomnieć"), Direction.FR_PL),
            ExplainMistakeRequest(Word(pl = "wiadomość", fr = "message", kind = WordKind.NOUN, gender = Gender.F), Direction.PL_FR),
            ExplainMistakeRequest(Word(pl = "zamek", fr = "château", kind = WordKind.NOUN, gender = Gender.M), Direction.FR_PL),
        )
        val results = cases.map { it.word.plDisplay to assistant().explainMistake(it) }
        save("explanations", results.joinToString("\n\n"))
        results.forEach { (_, r) -> assertTrue(r.toString(), r is AiResult.Success) }
    }
}
