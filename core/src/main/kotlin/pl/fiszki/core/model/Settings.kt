package pl.fiszki.core.model

data class StudySettings(
    /** New cards introduced per study day, across all decks. Handover-born FR_PL cards don't count. */
    val newPerDay: Int = 15,
    /** Maximum REVIEW-state cards per study day. */
    val reviewCap: Int = 200,
    val desiredRetention: Double = 0.90,
    /** A PL_FR card hands over to FR_PL once a review schedules it at least this many days out. */
    val handoverDays: Int = 7,
    val autoPlayAudio: Boolean = true,
    /** Local hour at which a new study day starts. */
    val dayStartHour: Int = 4,
) {
    companion object {
        val NEW_PER_DAY_RANGE = 0..200
        val REVIEW_CAP_RANGE = 10..2000
        val DESIRED_RETENTION_RANGE = 0.70..0.99
        val HANDOVER_DAYS_RANGE = 1..60
    }
}

/** The API key is not part of this: it lives encrypted behind [pl.fiszki.core.ports.SettingsRepository.getApiKey]. */
data class AiSettings(
    val baseUrl: String = DEFAULT_BASE_URL,
    val model: String = DEFAULT_MODEL,
    val hasApiKey: Boolean = false,
) {
    companion object {
        const val DEFAULT_BASE_URL = "https://openrouter.ai/api/v1"
        const val DEFAULT_MODEL = "anthropic/claude-sonnet-4.5"
    }
}
