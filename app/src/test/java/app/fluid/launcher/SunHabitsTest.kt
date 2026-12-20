package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class SunHabitsTest {
    @Test fun sunMovesFromSunriseToSunset() {
        assertEquals(0f, sunAlong(7 * 60, 7 * 60, 17 * 60), 0.001f)
        assertEquals(0.5f, sunAlong(12 * 60, 7 * 60, 17 * 60), 0.001f)
        assertEquals(1f, sunAlong(17 * 60, 7 * 60, 17 * 60), 0.001f)
        assertEquals(-1f, sunAlong(3 * 60, 7 * 60, 17 * 60), 0.001f) // night
        assertEquals(-1f, sunAlong(22 * 60, 7 * 60, 17 * 60), 0.001f)
    }

    @Test fun clockMinutesParse() {
        assertEquals(7 * 60 + 14, minutesOf("07:14"))
        assertEquals(16 * 60 + 52, minutesOf("16:52"))
        assertEquals(-1, minutesOf("nonsense"))
    }

    @Test fun spansReadShort() {
        assertEquals("2h 51m", span(171))
        assertEquals("45m", span(45))
        assertEquals("3h", span(180))
    }

    @Test fun habitWeekEndsToday() {
        val week = habitWeek(LocalDate.of(2026, 12, 20))
        assertEquals(7, week.size)
        assertEquals("2026-12-14", week.first())
        assertEquals("2026-12-20", week.last())
    }

    @Test fun habitTicksToggleAndOldOnesDrop() {
        val today = LocalDate.of(2026, 12, 20)
        val on = toggleTick(emptySet(), 1, "2026-12-20", today)
        assertEquals(setOf("1@2026-12-20"), on)
        assertEquals(emptySet<String>(), toggleTick(on, 1, "2026-12-20", today))
        // ticks older than 30 days are dropped the next time anything is ticked; younger ones stay for the month card
        assertEquals(setOf("0@2026-12-19"), toggleTick(setOf("2@2026-11-01"), 0, "2026-12-19", today))
        assertEquals(setOf("2@2026-12-01", "0@2026-12-19"), toggleTick(setOf("2@2026-12-01"), 0, "2026-12-19", today))
    }

    @Test fun thirtyDayCountsPerHabit() {
        val today = LocalDate.of(2026, 12, 20)
        val ticks = setOf("0@2026-12-20", "0@2026-12-01", "0@2026-11-21", "0@2026-11-20", "1@2026-12-10")
        // 30 days back from Dec 20 is Nov 21..Dec 20: Nov 20 doesn't count
        assertEquals(listOf(3, 1, 0), habitCounts(ticks, 3, today))
    }
}
