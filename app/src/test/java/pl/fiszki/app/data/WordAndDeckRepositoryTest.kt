package pl.fiszki.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import pl.fiszki.core.duplicates.WordPair
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.model.WordSource

@RunWith(AndroidJUnit4::class)
class WordAndDeckRepositoryTest {
    private val h = DataTestHarness()

    @After fun tearDown() = h.close()

    @Test
    fun wordRoundTripsEveryField() = runTest {
        val word = Word(
            pl = "robić", fr = "faire", kind = WordKind.VERB, plPerfective = "zrobić",
            examplePl = "Co robisz?", exampleFr = "Que fais-tu ?", note = "aspect", source = WordSource.BUILTIN,
            builtinKey = "robić", createdAt = 11, updatedAt = 22,
        )
        val id = h.words.insert(word)
        assertEquals(word.copy(id = id), h.words.getWord(id))
        assertEquals(word.copy(id = id), h.words.findByBuiltinKey("robić"))
        assertNull(h.words.findByBuiltinKey("nope"))

        val edited = word.copy(id = id, fr = "fabriquer", note = null, updatedAt = 33)
        h.words.update(edited)
        assertEquals(edited, h.words.getWord(id))
    }

    @Test
    fun insertKeepsExplicitIds() = runTest {
        val id = h.words.insert(Word(id = 42, pl = "kot", fr = "le chat", kind = WordKind.NOUN, gender = Gender.M))
        assertEquals(42L, id)
        val deckId = h.decks.insert(Deck(id = 7, name = "Animaux"))
        assertEquals(7L, deckId)
        assertEquals(43L, h.words.insert(Word(pl = "pies", fr = "le chien", kind = WordKind.NOUN)))
    }

    @Test
    fun wordsAreOrderedByPolishCollation() = runTest {
        listOf("mama", "łódź", "Lato", "żaba", "zero", "ćma", "cebula", "Łąka").forEach { h.addWord(it, it) }
        val order = h.words.observeWords().let { flow ->
            var result: List<String> = emptyList()
            flow.test { result = awaitItem().map { it.word.pl }; cancelAndIgnoreRemainingEvents() }
            result
        }
        assertEquals(listOf("cebula", "ćma", "Lato", "Łąka", "łódź", "mama", "zero", "żaba"), order)
    }

    @Test
    fun manyToManyMembershipAndSelection() = runTest {
        val food = h.addDeck("Nourriture")
        val cafe = h.addDeck("Café")
        val kawa = h.addWord("kawa", "le café", gender = Gender.F, decks = setOf(food, cafe))
        val chleb = h.addWord("chleb", "le pain", decks = setOf(food))
        val stol = h.addWord("stół", "la table")

        assertEquals(setOf(food, cafe), h.words.getDeckIds(kawa))
        assertEquals(setOf(food, cafe), h.words.getWordWithDecks(kawa)!!.deckIds)

        h.words.observeWords(DeckSelection.Some(setOf(food, cafe))).test {
            assertEquals(listOf(chleb, kawa), awaitItem().map { it.word.id })
            cancelAndIgnoreRemainingEvents()
        }
        h.words.observeWords(DeckSelection.Some(setOf(cafe), includeUnassigned = true)).test {
            assertEquals(listOf(kawa, stol), awaitItem().map { it.word.id })
            cancelAndIgnoreRemainingEvents()
        }
        h.words.observeWords(DeckSelection.Some(emptySet(), includeUnassigned = true)).test {
            assertEquals(listOf(stol), awaitItem().map { it.word.id })
            cancelAndIgnoreRemainingEvents()
        }
        h.words.observeWords(DeckSelection.Some(emptySet())).test {
            assertEquals(emptyList<Long>(), awaitItem().map { it.word.id })
            cancelAndIgnoreRemainingEvents()
        }
        h.words.observeWords(DeckSelection.All).test {
            assertEquals(3, awaitItem().size)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(
            listOf(kawa to food, kawa to cafe, chleb to food).sortedWith(compareBy({ it.first }, { it.second })),
            h.words.getAllMemberships(),
        )
    }

    @Test
    fun setDecksReplacesAndAddToDecksIsIdempotent() = runTest {
        val a = h.addDeck("A")
        val b = h.addDeck("B")
        val c = h.addDeck("C")
        val w = h.addWord("dom", "la maison", decks = setOf(a, b))
        h.words.setDecks(w, setOf(b, c))
        assertEquals(setOf(b, c), h.words.getDeckIds(w))
        h.words.addToDecks(w, setOf(c, a))
        h.words.addToDecks(w, emptySet())
        assertEquals(setOf(a, b, c), h.words.getDeckIds(w))
        h.words.removeFromDeck(w, b)
        assertEquals(setOf(a, c), h.words.getDeckIds(w))
        h.words.setDecks(w, emptySet())
        assertEquals(emptySet<Long>(), h.words.getDeckIds(w))
    }

    @Test
    fun deletingADeckKeepsItsWords() = runTest {
        val food = h.addDeck("Nourriture")
        val cafe = h.addDeck("Café")
        val kawa = h.addWord("kawa", "le café", decks = setOf(food, cafe))
        val ciastko = h.addWord("ciastko", "le gâteau", decks = setOf(cafe))

        h.decks.delete(cafe)

        assertNull(h.decks.getDeck(cafe))
        assertEquals(setOf(food), h.words.getDeckIds(kawa))
        assertNotNull(h.words.getWord(ciastko))
        assertEquals(emptySet<Long>(), h.words.getDeckIds(ciastko))
        assertEquals(2, h.cards.getCardsForWord(ciastko).size)
        h.decks.observeUnassignedCount().test {
            assertEquals(1, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        h.words.observeWords(DeckSelection.Some(emptySet(), includeUnassigned = true)).test {
            assertEquals(listOf(ciastko), awaitItem().map { it.word.id })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun deletingAWordCascadesToCardsLogsMembershipsAndDismissals() = runTest {
        val deck = h.addDeck("A")
        val kot = h.addWord("kot", "le chat", decks = setOf(deck))
        val kotek = h.addWord("kotek", "le chaton", decks = setOf(deck))
        val card = h.card(kot, Direction.PL_FR)
        h.logs.insert(h.log(card.id, h.clock.now))
        h.dismissals.dismiss(WordPair.of(kot, kotek))

        h.words.delete(kot)

        assertNull(h.words.getWord(kot))
        assertTrue(h.cards.getCardsForWord(kot).isEmpty())
        assertTrue(h.logs.getForCard(card.id).isEmpty())
        assertEquals(setOf(kotek), h.words.getAllMemberships().map { it.first }.toSet())
        assertTrue(h.dismissals.getDismissed().isEmpty())
        assertEquals(setOf(deck), h.words.getDeckIds(kotek))
    }

    @Test
    fun getWordsHandlesMoreIdsThanSqliteVariables() = runTest {
        val ids = (1..1200).map { h.words.insert(Word(pl = "słowo$it", fr = "mot$it", kind = WordKind.OTHER)) }
        val fetched = h.words.getWords(ids + ids.take(10) + listOf(999_999L))
        assertEquals(ids.toSet(), fetched.map { it.id }.toSet())
        assertEquals(1200, fetched.size)
    }

    @Test
    fun observeWordAndCountFollowChanges() = runTest {
        val deck = h.addDeck("A")
        h.words.observeCount().test {
            assertEquals(0, awaitItem())
            val id = h.addWord("okno", "la fenêtre", gender = Gender.N)
            assertEquals(1, awaitItem())
            h.words.observeWord(id).test {
                assertEquals(emptySet<Long>(), awaitItem()!!.deckIds)
                h.words.addToDecks(id, setOf(deck))
                assertEquals(setOf(deck), awaitItem()!!.deckIds)
                h.words.delete(id)
                assertNull(awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(0, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun decksAreSortedWithCountsAndFoundByNameAndKey() = runTest {
        val travail = h.addDeck("Travail & bureau", builtinKey = "travail")
        val ecole = h.addDeck("École")
        val emotions = h.addDeck("émotions")
        val zoo = h.addDeck("Zoo")
        h.addWord("biuro", "le bureau", decks = setOf(travail, ecole))
        h.addWord("szkoła", "l'école", gender = Gender.F, decks = setOf(ecole))

        h.decks.observeDecks().test {
            val decks = awaitItem()
            assertEquals(listOf("École", "émotions", "Travail & bureau", "Zoo"), decks.map { it.deck.name })
            assertEquals(listOf(2, 0, 1, 0), decks.map { it.wordCount })
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(listOf(ecole, emotions, travail, zoo), h.decks.getDecks().map { it.id })
        assertEquals(ecole, h.decks.findByName("  éCOLE ")?.id)
        assertEquals(emotions, h.decks.findByName("ÉMOTIONS")?.id)
        assertNull(h.decks.findByName("Ecole"))
        assertEquals(travail, h.decks.findByBuiltinKey("travail")?.id)
        assertTrue(h.decks.getDeck(travail)!!.builtin)

        h.decks.rename(travail, "Boulot")
        assertEquals("Boulot", h.decks.getDeck(travail)?.name)
        assertEquals(travail, h.decks.findByBuiltinKey("travail")?.id)
    }

    @Test
    fun deleteAllClearsWordsDecksAndEverythingHangingOffThem() = runTest {
        val deck = h.addDeck("A")
        val a = h.addWord("a", "a", decks = setOf(deck))
        val b = h.addWord("b", "b")
        h.logs.insert(h.log(h.card(a, Direction.PL_FR).id, h.clock.now))
        h.dismissals.dismiss(WordPair.of(a, b))

        h.words.deleteAll()
        h.decks.deleteAll()

        assertTrue(h.words.getAllWords().isEmpty())
        assertTrue(h.decks.getDecks().isEmpty())
        assertTrue(h.cards.getAllCards().isEmpty())
        assertTrue(h.logs.getAll().isEmpty())
        assertTrue(h.words.getAllMemberships().isEmpty())
        assertTrue(h.dismissals.getDismissed().isEmpty())
    }
}
