package pl.fiszki.core.stats

import java.time.LocalDate
import java.time.ZoneId
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStateCounts
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Rating
import pl.fiszki.core.model.ReviewLog
import pl.fiszki.core.time.StudyDay

/** Pure statistics over cards and logs for the Statistiques screen and the home streak. */
class StatsCalculator {

    fun compute(
        cards: List<Card>,
        logs: List<ReviewLog>,
        nowMillis: Long,
        zone: ZoneId,
        dayStartHour: Int = 4,
        days: Int = 30,
    ): StudyStats {
        require(days >= 1) { "days must be >= 1" }
        val today = StudyDay.dateOf(nowMillis, zone, dayStartHour)
        val firstDay = today.minusDays(days - 1L)
        val windowStart = StudyDay.startOf(firstDay, zone, dayStartHour)
        val windowEnd = StudyDay.endMillis(nowMillis, zone, dayStartHour)
        val inWindow = logs.filter { it.reviewedAt in windowStart until windowEnd }
        val perDay = inWindow.groupingBy { StudyDay.dateOf(it.reviewedAt, zone, dayStartHour) }.eachCount()
        val reviewsPerDay = (0 until days).map { i ->
            val date = firstDay.plusDays(i.toLong())
            DayCount(date, perDay[date] ?: 0)
        }
        val frPl = cards.filter { it.direction == Direction.FR_PL }
        val reviewRatings = inWindow.filter { it.stateBefore == FsrsState.REVIEW }
        val active = cards.filter { it.status == CardStatus.ACTIVE }
        return StudyStats(
            reviewsPerDay = reviewsPerDay,
            knownWords = frPl.filter { it.status != CardStatus.LOCKED }.distinctBy { it.wordId }.size,
            masteredWords = frPl
                .filter { it.status == CardStatus.ACTIVE && it.state == FsrsState.REVIEW && it.scheduledDays >= MASTERED_DAYS }
                .distinctBy { it.wordId }.size,
            totalWords = cards.distinctBy { it.wordId }.size,
            cardsByState = CardStateCounts(
                new = active.count { it.state == FsrsState.NEW },
                learning = active.count { it.state == FsrsState.LEARNING },
                review = active.count { it.state == FsrsState.REVIEW },
                relearning = active.count { it.state == FsrsState.RELEARNING },
                locked = cards.count { it.status == CardStatus.LOCKED },
                retired = cards.count { it.status == CardStatus.RETIRED },
            ),
            retention = if (reviewRatings.isEmpty()) null else reviewRatings.count { it.rating != Rating.AGAIN }.toDouble() / reviewRatings.size,
            streakDays = streak(logs, nowMillis, zone, dayStartHour),
            reviewsToday = perDay[today] ?: 0,
        )
    }

    /** Consecutive study days with >= 1 review ending today, or ending yesterday if today has none yet. */
    fun streak(logs: List<ReviewLog>, nowMillis: Long, zone: ZoneId, dayStartHour: Int = 4): Int {
        if (logs.isEmpty()) return 0
        val studied = logs.mapTo(HashSet()) { StudyDay.dateOf(it.reviewedAt, zone, dayStartHour) }
        val today = StudyDay.dateOf(nowMillis, zone, dayStartHour)
        var day: LocalDate = if (today in studied) today else today.minusDays(1)
        var count = 0
        while (day in studied) {
            count++
            day = day.minusDays(1)
        }
        return count
    }

    private companion object {
        const val MASTERED_DAYS = 21
    }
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
