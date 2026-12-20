package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class OptimizeTest {
    @Test fun roomyPhoneScoresHigh() {
        assertEquals(100, healthScore(storage = 0.32f, ram = 0.45f))
        assertEquals(98, healthScore(storage = 0.32f, ram = 0.53f))
    }

    @Test fun fullStorageAndMemoryCost() {
        assertEquals(60, healthScore(storage = 1f, ram = 0.5f))
        assertEquals(30, healthScore(storage = 1f, ram = 1f))
    }

    @Test fun labels() {
        assertEquals("Excellent", healthLabel(95))
        assertEquals("Good", healthLabel(80))
        assertEquals("Fair", healthLabel(60))
        assertEquals("Poor", healthLabel(40))
    }
}
