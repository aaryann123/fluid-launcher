package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class BriefTest {
    private val json = """{"date":"2026-12-20T11:40:00.000Z","cards":[
        {"section":"ai","headline":"First story","summary":"s","source":"theverge.com","link":"https://a","image":"https://i/1.jpg"},
        {"section":"world","headline":"Second","source":"bbc.com","link":"https://b"},
        {"section":"ai","summary":"no headline: skipped"}],"quote":{"text":"q"}}"""

    @Test fun storiesParseAndHeadlinelessOnesAreSkipped() {
        val e = parseEdition(json)
        assertEquals(2, e.stories.size)
        assertEquals(Story("AI", "First story", "theverge.com", "https://i/1.jpg"), e.stories[0])
        assertEquals("", e.stories[1].image)
        assertEquals(LocalDate.of(2026, 12, 20), e.day)
    }

    @Test fun staleEditionsSayWhen() {
        assertEquals("", briefAge(LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 20)))
        assertEquals("yesterday", briefAge(LocalDate.of(2026, 12, 19), LocalDate.of(2026, 12, 20)))
        assertEquals("Nov 13", briefAge(LocalDate.of(2026, 11, 13), LocalDate.of(2026, 12, 20)))
    }
}
