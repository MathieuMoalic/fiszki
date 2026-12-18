package pl.fiszki.app.data

import android.database.sqlite.SQLiteConstraintException
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import pl.fiszki.core.duplicates.WordPair
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStateCounts
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Rating

@RunWith(AndroidJUnit4::class)
class CardAndLogRepositoryTest {
    private val h = DataTestHarness()

    @After fun tearDown() = h.close()

    @Test
    fun cardRoundTripsEveryField() = runTest {
        val w = h.addWord("kot", "le chat")
        val card = h.card(w, Direction.FR_PL).copy(
            status = CardStatus.ACTIVE, state = FsrsState.RELEARNING, step = 0, stability = 2.5, difficulty = 6.1,
            due = 123, lastReview = 100, reps = 4, lapses = 1, scheduledDays = 0, activatedByHandover = true,
        )
        h.cards.update(card)
        assertEquals(card, h.cards.getCard(card.id))
        assertEquals(card, h.cards.getCardWithWord(card.id)!!.card)
        assertEquals("kot", h.cards.getCardWithWord(card.id)!!.word.pl)
        assertEquals(setOf(Direction.FR_PL, Direction.PL_FR), h.cards.getCardsForWord(w).map { it.direction }.toSet())
        assertNull(h.cards.getCardWithWord(9999))
    }

    @Test
    fun newPairIsStoredWithStatuses() = runTest {
        val w = h.addWord("dom", "la maison")
        assertEquals(CardStatus.ACTIVE, h.card(w, Direction.PL_FR).status)
        assertEquals(CardStatus.LOCKED, h.card(w, Direction.FR_PL).status)
        assertEquals(FsrsState.NEW, h.card(w, Direction.PL_FR).state)
    }

    @Test
    fun onlyOneCardPerWordAndDirection() = runTest {
        val w = h.addWord("dom", "la maison")
        assertThrows(SQLiteConstraintException::class.java) {
            kotlinx.coroutines.runBlocking { h.cards.insert(listOf(h.activeCard(w, Direction.PL_FR))) }
        }
    }

    @Test
    fun activeCardsAreDedupedAcrossOverlappingDecks() = runTest {
        val food = h.addDeck("Nourriture")
        val cafe = h.addDeck("Café")
        val kawa = h.addWord("kawa", "le café", decks = setOf(food, cafe))
        val chleb = h.addWord("chleb", "le pain", decks = setOf(food))
        val stol = h.addWord("stół", "la table")
        val kawaFr = h.card(kawa, Direction.FR_PL)
        h.cards.update(kawaFr.copy(status = CardStatus.ACTIVE))

        val both = h.cards.getActiveCards(DeckSelection.Some(setOf(food, cafe)))
        assertEquals(3, both.size)
        assertEquals(both.map { it.card.id }.toSet().size, both.size)
        assertEquals(setOf(kawa, chleb), both.map { it.word.id }.toSet())

        val all = h.cards.getActiveCards(DeckSelection.All)
        assertEquals(4, all.size)
        assertTrue(all.all { it.card.status == CardStatus.ACTIVE })

        val unassigned = h.cards.getActiveCards(DeckSelection.Some(emptySet(), includeUnassigned = true))
        assertEquals(listOf(stol), unassigned.map { it.word.id })

        val cafeAndUnassigned = h.cards.getActiveCards(DeckSelection.Some(setOf(cafe), includeUnassigned = true))
        assertEquals(setOf(kawa, stol), cafeAndUnassigned.map { it.word.id }.toSet())
        assertEquals(3, cafeAndUnassigned.size)

        assertTrue(h.cards.getActiveCards(DeckSelection.Some(emptySet())).isEmpty())
    }

    @Test
    fun activeCardsAreOrderedByDue() = runTest {
        val a = h.addWord("a", "a")
        val b = h.addWord("b", "b")
        h.cards.update(h.card(a, Direction.PL_FR).copy(due = h.clock.now + 1000))
        h.cards.update(h.card(b, Direction.PL_FR).copy(due = h.clock.now - 1000))
        assertEquals(listOf(b, a), h.cards.getActiveCards(DeckSelection.All).map { it.word.id })
    }

    @Test
    fun observeActiveCardsFollowsCardsWordsAndMemberships() = runTest {
        val deck = h.addDeck("A")
        val other = h.addDeck("B")
        h.cards.observeActiveCards(DeckSelection.Some(setOf(deck))).test {
            assertEquals(0, awaitItem().size)
            val w = h.addWord("kot", "le chat", decks = setOf(other))
            h.words.addToDecks(w, setOf(deck))
            assertEquals(listOf("kot"), awaitItem().map { it.word.pl })
            h.words.update(h.words.getWord(w)!!.copy(fr = "le matou"))
            assertEquals("le matou", awaitItem().single().word.fr)
            h.cards.update(h.card(w, Direction.PL_FR).copy(status = CardStatus.RETIRED))
            assertEquals(0, awaitItem().size)
            cancelAndIgnoreRemainingEvents()
        }
        h.cards.observeActiveCards(DeckSelection.Some(emptySet())).test {
            assertEquals(0, awaitItem().size)
            awaitComplete()
        }
    }

    @Test
    fun stateCountsSplitActiveByStateAndOthersByStatus() = runTest {
        h.cards.observeStateCounts().test {
            assertEquals(CardStateCounts(), awaitItem())
            val a = h.addWord("a", "a")
            assertEquals(CardStateCounts(new = 1, locked = 1), awaitItem())
            val b = h.addWord("b", "b")
            assertEquals(CardStateCounts(new = 2, locked = 2), awaitItem())
            h.cards.update(
                listOf(
                    h.card(a, Direction.PL_FR).copy(status = CardStatus.RETIRED, state = FsrsState.REVIEW, stability = 9.0),
                    h.card(a, Direction.FR_PL).copy(status = CardStatus.ACTIVE, state = FsrsState.LEARNING, step = 0),
                    h.card(b, Direction.PL_FR).copy(state = FsrsState.RELEARNING),
                ),
            )
            assertEquals(CardStateCounts(learning = 1, relearning = 1, locked = 1, retired = 1), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun mergeStyleMoveOfACardToAnotherWordKeepsAllLogs() = runTest {
        val keptWord = h.addWord("kot", "le chat")
        val droppedWord = h.addWord("kót", "le chat")
        val losingCard = h.card(keptWord, Direction.FR_PL)
        val winningCard = h.card(droppedWord, Direction.FR_PL)
        h.logs.insert(listOf(h.log(losingCard.id, 1), h.log(winningCard.id, 2)))

        // Order matters: logs first (deleting a card cascades to its logs), then free the
        // (wordId, direction) slot, then move the winner into it.
        h.transactions.inTransaction {
            h.logs.moveLogs(losingCard.id, winningCard.id)
            h.cards.delete(losingCard.id)
            h.cards.update(winningCard.copy(wordId = keptWord))
            h.words.delete(droppedWord)
        }
        assertEquals(winningCard.id, h.card(keptWord, Direction.FR_PL).id)
        assertEquals(listOf(1L, 2L), h.logs.getForCard(winningCard.id).map { it.reviewedAt })
        assertEquals(2, h.cards.getCardsForWord(keptWord).size)
    }

    @Test
    fun logsRoundTripAndAreReadSince() = runTest {
        val w = h.addWord("a", "a")
        val card = h.card(w, Direction.PL_FR).id
        val t0 = h.clock.now
        val first = h.log(card, t0 - 10_000, FsrsState.NEW, Rating.AGAIN)
        val id = h.logs.insert(first)
        h.logs.insert(listOf(h.log(card, t0, rating = Rating.EASY), h.log(card, t0 + 5, rating = Rating.HARD)))
        h.logs.insert(emptyList())

        assertEquals(first.copy(id = id), h.logs.getForCard(card).first())
        assertEquals(listOf(Rating.EASY, Rating.HARD), h.logs.getSince(t0).map { it.rating })
        assertEquals(3, h.logs.getAll().size)

        h.logs.observeSince(t0).test {
            assertEquals(2, awaitItem().size)
            h.logs.delete(id)
            h.logs.insert(h.log(card, t0 + 10))
            val next = expectMostRecentItemAfter(3)
            assertEquals(3, next.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun newIntroducedCountSkipsHandoverCardsAndOlderLogs() = runTest {
        val dayStart = h.clock.now - 3_600_000
        val a = h.addWord("a", "a")
        val b = h.addWord("b", "b")
        val c = h.addWord("c", "c")
        val aPl = h.card(a, Direction.PL_FR)
        val bPl = h.card(b, Direction.PL_FR)
        val cFr = h.card(c, Direction.FR_PL).copy(status = CardStatus.ACTIVE, activatedByHandover = true)
        h.cards.update(cFr)

        h.logs.insert(
            listOf(
                h.log(aPl.id, h.clock.now, FsrsState.NEW),
                // A second NEW-state log of the same card (e.g. after an undo/redo race) must not count twice.
                h.log(aPl.id, h.clock.now + 1, FsrsState.NEW),
                h.log(bPl.id, dayStart - 1, FsrsState.NEW),
                h.log(cFr.id, h.clock.now, FsrsState.NEW),
                h.log(bPl.id, h.clock.now, FsrsState.LEARNING),
            ),
        )
        assertEquals(1, h.logs.countNewIntroducedSince(dayStart))
        assertEquals(2, h.logs.countNewIntroducedSince(dayStart - 1))
    }

    @Test
    fun reviewCountOnlyCountsReviewStateLogs() = runTest {
        val w = h.addWord("a", "a")
        val card = h.card(w, Direction.PL_FR).id
        val since = h.clock.now
        h.logs.insert(
            listOf(
                h.log(card, since, FsrsState.REVIEW),
                h.log(card, since + 1, FsrsState.REVIEW),
                h.log(card, since + 2, FsrsState.RELEARNING),
                h.log(card, since - 1, FsrsState.REVIEW),
            ),
        )
        assertEquals(2, h.logs.countReviewsSince(since))
    }

    @Test
    fun moveLogsRepointsEveryLog() = runTest {
        val a = h.card(h.addWord("a", "a"), Direction.PL_FR).id
        val b = h.card(h.addWord("b", "b"), Direction.PL_FR).id
        h.logs.insert(listOf(h.log(a, 1), h.log(a, 2), h.log(b, 3)))
        h.logs.moveLogs(a, b)
        assertTrue(h.logs.getForCard(a).isEmpty())
        assertEquals(listOf(1L, 2L, 3L), h.logs.getForCard(b).map { it.reviewedAt })
    }

    @Test
    fun deletingACardDeletesItsLogs() = runTest {
        val card = h.card(h.addWord("a", "a"), Direction.PL_FR).id
        h.logs.insert(h.log(card, 1))
        h.cards.delete(card)
        assertTrue(h.logs.getAll().isEmpty())
    }

    @Test
    fun dismissalsAreUnorderedAndForgotten() = runTest {
        h.dismissals.observeDismissed().test {
            assertEquals(emptySet<WordPair>(), awaitItem())
            h.dismissals.dismiss(WordPair.of(5, 2))
            assertEquals(setOf(WordPair.of(2, 5)), awaitItem())
            h.dismissals.dismiss(WordPair.of(2, 5))
            h.dismissals.dismiss(WordPair.of(3, 5))
            assertEquals(setOf(WordPair.of(2, 5), WordPair.of(3, 5)), awaitItem())
            h.dismissals.forgetWord(5)
            assertEquals(emptySet<WordPair>(), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun transactionRollsBackOnFailure() = runTest {
        val w = h.addWord("a", "a")
        val result = runCatching {
            h.transactions.inTransaction {
                h.words.update(h.words.getWord(w)!!.copy(fr = "changed"))
                h.cards.insert(Card.newPair(w, 0))
            }
        }
        assertTrue(result.isFailure)
        assertEquals("a", h.words.getWord(w)!!.fr)
        assertEquals("ok", h.transactions.inTransaction { "ok" })
    }
}

private suspend fun <T> app.cash.turbine.ReceiveTurbine<List<T>>.expectMostRecentItemAfter(size: Int): List<T> {
    var item = awaitItem()
    while (item.size != size) item = awaitItem()
    return item
}
