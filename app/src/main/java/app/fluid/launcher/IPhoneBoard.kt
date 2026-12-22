package app.fluid.launcher

/** Glue between Springboard's pure rules and Store/Apps: the iPhone home's saved layout. */
object IPhoneBoard {
    private val WIDE = setOf("raaga", "slack", "screentime", "quote", "timeline", "forecast", "family", "todo")
    fun isWide(id: String) = id in WIDE

    init { // each page gives its widgets' rows up from the top of its grid
        Springboard.widgetRows = { p -> Springboard.rowsUsed(Store.iosWidgets.value.getOrElse(p) { emptyList() }, ::isWide) }
        if (!Store.iosAddedSun.value) {
            Store.iosAddedSun.value = true
            if ("sun" !in Store.iosWidgets.value.flatten()) Store.iosWidgets.value = Store.iosWidgets.value.filter { it.isNotEmpty() } + listOf(listOf("sun", "habits"))
        }
        if (!Store.iosAddedTimer.value) {
            Store.iosAddedTimer.value = true
            val l = Store.iosWidgets.value
            if ("timer" !in l.flatten()) Store.iosWidgets.value = l.indexOfFirst { "habits" in it }.let { i ->
                if (i < 0) l + listOf(listOf("timer")) else l.mapIndexed { j, p -> if (j == i) p + "timer" else p }
            }
        }
        if (!Store.iosAddedIndia.value) {
            Store.iosAddedIndia.value = true
            if ("india" !in Store.iosWidgets.value.flatten()) Store.iosWidgets.value = Store.iosWidgets.value + listOf(listOf("india"))
        }
        if (!Store.iosAddedOptimize.value) {
            Store.iosAddedOptimize.value = true
            val l = Store.iosWidgets.value
            if ("optimize" !in l.flatten()) Store.iosWidgets.value = l.indexOfFirst { "india" in it }.let { i ->
                if (i < 0) l + listOf(listOf("optimize")) else l.mapIndexed { j, p -> if (j == i) p.flatMap { if (it == "india") listOf("india", "optimize") else listOf(it) } else p }
            }
        }
        if (!Store.iosAddedFamily.value) {
            Store.iosAddedFamily.value = true
            val l = Store.iosWidgets.value
            if ("family" !in l.flatten()) Store.iosWidgets.value = l.indexOfFirst { "india" in it }.let { i ->
                if (i < 0) l + listOf(listOf("family")) else l.mapIndexed { j, p -> if (j == i) p + "family" else p }
            }
        }
        if (!Store.iosAddedBrief.value) {
            Store.iosAddedBrief.value = true
            val l = Store.iosWidgets.value
            if ("brief" !in l.flatten()) Store.iosWidgets.value = l.indexOfFirst { "timer" in it }.let { i ->
                if (i < 0) l + listOf(listOf("brief")) else l.mapIndexed { j, p -> if (j == i) p + "brief" else p }
            }
        }
        if (!Store.iosAddedTodo.value) {
            Store.iosAddedTodo.value = true
            if ("todo" !in Store.iosWidgets.value.flatten()) Store.iosWidgets.value = Store.iosWidgets.value + listOf(listOf("todo"))
        }
        if (!Store.habitHair.value) {
            Store.habitHair.value = true
            Store.habits.value = Store.habits.value.map { if (it.equals("Eat clean", ignoreCase = true)) "Hair and Skin" else it }
        }
        Springboard.widgetPages = { Store.iosWidgets.value.indexOfLast { it.isNotEmpty() } + 1 }
    }

    val board: Board get() = Board(Store.iosPages.value.ifEmpty { listOf(emptyList()) }, Store.iosDock.value)

    fun set(b: Board) {
        if (b == board) return
        Store.iosPages.value = b.pages
        Store.iosDock.value = b.dock
    }

    private fun visible() = Apps.all.map { it.key }.filterNot { it in Store.hidden.value }

    private fun alive(key: String) = when {
        key.startsWith("a|") -> key !in Store.hidden.value && Apps.find(key) != null
        key.startsWith("s|") -> Apps.shortcutExists(key)
        else -> false
    }

    /** Seeds an empty board once, then keeps it in step with installs, uninstalls, hides and removals. */
    fun sync() {
        if (!Apps.loaded) return
        var b = board
        if (b.isEmpty) b = Springboard.seed(Store.favorites.value.map { it.key }, visible(), Store.launches.value, Apps.defaultDock())
        set(Springboard.reconcile(b, visible(), ::alive, Store.iosRemoved.value))
    }

    fun onHome(key: String) = key in board.all()

    fun add(key: String) {
        Store.iosRemoved.value -= key
        set(Springboard.reconcile(board, listOf(key), ::alive, Store.iosRemoved.value))
    }

    fun removeFromHome(key: String) {
        Store.iosRemoved.value += key
        set(Springboard.remove(board, key))
    }
}
