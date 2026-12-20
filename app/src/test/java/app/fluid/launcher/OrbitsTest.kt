package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbitsTest {
    @Test fun ringsHoldEveryAppOnce() {
        val rings = orbitRings(110)
        assertEquals(110, rings.sumOf { it.count })
        assertEquals(8, rings[0].count) // the most-used eight in the middle
        rings.zipWithNext { a, b ->
            assertEquals(a.start + a.count, b.start)
            assertTrue(b.radius > a.radius && b.icon <= a.icon)
        }
    }

    @Test fun zoomedOutEveryRingFitsTheCoverScreen() {
        val rings = orbitRings(125)
        val fit = orbitFit(rings, halfW = 205f, halfH = 300f)
        val outer = rings.last()
        assertTrue((outer.radius + outer.icon / 2) * fit.scale <= 205f) // nothing off the sides
        assertTrue((outer.radius * fit.stretch + outer.icon / 2) * fit.scale <= 300f) // or off the top and bottom
        rings.zipWithNext { a, b -> assertTrue(b.radius - a.radius >= (a.icon + b.icon) / 2) } // rings never touch
        assertEquals(1f, orbitFit(orbitRings(20), 375f, 400f).scale, 0f) // room to spare: no zooming out
    }

    @Test fun firstAppStartsAtTwelve() {
        val ring = orbitRings(8)[0]
        assertEquals((-Math.PI / 2).toFloat(), orbitAngle(ring, 0, 0f), 1e-5f)
    }

    @Test fun recentFirstThenScreenTime() {
        val apps = listOf("a", "b", "c", "d").map { Extra(it, it.uppercase(), "", null, null) }
        val usage = mapOf("a" to Usage.Stat(last = 100, time = 9), "b" to Usage.Stat(last = 300, time = 1), "c" to Usage.Stat(last = 200, time = 50))
        val order = orbitOrder(apps, { it.key }, usage, emptyMap(), recent = 2).map { it.key }
        assertEquals(listOf("b", "c", "a", "d"), order) // two most recent, then by screen time, unused last
        assertEquals(listOf("c", "a", "b", "d"), orbitOrder(apps, { it.key }, usage, emptyMap(), recent = 0).map { it.key })
    }
}
