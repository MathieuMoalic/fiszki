package pl.fiszki.core.study

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.CardWithWord
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.StudySettings
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind

class DailyQueueBuilderTest {
    private val now = 10_000_000_000L
    private val minute = 60_000L
    private val dayEnd = now + 6 * 60 * minute
    private val builder = DailyQueueBuilder()
    private val word = Word(id = 1, pl = "dom", fr = "maison", kind = WordKind.NOUN)

    private fun card(id: Long, state: FsrsState, due: Long, status: CardStatus = CardStatus.ACTIVE, handover: Boolean = false) =
        CardWithWord(
            Card(id = id, wordId = id, direction = if (handover) Direction.FR_PL else Direction.PL_FR, status = status, state = state, due = due, activatedByHandover = handover),
            word.copy(id = id),
        )

    private fun build(cards: List<CardWithWord>, settings: StudySettings = StudySettings(), today: TodayCounts = TodayCounts()) =
        builder.build(cards, now, dayEnd, settings, today)

    @Test
    fun `order is learning due, reviews, handover new, new, learn ahead`() {
        val q = build(
            listOf(
                card(1, FsrsState.NEW, now - 5),
                card(2, FsrsState.REVIEW, now + 60 * minute),
                card(3, FsrsState.LEARNING, now - minute),
                card(4, FsrsState.RELEARNING, now - 2 * minute),
                card(5, FsrsState.REVIEW, now - 3 * 86_400_000L),
                card(6, FsrsState.NEW, now, handover = true),
                card(7, FsrsState.LEARNING, now + 5 * minute),
                card(8, FsrsState.LEARNING, now + 30 * minute),
                card(9, FsrsState.REVIEW, dayEnd),
                card(10, FsrsState.NEW, now - 5),
            ),
        )
        assertEquals(listOf(4L, 3L, 5L, 2L, 6L, 1L, 10L, 7L), q.items.map { it.card.id })
        assertEquals(3, q.learningCount)
        assertEquals(2, q.reviewCount)
        assertEquals(3, q.newCount)
        assertEquals(now + 30 * minute, q.nextLearningDue)
    }

    @Test
    fun `each card once even when repeated by overlapping decks`() {
        val c = card(1, FsrsState.REVIEW, now)
        val q = build(listOf(c, c, card(2, FsrsState.NEW, now), c, card(2, FsrsState.NEW, now)))
        assertEquals(listOf(1L, 2L), q.items.map { it.card.id })
    }

    @Test
    fun `only active cards`() {
        val q = build(listOf(card(1, FsrsState.NEW, now, CardStatus.LOCKED), card(2, FsrsState.REVIEW, now, CardStatus.RETIRED)))
        assertTrue(q.isEmpty)
    }

    @Test
    fun `new limit counts what was introduced today and ignores handover cards`() {
        val news = (1L..10L).map { card(it, FsrsState.NEW, now) }
        val handovers = (11L..14L).map { card(it, FsrsState.NEW, now, handover = true) }
        val q = build(news + handovers, StudySettings(newPerDay = 5), TodayCounts(newIntroduced = 3))
        assertEquals(listOf(11L, 12L, 13L, 14L, 1L, 2L), q.items.map { it.card.id })
        assertEquals(6, q.newCount)
        val exhausted = build(news + handovers, StudySettings(newPerDay = 5), TodayCounts(newIntroduced = 9))
        assertEquals(4, exhausted.newCount, "handover cards still come when the new limit is used up")
        assertEquals(0, build(news, StudySettings(newPerDay = 0)).newCount)
    }

    @Test
    fun `review cap minus reviews done today`() {
        val reviews = (1L..30L).map { card(it, FsrsState.REVIEW, now - it) }
        val q = build(reviews, StudySettings(reviewCap = 20), TodayCounts(reviewsDone = 15))
        assertEquals(5, q.reviewCount)
        assertEquals(listOf(30L, 29L, 28L, 27L, 26L), q.items.map { it.card.id }, "most overdue first")
        assertEquals(0, build(reviews, StudySettings(reviewCap = 20), TodayCounts(reviewsDone = 25)).reviewCount)
    }

    @Test
    fun `reviews due later today are included, tomorrow's are not`() {
        val q = build(listOf(card(1, FsrsState.REVIEW, dayEnd - 1), card(2, FsrsState.REVIEW, dayEnd)))
        assertEquals(listOf(1L), q.items.map { it.card.id })
    }

    @Test
    fun `nothing within learn ahead gives the next due`() {
        val q = build(listOf(card(1, FsrsState.LEARNING, now + 21 * minute)))
        assertTrue(q.isEmpty)
        assertEquals(now + 21 * minute, q.nextLearningDue)
        assertNull(build(emptyList()).nextLearningDue)
    }

    @Test
    fun `ties on due are broken by card id`() {
        val q = build(listOf(card(5, FsrsState.NEW, now), card(2, FsrsState.NEW, now), card(9, FsrsState.NEW, now)))
        assertEquals(listOf(2L, 5L, 9L), q.items.map { it.card.id })
    }
}
