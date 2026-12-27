package pl.fiszki.app.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.ports.ExplainWordRequest
import pl.fiszki.core.ports.GenerateCardsRequest

class AiPromptsTest {
    private val verb = Word(pl = "kupować", fr = "acheter", kind = WordKind.VERB, plPerfective = "kupić")
    private val noun = Word(pl = "pociąg", fr = "train", kind = WordKind.NOUN, gender = Gender.M, examplePl = "Pociąg się spóźnia.")

    @Test
    fun generatePromptStatesTheGrammarRules() {
        val prompt = AiPrompts.generateCards(GenerateCardsRequest(topic = "  Voyage en train ", count = 12, avoidPl = listOf("bilet", "bilet", " ")))

        assertTrue(prompt.contains("Propose 12 mots"))
        assertTrue(prompt.contains("« Voyage en train »"))
        assertTrue(prompt.contains("nominatif singulier"))
        assertTrue(prompt.contains("imperfectif"))
        assertTrue(prompt.contains("B1+"))
        assertTrue(prompt.contains("ne les propose pas : bilet."))
        assertTrue(prompt.contains("\"cards\""))
    }

    @Test
    fun generatePromptOmitsTheAvoidLineWhenEmptyAndCapsIt() {
        assertFalse(AiPrompts.generateCards(GenerateCardsRequest(topic = "x")).contains("ne les propose pas"))
        val many = (1..500).map { "słowo$it" }
        val prompt = AiPrompts.generateCards(GenerateCardsRequest(topic = "x", avoidPl = many))
        assertTrue(prompt.contains("słowo${AiPrompts.MAX_AVOID}"))
        assertFalse(prompt.contains("słowo${AiPrompts.MAX_AVOID + 1},"))
    }

    @Test
    fun examplePromptDescribesTheWordAndAvoidsTheStoredExample() {
        val prompt = AiPrompts.exampleSentence(noun)

        assertTrue(prompt.contains("« pociąg » = « train » (nom masculin)"))
        assertTrue(prompt.contains("Pociąg się spóźnia."))
        assertTrue(AiPrompts.exampleSentence(verb).contains("« kupować / kupić »"))
    }

    @Test
    fun explainPromptFollowsTheCardDirectionWithoutAssumingAMistake() {
        val toPolish = AiPrompts.explainWord(ExplainWordRequest(verb, Direction.FR_PL))
        val toFrench = AiPrompts.explainWord(ExplainWordRequest(verb, Direction.PL_FR))

        assertTrue(toPolish.contains("montre le français « acheter » : il doit retrouver le polonais « kupować / kupić »"))
        assertTrue(toFrench.contains("montre le polonais « kupować / kupić » : il doit retrouver le sens français « acheter »"))
        listOf(toPolish, toFrench).forEach { prompt ->
            assertTrue(prompt.contains("demande une aide pour mieux retenir"))
            assertFalse(prompt, prompt.contains("n'a pas"))
            assertTrue(prompt.contains("\"confusables\""))
        }
    }

    @Test
    fun systemPromptForbidsEnglishAndAsksForJsonOnly() {
        assertTrue(AiPrompts.SYSTEM.contains("jamais en anglais"))
        assertTrue(AiPrompts.SYSTEM.contains("objet JSON"))
    }
}
