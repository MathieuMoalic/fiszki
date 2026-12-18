package pl.fiszki.core.stats

import java.time.LocalDate
import java.time.ZoneId
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStateCounts
import pl.fiszki.core.model.ReviewLog

/** Pure statistics over cards and logs for the Statistiques screen and the home streak. */
class StatsCalculator {

    fun compute(
        cards: List<Card>,
        logs: List<ReviewLog>,
        nowMillis: Long,
        zone: ZoneId,
        dayStartHour: Int = 4,
        days: Int = 30,
    ): StudyStats = TODO("core agent")

    /** Consecutive study days with >= 1 review ending today, or ending yesterday if today has none yet. */
    fun streak(logs: List<ReviewLog>, nowMillis: Long, zone: ZoneId, dayStartHour: Int = 4): Int = TODO("core agent")
}

data class StudyStats(
    /** Exactly `days` entries, oldest first, including days with 0 reviews. */
    val reviewsPerDay: List<DayCount>,
    /** Words whose FR_PL card is unlocked (the handover happened). */
    val knownWords: Int,
    /** Words whose FR_PL card is in REVIEW with an interval of at least 21 days. */
    val masteredWords: Int,
    val totalWords: Int,
    val cardsByState: CardStateCounts,
    /** Share of REVIEW-state ratings in the window that were not AGAIN; null without any. */
    val retention: Double?,
    val streakDays: Int,
    val reviewsToday: Int,
)

data class DayCount(
    val date: LocalDate,
    val reviews: Int,
)
