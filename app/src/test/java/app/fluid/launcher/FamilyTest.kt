package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class FamilyTest {
    private val json = """{"members":[
      {"id":"me","firstName":"Aryan","lastName":"Y","avatar":"https://a/me.jpg","features":{"shareLocation":"1"},
       "location":{"latitude":"37.1","longitude":"-122.1","name":"Home","address1":"1 Main St","address2":"SF","since":"1000","timestamp":"1900","isDriving":"0","speed":"0","battery":"80"}},
      {"id":"m","firstName":"Mom","lastName":"","avatar":null,"features":{"shareLocation":"1"},
       "location":{"latitude":"37.2","longitude":"-122.2","name":"","address1":"5 Oak Ave","address2":"Fremont","since":"1500","timestamp":"1950","isDriving":"0","speed":"0","battery":"-1"}},
      {"id":"d","firstName":"Dad","lastName":"","features":{"shareLocation":"1"},
       "location":{"latitude":"37.3","longitude":"-122.3","name":"","address1":"","address2":"","since":"1800","timestamp":"1990","isDriving":"1","speed":"20","battery":"40"}},
      {"id":"s","firstName":"Sis","lastName":"","features":{"shareLocation":"0"},"location":null,"issues":{"title":"Lost Connection"}}]}"""

    @Test fun membersParseWithoutYouAndWithStatus() {
        val fam = parseMembers(json, selfId = "me")
        assertEquals(listOf("Mom", "Dad", "Sis"), fam.map { it.name })
        assertEquals("5 Oak Ave", fam[0].place)
        assertEquals(1500L, fam[0].since)
        assertEquals("Driving · 45 mph", fam[1].place)
        assertEquals("Lost Connection", fam[2].place)
        assertEquals(0L, fam[2].since)
        assertEquals(37.2, fam[0].lat!!, 1e-9)
        assertEquals(-122.2, fam[0].lon!!, 1e-9)
        assertEquals(null, fam[2].lat)
    }

    @Test fun placeNamesWinOverAddresses() {
        assertEquals("Home", parseMembers(json, selfId = "m").first().place)
    }

    @Test fun agesReadShort() {
        assertEquals("now", ago(100, 130))
        assertEquals("5m", ago(1000, 1000 + 5 * 60))
        assertEquals("3h", ago(1000, 1000 + 3 * 3600 + 59))
        assertEquals("2d", ago(1000, 1000 + 2 * 86400 + 10))
        assertEquals("", ago(0, 99)) // unknown
    }
}

class MapMathTest {
    @Test fun mercatorPutsNullIslandInTheMiddle() {
        val (x, y) = project(0.0, 0.0, 0)
        assertEquals(128.0, x, 1e-6)
        assertEquals(128.0, y, 1e-6)
    }

    @Test fun northIsUpAndEastIsRight() {
        val (x, y) = project(37.77, -122.42, 10)
        val (x2, y2) = project(37.80, -122.40, 10)
        assert(x2 > x && y2 < y)
    }

    @Test fun zoomFitsEveryoneWithRoomForPins() {
        val bay = listOf(37.77 to -122.42, 37.55 to -121.98) // San Francisco and Fremont
        val z = fitZoom(bay, 300.0, 150.0, pad = 40.0)
        val (ax, ay) = project(37.77, -122.42, z); val (bx, by) = project(37.55, -121.98, z)
        assert(kotlin.math.abs(ax - bx) <= 220 && kotlin.math.abs(ay - by) <= 70) { "fits at $z" }
        val (cx, cy) = project(37.77, -122.42, z + 1); val (dx, dy) = project(37.55, -121.98, z + 1)
        assert(kotlin.math.abs(cx - dx) > 220 || kotlin.math.abs(cy - dy) > 70) { "$z is the closest that fits" }
    }

    @Test fun onePlaceZoomsToStreets() {
        assertEquals(14, fitZoom(listOf(37.77 to -122.42), 300.0, 150.0, pad = 40.0))
        assertEquals(14, fitZoom(emptyList(), 300.0, 150.0, pad = 40.0))
    }
}
