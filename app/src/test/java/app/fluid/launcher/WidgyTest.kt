package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class WidgyTest {
    private fun at(y: Int, mo: Int, d: Int, h: Int = 0, mi: Int = 0) = Calendar.getInstance().apply { clear(); set(y, mo, d, h, mi) }

    @Test fun yearDotsCountTodayAndLeapYears() {
        assertEquals(353 to 365, yearDots(at(2026, Calendar.DECEMBER, 20))) // Dec 20 is day 354, index 353
        assertEquals(0 to 365, yearDots(at(2026, Calendar.JANUARY, 1)))
        assertEquals(365 to 366, yearDots(at(2028, Calendar.DECEMBER, 31)))
    }

    @Test fun monthAndDayFractions() {
        assertEquals(0.5f, dayFraction(at(2026, Calendar.DECEMBER, 20, 12)), 0.001f)
        assertEquals(19.5f / 31, monthFraction(at(2026, Calendar.DECEMBER, 20, 12)), 0.001f)
    }

    @Test fun terminalBarsRoundAndClamp() {
        assertEquals("████████░░", bar(0.82f))
        assertEquals("░░░░░░░░░░", bar(-1f))
        assertEquals("██████████", bar(1.4f))
    }

    @Test fun timelineClampsToTheDayWindow() {
        val start = at(2026, Calendar.DECEMBER, 20, 6).timeInMillis
        val end = at(2026, Calendar.DECEMBER, 21, 0).timeInMillis
        assertEquals(0f, along(start - 3_600_000, start, end), 0.001f)
        assertEquals(0.5f, along(at(2026, Calendar.DECEMBER, 20, 15).timeInMillis, start, end), 0.001f)
        assertEquals(1f, along(end + 1, start, end), 0.001f)
    }

    @Test fun uptimeReadsAsDaysAndHours() {
        assertEquals("6d 4h", uptime((6 * 24 + 4) * 3_600_000L + 59_000))
        assertEquals("3h 12m", uptime(3 * 3_600_000L + 12 * 60_000L))
    }

}
