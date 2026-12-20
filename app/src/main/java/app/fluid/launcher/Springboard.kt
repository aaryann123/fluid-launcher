package app.fluid.launcher

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** The iPhone-style home: app keys per page (row-major) and the dock. Keys are "a|…" apps or "s|…" pinned shortcuts. */
data class Board(val pages: List<List<String>>, val dock: List<String>) {
    val isEmpty get() = dock.isEmpty() && pages.all { it.isEmpty() }
    fun all() = pages.flatten() + dock
}

sealed interface Slot {
    data class Grid(val page: Int, val index: Int) : Slot
    data class Dock(val index: Int) : Slot
}

/** Every rule of the iPhone home's layout, kept free of Android so it runs in JVM tests (SpringboardTest). */
object Springboard {
    const val COLS = 4
    const val ROWS = 6
    const val PER_PAGE = 24
    const val DOCK = 4

    /** Grid rows each page's widgets take from the top (IPhoneBoard points this at the saved widgets). */
    var widgetRows: (page: Int) -> Int = { if (it == 0) 2 else 0 }

    /** How many pages have widgets: those pages stay even with no apps on them. */
    var widgetPages: () -> Int = { 0 }

    fun cap(page: Int) = (PER_PAGE - COLS * widgetRows(page)).coerceAtLeast(0)

    data class Placed(val id: String, val col: Int, val row: Int, val wide: Boolean)

    /** Widgets top-down: a wide one takes a whole 4×2 band, small ones (2×2) pair up side by side. */
    fun pack(ids: List<String>, wide: (String) -> Boolean): List<Placed> {
        var row = 0
        var half = false // left half of the current band is taken by a small widget
        return ids.map { id ->
            if (wide(id)) {
                if (half) { row += 2; half = false }
                Placed(id, 0, row, true).also { row += 2 }
            } else if (!half) Placed(id, 0, row, false).also { half = true }
            else Placed(id, 2, row, false).also { row += 2; half = false }
        }
    }

    fun rowsUsed(ids: List<String>, wide: (String) -> Boolean) =
        pack(ids, wide).maxOfOrNull { it.row + 2 } ?: 0

    fun seed(favorites: List<String>, apps: List<String>, launches: Map<String, Int>, fallbackDock: List<String>): Board {
        val dock = (favorites.filterNot { it.startsWith("p|") } + fallbackDock).distinct().take(DOCK)
        val rest = apps.filterNot { it in dock }.sortedByDescending { launches[it] ?: 0 } // stable: ties keep their order
        return Board(flow(emptyList(), rest), dock)
    }

    fun reconcile(b: Board, apps: List<String>, alive: (String) -> Boolean, removed: Set<String>): Board {
        fun keep(k: String) = alive(k) && k !in removed
        val kept = Board(b.pages.map { it.filter(::keep) }, b.dock.filter(::keep))
        val present = kept.all().toSet()
        val pages = kept.pages.map { it.toMutableList() }.toMutableList()
        cascade(pages) // a page that lost room (a widget was added) pushes its overflow on
        return tidy(kept.copy(pages = flow(pages, apps.filter { it !in present && it !in removed })))
    }

    fun remove(b: Board, key: String) = tidy(Board(b.pages.map { it - key }, b.dock - key))

    /** [tidy] = false keeps emptied pages, for the live preview while dragging (so later pages don't shift under the finger). */
    fun move(b: Board, key: String, to: Slot, tidy: Boolean = true): Board {
        val fromDock = key in b.dock
        val originPage = b.pages.indexOfFirst { key in it }
        val originIndex = if (originPage >= 0) b.pages[originPage].indexOf(key) else -1
        val pages = b.pages.map { (it - key).toMutableList() }.toMutableList()
        val dock = (b.dock - key).toMutableList()
        when (to) {
            is Slot.Grid -> {
                while (pages.size <= to.page) pages += mutableListOf<String>()
                pages[to.page].add(to.index.coerceIn(0, pages[to.page].size), key)
                cascade(pages)
            }
            is Slot.Dock -> {
                val i = to.index.coerceIn(0, dock.size)
                if (dock.size < DOCK) dock.add(i, key)
                else { // full dock, icon came from the grid: swap
                    val out = dock[i.coerceAtMost(DOCK - 1)]
                    dock[i.coerceAtMost(DOCK - 1)] = key
                    if (!fromDock && originPage >= 0) {
                        pages[originPage].add(originIndex.coerceIn(0, pages[originPage].size), out)
                        cascade(pages)
                    }
                }
            }
        }
        return if (tidy) tidy(Board(pages, dock)) else Board(pages, dock)
    }

    /** Target page after a swipe at [pos] (pages, float) with [velocity] in pages/s (positive = forward). */
    fun settle(pos: Float, velocity: Float, count: Int, flingPagesPerSec: Float = 1.2f): Int {
        val target = when {
            velocity >= flingPagesPerSec -> floor(pos).toInt() + 1
            velocity <= -flingPagesPerSec -> ceil(pos).toInt() - 1
            else -> pos.roundToInt()
        }
        return target.coerceIn(0, (count - 1).coerceAtLeast(0))
    }

    /** Appends [extra] after the existing pages, filling the last page before opening a new one. */
    private fun flow(pages: List<List<String>>, extra: List<String>): List<List<String>> {
        val out = pages.map { it.toMutableList() }.toMutableList()
        if (out.isEmpty()) out += mutableListOf<String>()
        for (k in extra) {
            if (out.last().size >= cap(out.size - 1)) out += mutableListOf<String>()
            out.last() += k
        }
        return out
    }

    /** An over-full page pushes its last icon to the front of the next one, as on an iPhone. */
    private fun cascade(pages: MutableList<MutableList<String>>) {
        var p = 0
        while (p < pages.size) {
            if (pages[p].size > cap(p)) {
                if (p + 1 == pages.size) pages += mutableListOf<String>()
                pages[p + 1].add(0, pages[p].removeAt(pages[p].lastIndex))
            } else p++
        }
    }

    private fun tidy(b: Board): Board {
        val n = widgetPages()
        val pages = b.pages.filterIndexed { i, p -> p.isNotEmpty() || i < n }.toMutableList()
        while (pages.size < n) pages += emptyList<String>()
        return b.copy(pages = pages.ifEmpty { listOf(emptyList()) })
    }
}
