package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI

class WheelTest {
    private val pi = PI.toFloat()
    @Test fun turnTakesTheShortWayAcrossTheSeam() {
        assertEquals(0.2f, turn(pi - 0.1f, -pi + 0.1f), 0.001f)
        assertEquals(-0.2f, turn(-pi + 0.1f, pi - 0.1f), 0.001f)
        assertEquals(0.5f, turn(0f, 0.5f), 0.001f)
    }
    @Test fun aFullTurnIsTheWholeVolumeRange() {
        assertEquals(15 to 0f, clicks(2 * pi, 15).let { (n, rest) -> n to Math.round(rest * 100) / 100f })
        assertEquals(-1, clicks(-2 * pi / 15 * 1.5f, 15).first)
        assertEquals(0, clicks(0.1f, 15).first)
    }
    @Test fun zones() {
        assertEquals(Zone.Middle, zoneAt(3f, -4f, 10f, 30f))
        assertEquals(Zone.Menu, zoneAt(2f, -20f, 10f, 30f))
        assertEquals(Zone.Play, zoneAt(2f, 20f, 10f, 30f))
        assertEquals(Zone.Prev, zoneAt(-20f, 5f, 10f, 30f))
        assertEquals(Zone.Next, zoneAt(20f, 5f, 10f, 30f))
        assertEquals(null, zoneAt(40f, 0f, 10f, 30f))
    }
    @Test fun menuStopsAtItsEnds() {
        assertEquals(0, menuMove(0, -1))
        assertEquals(2, menuMove(1, 1))
        assertEquals(RaagaItem.entries.size - 1, menuMove(3, 9))
    }
}
