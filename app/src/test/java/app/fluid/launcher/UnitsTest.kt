package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class UnitsTest {
    @Test fun fahrenheitShowsCelsius() {
        assertEquals("11°C", otherUnit(52, fahrenheit = true))
        assertEquals("0°C", otherUnit(32, fahrenheit = true))
        assertEquals("-12°C", otherUnit(10, fahrenheit = true))
    }
    @Test fun celsiusShowsFahrenheit() = assertEquals("68°F", otherUnit(20, fahrenheit = false))
}
