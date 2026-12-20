package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpringboardTest {
    private fun keys(n: Int, from: Int = 0) = (from until from + n).map { "a|0|app$it" }

    @Test fun seedOverflowsPages() {
        val b = Springboard.seed(emptyList(), keys(150), emptyMap(), keys(4))
        assertEquals(4, b.dock.size)
        assertEquals(16, b.pages[0].size)
        assertTrue(b.pages.drop(1).all { it.size <= 24 })
        assertEquals(b.all().size, b.all().toSet().size) // nothing twice
        assertEquals(150, b.all().size)
    }

    @Test fun seedDockFromFavoritesSkipsPairs() {
        val b = Springboard.seed(listOf("p|a||b", "a|0|app1", "s|0|chrome|x"), keys(10), emptyMap(), keys(4, 20))
        assertEquals(listOf("a|0|app1", "s|0|chrome|x", "a|0|app20", "a|0|app21"), b.dock)
        assertFalse(b.all().any { it.startsWith("p|") })
    }

    @Test fun seedOrdersByLaunches() {
        val b = Springboard.seed(emptyList(), keys(3), mapOf("a|0|app2" to 9), emptyList())
        assertEquals("a|0|app2", b.pages[0][0])
    }

    @Test fun seedOnlyWhenEmpty() {
        assertTrue(Board(listOf(emptyList()), emptyList()).isEmpty)
        assertFalse(Board(listOf(emptyList()), listOf("a|0|app1")).isEmpty)
    }

    @Test fun reconcileDropsGoneAndHidden() {
        val b = Board(listOf(keys(3)), listOf("a|0|app9"))
        val r = Springboard.reconcile(b, keys(2), alive = { it != "a|0|app9" && it != "a|0|app2" }, removed = setOf("a|0|app1"))
        assertEquals(listOf(listOf("a|0|app0")), r.pages)
        assertEquals(emptyList<String>(), r.dock)
    }

    @Test fun reconcileAppendsNewInstallsAtEnd() {
        val b = Board(listOf(keys(16)), emptyList())
        val r = Springboard.reconcile(b, keys(17), alive = { true }, removed = emptySet())
        assertEquals(listOf("a|0|app16"), r.pages[1])
    }

    @Test fun moveWithinPageShifts() {
        val r = Springboard.move(Board(listOf(keys(3)), emptyList()), "a|0|app2", Slot.Grid(0, 0))
        assertEquals(listOf("a|0|app2", "a|0|app0", "a|0|app1"), r.pages[0])
    }

    @Test fun dropOnFullPageCascades() {
        val b = Board(listOf(keys(16), keys(24, 16)), emptyList())
        val r = Springboard.move(b, "a|0|app39", Slot.Grid(0, 0))
        assertEquals(16, r.pages[0].size)
        assertEquals("a|0|app15", r.pages[1][0]) // page 1's last pushed to the front of page 2
        assertEquals(40, r.all().size)
    }

    @Test fun fullDockSwapsIntoOriginSlot() {
        val b = Board(listOf(keys(3)), keys(4, 10))
        val r = Springboard.move(b, "a|0|app1", Slot.Dock(0))
        assertEquals("a|0|app1", r.dock[0])
        assertEquals(listOf("a|0|app0", "a|0|app10", "a|0|app2"), r.pages[0])
    }

    @Test fun dragOutOfDockToGrid() {
        val b = Board(listOf(keys(2)), keys(2, 10))
        val r = Springboard.move(b, "a|0|app10", Slot.Grid(0, 2))
        assertEquals(listOf("a|0|app11"), r.dock)
        assertEquals(listOf("a|0|app0", "a|0|app1", "a|0|app10"), r.pages[0])
    }

    @Test fun dragPastLastPageMakesPageAndEmptyPagesGo() {
        val b = Board(listOf(keys(1), keys(1, 5)), emptyList())
        val r = Springboard.move(b, "a|0|app5", Slot.Grid(2, 0))
        assertEquals(listOf(listOf("a|0|app0"), listOf("a|0|app5")), r.pages) // old page 2 emptied and dropped
    }

    @Test fun previewKeepsEmptiedPageSoLaterPagesDontShift() {
        // Dragging page 2's only icon: while hovering, page 3 must stay page 3 under the finger.
        val b = Board(listOf(keys(1), keys(1, 5), keys(1, 9)), emptyList())
        val r = Springboard.move(b, "a|0|app5", Slot.Grid(2, 1), tidy = false)
        assertEquals(listOf(emptyList(), listOf("a|0|app9", "a|0|app5")), r.pages.drop(1))
    }

    @Test fun widgetsPackWideFullRowsAndSmallInPairs() {
        val packed = Springboard.pack(listOf("calendar", "battery", "raaga", "weather")) { it == "raaga" }
        assertEquals(listOf(0 to 0, 2 to 0, 0 to 2, 0 to 4), packed.map { it.col to it.row })
        assertEquals(6, Springboard.rowsUsed(listOf("calendar", "battery", "raaga", "weather")) { it == "raaga" })
    }

    @Test fun reconcilePushesAppsOnWhenWidgetsShrinkAPage() {
        val old = Springboard.widgetRows
        try {
            Springboard.widgetRows = { if (it == 0) 4 else 0 } // page 1 now has 8 app slots
            val b = Board(listOf(keys(16), keys(3, 16)), emptyList())
            val r = Springboard.reconcile(b, keys(19), { true }, emptySet())
            assertEquals(keys(8), r.pages[0])
            assertEquals(keys(8, 8) + keys(3, 16), r.pages[1])
        } finally { Springboard.widgetRows = old }
    }

    @Test fun pagesWithWidgetsStayWithoutApps() {
        val old = Springboard.widgetPages
        try {
            Springboard.widgetPages = { 3 }
            val r = Springboard.reconcile(Board(listOf(keys(3)), emptyList()), keys(3), { true }, emptySet())
            assertEquals(listOf(keys(3), emptyList(), emptyList()), r.pages)
            assertEquals(3, Springboard.remove(r, keys(1)[0]).pages.size)
        } finally { Springboard.widgetPages = old }
    }

    @Test fun removeClosesUp() {
        val r = Springboard.remove(Board(listOf(keys(3)), keys(1, 9)), "a|0|app1")
        assertEquals(listOf("a|0|app0", "a|0|app2"), r.pages[0])
        assertEquals(Board(listOf(keys(3)), emptyList()), Springboard.remove(Board(listOf(keys(3)), keys(1, 9)), "a|0|app9"))
    }

    @Test fun settleSnapsAndFlings() {
        assertEquals(0, Springboard.settle(0.4f, 0f, 3))
        assertEquals(1, Springboard.settle(0.6f, 0f, 3))
        assertEquals(1, Springboard.settle(0.2f, 2f, 3))   // flick forward
        assertEquals(0, Springboard.settle(0.8f, -2f, 3))  // flick back
        assertEquals(2, Springboard.settle(2.3f, 5f, 3))   // never past the last page
        assertEquals(0, Springboard.settle(-0.3f, -5f, 3)) // never below page 0
    }

    @Test fun settleFromPageOneRightGoesNowhere() {
        assertEquals(0, Springboard.settle(-0.2f, -3f, 3)) // widgets are ui.page's job, not the pager's
    }
}
