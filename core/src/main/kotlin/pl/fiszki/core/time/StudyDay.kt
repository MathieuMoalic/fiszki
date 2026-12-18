package pl.fiszki.core.time

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * A study day runs from [dayStartHour]:00 local time to the same hour the next day, so a late
 * evening session still counts for "today".
 */
object StudyDay {
    const val DEFAULT_DAY_START_HOUR = 4

    /** The calendar date the study day containing [millis] is named after. */
    fun dateOf(millis: Long, zone: ZoneId, dayStartHour: Int = DEFAULT_DAY_START_HOUR): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime().minusHours(dayStartHour.toLong()).toLocalDate()

    /**
     * Works on the local wall clock, not the instant timeline, so a DST change never moves the
     * boundary off [dayStartHour]:00. A boundary inside a spring-forward gap moves to the end of the gap.
     */
    fun startOf(date: LocalDate, zone: ZoneId, dayStartHour: Int = DEFAULT_DAY_START_HOUR): Long =
        date.atTime(LocalTime.of(dayStartHour, 0)).atZone(zone).toInstant().toEpochMilli()

    /** Start (inclusive) of the study day containing [millis]. */
    fun startMillis(millis: Long, zone: ZoneId, dayStartHour: Int = DEFAULT_DAY_START_HOUR): Long =
        startOf(dateOf(millis, zone, dayStartHour), zone, dayStartHour)

    /** End (exclusive) of the study day containing [millis] = start of the next one. */
    fun endMillis(millis: Long, zone: ZoneId, dayStartHour: Int = DEFAULT_DAY_START_HOUR): Long =
        startOf(dateOf(millis, zone, dayStartHour).plusDays(1), zone, dayStartHour)
}
