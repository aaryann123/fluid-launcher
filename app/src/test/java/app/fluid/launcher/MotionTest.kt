package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTest {
    @Test fun tiltRespondsThenDriftsHome() {
        val f = TiltFilter()
        repeat(50) { f.feed(0f, -0.7f) } // held still: nothing moves
        assertEquals(0f, f.x, 0.001f)
        repeat(10) { f.feed(0.09f, -0.7f) } // tilted right by half the range
        assertTrue(f.x in 0.35f..0.55f)
        repeat(1000) { f.feed(0.09f, -0.7f) } // held there: the baseline catches up
        assertEquals(0f, f.x, 0.02f)
    }

    @Test fun tiltIsClamped() {
        val f = TiltFilter()
        f.feed(0f, 0f)
        repeat(30) { f.feed(1f, -1f) }
        assertTrue(f.x <= 1f && f.y >= -1f)
    }

    @Test fun stagesRunInOrder() {
        assertEquals(0f, stage(0.1f, delay = 0.2f), 0f)
        assertEquals(1f, stage(1f, delay = 0.4f), 0f)
        assertTrue(stage(0.4f, 0.1f) > stage(0.4f, 0.3f)) // earlier parts are further along
    }
}
