package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class IndiaTest {
    @Test fun phasesFollowIndianTime() {
        assertEquals(Phase.NIGHT, phaseAt(4 * 60 + 59))
        assertEquals(Phase.MORNING, phaseAt(5 * 60))
        assertEquals(Phase.MORNING, phaseAt(11 * 60 + 59))
        assertEquals(Phase.AFTERNOON, phaseAt(12 * 60))
        assertEquals(Phase.EVENING, phaseAt(17 * 60))
        assertEquals(Phase.NIGHT, phaseAt(20 * 60))
        assertEquals(Phase.NIGHT, phaseAt(23 * 60 + 59))
    }

    @Test fun offsetReadsLikeAClock() {
        assertEquals("+13h 30m", offsetText(13 * 60 + 30))
        assertEquals("+5h 30m", offsetText(5 * 60 + 30))
        assertEquals("+9h", offsetText(9 * 60))
        assertEquals("−30m", offsetText(-30))
        assertEquals("same time", offsetText(0))
    }
}
