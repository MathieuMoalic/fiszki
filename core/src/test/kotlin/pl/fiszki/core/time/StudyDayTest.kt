package pl.fiszki.core.time

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class StudyDayTest {
    private val warsaw = ZoneId.of("Europe/Warsaw")

    private fun local(text: String): Long =
        ZonedDateTime.of(java.time.LocalDateTime.parse(text), warsaw).toInstant().toEpochMilli()

    @Test
    fun `day starts at 04_00 on an ordinary day`() {
        assertEquals(local("2026-12-18T04:00"), StudyDay.startOf(LocalDate.of(2026, 12, 18), warsaw))
        assertEquals(LocalDate.of(2026, 12, 17), StudyDay.dateOf(local("2026-12-18T03:59"), warsaw))
        assertEquals(LocalDate.of(2026, 12, 18), StudyDay.dateOf(local("2026-12-18T04:00"), warsaw))
    }

    @Test
    fun `spring DST day still starts at 04_00 local`() {
        val start = StudyDay.startOf(LocalDate.of(2026, 3, 29), warsaw)
        assertEquals("2026-03-29T04:00+02:00[Europe/Warsaw]", java.time.Instant.ofEpochMilli(start).atZone(warsaw).toString())
        assertEquals(LocalDate.of(2026, 3, 29), StudyDay.dateOf(local("2026-03-29T04:30"), warsaw))
        assertEquals(LocalDate.of(2026, 3, 28), StudyDay.dateOf(local("2026-03-29T03:59"), warsaw))
        assertEquals(23L * 3_600_000, StudyDay.endMillis(local("2026-03-28T12:00"), warsaw) - StudyDay.startMillis(local("2026-03-28T12:00"), warsaw))
    }

    @Test
    fun `autumn DST day still starts at 04_00 local`() {
        val start = StudyDay.startOf(LocalDate.of(2026, 10, 25), warsaw)
        assertEquals("2026-10-25T04:00+01:00[Europe/Warsaw]", java.time.Instant.ofEpochMilli(start).atZone(warsaw).toString())
        assertEquals(LocalDate.of(2026, 10, 24), StudyDay.dateOf(local("2026-10-25T03:30"), warsaw))
        assertEquals(LocalDate.of(2026, 10, 25), StudyDay.dateOf(local("2026-10-25T04:00"), warsaw))
        assertEquals(25L * 3_600_000, StudyDay.endMillis(local("2026-10-24T12:00"), warsaw) - StudyDay.startMillis(local("2026-10-24T12:00"), warsaw))
    }

    @Test
    fun `boundary inside a DST gap moves to the end of the gap`() {
        val start = StudyDay.startOf(LocalDate.of(2026, 3, 29), warsaw, dayStartHour = 2)
        assertEquals(local("2026-03-29T03:00"), start)
    }
}
