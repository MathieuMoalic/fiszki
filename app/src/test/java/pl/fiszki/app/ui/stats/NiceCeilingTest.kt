package pl.fiszki.app.ui.stats

import kotlin.test.assertEquals
import org.junit.Test

class NiceCeilingTest {
    @Test
    fun roundsUpToReadableGridValues() {
        assertEquals(5, niceCeiling(0))
        assertEquals(5, niceCeiling(4))
        assertEquals(8, niceCeiling(7))
        assertEquals(10, niceCeiling(10))
        assertEquals(15, niceCeiling(11))
        assertEquals(25, niceCeiling(23))
        assertEquals(30, niceCeiling(26))
        assertEquals(60, niceCeiling(52))
        assertEquals(100, niceCeiling(100))
        assertEquals(150, niceCeiling(101))
        assertEquals(250, niceCeiling(240))
    }
}
