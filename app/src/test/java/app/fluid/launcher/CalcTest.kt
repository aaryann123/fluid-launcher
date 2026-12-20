package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalcTest {
    @Test fun sums() {
        assertEquals("84", calc("12*(3+4)"))
        assertEquals("7", calc("1 + 2 * 3"))
        assertEquals("0.333333", calc("1/3"))
        assertEquals("1024", calc("2^10"))
        assertEquals("-4", calc("-2*2"))
        assertEquals("1500", calc("1,000 + 500"))
        assertEquals("12", calc("3×4"))
    }

    @Test fun percents() {
        assertEquals("43.2", calc("18% of 240"))
        assertEquals("0.5", calc("50%"))
    }

    @Test fun conversions() {
        assertEquals("8.04672 km", calc("5 mi in km"))
        assertEquals("21.111111 °C", calc("70 f to c"))
        assertEquals("2.204623 lb", calc("1 kg to lb"))
        assertEquals("30.48 cm", calc("1 ft in cm"))
        assertNull(calc("5 km to kg"))
    }

    @Test fun notSums() {
        assertNull(calc("5"))
        assertNull(calc("chrome"))
        assertNull(calc("call mom"))
        assertNull(calc("1/0"))
        assertNull(calc("2+"))
        assertNull(calc("(1+2"))
        assertNull(calc("7-eleven"))
    }
}
