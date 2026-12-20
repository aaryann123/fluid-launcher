package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenTimeTest {
    private val h = 3_600_000L

    @Test fun sessionAcrossAnHourSplitsBetweenBars() {
        val hours = LongArray(24)
        ScreenTime.spread(hours, from = 9 * h + 40 * 60_000, to = 10 * h + 15 * 60_000, dayStart = 0)
        assertEquals(20 * 60_000L, hours[9])
        assertEquals(15 * 60_000L, hours[10])
        assertEquals(35 * 60_000L, hours.sum())
    }

    @Test fun timeBeforeMidnightIsNotToday() {
        val hours = LongArray(24)
        ScreenTime.spread(hours, from = -10 * 60_000, to = 5 * 60_000, dayStart = 0)
        assertEquals(5 * 60_000L, hours[0])
        assertEquals(5 * 60_000L, hours.sum())
    }
}
