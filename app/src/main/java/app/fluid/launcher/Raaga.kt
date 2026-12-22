package app.fluid.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.os.Handler
import android.os.Looper
import android.view.View

/** The wheel's menu for when nothing is playing. */
internal enum class RaagaItem(val label: String) {
    Resume("Keep listening"), Shuffle("Shuffle liked"), Liked("Liked songs"), Library("Library"), Search("Search")
}

/** The row after moving [n] from [row]; it stops at the ends, like the old players did. */
internal fun menuMove(row: Int, n: Int) = (row + n).coerceIn(0, RaagaItem.entries.size - 1)

/** Drives Raaga from outside: music starts through its media service, with no app opening; pages open through its own intents. */
internal object Raaga {
    private const val PKG = "com.metrolist.music"
    private val main = Handler(Looper.getMainLooper())
    private var browser: MediaBrowser? = null

    /** Opens a page. Search and Library are only read on a fresh start, so those begin a new task. */
    fun page(view: View, item: RaagaItem): Boolean {
        val i = Intent().setComponent(ComponentName(PKG, "$PKG.MainActivity")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        when (item) {
            RaagaItem.Liked -> i.setAction("$PKG.action.OPEN_WIDGET_TARGET").putExtra("widget_target_type", "liked")
            RaagaItem.Library -> i.setAction("$PKG.action.LIBRARY").addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            RaagaItem.Search -> i.setAction("$PKG.action.SEARCH").addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            else -> i.setAction(Intent.ACTION_MAIN)
        }
        return start(view, i)
    }

    /** Carries on with the last queue, or shuffles the liked songs. The caller watches [Media.track] to see it work. */
    fun play(ctx: Context, shuffle: Boolean) {
        hangUp()
        val app = ctx.applicationContext
        lateinit var b: MediaBrowser
        b = MediaBrowser(app, ComponentName(PKG, "$PKG.playback.MusicService"), object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() {
                val c = MediaController(app, b.sessionToken)
                playOnceRestored(b, c, shuffle, 16)
            }
        }, null)
        browser = b
        runCatching { b.connect() }
        main.postDelayed(::hangUp, 20_000) // by then Raaga holds its own service open
    }

    /**
     * Raaga puts its last queue back a moment after its service starts. Playing before that does nothing, and a shuffle
     * started before it would be replaced. With no old queue to wait for, the shuffle goes ahead after the last try.
     */
    private fun playOnceRestored(b: MediaBrowser, c: MediaController, shuffle: Boolean, tries: Int) {
        if (b !== browser) return
        when {
            c.metadata == null && tries > 0 -> main.postDelayed({ playOnceRestored(b, c, shuffle, tries - 1) }, 250)
            shuffle -> c.transportControls.playFromMediaId("playlist/LP_LIKED/__shuffle__", null)
            c.metadata != null -> c.transportControls.play()
        }
    }

    private fun hangUp() {
        main.removeCallbacksAndMessages(null)
        browser?.let { runCatching { it.disconnect() } }
        browser = null
    }
}
