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

        /** https only: Android blocks cleartext http://, and it would send the key unencrypted anyway. */
        fun isValidBaseUrl(url: String): Boolean = try {
            val uri = java.net.URI(url)
            uri.scheme == "https" && !uri.host.isNullOrBlank()
        } catch (e: Exception) {
            false
        }

        /** The stored key belongs to a host: it may only be sent to another URL of that same host. */
        fun sameHost(a: String, b: String): Boolean {
            val ha = hostOf(a)
            return ha != null && ha == hostOf(b)
        }

        private fun hostOf(url: String): String? = runCatching { java.net.URI(url.trim()).host?.lowercase() }.getOrNull()
    }
}
