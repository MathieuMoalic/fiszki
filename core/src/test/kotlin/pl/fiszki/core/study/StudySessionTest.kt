package pl.fiszki.core.study

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Rating
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.testing.FixedClock
import pl.fiszki.core.testing.InMemoryStore
import pl.fiszki.core.words.SaveWordResult
import pl.fiszki.core.words.WordService

class StudySessionTest {
    private val clock = FixedClock()
    private val store = InMemoryStore()
    private val wordService = WordService(store.words, store.cards, store.transactions, clock)

    private fun session(selection: DeckSelection = DeckSelection.All) =
        StudySession(selection, store.cards, store.logs, store.settings, store.transactions, clock)

    private suspend fun addWord(pl: String, fr: String, decks: Set<Long> = emptySet(), kind: WordKind = WordKind.NOUN, perf: String? = null): Long {
        val r = wordService.add(Word(pl = pl, fr = fr, kind = kind, plPerfective = perf), decks)
        return assertIs<SaveWordResult.Saved>(r).wordId
    }

    private suspend fun card(wordId: Long, direction: Direction): Card = store.cards.getCard(wordId, direction)!!

    private suspend fun StudySession.show(): NextCard.Show = assertIs<NextCard.Show>(next())

    private suspend fun StudySession.rateShown(rating: Rating): RateOutcome = rate(show().item.card.id, rating, 1_500)

    @Test
    fun `showFirst brings back the card a restored screen was showing until it is rated`() = runTest {
        val dom = addWord("dom", "la maison")
        val kot = addWord("kot", "le chat")
        val restored = session()
        val first = restored.show().item.card
        val other = card(if (first.wordId == kot) dom else kot, Direction.PL_FR)
        restored.showFirst(other.id)
        assertEquals(other.id, restored.show().item.card.id)
        assertEquals(other.id, restored.show().item.card.id)
        restored.rate(other.id, Rating.GOOD, 1_000)
        assertEquals(first.id, restored.show().item.card.id)
    }

    @Test
    fun `showFirst ignores a card that is no longer in the queue`() = runTest {
        val dom = addWord("dom", "la maison")
        val s = session()
        s.showFirst(card(dom, Direction.FR_PL).id)
        assertEquals(card(dom, Direction.PL_FR).id, s.show().item.card.id)
    }

    @Test
    fun `first easy hands over to FR_PL which then shows`() = runTest {
        val id = addWord("dom", "la maison")
        val s = session()
        val first = s.show()
        assertEquals(Direction.PL_FR, first.item.card.direction)
        assertEquals(4, first.previews.size)
        val out = s.rateShown(Rating.EASY)
        assertEquals(HandoverEvent.HANDED_OVER, out.event)
        assertEquals(CardStatus.RETIRED, card(id, Direction.PL_FR).status)
        val fr = card(id, Direction.FR_PL)
        assertEquals(CardStatus.ACTIVE, fr.status)
        assertTrue(fr.activatedByHandover)
        val next = s.show()
        assertEquals(fr.id, next.item.card.id)
        assertEquals(FsrsState.NEW, out.log.stateBefore)
        assertEquals(1, store.logs.getAll().size)
    }

    @Test
    fun `the handover-born card waits until another card has been shown`() = runTest {
        val dom = addWord("dom", "la maison")
        val kot = addWord("kot", "le chat")
        val s = session()
        val first = s.show().item.card
        val firstWord = first.wordId
        val otherWord = if (firstWord == dom) kot else dom
        assertEquals(HandoverEvent.HANDED_OVER, s.rate(first.id, Rating.EASY, 1_000).event)
        assertEquals(card(otherWord, Direction.PL_FR).id, s.show().item.card.id, "another word first")
        s.rateShown(Rating.GOOD)
        assertEquals(card(firstWord, Direction.FR_PL).id, s.show().item.card.id)
    }

    @Test
    fun `full handover cycle back and forth`() = runTest {
        val id = addWord("kot", "le chat")
        val s = session()
        s.rateShown(Rating.GOOD)
        clock.now = card(id, Direction.PL_FR).due
        assertNull(s.rateShown(Rating.GOOD).event, "1-3 day interval does not hand over")
        val pl = card(id, Direction.PL_FR)
        assertEquals(FsrsState.REVIEW, pl.state)
        clock.now = pl.due
        assertEquals(HandoverEvent.HANDED_OVER, s.rateShown(Rating.GOOD).event, "second review interval is >= 7 days")
        val plRetired = card(id, Direction.PL_FR)

        assertEquals(Direction.FR_PL, s.show().item.card.direction)
        s.rateShown(Rating.EASY)
        val fr = card(id, Direction.FR_PL)
        assertEquals(FsrsState.REVIEW, fr.state)
        clock.now = fr.due
        val lapse = s.rateShown(Rating.AGAIN)
        assertEquals(HandoverEvent.PL_FR_REACTIVATED, lapse.event)
        val plBack = card(id, Direction.PL_FR)
        assertEquals(CardStatus.ACTIVE, plBack.status)
        assertEquals(clock.now, plBack.due)
        assertEquals(plRetired.copy(status = CardStatus.ACTIVE, due = clock.now), plBack, "memory kept")
        assertEquals(CardStatus.ACTIVE, card(id, Direction.FR_PL).status)
        assertEquals(FsrsState.RELEARNING, card(id, Direction.FR_PL).state)

        val queue = s.show().remaining
        assertEquals(Direction.PL_FR, queue.items.first().card.direction, "reactivated PL_FR is due now, FR_PL relearns in 10 min")
        val again = s.rateShown(Rating.GOOD)
        assertEquals(HandoverEvent.PL_FR_RETIRED, again.event)
        assertEquals(CardStatus.RETIRED, card(id, Direction.PL_FR).status)
        assertEquals(CardStatus.ACTIVE, card(id, Direction.FR_PL).status)
        assertEquals(1, card(id, Direction.FR_PL).lapses)
    }

    @Test
    fun `reactivated PL_FR rated short stays active next to FR_PL`() = runTest {
        val id = addWord("pies", "le chien")
        val s = session()
        s.rateShown(Rating.EASY)
        s.rateShown(Rating.EASY)
        clock.now = card(id, Direction.FR_PL).due
        s.rateShown(Rating.AGAIN)
        val plFr = s.show()
        assertEquals(Direction.PL_FR, plFr.item.card.direction)
        s.rate(plFr.item.card.id, Rating.AGAIN, 100)
        assertEquals(CardStatus.ACTIVE, card(id, Direction.PL_FR).status)
        assertEquals(CardStatus.ACTIVE, card(id, Direction.FR_PL).status)
    }

    @Test
    fun `undo after a handover restores both cards and deletes the log`() = runTest {
        val id = addWord("dom", "la maison")
        val s = session()
        val plBefore = card(id, Direction.PL_FR)
        val frBefore = card(id, Direction.FR_PL)
        assertFalse(s.canUndo)
        s.rateShown(Rating.EASY)
        assertTrue(s.canUndo)
        val back = assertNotNull(s.undo())
        assertEquals(plBefore, back.card)
        assertEquals(plBefore, card(id, Direction.PL_FR))
        assertEquals(frBefore, card(id, Direction.FR_PL))
        assertTrue(store.logs.getAll().isEmpty())
        assertFalse(s.canUndo)
        assertNull(s.undo())
        assertEquals(plBefore.id, s.show().item.card.id)
    }

    @Test
    fun `undo after a reactivation retires PL_FR again`() = runTest {
        val id = addWord("dom", "la maison")
        val s = session()
        s.rateShown(Rating.EASY)
        s.rateShown(Rating.EASY)
        clock.now = card(id, Direction.FR_PL).due
        val plRetired = card(id, Direction.PL_FR)
        val frReview = card(id, Direction.FR_PL)
        s.rateShown(Rating.AGAIN)
        s.undo()
        assertEquals(plRetired, card(id, Direction.PL_FR))
        assertEquals(frReview, card(id, Direction.FR_PL))
    }

    @Test
    fun `several undos walk back in order and the undone card is shown first`() = runTest {
        val a = addWord("jeden", "un")
        val b = addWord("dwa", "deux")
        val s = session()
        val first = s.show().item.card.id
        s.rateShown(Rating.GOOD)
        val second = s.show().item.card.id
        s.rateShown(Rating.AGAIN)
        assertEquals(second, s.undo()!!.card.id)
        assertEquals(second, s.show().item.card.id)
        assertEquals(first, s.undo()!!.card.id)
        assertEquals(first, s.show().item.card.id)
        assertEquals(setOf(card(a, Direction.PL_FR).id, card(b, Direction.PL_FR).id), setOf(first, second))
        assertTrue(store.logs.getAll().isEmpty())
    }

    @Test
    fun `undo survives into a new session while its rating is the latest of the card`() = runTest {
        addWord("dom", "la maison")
        addWord("kot", "le chat")
        val old = session()
        val rated = old.rateShown(Rating.AGAIN)
        val token = assertNotNull(old.lastUndo).encode()

        val restored = session()
        assertTrue(restored.restoreUndo(assertNotNull(UndoEntry.decode(token))))
        assertTrue(restored.canUndo)
        val back = assertNotNull(restored.undo())
        assertEquals(rated.card.id, back.card.id)
        assertEquals(FsrsState.NEW, card(back.card.wordId, Direction.PL_FR).state)
        assertTrue(store.logs.getAll().isEmpty())
        assertFalse(session().restoreUndo(UndoEntry.decode(token)!!), "its log is gone")
        assertNull(UndoEntry.decode("not json"))

        val s = session()
        val first = s.rateShown(Rating.AGAIN)
        val entry = s.lastUndo!!
        clock.advanceMinutes(2)
        s.next()
        s.rate(first.card.id, Rating.GOOD, 1_000)
        assertFalse(session().restoreUndo(entry), "a later rating of that card wins")
    }

    @Test
    fun `a kept undo is refused once something else changed its card`() = runTest {
        val id = addWord("dom", "la maison")
        val old = session()
        old.rateShown(Rating.AGAIN)
        val token = assertNotNull(old.lastUndo).encode()
        // What a backup merge does: the file's FSRS state lands on the device card, logs stay older.
        val merged = card(id, Direction.PL_FR).copy(state = FsrsState.REVIEW, stability = 8.3, difficulty = 4.0, reps = 3, scheduledDays = 8)
        store.cards.update(merged)

        assertFalse(session().restoreUndo(assertNotNull(UndoEntry.decode(token))))
        assertNull(old.undo(), "the session's own undo must not overwrite it either")
        assertEquals(merged, card(id, Direction.PL_FR))
        assertEquals(1, store.logs.getAll().size)
    }

    @Test
    fun `a kept undo is refused once something changed the sibling the handover touched`() = runTest {
        val id = addWord("dom", "la maison")
        val old = session()
        assertEquals(HandoverEvent.HANDED_OVER, old.rateShown(Rating.EASY).event)
        val entry = assertNotNull(old.lastUndo)
        assertNotNull(entry.siblingAfter)
        store.cards.update(card(id, Direction.FR_PL).copy(state = FsrsState.REVIEW, stability = 20.0, difficulty = 3.0))

        assertFalse(session().restoreUndo(entry))
    }

    @Test
    fun `an entry from an older version without the after state is refused`() = runTest {
        addWord("dom", "la maison")
        val old = session()
        old.rateShown(Rating.AGAIN)
        val entry = assertNotNull(old.lastUndo).copy(cardAfter = null)
        assertFalse(session().restoreUndo(assertNotNull(UndoEntry.decode(entry.encode()))))
    }

    @Test
    fun `a new session resumes after process death without losing ratings`() = runTest {
        repeat(3) { addWord("słowo$it", "mot $it") }
        val s1 = session()
        s1.rateShown(Rating.GOOD)
        s1.rateShown(Rating.GOOD)
        val s2 = session()
        val shown = s2.show()
        assertEquals(2, shown.today.totalReviews)
        assertEquals(2, shown.today.newIntroduced)
        assertFalse(s2.canUndo, "undo history is in memory only")
        assertEquals(1, shown.remaining.newCount)
    }

    @Test
    fun `daily new limit is global and handover cards don't count`() = runTest {
        store.settings.updateStudySettings { it.copy(newPerDay = 2) }
        val ids = (1..4).map { addWord("w$it", "m$it") }
        val s = session()
        s.rateShown(Rating.EASY)
        val handed = card(ids[0], Direction.FR_PL)
        assertTrue(handed.activatedByHandover)
        s.rateShown(Rating.EASY)
        s.rateShown(Rating.EASY)
        assertEquals(3, store.logs.getAll().count { it.stateBefore == FsrsState.NEW })
        assertEquals(2, store.logs.countNewIntroducedSince(0), "the FR_PL card's first rating is not a new introduction")
        val remaining = s.show().remaining.items.map { it.card }
        assertTrue(remaining.all { it.activatedByHandover }, "only handover FR_PL cards left: $remaining")
        while (s.next() is NextCard.Show) s.rateShown(Rating.EASY)
        val done = assertIs<NextCard.Finished>(s.next())
        assertEquals(2, done.today.newIntroduced)
        assertEquals(CardStatus.ACTIVE, card(ids[2], Direction.PL_FR).status)
        assertEquals(FsrsState.NEW, card(ids[2], Direction.PL_FR).state)
    }

    @Test
    fun `study day starts at 4am local time`() = runTest {
        store.settings.updateStudySettings { it.copy(newPerDay = 1) }
        addWord("a", "a")
        addWord("b", "b")
        clock.now = Instant.parse("2026-12-19T02:30:00Z").toEpochMilli()
        val s = session()
        s.rateShown(Rating.EASY)
        s.rateShown(Rating.EASY)
        assertIs<NextCard.Finished>(s.next())
        clock.now = Instant.parse("2026-12-19T02:59:00Z").toEpochMilli()
        assertIs<NextCard.Finished>(s.next(), "03:59 Warsaw is still yesterday's study day")
        clock.now = Instant.parse("2026-12-19T03:00:00Z").toEpochMilli()
        val fresh = s.show()
        assertEquals(0, fresh.today.newIntroduced)
        assertEquals(FsrsState.NEW, fresh.item.card.state)
    }

    private suspend fun oneDayReviewCard(pl: String, lastReview: Long, stability: Double = 1.377, difficulty: Double = 6.0): Card {
        val id = addWord(pl, pl)
        val c = card(id, Direction.PL_FR).copy(
            state = FsrsState.REVIEW, stability = stability, difficulty = difficulty, lastReview = lastReview,
            due = lastReview + 86_400_000L, scheduledDays = 1, reps = 2,
        )
        store.cards.update(c)
        return c
    }

    @Test
    fun `a 1 day card reviewed in the evening is not offered the next morning`() = runTest {
        val evening = Instant.parse("2026-12-18T19:15:00Z").toEpochMilli()
        val c = oneDayReviewCard("dom", evening)
        clock.now = Instant.parse("2026-12-19T07:00:00Z").toEpochMilli()
        val morning = assertIs<NextCard.Finished>(session().next())
        assertEquals(c.due, morning.nextDue, "announced for later today")
        clock.now = c.due
        val out = session().rateShown(Rating.GOOD)
        assertEquals(1, out.log.elapsedDays)
        assertTrue(out.card.stability!! > 3.0, "a full review, not a same-day update: ${out.card.stability}")
        assertTrue(out.card.scheduledDays > 1)
    }

    @Test
    fun `a hard rating at 03_50 does not come back when the study day starts at 04_00`() = runTest {
        val start = Instant.parse("2026-12-18T02:50:00Z").toEpochMilli()
        oneDayReviewCard("kot", start, stability = 0.3, difficulty = 9.0)
        clock.now = start + 86_400_000L
        val s = session()
        val hard = s.rateShown(Rating.HARD)
        assertEquals(1, hard.card.scheduledDays)
        clock.now = Instant.parse("2026-12-19T03:00:00Z").toEpochMilli()
        assertIs<NextCard.Finished>(s.next(), "04:00 Warsaw: not due before 03:50 tomorrow")
        clock.now = hard.card.due
        assertEquals(1, s.rateShown(Rating.GOOD).log.elapsedDays)
    }

    @Test
    fun `overlapping decks give each card once and selection filters`() = runTest {
        val travel = store.decks.insert(Deck(name = "Voyage"))
        val food = store.decks.insert(Deck(name = "Cuisine"))
        val other = store.decks.insert(Deck(name = "Autre"))
        addWord("kawa", "le café", setOf(travel, food))
        addWord("chleb", "le pain", setOf(food))
        addWord("pociąg", "le train", setOf(travel))
        addWord("luźny", "libre")
        addWord("praca", "le travail", setOf(other))
        val both = session(DeckSelection.Some(setOf(travel, food))).overview()
        assertEquals(setOf("kawa", "chleb", "pociąg"), both.queue.items.map { it.word.pl }.toSet())
        assertEquals(3, both.queue.size)
        val unassigned = session(DeckSelection.Some(setOf(food), includeUnassigned = true)).overview()
        assertEquals(listOf("kawa", "chleb", "luźny").sorted(), unassigned.queue.items.map { it.word.pl }.sorted())
        assertEquals(5, session().overview().queue.size)
        assertTrue(session(DeckSelection.Some(emptySet())).overview().queue.isEmpty)
    }

    @Test
    fun `finished reports when a learning card comes back today`() = runTest {
        addWord("dom", "la maison")
        val s = session()
        s.rateShown(Rating.GOOD)
        val done = assertIs<NextCard.Finished>(s.next(), "the 10 minute step is not shown a minute later")
        assertEquals(clock.now + 10 * 60_000L, done.nextDue)
    }

    @Test
    fun `a card on its 1 minute step comes back at once when nothing else is left`() = runTest {
        addWord("dom", "la maison")
        val s = session()
        s.rateShown(Rating.AGAIN)
        assertEquals("dom", s.show().item.word.pl)
        val noAhead = StudySession(DeckSelection.All, store.cards, store.logs, store.settings, store.transactions, clock, DailyQueueBuilder(learnAheadMillis = 0))
        assertEquals(clock.now + 60_000L, assertIs<NextCard.Finished>(noAhead.next()).nextDue)
    }

    @Test
    fun `log records the review`() = runTest {
        addWord("dom", "la maison")
        val s = session()
        val shown = s.show()
        val out = s.rate(shown.item.card.id, Rating.HARD, durationMs = -5)
        val log = store.logs.getAll().single()
        assertEquals(out.log, log)
        assertEquals(Rating.HARD, log.rating)
        assertEquals(clock.now, log.reviewedAt)
        assertEquals(0L, log.durationMs)
        assertEquals(shown.previews.getValue(Rating.HARD).card.stability, log.stabilityAfter)
        assertEquals(shown.previews.getValue(Rating.HARD).card, out.card)
    }

    @Test
    fun `desired retention setting changes intervals`() = runTest {
        val id = addWord("dom", "la maison")
        store.settings.updateStudySettings { it.copy(desiredRetention = 0.97, handoverDays = 60) }
        session().rateShown(Rating.EASY)
        val strict = card(id, Direction.PL_FR).scheduledDays
        assertTrue(strict < 8, "0.97 retention gives less than the default 8 days, got $strict")
    }

    @Test
    fun `a double tap rates once`() = runTest {
        val id = addWord("dom", "la maison")
        val s = session()
        val cardId = s.show().item.card.id
        val first = s.rate(cardId, Rating.EASY, 100)
        val second = s.rate(cardId, Rating.EASY, 100)
        assertEquals(first, second)
        assertEquals(1, store.logs.getAll().size)
        assertEquals(CardStatus.RETIRED, card(id, Direction.PL_FR).status)
    }

    @Test
    fun `rating a card that is not active fails`() = runTest {
        val id = addWord("dom", "la maison")
        val s = session()
        assertFailsWith<IllegalStateException> { s.rate(card(id, Direction.FR_PL).id, Rating.GOOD, 0) }
        assertFailsWith<IllegalStateException> { s.rate(999, Rating.GOOD, 0) }
        assertTrue(store.logs.getAll().isEmpty())
    }

    @Test
    fun `undo is skipped gracefully when the word was deleted`() = runTest {
        val id = addWord("dom", "la maison")
        val s = session()
        s.rateShown(Rating.GOOD)
        wordService.delete(id)
        assertNull(s.undo())
    }

    @Test
    fun `overview counts and streak`() = runTest {
        addWord("dom", "la maison")
        addWord("kot", "le chat")
        val s = session()
        assertEquals(0, s.overview().streakDays)
        s.rateShown(Rating.GOOD)
        val o = s.overview()
        assertEquals(1, o.streakDays)
        assertEquals(1, o.today.totalReviews)
        assertEquals(1, o.queue.size, "the rated card waits for its 10 minute step")
        assertEquals(clock.now + 10 * 60_000L, o.queue.nextDue)
    }
}
