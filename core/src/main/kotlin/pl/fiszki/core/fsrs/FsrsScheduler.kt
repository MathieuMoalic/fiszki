package pl.fiszki.core.fsrs

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Rating

/**
 * FSRS-6 scheduler with the same behaviour as py-fsrs v6 `Scheduler.review_card` (fuzz off).
 * It only touches the FSRS fields of a card (state, step, stability, difficulty, due, lastReview,
 * reps, lapses, scheduledDays); [Card.status] is the [pl.fiszki.core.study.HandoverPolicy]'s business.
 * A NEW card is scheduled like py-fsrs's fresh Learning card at step 0.
 *
 * [random] is only used when [FsrsParameters.enableFuzzing] is on.
 */
class FsrsScheduler(
    val parameters: FsrsParameters = FsrsParameters(),
    private val random: Random = Random.Default,
) {
    private val w = parameters.weights
    private val decay = -w[20]
    private val factor = 0.9.pow(1.0 / decay) - 1.0
    private val learningSteps = parameters.learningStepsSeconds.map { it * 1000L }
    private val relearningSteps = parameters.relearningStepsSeconds.map { it * 1000L }

    /** Applies [rating] at [nowMillis] and returns the updated card plus what to log. */
    fun review(card: Card, rating: Rating, nowMillis: Long): FsrsReview {
        val elapsedDays = card.lastReview?.let { Math.floorDiv(nowMillis - it, DAY_MILLIS).toInt() }
        val r = rating.value
        var state = card.state
        var step = card.step
        var stability = card.stability
        var difficulty = card.difficulty
        val intervalMillis: Long
        var scheduledDays = 0

        fun toReview(s: Double): Long {
            state = FsrsState.REVIEW
            step = null
            scheduledDays = nextIntervalDays(s)
            return scheduledDays * DAY_MILLIS
        }

        when (card.state) {
            FsrsState.NEW, FsrsState.LEARNING -> {
                val currentStep = step ?: 0
                val s0 = stability
                val d0 = difficulty
                if (s0 == null || d0 == null) {
                    stability = initialStability(r)
                    difficulty = initialDifficulty(r, clamp = true)
                } else if (elapsedDays != null && elapsedDays < 1) {
                    stability = shortTermStability(s0, r)
                    difficulty = nextDifficulty(d0, r)
                } else {
                    stability = nextStability(d0, s0, retrievabilityAt(card, nowMillis, s0), r)
                    difficulty = nextDifficulty(d0, r)
                }
                val s = stability!!
                state = FsrsState.LEARNING
                step = currentStep
                intervalMillis = if (learningSteps.isEmpty() || (currentStep >= learningSteps.size && rating != Rating.AGAIN)) {
                    toReview(s)
                } else {
                    stepInterval(learningSteps, currentStep, rating, s, ::toReview) { step = it }
                }
            }

            FsrsState.REVIEW -> {
                val s0 = requireNotNull(card.stability) { "REVIEW card ${card.id} has no stability" }
                val d0 = requireNotNull(card.difficulty) { "REVIEW card ${card.id} has no difficulty" }
                stability = if (elapsedDays != null && elapsedDays < 1) {
                    shortTermStability(s0, r)
                } else {
                    nextStability(d0, s0, retrievabilityAt(card, nowMillis, s0), r)
                }
                difficulty = nextDifficulty(d0, r)
                val s = stability!!
                intervalMillis = if (rating == Rating.AGAIN) {
                    if (relearningSteps.isEmpty()) {
                        toReview(s)
                    } else {
                        state = FsrsState.RELEARNING
                        step = 0
                        relearningSteps[0]
                    }
                } else {
                    toReview(s)
                }
            }

            FsrsState.RELEARNING -> {
                val s0 = requireNotNull(card.stability) { "RELEARNING card ${card.id} has no stability" }
                val d0 = requireNotNull(card.difficulty) { "RELEARNING card ${card.id} has no difficulty" }
                val currentStep = step ?: 0
                stability = if (elapsedDays != null && elapsedDays < 1) {
                    shortTermStability(s0, r)
                } else {
                    nextStability(d0, s0, retrievabilityAt(card, nowMillis, s0), r)
                }
                difficulty = nextDifficulty(d0, r)
                val s = stability!!
                step = currentStep
                intervalMillis = if (relearningSteps.isEmpty() || (currentStep >= relearningSteps.size && rating != Rating.AGAIN)) {
                    toReview(s)
                } else {
                    stepInterval(relearningSteps, currentStep, rating, s, ::toReview) { step = it }
                }
            }
        }

        val finalInterval = if (parameters.enableFuzzing && state == FsrsState.REVIEW) {
            val fuzzed = fuzzedIntervalDays(scheduledDays)
            scheduledDays = fuzzed
            fuzzed * DAY_MILLIS
        } else {
            intervalMillis
        }

        val lapsed = card.state == FsrsState.REVIEW && rating == Rating.AGAIN
        val updated = card.copy(
            state = state,
            step = step,
            stability = stability,
            difficulty = difficulty,
            due = nowMillis + finalInterval,
            lastReview = nowMillis,
            reps = card.reps + 1,
            lapses = card.lapses + if (lapsed) 1 else 0,
            scheduledDays = if (state == FsrsState.REVIEW) scheduledDays else 0,
        )
        return FsrsReview(
            card = updated,
            rating = rating,
            reviewedAt = nowMillis,
            stateBefore = card.state,
            elapsedDays = max(elapsedDays ?: 0, 0),
            scheduledDays = updated.scheduledDays,
            intervalMillis = finalInterval,
        )
    }

    /** What each rating would do right now, for the interval labels on the four buttons. */
    fun preview(card: Card, nowMillis: Long): Map<Rating, FsrsReview> =
        Rating.entries.associateWith { review(card, it, nowMillis) }

    /** Probability of recall at [nowMillis]; null for a card that has never been reviewed. */
    fun retrievability(card: Card, nowMillis: Long): Double? {
        val s = card.stability ?: return null
        if (card.lastReview == null) return null
        return retrievabilityAt(card, nowMillis, s)
    }

    /** py-fsrs counts whole elapsed days only, so a same-day retrievability is 1. */
    private fun retrievabilityAt(card: Card, nowMillis: Long, stability: Double): Double {
        val last = card.lastReview ?: return 0.0
        val elapsed = max(0L, Math.floorDiv(nowMillis - last, DAY_MILLIS)).toDouble()
        return (1.0 + factor * elapsed / stability).pow(decay)
    }

    private inline fun stepInterval(
        steps: List<Long>,
        currentStep: Int,
        rating: Rating,
        stability: Double,
        toReview: (Double) -> Long,
        setStep: (Int) -> Unit,
    ): Long = when (rating) {
        Rating.AGAIN -> {
            setStep(0)
            steps[0]
        }
        Rating.HARD -> when {
            currentStep == 0 && steps.size == 1 -> steps[0] * 3 / 2
            currentStep == 0 -> (steps[0] + steps[1]) / 2
            else -> steps[currentStep]
        }
        Rating.GOOD -> if (currentStep + 1 == steps.size) {
            toReview(stability)
        } else {
            setStep(currentStep + 1)
            steps[currentStep + 1]
        }
        Rating.EASY -> toReview(stability)
    }

    private fun clampDifficulty(d: Double): Double = min(max(d, MIN_DIFFICULTY), MAX_DIFFICULTY)

    private fun clampStability(s: Double): Double = max(s, STABILITY_MIN)

    private fun initialStability(r: Int): Double = clampStability(w[r - 1])

    private fun initialDifficulty(r: Int, clamp: Boolean): Double {
        val d = w[4] - Math.E.pow(w[5] * (r - 1)) + 1.0
        return if (clamp) clampDifficulty(d) else d
    }

    internal fun nextIntervalDays(stability: Double): Int {
        val raw = (stability / factor) * (parameters.desiredRetention.pow(1.0 / decay) - 1.0)
        // Python's round() is round-half-to-even, as is Math.rint.
        val rounded = Math.rint(raw)
        return min(max(rounded, 1.0), parameters.maximumIntervalDays.toDouble()).toInt()
    }

    private fun shortTermStability(stability: Double, r: Int): Double {
        var increase = Math.E.pow(w[17] * (r - 3 + w[18])) * stability.pow(-w[19])
        if (r >= Rating.HARD.value) increase = max(increase, 1.0)
        return clampStability(stability * increase)
    }

    private fun nextDifficulty(difficulty: Double, r: Int): Double {
        val easyInitial = initialDifficulty(Rating.EASY.value, clamp = false)
        val delta = -(w[6] * (r - 3))
        val damped = difficulty + (10.0 - difficulty) * delta / 9.0
        return clampDifficulty(w[7] * easyInitial + (1 - w[7]) * damped)
    }

    private fun nextStability(difficulty: Double, stability: Double, retrievability: Double, r: Int): Double {
        val next = if (r == Rating.AGAIN.value) {
            val longTerm = w[11] * difficulty.pow(-w[12]) * ((stability + 1).pow(w[13]) - 1) *
                Math.E.pow((1 - retrievability) * w[14])
            val shortTerm = stability / Math.E.pow(w[17] * w[18])
            min(longTerm, shortTerm)
        } else {
            val hardPenalty = if (r == Rating.HARD.value) w[15] else 1.0
            val easyBonus = if (r == Rating.EASY.value) w[16] else 1.0
            stability * (
                1 + Math.E.pow(w[8]) * (11 - difficulty) * stability.pow(-w[9]) *
                    (Math.E.pow((1 - retrievability) * w[10]) - 1) * hardPenalty * easyBonus
                )
        }
        return clampStability(next)
    }

    private fun fuzzedIntervalDays(intervalDays: Int): Int {
        if (intervalDays < 2.5) return intervalDays
        var delta = 1.0
        for ((start, end, f) in FUZZ_RANGES) {
            delta += f * max(min(intervalDays.toDouble(), end) - start, 0.0)
        }
        val maxInterval = parameters.maximumIntervalDays
        var minIvl = Math.rint(intervalDays - delta).toInt()
        var maxIvl = Math.rint(intervalDays + delta).toInt()
        minIvl = max(2, minIvl)
        maxIvl = min(maxIvl, maxInterval)
        minIvl = min(minIvl, maxIvl)
        val fuzzed = random.nextDouble() * (maxIvl - minIvl + 1) + minIvl
        return min(floor(fuzzed).toInt(), maxInterval)
    }

    companion object {
        const val DAY_MILLIS: Long = 86_400_000L
        private const val STABILITY_MIN = 0.001
        private const val MIN_DIFFICULTY = 1.0
        private const val MAX_DIFFICULTY = 10.0
        private val FUZZ_RANGES = listOf(
            Triple(2.5, 7.0, 0.15),
            Triple(7.0, 20.0, 0.1),
            Triple(20.0, Double.POSITIVE_INFINITY, 0.05),
        )
    }
}

/**
 * The outcome of one review. [intervalMillis] = card.due - reviewedAt (the handover rule compares it
 * to handoverDays). [elapsedDays] and [scheduledDays] go to the review log.
 */
data class FsrsReview(
    val card: Card,
    val rating: Rating,
    val reviewedAt: Long,
    val stateBefore: FsrsState,
    val elapsedDays: Int,
    val scheduledDays: Int,
    val intervalMillis: Long,
)
