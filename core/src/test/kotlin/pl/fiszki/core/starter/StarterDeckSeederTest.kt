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
    private val seeder = StarterDeckSeeder(store.words, store.decks, store.cards, store.settings, store.dismissals, store.transactions, clock)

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
        store.words.update(biuro.copy(fr = "le bureau (lieu)", note = "ma note", updatedAt = biuro.createdAt + 1))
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
    fun `a new deck in a later version also files the starter words already stored`() = runTest {
        seeder.seedIfNeeded(v1)
        val biuro = store.words.findByBuiltinKey("biuro")!!
        val kawa = store.words.findByBuiltinKey("kawa")!!
        val cafe = store.decks.findByBuiltinKey("cafe")!!
        store.words.removeFromDeck(kawa.id, cafe.id)
        val v2 = v1.copy(
            version = 2,
            decks = v1.decks + StarterDeckInfo("bases", "Les bases"),
            words = v1.words.map {
                when (it.key) {
                    "biuro" -> it.copy(decks = it.decks + "bases")
                    "kawa" -> it.copy(decks = it.decks + "bases")
                    else -> it
                }
            },
        )
        seeder.seedIfNeeded(v2)
        val bases = store.decks.findByBuiltinKey("bases")!!
        assertEquals(setOf(store.decks.findByBuiltinKey("travail")!!.id, bases.id), store.words.getDeckIds(biuro.id))
        assertEquals(setOf(store.decks.findByBuiltinKey("travail")!!.id, bases.id), store.words.getDeckIds(kawa.id), "the removed Café membership stays removed")
    }

    @Test
    fun `a new version never brings back deleted or merged-away starter words and decks`() = runTest {
        seeder.seedIfNeeded(v1)
        store.words.delete(store.words.findByBuiltinKey("kawa")!!.id)
        store.decks.delete(store.decks.findByBuiltinKey("cafe")!!.id)
        val v2 = v1.copy(
            version = 2,
            words = v1.words + sw("dom", "dom", "la maison", listOf("cafe", "travail")),
        )
        val r = seeder.seedIfNeeded(v2)
        assertEquals(1, r.wordsInserted)
        assertEquals(0, r.decksCreated)
        assertEquals(null, store.words.findByBuiltinKey("kawa"))
        assertEquals(null, store.decks.findByBuiltinKey("cafe"))
        val dom = store.words.findByBuiltinKey("dom")!!
        assertEquals(setOf(store.decks.findByBuiltinKey("travail")!!.id), store.words.getDeckIds(dom.id))
    }

    @Test
    fun `a new version corrects untouched starter words only`() = runTest {
        seeder.seedIfNeeded(v1)
        val kawa = store.words.findByBuiltinKey("kawa")!!
        val biuro = store.words.findByBuiltinKey("biuro")!!
        store.words.update(biuro.copy(note = "ma note", updatedAt = biuro.createdAt + 1))
        val v2 = v1.copy(
            version = 2,
            words = v1.words.map {
                when (it.key) {
                    "kawa" -> it.copy(fr = "le café (boisson)", note = "nouveau")
                    "biuro" -> it.copy(fr = "le bureau (pièce)")
                    else -> it
                }
            },
        )
        val r = seeder.seedIfNeeded(v2)
        assertEquals(1, r.wordsRefreshed)
        val refreshed = store.words.getWord(kawa.id)!!
        assertEquals("le café (boisson)", refreshed.fr)
        assertEquals("nouveau", refreshed.note)
        assertEquals(kawa.createdAt, refreshed.updatedAt, "still counts as untouched")
        assertEquals("le bureau", store.words.getWord(biuro.id)!!.fr)
    }

    @Test
    fun `near duplicates between two starter words are dismissed, not offered for merge`() = runTest {
        val deck = v1.copy(words = v1.words + sw("lek", "lek", "le médicament", listOf("travail")) + sw("lęk", "lęk", "l'angoisse", listOf("travail")))
        val mine = store.words.insert(Word(pl = "kawą", fr = "avec du café", kind = WordKind.PHRASE))
        val r = seeder.seedIfNeeded(deck)
        assertEquals(1, r.starterPairsDismissed)
        val lek = store.words.findByBuiltinKey("lek")!!.id
        val lęk = store.words.findByBuiltinKey("lęk")!!.id
        assertEquals(setOf(pl.fiszki.core.duplicates.WordPair.of(lek, lęk)), store.dismissals.getDismissed())
        val remaining = pl.fiszki.core.duplicates.DuplicateChecker(store.words.getAllWords()).findPairs(store.dismissals.getDismissed())
        assertEquals(listOf(mine), remaining.map { it.first.id }, "a pair with a user word is still reported")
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
        }, failingStore.settings, failingStore.dismissals, failingStore.transactions, clock)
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
