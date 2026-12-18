package pl.fiszki.core.words

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.WordCandidate
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.model.WordSource
import pl.fiszki.core.ports.AiCardProposal
import pl.fiszki.core.testing.FixedClock
import pl.fiszki.core.testing.InMemoryStore

class WordServiceTest {
    private val clock = FixedClock()
    private val store = InMemoryStore()
    private val service = WordService(store.words, store.cards, store.transactions, clock)

    private suspend fun saved(r: SaveWordResult) = assertIs<SaveWordResult.Saved>(r).wordId

    @Test
    fun `add cleans fields and creates the card pair`() = runTest {
        val deck = store.decks.insert(Deck(name = "Maison"))
        val id = saved(service.add(Word(pl = " dom ", fr = " la maison ", kind = WordKind.NOUN, gender = Gender.M, plPerfective = "x", note = "  ", source = WordSource.USER), setOf(deck)))
        val w = store.words.getWord(id)!!
        assertEquals("dom", w.pl)
        assertEquals("la maison", w.fr)
        assertNull(w.plPerfective)
        assertNull(w.note)
        assertEquals(Gender.M, w.gender)
        assertEquals(clock.now, w.createdAt)
        assertEquals(setOf(deck), store.words.getDeckIds(id))
        val cards = store.cards.getCardsForWord(id)
        assertEquals(listOf(Direction.PL_FR to CardStatus.ACTIVE, Direction.FR_PL to CardStatus.LOCKED), cards.map { it.direction to it.status })
        val verb = store.words.getWord(saved(service.add(Word(pl = "robić", fr = "faire", kind = WordKind.VERB, gender = Gender.F, plPerfective = " zrobić "), emptySet())))!!
        assertNull(verb.gender)
        assertEquals("zrobić", verb.plPerfective)
    }

    @Test
    fun `exact duplicates are blocked, near ones need confirmation`() = runTest {
        val dom = saved(service.add(Word(pl = "dom", fr = "la maison", kind = WordKind.NOUN), emptySet()))
        val blocked = assertIs<SaveWordResult.BlockedExact>(service.add(Word(pl = "Dom!", fr = "le logis", kind = WordKind.NOUN), emptySet()))
        assertEquals(dom, blocked.duplicates.single().existing.id)
        val near = assertIs<SaveWordResult.NeedsConfirmation>(service.add(Word(pl = "budynek", fr = "une maison", kind = WordKind.NOUN), emptySet()))
        assertEquals(dom, near.duplicates.single().existing.id)
        saved(service.add(Word(pl = "budynek", fr = "une maison", kind = WordKind.NOUN), emptySet(), allowNearDuplicates = true))
        assertEquals(2, store.words.getAllWords().size)
        assertIs<SaveWordResult.BlockedExact>(service.add(Word(pl = "dom", fr = "x", kind = WordKind.NOUN), emptySet(), allowNearDuplicates = true))
    }

    @Test
    fun `verb aspects block either way`() = runTest {
        saved(service.add(Word(pl = "robić", fr = "faire", kind = WordKind.VERB, plPerfective = "zrobić"), emptySet()))
        assertIs<SaveWordResult.BlockedExact>(service.add(Word(pl = "zrobić", fr = "réaliser", kind = WordKind.VERB), emptySet()))
        assertIs<SaveWordResult.BlockedExact>(service.add(Word(pl = "wyrabiać", fr = "fabriquer", kind = WordKind.VERB, plPerfective = "robić"), emptySet()))
    }

    @Test
    fun `update ignores the word itself and keeps cards, source and createdAt`() = runTest {
        val id = saved(service.add(Word(pl = "kot", fr = "le chat", kind = WordKind.NOUN), emptySet()))
        val cardsBefore = store.cards.getCardsForWord(id)
        val stored = store.words.getWord(id)!!
        clock.advanceMinutes(5)
        saved(service.update(stored.copy(note = "miau", source = WordSource.AI, createdAt = 1), setOf()))
        val after = store.words.getWord(id)!!
        assertEquals("miau", after.note)
        assertEquals(WordSource.USER, after.source)
        assertEquals(stored.createdAt, after.createdAt)
        assertEquals(clock.now, after.updatedAt)
        assertEquals(cardsBefore, store.cards.getCardsForWord(id))
    }

    @Test
    fun `update only asks about near duplicates that are new`() = runTest {
        val a = saved(service.add(Word(pl = "samochód", fr = "la voiture", kind = WordKind.NOUN), emptySet()))
        val b = saved(service.add(Word(pl = "auto", fr = "la voiture", kind = WordKind.NOUN), emptySet(), allowNearDuplicates = true))
        saved(service.update(store.words.getWord(b)!!.copy(note = "x"), emptySet()))
        val asked = assertIs<SaveWordResult.NeedsConfirmation>(service.update(store.words.getWord(b)!!.copy(pl = "samochod"), emptySet()))
        assertEquals(a, asked.duplicates.single().existing.id)
        assertIs<SaveWordResult.BlockedExact>(service.update(store.words.getWord(b)!!.copy(pl = "samochód"), emptySet()))
    }

    @Test
    fun `blank required fields are rejected`() = runTest {
        assertFailsWith<IllegalArgumentException> { service.add(Word(pl = " ", fr = "x", kind = WordKind.NOUN), emptySet()) }
        assertFailsWith<IllegalArgumentException> { service.update(Word(id = 42, pl = "a", fr = "b", kind = WordKind.NOUN), emptySet()) }
    }

    @Test
    fun `check duplicates excludes the edited word`() = runTest {
        val id = saved(service.add(Word(pl = "kot", fr = "le chat", kind = WordKind.NOUN), emptySet()))
        assertTrue(service.checkDuplicates(WordCandidate("kot", "le chat", WordKind.NOUN), editingWordId = id).isClean)
        assertTrue(service.checkDuplicates(WordCandidate("kot", "le chat", WordKind.NOUN)).isExact)
        assertTrue(service.checkDuplicates(WordCandidate("", "", WordKind.NOUN)).isClean)
    }

    @Test
    fun `delete, add to deck, example and note`() = runTest {
        val deck = store.decks.insert(Deck(name = "D"))
        val id = saved(service.add(Word(pl = "kot", fr = "le chat", kind = WordKind.NOUN), emptySet()))
        service.addExistingToDeck(id, deck)
        assertEquals(setOf(deck), store.words.getDeckIds(id))
        service.setExample(id, " Kot śpi. ", " Le chat dort. ")
        assertEquals("Kot śpi.", store.words.getWord(id)!!.examplePl)
        assertEquals("Le chat dort.", store.words.getWord(id)!!.exampleFr)
        service.appendToNote(id, " Astuce 1 ")
        service.appendToNote(id, "Astuce 2")
        service.appendToNote(id, "   ")
        assertEquals("Astuce 1\n\nAstuce 2", store.words.getWord(id)!!.note)
        service.delete(id)
        assertNull(store.words.getWord(id))
        assertTrue(store.cards.getCardsForWord(id).isEmpty())
    }
}

class ProposalImporterTest {
    private val clock = FixedClock()
    private val store = InMemoryStore()
    private val importer = ProposalImporter(store.words, store.cards, store.transactions, clock)

    private fun p(pl: String, fr: String, kind: WordKind = WordKind.NOUN, perf: String? = null, gender: Gender? = null) =
        AiCardProposal(pl = pl, fr = fr, kind = kind, plPerfective = perf, gender = gender)

    @Test
    fun `screen hides exact duplicates of the collection and the batch, flags near ones`() = runTest {
        store.words.insert(Word(pl = "kawa", fr = "le café", kind = WordKind.NOUN))
        store.words.insert(Word(pl = "robić", fr = "faire", kind = WordKind.VERB, plPerfective = "zrobić"))
        val screened = importer.screen(
            listOf(
                p("Kawa", "le café"),
                p("zrobić", "faire", WordKind.VERB),
                p("herbata", "le thé"),
                p("herbata", "le thé vert"),
                p("czaj", "thé"),
                p("", "vide"),
                p("kawiarnia", "le café", gender = Gender.F),
            ),
        )
        assertEquals(3, screened.alreadyPresent)
        assertEquals(listOf("herbata", "czaj", "kawiarnia"), screened.items.map { it.proposal.pl })
        assertTrue(screened.items[0].nearDuplicates.isEmpty())
        assertEquals("herbata", screened.items[1].nearDuplicates.single().existing.pl, "near duplicate of an earlier proposal")
        assertTrue(screened.items[1].nearDuplicates.single().existing.id < 0)
        assertEquals("kawa", screened.items[2].nearDuplicates.single().existing.pl)
    }

    @Test
    fun `screen also hides repeats of proposals already shown`() = runTest {
        val screened = importer.screen(
            listOf(p("herbata", "le thé"), p("kubek", "la tasse"), p("filiżanka", "la tasse")),
            shown = listOf(p("Herbata", "thé"), p("szklanka", "le verre")),
        )
        assertEquals(1, screened.alreadyPresent)
        assertEquals(listOf("kubek", "filiżanka"), screened.items.map { it.proposal.pl })
        assertEquals("kubek", screened.items[1].nearDuplicates.single().existing.pl)
    }

    @Test
    fun `recheck keeps every proposal and reports words saved since as exact`() = runTest {
        store.words.insert(Word(pl = "herbata", fr = "le thé", kind = WordKind.NOUN))
        val results = importer.recheck(listOf(p("herbata", "le thé"), p("kubek", "la tasse"), p("filiżanka", "la tasse")))
        assertEquals(3, results.size)
        assertTrue(results[0].isExact)
        assertTrue(results[1].isClean)
        assertEquals("kubek", results[2].near.single().existing.pl)
    }

    @Test
    fun `save inserts words with cards and decks, skipping exact duplicates`() = runTest {
        val deck = store.decks.insert(Deck(name = "Café"))
        store.words.insert(Word(pl = "kawa", fr = "le café", kind = WordKind.NOUN))
        val ids = importer.save(
            listOf(p("herbata", "le thé", gender = Gender.F), p("kawa", "café"), p("Herbata", "thé"), p("pić", "boire", WordKind.VERB, "wypić", Gender.M)),
            setOf(deck),
        )
        assertEquals(2, ids.size)
        val words = store.words.getWords(ids)
        assertEquals(listOf("herbata", "pić"), words.map { it.pl })
        assertTrue(words.all { it.source == WordSource.AI && it.createdAt == clock.now })
        assertNull(words[1].gender)
        assertEquals("wypić", words[1].plPerfective)
        ids.forEach {
            assertEquals(setOf(deck), store.words.getDeckIds(it))
            assertEquals(2, store.cards.getCardsForWord(it).size)
        }
    }
}
