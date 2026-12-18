package pl.fiszki.core.duplicates

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Rating
import pl.fiszki.core.model.ReviewLog
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.testing.FixedClock
import pl.fiszki.core.testing.InMemoryStore

class MergeTest {
    private val now = 5_000_000L
    private fun word(id: Long, pl: String, createdAt: Long = 0, fr: String = "fr$id") =
        Word(id = id, pl = pl, fr = fr, kind = WordKind.NOUN, createdAt = createdAt)

    private fun card(id: Long, wordId: Long, dir: Direction, status: CardStatus, stability: Double? = null, reps: Int = 0, state: FsrsState = if (stability == null) FsrsState.NEW else FsrsState.REVIEW) =
        Card(id = id, wordId = wordId, direction = dir, status = status, state = state, stability = stability, difficulty = stability?.let { 5.0 }, due = 0, reps = reps)

    @Test
    fun `kept word has the higher total stability`() {
        val a = MergeSide(word(1, "dom"), listOf(card(11, 1, Direction.PL_FR, CardStatus.ACTIVE, 2.0), card(12, 1, Direction.FR_PL, CardStatus.LOCKED)), setOf(100))
        val b = MergeSide(word(2, "Dom", createdAt = 99), listOf(card(21, 2, Direction.PL_FR, CardStatus.RETIRED, 30.0), card(22, 2, Direction.FR_PL, CardStatus.ACTIVE, 1.0)), setOf(200))
        val plan = MergePlanner.plan(a, b, now)
        assertEquals(2, plan.keptWord.id)
        assertEquals(1, plan.droppedWordId)
        assertEquals(setOf(100L, 200L), plan.deckIds)
        assertEquals(listOf(21L, 22L), plan.cardsToUpdate.map { it.id })
        assertEquals(listOf(11L, 12L), plan.cardsToDelete)
        assertEquals(listOf(11L to 21L, 12L to 22L), plan.logMoves)
        assertEquals(0, plan.keptWord.createdAt, "keeps the oldest creation date")
    }

    @Test
    fun `ties go to the older word then the lower id`() {
        val older = MergeSide(word(5, "a", createdAt = 1), emptyList(), emptySet())
        val newer = MergeSide(word(3, "a", createdAt = 2), emptyList(), emptySet())
        assertEquals(5, MergePlanner.rank(newer, older).first.word.id)
        val x = MergeSide(word(5, "a"), emptyList(), emptySet())
        val y = MergeSide(word(3, "a"), emptyList(), emptySet())
        assertEquals(3, MergePlanner.rank(x, y).first.word.id)
    }

    @Test
    fun `best card per direction can come from the dropped word and statuses stay coherent`() {
        val a = MergeSide(word(1, "dom"), listOf(card(11, 1, Direction.PL_FR, CardStatus.RETIRED, 20.0), card(12, 1, Direction.FR_PL, CardStatus.ACTIVE, 0.5)), emptySet())
        val b = MergeSide(word(2, "dom"), listOf(card(21, 2, Direction.PL_FR, CardStatus.ACTIVE, 3.0), card(22, 2, Direction.FR_PL, CardStatus.LOCKED)), emptySet())
        val plan = MergePlanner.plan(a, b, now)
        assertEquals(1, plan.keptWord.id)
        val plFr = plan.cardsToUpdate.single { it.direction == Direction.PL_FR }
        val frPl = plan.cardsToUpdate.single { it.direction == Direction.FR_PL }
        assertEquals(11, plFr.id)
        assertEquals(12, frPl.id)
        assertTrue(plan.cardsToUpdate.all { it.wordId == 1L })
    }

    @Test
    fun `retired PL_FR with a locked FR_PL unlocks FR_PL as a handover card`() {
        val a = MergeSide(word(1, "dom"), listOf(card(11, 1, Direction.PL_FR, CardStatus.RETIRED, 20.0), card(12, 1, Direction.FR_PL, CardStatus.LOCKED)), emptySet())
        val b = MergeSide(word(2, "dom"), listOf(card(21, 2, Direction.PL_FR, CardStatus.ACTIVE), card(22, 2, Direction.FR_PL, CardStatus.LOCKED)), emptySet())
        val frPl = MergePlanner.plan(a, b, now).cardsToUpdate.single { it.direction == Direction.FR_PL }
        assertEquals(CardStatus.ACTIVE, frPl.status)
        assertTrue(frPl.activatedByHandover)
        assertEquals(now, frPl.due)
    }

    @Test
    fun `unlocked new card beats a locked one on a tie`() {
        val a = MergeSide(word(1, "dom"), listOf(card(11, 1, Direction.PL_FR, CardStatus.ACTIVE, 1.0), card(12, 1, Direction.FR_PL, CardStatus.LOCKED)), emptySet())
        val b = MergeSide(word(2, "dom"), listOf(card(21, 2, Direction.PL_FR, CardStatus.ACTIVE), card(22, 2, Direction.FR_PL, CardStatus.ACTIVE)), emptySet())
        val plan = MergePlanner.plan(a, b, now)
        assertEquals(22, plan.cardsToUpdate.single { it.direction == Direction.FR_PL }.id)
    }

    @Test
    fun `empty fields are filled from the dropped word`() {
        val kept = Word(id = 1, pl = "robić", fr = "faire", kind = WordKind.VERB, note = "mine")
        val dropped = Word(id = 2, pl = "robic", fr = "faire", kind = WordKind.VERB, plPerfective = "zrobić", examplePl = "Robię to.", exampleFr = "Je le fais.", note = "theirs", builtinKey = "robic")
        val merged = MergePlanner.mergeFields(kept, dropped, now)
        assertEquals("zrobić", merged.plPerfective)
        assertEquals("Robię to.", merged.examplePl)
        assertEquals("Je le fais.", merged.exampleFr)
        assertEquals("mine", merged.note)
        assertEquals("robic", merged.builtinKey)
        assertEquals(now, merged.updatedAt)
        val noun = MergePlanner.mergeFields(Word(id = 1, pl = "x", fr = "y", kind = WordKind.ADJ), dropped.copy(kind = WordKind.NOUN, gender = pl.fiszki.core.model.Gender.F), now)
        assertNull(noun.gender, "gender only for nouns")
        assertNull(noun.plPerfective, "perfective only for verbs")
    }

    @Test
    fun `service merge moves logs, unions decks, deletes the loser and forgets dismissals`() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock()
        val service = DuplicateService(store.words, store.cards, store.logs, store.dismissals, store.transactions, clock)
        val d1 = store.decks.insert(Deck(name = "A"))
        val d2 = store.decks.insert(Deck(name = "B"))
        val w1 = store.words.insert(word(0, "dom", fr = "la maison"))
        val w2 = store.words.insert(word(0, "Dom", fr = "le foyer"))
        val w3 = store.words.insert(word(0, "dom", fr = "autre"))
        store.words.setDecks(w1, setOf(d1))
        store.words.setDecks(w2, setOf(d2))
        val (c1p, c1f) = store.cards.insert(listOf(card(0, w1, Direction.PL_FR, CardStatus.ACTIVE, 1.0), card(0, w1, Direction.FR_PL, CardStatus.LOCKED)))
        val (c2p, c2f) = store.cards.insert(listOf(card(0, w2, Direction.PL_FR, CardStatus.RETIRED, 40.0), card(0, w2, Direction.FR_PL, CardStatus.ACTIVE, 2.0)))
        store.cards.insert(Card.newPair(w3, 0))
        fun log(cardId: Long) = ReviewLog(cardId = cardId, rating = Rating.GOOD, reviewedAt = 1, elapsedDays = 0, scheduledDays = 1, stateBefore = FsrsState.NEW, stabilityAfter = 1.0, difficultyAfter = 5.0, durationMs = 1)
        store.logs.insert(listOf(log(c1p), log(c1p), log(c1f), log(c2p)))
        store.dismissals.dismiss(WordPair.of(w1, w3))

        val pairs = service.observePairs().first()
        assertEquals(listOf(WordPair.of(w1, w2), WordPair.of(w2, w3)), pairs.map { it.key }, "dismissed pair is hidden")
        val result = service.merge(pairs.first())
        assertEquals(w2, result.keptWordId)
        assertEquals(w1, result.removedWordId)
        assertEquals(listOf(WordPair.of(w2, w3)), service.observePairs().first().map { it.key })
        assertNull(store.words.getWord(w1))
        assertEquals(setOf(d1, d2), store.words.getDeckIds(w2))
        assertEquals(listOf(c2p, c2f), store.cards.getCardsForWord(w2).map { it.id })
        assertEquals(3, store.logs.getForCard(c2p).size)
        assertEquals(1, store.logs.getForCard(c2f).size)
        assertEquals(4, store.logs.getAll().size, "no log lost")
        assertTrue(store.dismissals.getDismissed().isEmpty())
        assertNull(store.cards.getCard(c1p))
    }

    @Test
    fun `dismiss persists the pair`() = runTest {
        val store = InMemoryStore()
        val service = DuplicateService(store.words, store.cards, store.logs, store.dismissals, store.transactions)
        val pair = DuplicatePair(word(3, "a"), word(1, "a"), DuplicateKind.EXACT)
        service.dismiss(pair)
        assertEquals(setOf(WordPair.of(1, 3)), store.dismissals.getDismissed())
    }
}
