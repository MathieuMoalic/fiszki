package pl.fiszki.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.ports.AiCardProposal
import pl.fiszki.core.ports.AiError
import pl.fiszki.core.ports.AiResult
import pl.fiszki.core.ports.ExampleSentence

class AiResponseParserTest {
    private fun cards(content: String, max: Int = 50): List<AiCardProposal> =
        (AiResponseParser.parseCards(content, max) as AiResult.Success).value

    @Test
    fun verbPairWrittenAsOneStringIsSplit() {
        val card = cards("""{"cards":[{"pl":"robić / zrobić","fr":"faire","kind":"verbe"}]}""").single()

        assertEquals("robić", card.pl)
        assertEquals("zrobić", card.plPerfective)
        assertEquals(WordKind.VERB, card.kind)
    }

    @Test
    fun verbPairInPlWithThePerfectiveAlsoStatedIsSplitOnce() {
        val list = cards(
            """{"cards":[
              {"pl":"robić / zrobić","fr":"faire","kind":"VERB","plPerfective":"zrobić"},
              {"pl":"pisać / napisać","fr":"écrire","kind":"VERB","plPerfective":"przeczytać"},
              {"pl":"brać / wziąć / zabrać","fr":"prendre","kind":"VERB"},
              {"pl":"mówić","fr":"dire","kind":"VERB","plPerfective":"powiedzieć / rzec"}
            ]}""",
        )

        val robic = list.single()
        assertEquals("robić", robic.pl)
        assertEquals("zrobić", robic.plPerfective)
    }

    @Test
    fun perfectiveOnlyStaysOnVerbsAndGenderOnlyOnNouns() {
        val list = cards(
            """{"cards":[
              {"pl":"szybki","fr":"rapide","kind":"ADJ","gender":"M","plPerfective":"x"},
              {"pl":"herbata","fr":"thé","kind":"NOUN","gender":"f.","plPerfective":"herbatka"},
              {"pl":"iść","fr":"aller","kind":"VERB","plPerfective":"iść"}
            ]}""",
        )

        assertEquals(AiCardProposal("szybki", "rapide", WordKind.ADJ), list[0])
        assertEquals(AiCardProposal("herbata", "thé", WordKind.NOUN, gender = Gender.F), list[1])
        assertNull("a perfective equal to the imperfective is dropped", list[2].plPerfective)
    }

    @Test
    fun kindAndGenderSpellingsAreTolerated() {
        assertEquals(WordKind.NOUN, AiResponseParser.parseKind("Rzeczownik"))
        assertEquals(WordKind.VERB, AiResponseParser.parseKind(" verb "))
        assertEquals(WordKind.ADJ, AiResponseParser.parseKind("adjectif"))
        assertEquals(WordKind.PHRASE, AiResponseParser.parseKind("expression"))
        assertEquals(WordKind.OTHER, AiResponseParser.parseKind("adverbe"))
        assertNull(AiResponseParser.parseKind("???"))
        assertEquals(Gender.M, AiResponseParser.parseGender("męski"))
        assertEquals(Gender.F, AiResponseParser.parseGender("Féminin"))
        assertEquals(Gender.F, AiResponseParser.parseGender("żeński"))
        assertEquals(Gender.N, AiResponseParser.parseGender("n."))
        assertNull(AiResponseParser.parseGender("plural"))
    }

    @Test
    fun missingKindIsInferred() {
        val list = cards(
            """[{"pl":"czekać","fr":"attendre","plPerfective":"poczekać"},{"pl":"okno","fr":"fenêtre","gender":"N"},{"pl":"wcale","fr":"pas du tout"}]""",
        )

        assertEquals(listOf(WordKind.VERB, WordKind.NOUN, WordKind.OTHER), list.map { it.kind })
    }

    @Test
    fun invalidItemsAreDroppedAndDuplicatesRemoved() {
        val list = cards(
            """{"cards":[
              {"pl":"Kawa","fr":"café","kind":"NOUN","gender":"F"},
              {"pl":"kawa","fr":"café (bis)","kind":"NOUN","gender":"F"},
              {"pl":"123","fr":"nombre"},
              {"pl":"woda"},
              "texte",
              {"pl":"${"a".repeat(100)}","fr":"trop long"}
            ]}""",
        )

        assertEquals(listOf("Kawa"), list.map { it.pl })
    }

    @Test
    fun countIsCapped() {
        val items = (1..10).joinToString(",") { """{"pl":"słowo$it","fr":"mot $it"}""" }

        assertEquals(3, cards("""{"cards":[$items]}""", max = 3).size)
    }

    @Test
    fun exampleNeedsBothSides() {
        val card = cards("""{"cards":[{"pl":"okno","fr":"fenêtre","kind":"NOUN","gender":"N","examplePl":"Otwórz okno.","exampleFr":null}]}""").single()

        assertNull(card.examplePl)
        assertNull(card.exampleFr)
    }

    @Test
    fun emptyCardListIsASuccess() {
        assertEquals(AiResult.Success(emptyList<AiCardProposal>()), AiResponseParser.parseCards("""{"cards": []}""", 5))
    }

    @Test
    fun objectWithoutCardsIsABadResponse() {
        val result = AiResponseParser.parseCards("""{"result": "ok"}""", 5)

        assertTrue((result as AiResult.Failure).error is AiError.BadResponse)
    }

    @Test
    fun exampleQuotesAreTrimmed() {
        assertEquals(
            AiResult.Success(ExampleSentence("Idę do pracy.", "Je vais au travail.")),
            AiResponseParser.parseExample("""{"pl": "„Idę do pracy.”", "fr": "« Je vais au travail. »"}"""),
        )
    }

    @Test
    fun explanationWithoutTextIsABadResponse() {
        val result = AiResponseParser.parseExplanation("""{"explanation": "  ", "mnemonic": "x"}""")

        assertTrue((result as AiResult.Failure).error is AiError.BadResponse)
    }

    @Test
    fun extractFindsJsonInsideProseAndFences() {
        assertEquals("""{"a":1}""", AiJson.extract("Bien sûr ! {\"a\":1} Voilà.").toString())
        assertEquals("""{"a":2}""", AiJson.extract("```\n{\"a\":2}\n```").toString())
        assertEquals("""{"a":3}""", AiJson.extract("```JSON {\"a\":3}```").toString())
        assertNull(AiJson.extract("pas de json"))
        assertNull(AiJson.extract("\"juste une chaîne\""))
    }
}
