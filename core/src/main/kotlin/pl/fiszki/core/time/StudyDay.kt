package pl.fiszki.core.time

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * A study day runs from [dayStartHour]:00 local time to the same hour the next day, so a late
 * evening session still counts for "today".
 */
object StudyDay {
    const val DEFAULT_DAY_START_HOUR = 4

    /** The calendar date the study day containing [millis] is named after. */
    fun dateOf(millis: Long, zone: ZoneId, dayStartHour: Int = DEFAULT_DAY_START_HOUR): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zone).minusHours(dayStartHour.toLong()).toLocalDate()

    fun startOf(date: LocalDate, zone: ZoneId, dayStartHour: Int = DEFAULT_DAY_START_HOUR): Long =
        date.atStartOfDay(zone).plusHours(dayStartHour.toLong()).toInstant().toEpochMilli()

    /** Start (inclusive) of the study day containing [millis]. */
    fun startMillis(millis: Long, zone: ZoneId, dayStartHour: Int = DEFAULT_DAY_START_HOUR): Long =
        startOf(dateOf(millis, zone, dayStartHour), zone, dayStartHour)

    /** End (exclusive) of the study day containing [millis] = start of the next one. */
    fun endMillis(millis: Long, zone: ZoneId, dayStartHour: Int = DEFAULT_DAY_START_HOUR): Long =
        startOf(dateOf(millis, zone, dayStartHour).plusDays(1), zone, dayStartHour)
}
