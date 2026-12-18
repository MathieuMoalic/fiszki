package pl.fiszki.core.study

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import pl.fiszki.core.fsrs.FsrsReview
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Rating

class HandoverPolicyTest {
    private val now = 1_000_000_000L
    private val day = 86_400_000L
    private val policy = HandoverPolicy()

    private val plFr = Card(id = 1, wordId = 9, direction = Direction.PL_FR, status = CardStatus.ACTIVE, state = FsrsState.REVIEW, stability = 10.0, difficulty = 5.0, due = now + 10 * day, lastReview = now, reps = 4)
    private val frPlLocked = Card(id = 2, wordId = 9, direction = Direction.FR_PL, status = CardStatus.LOCKED, due = 0)

    private fun review(card: Card, interval: Long, rating: Rating = Rating.GOOD, stateBefore: FsrsState = FsrsState.REVIEW) =
        FsrsReview(card.copy(due = now + interval), rating, now, stateBefore, 3, (interval / day).toInt(), interval)

    @Test
    fun `short interval keeps PL_FR active`() {
        val out = policy.apply(review(plFr, 6 * day), frPlLocked, handoverDays = 7, nowMillis = now)
        assertEquals(CardStatus.ACTIVE, out.reviewed.status)
        assertNull(out.sibling)
        assertNull(out.event)
    }

    @Test
    fun `interval at the threshold hands over and unlocks FR_PL as new due now`() {
        val out = policy.apply(review(plFr, 7 * day), frPlLocked.copy(state = FsrsState.REVIEW, stability = 3.0), handoverDays = 7, nowMillis = now)
        assertEquals(HandoverEvent.HANDED_OVER, out.event)
        assertEquals(CardStatus.RETIRED, out.reviewed.status)
        assertEquals(10.0, out.reviewed.stability, "PL_FR keeps its memory")
        val fr = out.sibling!!
        assertEquals(CardStatus.ACTIVE, fr.status)
        assertEquals(FsrsState.NEW, fr.state)
        assertNull(fr.stability)
        assertEquals(now, fr.due)
        assertTrue(fr.activatedByHandover)
    }

    @Test
    fun `handover days setting is honoured`() {
        assertNull(policy.apply(review(plFr, 7 * day), frPlLocked, handoverDays = 8, nowMillis = now).event)
        assertEquals(HandoverEvent.HANDED_OVER, policy.apply(review(plFr, 1 * day), frPlLocked, handoverDays = 1, nowMillis = now).event)
    }

    @Test
    fun `PL_FR retires again when FR_PL is already active`() {
        val frActive = frPlLocked.copy(status = CardStatus.ACTIVE, state = FsrsState.RELEARNING, stability = 1.0, difficulty = 7.0)
        val out = policy.apply(review(plFr, 20 * day), frActive, handoverDays = 7, nowMillis = now)
        assertEquals(HandoverEvent.PL_FR_RETIRED, out.event)
        assertEquals(CardStatus.RETIRED, out.reviewed.status)
        assertNull(out.sibling, "FR_PL is left alone")
    }

    @Test
    fun `FR_PL lapse from review reactivates PL_FR with its memory`() {
        val frReview = frPlLocked.copy(status = CardStatus.ACTIVE, state = FsrsState.RELEARNING, stability = 2.0, difficulty = 6.0)
        val retired = plFr.copy(status = CardStatus.RETIRED, due = now + 50 * day)
        val out = policy.apply(review(frReview, 600_000, Rating.AGAIN, FsrsState.REVIEW), retired, handoverDays = 7, nowMillis = now)
        assertEquals(HandoverEvent.PL_FR_REACTIVATED, out.event)
        val pl = out.sibling!!
        assertEquals(CardStatus.ACTIVE, pl.status)
        assertEquals(now, pl.due)
        assertEquals(FsrsState.REVIEW, pl.state)
        assertEquals(10.0, pl.stability)
        assertEquals(4, pl.reps)
        assertEquals(CardStatus.ACTIVE, out.reviewed.status, "FR_PL keeps relearning")
    }

    @Test
    fun `FR_PL failures outside review state do not reactivate`() {
        val retired = plFr.copy(status = CardStatus.RETIRED)
        val fr = frPlLocked.copy(status = CardStatus.ACTIVE)
        for (state in listOf(FsrsState.NEW, FsrsState.LEARNING, FsrsState.RELEARNING)) {
            assertNull(policy.apply(review(fr, 60_000, Rating.AGAIN, state), retired, 7, now).event, "from $state")
        }
        for (rating in listOf(Rating.HARD, Rating.GOOD, Rating.EASY)) {
            assertNull(policy.apply(review(fr, day, rating, FsrsState.REVIEW), retired, 7, now).event, "rated $rating")
        }
    }

    @Test
    fun `FR_PL lapse with PL_FR already active changes nothing`() {
        val fr = frPlLocked.copy(status = CardStatus.ACTIVE)
        val out = policy.apply(review(fr, 600_000, Rating.AGAIN, FsrsState.REVIEW), plFr, 7, now)
        assertNull(out.event)
        assertNull(out.sibling)
    }

    @Test
    fun `missing sibling never retires the only card`() {
        val out = policy.apply(review(plFr, 30 * day), null, 7, now)
        assertEquals(CardStatus.ACTIVE, out.reviewed.status)
        assertNull(out.event)
    }
}
