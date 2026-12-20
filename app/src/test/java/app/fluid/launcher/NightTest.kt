package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NightTest {
    @Test fun nightRunsFromElevenToSix() {
        assertTrue(inNight(23 * 60))
        assertTrue(inNight(2 * 60))
        assertTrue(inNight(5 * 60 + 59))
        assertFalse(inNight(6 * 60))
        assertFalse(inNight(22 * 60 + 59))
        assertFalse(inNight(14 * 60))
    }

    @Test fun secondCallWithinFifteenMinutesIsARepeat() {
        val calls = RepeatCalls()
        assertFalse(calls.isRepeat("Mom", 0))
        assertTrue(calls.isRepeat("Mom", 10 * 60_000))
        assertFalse(calls.isRepeat("Sam", 11 * 60_000)) // someone else's first call
        assertFalse(calls.isRepeat("Sam", 40 * 60_000)) // too long after
    }
}
