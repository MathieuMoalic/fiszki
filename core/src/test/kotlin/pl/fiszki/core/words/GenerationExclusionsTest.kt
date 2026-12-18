package pl.fiszki.core.words

import kotlin.test.Test
import kotlin.test.assertEquals
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.model.WordWithDecks

class GenerationExclusionsTest {
    private val food = 1L
    private val city = 2L
    private val fresh = 3L
    private val names = mapOf(food to "Nourriture & cuisine", city to "En ville", fresh to "Au restaurant")

    private fun w(pl: String, fr: String, vararg decks: Long, perf: String? = null) =
        WordWithDecks(Word(pl = pl, fr = fr, kind = if (perf != null) WordKind.VERB else WordKind.NOUN, plPerfective = perf), decks.toSet())

    private val words = listOf(
        w("ulica", "la rue", city),
        w("kelner", "le serveur au restaurant", city),
        w("kawa", "le café", food),
        w("zamawiać", "commander", food, perf = "zamówić"),
    )

    @Test
    fun `an empty target deck still excludes the whole collection`() {
        val forms = GenerationExclusions.polishForms(words, "à la gare", fresh, names, limit = 100)
        assertEquals(setOf("ulica", "kelner", "kawa", "zamawiać", "zamówić"), forms.toSet())
    }

    @Test
    fun `the target deck then words on the topic come first when the limit cuts`() {
        val target = GenerationExclusions.polishForms(words, "x", food, names, limit = 3)
        assertEquals(listOf("kawa", "zamawiać", "zamówić"), target)
        val onTopic = GenerationExclusions.polishForms(words, "au restaurant", fresh, names, limit = 1)
        assertEquals(listOf("kelner"), onTopic)
        val byDeckName = GenerationExclusions.polishForms(words, "la cuisine polonaise", null, names, limit = 2)
        assertEquals(listOf("kawa", "zamawiać"), byDeckName)
    }
}
