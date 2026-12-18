package pl.fiszki.core.fsrs

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Rating

class FsrsSchedulerTest {
    private val t0 = 1_767_603_600_000L
    private val minute = 60_000L
    private val day = FsrsScheduler.DAY_MILLIS
    private val scheduler = FsrsScheduler()
    private val newCard = Card(id = 1, wordId = 1, direction = Direction.PL_FR, status = CardStatus.ACTIVE, due = t0)

    @Test
    fun `new card goes through the learning steps`() {
        val again = scheduler.review(newCard, Rating.AGAIN, t0)
        assertEquals(FsrsState.LEARNING, again.card.state)
        assertEquals(0, again.card.step)
        assertEquals(minute, again.intervalMillis)

        val hard = scheduler.review(newCard, Rating.HARD, t0)
        assertEquals(330_000L, hard.intervalMillis, "hard at step 0 is the mean of 1m and 10m")
        assertEquals(0, hard.card.step)

        val good = scheduler.review(newCard, Rating.GOOD, t0)
        assertEquals(1, good.card.step)
        assertEquals(10 * minute, good.intervalMillis)

        val easy = scheduler.review(newCard, Rating.EASY, t0)
        assertEquals(FsrsState.REVIEW, easy.card.state)
        assertNull(easy.card.step)
        assertEquals(8, easy.scheduledDays)
        assertEquals(8 * day, easy.intervalMillis)
    }

    @Test
    fun `review result carries log fields`() {
        val first = scheduler.review(newCard, Rating.GOOD, t0)
        assertEquals(FsrsState.NEW, first.stateBefore)
        assertEquals(0, first.elapsedDays)
        assertEquals(0, first.scheduledDays)
        assertEquals(1, first.card.reps)
        assertEquals(t0, first.card.lastReview)

        val second = scheduler.review(first.card, Rating.GOOD, first.card.due)
        assertEquals(FsrsState.LEARNING, second.stateBefore)
        assertEquals(FsrsState.REVIEW, second.card.state)
        assertTrue(second.scheduledDays >= 1)
        assertEquals(second.scheduledDays, second.card.scheduledDays)

        val later = second.card.due + 3 * day
        val lapse = scheduler.review(second.card, Rating.AGAIN, later)
        assertEquals(FsrsState.RELEARNING, lapse.card.state)
        assertEquals(1, lapse.card.lapses)
        assertEquals(0, lapse.card.scheduledDays)
        assertEquals(10 * minute, lapse.intervalMillis)
        assertEquals(second.scheduledDays + 3, lapse.elapsedDays)
    }

    @Test
    fun `review keeps non FSRS fields`() {
        val card = newCard.copy(status = CardStatus.ACTIVE, activatedByHandover = true, direction = Direction.FR_PL)
        val out = scheduler.review(card, Rating.GOOD, t0).card
        assertEquals(CardStatus.ACTIVE, out.status)
        assertEquals(Direction.FR_PL, out.direction)
        assertTrue(out.activatedByHandover)
        assertEquals(card.id, out.id)
    }

    @Test
    fun `preview gives one result per rating with growing intervals for a review card`() {
        var card = scheduler.review(newCard, Rating.GOOD, t0).card
        card = scheduler.review(card, Rating.GOOD, card.due).card
        val previews = scheduler.preview(card, card.due)
        assertEquals(Rating.entries.toSet(), previews.keys)
        val intervals = Rating.entries.map { previews.getValue(it).intervalMillis }
        assertEquals(intervals.sorted(), intervals)
        assertEquals(card, card.copy(), "preview must not mutate")
    }

    @Test
    fun `retrievability is null before the first review and decays with whole days`() {
        assertNull(scheduler.retrievability(newCard, t0))
        val reviewed = scheduler.review(newCard, Rating.EASY, t0).card
        assertEquals(1.0, scheduler.retrievability(reviewed, t0 + 23 * 60 * minute))
        val r1 = assertNotNull(scheduler.retrievability(reviewed, t0 + day))
        val r10 = assertNotNull(scheduler.retrievability(reviewed, t0 + 10 * day))
        assertTrue(r1 < 1.0 && r10 < r1)
        val atInterval = assertNotNull(scheduler.retrievability(reviewed, reviewed.due))
        assertTrue(atInterval in 0.89..0.91, "retention at the scheduled day is ~desired retention, got $atInterval")
    }

    @Test
    fun `higher desired retention gives shorter intervals`() {
        val low = FsrsScheduler(FsrsParameters(desiredRetention = 0.8)).review(newCard, Rating.EASY, t0)
        val high = FsrsScheduler(FsrsParameters(desiredRetention = 0.97)).review(newCard, Rating.EASY, t0)
        assertTrue(high.scheduledDays < low.scheduledDays)
    }

    @Test
    fun `interval never exceeds the maximum`() {
        val capped = FsrsScheduler(FsrsParameters(maximumIntervalDays = 30))
        var card = capped.review(newCard, Rating.EASY, t0).card
        repeat(10) { card = capped.review(card, Rating.EASY, card.due).card }
        assertEquals(30, card.scheduledDays)
    }

    @Test
    fun `fuzz is off by default and stays within range when on`() {
        var card = scheduler.review(newCard, Rating.EASY, t0).card
        card = scheduler.review(card, Rating.GOOD, card.due).card
        val plain = scheduler.review(card, Rating.GOOD, card.due).scheduledDays
        assertEquals(plain, FsrsScheduler().review(card, Rating.GOOD, card.due).scheduledDays)
        val fuzzy = FsrsScheduler(FsrsParameters(enableFuzzing = true), Random(42))
        val seen = (1..200).map { fuzzy.review(card, Rating.GOOD, card.due).scheduledDays }.toSet()
        assertTrue(seen.size > 1, "fuzz should vary the interval")
        val spread = (plain * 0.2).toInt() + 2
        assertTrue(seen.all { it in (plain - spread)..(plain + spread) }, "fuzzed $seen around $plain")
    }

    @Test
    fun `a relearning card graduates back to review`() {
        var card = scheduler.review(newCard, Rating.EASY, t0).card
        card = scheduler.review(card, Rating.AGAIN, card.due).card
        assertEquals(FsrsState.RELEARNING, card.state)
        val hard = scheduler.review(card, Rating.HARD, card.due)
        assertEquals(15 * minute, hard.intervalMillis, "hard with a single relearning step is 1.5x the step")
        val good = scheduler.review(card, Rating.GOOD, card.due)
        assertEquals(FsrsState.REVIEW, good.card.state)
        assertTrue(good.scheduledDays >= 1)
    }

    @Test
    fun `out of range step after a settings change graduates instead of crashing`() {
        val card = newCard.copy(state = FsrsState.LEARNING, step = 5, stability = 2.0, difficulty = 5.0, lastReview = t0)
        val out = scheduler.review(card, Rating.HARD, t0 + 10 * minute)
        assertEquals(FsrsState.REVIEW, out.card.state)
        val again = scheduler.review(card, Rating.AGAIN, t0 + 10 * minute)
        assertEquals(0, again.card.step)
    }
}
