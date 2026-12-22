package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkyTest {
    @Test fun clearDayIsJustSun() {
        val s = sceneOf(code = 0, celsius = 20f, cloud = 5, windKmh = 8f, day = true)
        assertEquals(Scene(cloud = 0.05f), s)
    }
    @Test fun heavyRainIsHeavierThanDrizzle() {
        assertTrue(sceneOf(65, 12f, 100, 10f, true).rain > sceneOf(51, 12f, 100, 10f, true).rain)
        assertTrue(sceneOf(51, 12f, 100, 10f, true).rain > 0f)
    }
    @Test fun thunderstormsHaveLightningAndRain() {
        val s = sceneOf(95, 18f, 100, 30f, true)
        assertTrue(s.bolt); assertTrue(s.rain > 1f); assertTrue(s.wind)
    }
    @Test fun snowFogAndCloudFromCodes() {
        assertTrue(sceneOf(75, -3f, 90, 5f, true).snow > sceneOf(71, -3f, 90, 5f, true).snow)
        assertTrue(sceneOf(45, 5f, 0, 2f, true).fog)
        assertTrue(sceneOf(3, 10f, 0, 2f, true).cloud >= 0.9f) // the code says overcast even if cover lags
    }
    @Test fun heatOnlyByDayFrostAtFreezing() {
        assertTrue(sceneOf(0, 35f, 0, 5f, true).heat)
        assertFalse(sceneOf(0, 35f, 0, 5f, false).heat)
        assertTrue(sceneOf(0, 0f, 0, 5f, true).frost)
        assertTrue(sceneOf(0, 10f, 0, 5f, false).night)
    }
    @Test fun goldenHourAroundSunriseAndSunset() {
        assertEquals(0f, golden(12 * 60, 7 * 60, 17 * 60))
        assertEquals(1f, golden(17 * 60, 7 * 60, 17 * 60))
        assertTrue(golden(7 * 60 + 30, 7 * 60, 17 * 60) in 0.3f..0.6f)
        assertEquals(0f, golden(600, -1, -1))
    }
    @Test fun moonPhaseFollowsTheCycle() {
        assertEquals(0.0, moonPhase(947182440000L), 0.01) // new moon, 6 Jan 2000 18:14 UTC
        assertEquals(0.5, moonPhase(947182440000L + (29.530589 / 2 * 86_400_000).toLong()), 0.01)
    }
}
