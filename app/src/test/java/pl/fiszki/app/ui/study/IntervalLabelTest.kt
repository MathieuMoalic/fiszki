package pl.fiszki.app.ui.study

import kotlin.test.assertEquals
import org.junit.Test

class IntervalLabelTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    private val day = 24 * hour

    @Test
    fun roundsToTheUnitTheButtonsShow() {
        assertEquals(IntervalLabel.UnderAMinute, IntervalLabel.of(0))
        assertEquals(IntervalLabel.UnderAMinute, IntervalLabel.of(59_999))
        assertEquals(IntervalLabel.Minutes(1), IntervalLabel.of(minute))
        assertEquals(IntervalLabel.Minutes(10), IntervalLabel.of(10 * minute))
        assertEquals(IntervalLabel.Hours(1), IntervalLabel.of(59 * minute + 45_000))
        assertEquals(IntervalLabel.Hours(5), IntervalLabel.of(5 * hour))
        assertEquals(IntervalLabel.Days(1), IntervalLabel.of(day))
        assertEquals(IntervalLabel.Days(1), IntervalLabel.of(23 * hour + 40 * minute))
        assertEquals(IntervalLabel.Days(29), IntervalLabel.of(29 * day))
        assertEquals(IntervalLabel.Months(1.0), IntervalLabel.of(30 * day))
        assertEquals(IntervalLabel.Months(3.3), IntervalLabel.of(100 * day))
        assertEquals(IntervalLabel.Years(1.0), IntervalLabel.of(366 * day))
        assertEquals(IntervalLabel.Years(2.7), IntervalLabel.of(1000 * day))
    }

    @Test
    fun formatsDecimalsTheFrenchWay() {
        assertEquals("3,3", formatFrenchDecimal(3.3))
        assertEquals("1", formatFrenchDecimal(1.0))
    }
}
