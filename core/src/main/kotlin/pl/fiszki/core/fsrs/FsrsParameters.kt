package pl.fiszki.core.fsrs

/**
 * FSRS-6 configuration, mirroring py-fsrs v6 `Scheduler` defaults. Fuzz is off by default so
 * intervals are deterministic and testable against py-fsrs fixtures generated with fuzzing disabled.
 */
data class FsrsParameters(
    val weights: List<Double> = DEFAULT_WEIGHTS,
    val desiredRetention: Double = 0.90,
    val learningStepsSeconds: List<Long> = listOf(60, 600),
    val relearningStepsSeconds: List<Long> = listOf(600),
    val maximumIntervalDays: Int = 36500,
    val enableFuzzing: Boolean = false,
) {
    init {
        require(weights.size == 21) { "FSRS-6 needs 21 weights, got ${weights.size}" }
        require(desiredRetention > 0.0 && desiredRetention < 1.0)
    }

    companion object {
        /** py-fsrs 6.3.4 `DEFAULT_PARAMETERS`. */
        val DEFAULT_WEIGHTS: List<Double> = listOf(
            0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796,
            1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542,
        )
    }
}
