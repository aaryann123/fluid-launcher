package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.Locale

class AgendaTest {
    private fun at(day: Int, h: Int, m: Int) = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, day, h, m, 0) }.timeInMillis

    @Test fun times() {
        Locale.setDefault(Locale.US)
        val now = at(18, 14, 0)
        assertEquals("now", eventWhen(at(18, 13, 30), now, false))
        assertEquals("3:30 PM", eventWhen(at(18, 15, 30), now, false))
        assertEquals("3 PM", eventWhen(at(18, 15, 0), now, false))
        assertEquals("tomorrow 10 AM", eventWhen(at(19, 10, 0), now, false))
        assertEquals("Sun 9:15 AM", eventWhen(at(20, 9, 15), now, false))
        assertEquals("15:30", eventWhen(at(18, 15, 30), now, true))
    }
}
