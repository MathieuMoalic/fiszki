package pl.fiszki.core.starter

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.model.WordSource
import pl.fiszki.core.testing.FixedClock
import pl.fiszki.core.testing.InMemoryStore

class StarterDeckSeederTest {
    private val clock = FixedClock()
    private val store = InMemoryStore()
    private val seeder = StarterDeckSeeder(store.words, store.decks, store.cards, store.settings, store.transactions, clock)

    private fun sw(key: String, pl: String, fr: String, decks: List<String>, kind: WordKind = WordKind.NOUN, perf: String? = null) =
        StarterWord(key = key, pl = pl, fr = fr, kind = kind, gender = if (kind == WordKind.NOUN) Gender.M else null, plPerfective = perf, decks = decks)

    private val v1 = StarterDeck(
        version = 1,
        decks = listOf(StarterDeckInfo("travail", "Travail & bureau"), StarterDeckInfo("cafe", "Café")),
        words = listOf(
            sw("biuro", "biuro", "le bureau", listOf("travail")),
            sw("kawa", "kawa", "le café", listOf("cafe", "travail")),
            sw("pracowac", "pracować", "travailler", listOf("travail"), WordKind.VERB, "popracować"),
        ),
    )

    @Test
    fun `first launch inserts decks, words and cards`() = runTest {
        val r = seeder.seedIfNeeded(v1)
        assertEquals(SeedResult(seeded = true, wordsInserted = 3, wordsAttachedToExisting = 0, decksCreated = 2), r)
        assertEquals(1, store.settings.getSeededStarterVersion())
        val kawa = store.words.findByBuiltinKey("kawa")!!
        assertEquals(WordSource.BUILTIN, kawa.source)
        assertEquals(2, store.words.getDeckIds(kawa.id).size)
        assertEquals(6, store.cards.getAllCards().size)
        assertTrue(store.decks.getDecks().all { it.builtin && it.builtinKey != null })
    }

    @Test
    fun `same version is not seeded twice`() = runTest {
        seeder.seedIfNeeded(v1)
        assertFalse(seeder.seedIfNeeded(v1).seeded)
        assertEquals(3, store.words.getAllWords().size)
    }

    @Test
    fun `a new version adds only missing words and never touches edits or renamed decks`() = runTest {
        seeder.seedIfNeeded(v1)
        val biuro = store.words.findByBuiltinKey("biuro")!!
        store.words.update(biuro.copy(fr = "le bureau (lieu)", note = "ma note"))
        val travail = store.decks.findByBuiltinKey("travail")!!
        store.decks.rename(travail.id, "Boulot")
        store.words.removeFromDeck(biuro.id, travail.id)
        val v2 = v1.copy(
            version = 2,
            decks = v1.decks + StarterDeckInfo("dom", "Maison"),
            words = v1.words + sw("dom", "dom", "la maison", listOf("dom", "travail")),
        )
        val r = seeder.seedIfNeeded(v2)
        assertEquals(1, r.wordsInserted)
        assertEquals(1, r.decksCreated)
        assertEquals("le bureau (lieu)", store.words.getWord(biuro.id)!!.fr)
        assertEquals("Boulot", store.decks.getDeck(travail.id)!!.name)
        assertTrue(store.words.getDeckIds(biuro.id).isEmpty(), "removing a starter word from a deck sticks")
        assertEquals(2, store.words.getDeckIds(store.words.findByBuiltinKey("dom")!!.id).size)
        assertEquals(2, store.settings.getSeededStarterVersion())
    }

    @Test
    fun `exact duplicates of user words just join the decks`() = runTest {
        val mine = store.words.insert(Word(pl = "Kawa", fr = "café noir", kind = WordKind.NOUN))
        val myVerb = store.words.insert(Word(pl = "popracować", fr = "travailler un peu", kind = WordKind.VERB))
        val r = seeder.seedIfNeeded(v1)
        assertEquals(1, r.wordsInserted)
        assertEquals(2, r.wordsAttachedToExisting)
        assertEquals(2, store.words.getDeckIds(mine).size)
        assertEquals(1, store.words.getDeckIds(myVerb).size)
        assertEquals("café noir", store.words.getWord(mine)!!.fr)
        assertEquals(3, store.words.getAllWords().size)
    }

    @Test
    fun `seeding is atomic`() = runTest {
        val broken = v1.copy(words = v1.words + sw("x", "x", "x", listOf("travail")).copy(kind = WordKind.NOUN))
        val failingStore = InMemoryStore()
        val failingSeeder = StarterDeckSeeder(failingStore.words, failingStore.decks, object : pl.fiszki.core.ports.CardRepository by failingStore.cards {
            var calls = 0
            override suspend fun insert(cards: List<pl.fiszki.core.model.Card>): List<Long> {
                if (++calls == 3) error("disk full")
                return failingStore.cards.insert(cards)
            }
        }, failingStore.settings, failingStore.transactions, clock)
        runCatching { failingSeeder.seedIfNeeded(broken) }
        assertTrue(failingStore.words.getAllWords().isEmpty())
        assertTrue(failingStore.decks.getDecks().isEmpty())
        assertEquals(0, failingStore.settings.getSeededStarterVersion())
    }

    @Test
    fun `parses the asset format`() {
        val deck = StarterDeck.parse(
            """{"version":3,"decks":[{"id":"a","name":"A"}],"words":[{"key":"robic","pl":"robić","fr":"faire","kind":"VERB","gender":null,"plPerfective":"zrobić","examplePl":"Co robisz?","exampleFr":"Que fais-tu ?","note":null,"decks":["a"],"extra":1}]}""",
        )
        assertEquals(3, deck.version)
        assertEquals("zrobić", deck.words.single().plPerfective)
    }
}
