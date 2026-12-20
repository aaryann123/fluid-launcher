package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class TimerTest {
    @Test fun readsRoundedUpToTheSecond() {
        assertEquals("2:30", timerText(150_000))
        assertEquals("1:12", timerText(71_200)) // 71.2 s still shows 1:12 until the second is gone
        assertEquals("0:01", timerText(1))
        assertEquals("0:00", timerText(0))
        assertEquals("0:00", timerText(-500))
    }

    @Test fun timeLeftWhileRunningOrPaused() {
        assertEquals(60_000L, timerLeft(endAt = 100_000, paused = 0, now = 40_000))
        assertEquals(0L, timerLeft(endAt = 100_000, paused = 0, now = 120_000))
        assertEquals(90_000L, timerLeft(endAt = 0, paused = 90_000, now = 40_000)) // paused: the clock doesn't matter
    }
}
