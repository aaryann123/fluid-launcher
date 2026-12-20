package app.fluid.launcher

/** Glue between Springboard's pure rules and Store/Apps: the iPhone home's saved layout. */
object IPhoneBoard {
    private val WIDE = setOf("raaga", "slack", "screentime", "quote", "timeline", "forecast")
    fun isWide(id: String) = id in WIDE

    init { // each page gives its widgets' rows up from the top of its grid
        Springboard.widgetRows = { p -> Springboard.rowsUsed(Store.iosWidgets.value.getOrElse(p) { emptyList() }, ::isWide) }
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
