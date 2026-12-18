package pl.fiszki.core.stats

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Rating
import pl.fiszki.core.model.ReviewLog

class StatsCalculatorTest {
    private val zone = ZoneId.of("Europe/Warsaw")
    private val now = Instant.parse("2026-12-18T10:00:00Z").toEpochMilli()
    private val day = 86_400_000L
    private val calc = StatsCalculator()

    private fun log(at: Long, rating: Rating = Rating.GOOD, state: FsrsState = FsrsState.REVIEW) =
        ReviewLog(cardId = 1, rating = rating, reviewedAt = at, elapsedDays = 1, scheduledDays = 1, stateBefore = state, stabilityAfter = 1.0, difficultyAfter = 5.0, durationMs = 1)

    private fun card(wordId: Long, dir: Direction, status: CardStatus, state: FsrsState = FsrsState.NEW, scheduled: Int = 0) =
        Card(id = wordId * 10 + dir.ordinal, wordId = wordId, direction = dir, status = status, state = state, due = 0, scheduledDays = scheduled)

    @Test
    fun `reviews per day uses 4am study days and has exactly the window`() {
        val logs = listOf(
            log(Instant.parse("2026-12-18T02:30:00Z").toEpochMilli()),
            log(Instant.parse("2026-12-18T03:30:00Z").toEpochMilli()),
            log(Instant.parse("2026-12-18T09:00:00Z").toEpochMilli()),
            log(now - 29 * day),
            log(now - 30 * day),
        )
        val stats = calc.compute(emptyList(), logs, now, zone)
        assertEquals(30, stats.reviewsPerDay.size)
        assertEquals(LocalDate.of(2026, 12, 18), stats.reviewsPerDay.last().date)
        assertEquals(LocalDate.of(2026, 11, 19), stats.reviewsPerDay.first().date)
        assertEquals(2, stats.reviewsPerDay.last().reviews)
        assertEquals(1, stats.reviewsPerDay[28].reviews, "02:30Z is 03:30 Warsaw: still the 17th")
        assertEquals(1, stats.reviewsPerDay.first().reviews)
        assertEquals(2, stats.reviewsToday)
        assertEquals(4, stats.reviewsPerDay.sumOf { it.reviews })
    }

    @Test
    fun `known, mastered, totals and states`() {
        val cards = listOf(
            card(1, Direction.PL_FR, CardStatus.ACTIVE), card(1, Direction.FR_PL, CardStatus.LOCKED),
            card(2, Direction.PL_FR, CardStatus.RETIRED, FsrsState.REVIEW, 9), card(2, Direction.FR_PL, CardStatus.ACTIVE, FsrsState.LEARNING),
            card(3, Direction.PL_FR, CardStatus.RETIRED, FsrsState.REVIEW, 30), card(3, Direction.FR_PL, CardStatus.ACTIVE, FsrsState.REVIEW, 25),
            card(4, Direction.PL_FR, CardStatus.ACTIVE, FsrsState.RELEARNING), card(4, Direction.FR_PL, CardStatus.ACTIVE, FsrsState.REVIEW, 5),
        )
        val stats = calc.compute(cards, emptyList(), now, zone)
        assertEquals(4, stats.totalWords)
        assertEquals(3, stats.knownWords)
        assertEquals(1, stats.masteredWords)
        assertEquals(1, stats.cardsByState.new)
        assertEquals(1, stats.cardsByState.learning)
        assertEquals(2, stats.cardsByState.review)
        assertEquals(1, stats.cardsByState.relearning)
        assertEquals(1, stats.cardsByState.locked)
        assertEquals(2, stats.cardsByState.retired)
        assertNull(stats.retention)
    }

    @Test
    fun `retention counts only review state ratings`() {
        val logs = listOf(
            log(now, Rating.GOOD), log(now, Rating.AGAIN), log(now, Rating.HARD), log(now, Rating.EASY),
            log(now, Rating.AGAIN, FsrsState.LEARNING), log(now, Rating.AGAIN, FsrsState.NEW),
        )
        assertEquals(0.75, calc.compute(emptyList(), logs, now, zone).retention)
    }

    @Test
    fun `streak ends today or yesterday`() {
        val days = listOf(0, 1, 2, 4).map { log(now - it * day) }
        assertEquals(3, calc.streak(days, now, zone))
        assertEquals(2, calc.streak(days.drop(1), now, zone), "not studied yet today: count up to yesterday")
        assertEquals(0, calc.streak(listOf(log(now - 2 * day)), now, zone))
        assertEquals(0, calc.streak(emptyList(), now, zone))
        val lateNight = Instant.parse("2026-12-18T02:00:00Z").toEpochMilli()
        assertEquals(1, calc.streak(listOf(log(lateNight)), now, zone), "03:00 Warsaw counts for yesterday's study day")
    }
}
