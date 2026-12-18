package pl.fiszki.core.fsrs

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Rating

/**
 * Replays review sequences recorded from py-fsrs (core/tools/gen_fsrs_fixtures.py) and checks every
 * intermediate card matches: state, step, due to the millisecond, stability and difficulty.
 */
class FsrsReferenceTest {

    @Serializable
    data class Fixture(
        val generator: String,
        val parameters: List<Double>,
        val learningStepsSeconds: List<Long>,
        val relearningStepsSeconds: List<Long>,
        val maximumInterval: Int,
        val startMillis: Long,
        val cases: List<Case>,
    )

    @Serializable
    data class Case(val name: String, val desiredRetention: Double, val steps: List<Step>)

    @Serializable
    data class Step(val rating: Int, val reviewAt: Long, val retrievabilityBefore: Double?, val expected: Expected)

    @Serializable
    data class Expected(
        val state: FsrsState,
        val step: Int?,
        val stability: Double,
        val difficulty: Double,
        val due: Long,
        val lastReview: Long,
    )

    private val fixture: Fixture by lazy {
        val text = requireNotNull(javaClass.getResource("/fsrs/py_fsrs_reference.json")).readText()
        Json { ignoreUnknownKeys = true }.decodeFromString(Fixture.serializer(), text)
    }

    @Test
    fun `fixture uses the same defaults as FsrsParameters`() {
        val p = FsrsParameters()
        assertEquals(p.weights, fixture.parameters)
        assertEquals(p.learningStepsSeconds, fixture.learningStepsSeconds)
        assertEquals(p.relearningStepsSeconds, fixture.relearningStepsSeconds)
        assertEquals(p.maximumIntervalDays, fixture.maximumInterval)
        assertTrue(fixture.cases.size > 200, "expected a large fixture, got ${fixture.cases.size} cases")
    }

    @Test
    fun `every review matches py-fsrs`() {
        var reviews = 0
        val states = mutableSetOf<Pair<FsrsState, Rating>>()
        for (case in fixture.cases) {
            val scheduler = FsrsScheduler(FsrsParameters(desiredRetention = case.desiredRetention))
            var card = Card(id = 1, wordId = 1, direction = Direction.PL_FR, status = CardStatus.ACTIVE, due = fixture.startMillis)
            case.steps.forEachIndexed { i, step ->
                val where = "${case.name} step $i"
                val r = scheduler.retrievability(card, step.reviewAt)
                if (step.retrievabilityBefore == null) {
                    assertEquals(null, r, where)
                } else {
                    assertClose(step.retrievabilityBefore, r!!, "$where retrievability")
                }
                val rating = Rating.fromValue(step.rating)
                states += card.state to rating
                val result = scheduler.review(card, rating, step.reviewAt)
                val e = step.expected
                val got = result.card
                assertEquals(e.state, got.state, "$where state")
                assertEquals(e.step, got.step, "$where step")
                assertEquals(e.due, got.due, "$where due")
                assertEquals(e.lastReview, got.lastReview, "$where lastReview")
                assertClose(e.stability, got.stability!!, "$where stability")
                assertClose(e.difficulty, got.difficulty!!, "$where difficulty")
                assertEquals(got.due - step.reviewAt, result.intervalMillis, "$where interval")
                // Keep feeding py-fsrs's exact values so float noise can never compound.
                card = got.copy(stability = e.stability, difficulty = e.difficulty)
                reviews++
            }
        }
        assertTrue(reviews > 4000, "only $reviews reviews replayed")
        for (state in listOf(FsrsState.NEW, FsrsState.LEARNING, FsrsState.REVIEW, FsrsState.RELEARNING)) {
            for (rating in Rating.entries) {
                assertTrue(state to rating in states, "fixture never covers $rating on $state")
            }
        }
    }

    @Test
    fun `replay without resyncing stays within float noise`() {
        for (case in fixture.cases) {
            val scheduler = FsrsScheduler(FsrsParameters(desiredRetention = case.desiredRetention))
            var card = Card(id = 1, wordId = 1, direction = Direction.PL_FR, status = CardStatus.ACTIVE, due = fixture.startMillis)
            case.steps.forEachIndexed { i, step ->
                card = scheduler.review(card, Rating.fromValue(step.rating), step.reviewAt).card
                assertEquals(step.expected.due, card.due, "${case.name} step $i due")
                assertClose(step.expected.stability, card.stability!!, "${case.name} step $i stability")
            }
        }
    }

    private fun assertClose(expected: Double, actual: Double, message: String) {
        val tolerance = 1e-9 * maxOf(1.0, abs(expected))
        assertTrue(abs(expected - actual) <= tolerance, "$message: expected $expected, got $actual")
    }
}
