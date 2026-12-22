package app.fluid.launcher

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import org.json.JSONObject

/** A home-screen entry: an app ("a|serial|pkg/cls") or a pinned shortcut ("s|serial|pkg|id"). */
data class Favorite(val key: String, val label: String)

data class PlacedWidget(val id: Int, val heightDp: Int)

/** One SharedPreferences value mirrored into Compose state; reads are lazy so Store.init can run first. */
class Pref<T>(private val key: String, private val default: T, private val decode: (String) -> T, private val encode: (T) -> String) {
    private val state by lazy {
        mutableStateOf(Store.sp.getString(key, null)?.let { runCatching { decode(it) }.getOrNull() } ?: default)
    }
    var value: T
        get() = state.value
        set(v) {
            state.value = v
            Store.sp.edit().putString(key, encode(v)).apply()
        }
}

object Store {
    internal lateinit var sp: SharedPreferences
    fun init(context: Context) {
        sp = context.getSharedPreferences("fluid", Context.MODE_PRIVATE)
    }

    // wallpaper | system | dark | light. Key renamed when the default became "wallpaper" so existing installs move to it.
    val theme = str("theme2", "wallpaper")
    val frosted = bool("frosted", true) // blur the wallpaper behind the drawer and widgets (wallpaper theme)
    val wallText = str("wall_text", "auto") // auto | light | dark: text colour on the wallpaper theme
    val textScale = Pref("text_scale", 1f, String::toFloat, Float::toString)
    val align = str("align", "start") // start | center | end
    val showClock = bool("show_clock", true)
    val showDate = bool("show_date", true)
    val showGlance = bool("show_glance", true) // next alarm + battery under the date
    val showMedia = bool("show_media", true) // now playing under the clock, with controls
    val tilt = bool("tilt", true) // tilt depth: clock and dock drift with the phone's tilt
    val showAgenda = bool("show_agenda", true) // next calendar events under now playing, inner screen only
    val showStatusBar = bool("status_bar", true)

    val doubleTapLock = bool("double_tap_lock", true)
    val swipeDownShade = bool("swipe_down_shade", true)
    val swipeLeftApp = str("swipe_left_app", "") // Favorite key, "" = off
    val swipeFarApp = str("swipe_far_app", "") // second stop of the same pull; "" = off
    val seededFar = bool("seeded_far", false)
    val autoOpenMatch = bool("auto_open", true)
    val drawerIcons = bool("drawer_icons", true)
    val haloIcons = bool("halo_icons", true) // Fluid's own white glyphs (Halo.kt) instead of the apps' icons
    val orbits = bool("orbits", true) // the drawer as rings of apps instead of a grid (Orbits.kt)
    val topApps = bool("top_apps", true) // most-used apps above the drawer's search bar
    val seeded = bool("seeded", false)
    val askedDefault = bool("asked_default", false)

    val favorites = Pref("favorites", emptyList(),
        { s -> JSONArray(s).objects().map { Favorite(it.getString("k"), it.getString("l")) } },
        { l -> JSONArray(l.map { JSONObject().put("k", it.key).put("l", it.label) }).toString() })
    val widgets = Pref("widgets", emptyList(),
        { s -> JSONArray(s).objects().map { PlacedWidget(it.getInt("id"), it.getInt("h")) } },
        { l -> JSONArray(l.map { JSONObject().put("id", it.id).put("h", it.heightDp) }).toString() })
    val renames = Pref("renames", emptyMap(),
        { s -> JSONObject(s).let { o -> o.keys().asSequence().associateWith(o::getString) } },
        { m -> JSONObject(m).toString() })
    val hidden = Pref("hidden", emptySet(),
        { s -> JSONArray(s).let { a -> List(a.length(), a::getString).toSet() } },
        { s -> JSONArray(s.toList()).toString() })
    val widgetWidths = Pref("widget_widths", emptyList(),
        { s -> JSONArray(s).let { a -> List(a.length(), a::getInt) } },
        { l -> JSONArray(l).toString() })
    // iPhone style (IPhone.kt): the home as an iPhone Home Screen. Board layout in Springboard.kt.
    val iphone = bool("iphone", false)
    val iosPages = Pref("ios_pages", emptyList(),
        { s -> JSONArray(s).let { a -> List(a.length()) { i -> a.getJSONArray(i).let { p -> List(p.length(), p::getString) } } } },
        { l -> JSONArray(l.map { JSONArray(it) }).toString() })
    val iosDock = Pref("ios_dock", emptyList(),
        { s -> JSONArray(s).let { a -> List(a.length(), a::getString) } },
        { l -> JSONArray(l).toString() })
    val iosRemoved = Pref("ios_removed", emptySet(),
        { s -> JSONArray(s).let { a -> List(a.length(), a::getString).toSet() } },
        { s -> JSONArray(s.toList()).toString() })
    val recent = Pref("recent", emptyList(), // keys opened from Fluid, newest first, at most 16
        { s -> JSONArray(s).let { a -> List(a.length(), a::getString) } },
        { l -> JSONArray(l).toString() })
    val iosWidgets = Pref("ios_widgets", listOf(listOf("battery", "toggles", "raaga"), listOf("slack", "clock", "wyze"), listOf("screentime", "quote"),
        listOf("terminal", "bigdate", "timeline"), listOf("year", "rings", "forecast"), listOf("sun", "habits", "timer", "brief"), listOf("india", "optimize", "family"), listOf("todo")),
        { s -> JSONArray(s).let { a -> List(a.length()) { i -> a.getJSONArray(i).let { p -> List(p.length(), p::getString) } } } },
        { l -> JSONArray(l.map { JSONArray(it) }).toString() })
    val habits = Pref("habits", listOf("Gym", "Read", "Hair and Skin"), // the Habits widget's rows; long-press it to rename
        { s -> JSONArray(s).let { a -> List(a.length(), a::getString) } },
        { l -> JSONArray(l).toString() })
    val habitTicks = Pref("habit_ticks", emptySet<String>(), // "row@2026-12-20", this week only
        { s -> JSONArray(s).let { a -> List(a.length(), a::getString).toSet() } },
        { l -> JSONArray(l.toList()).toString() })
    val nightOn = str("night_on", "") // the night (its start date) Do Not Disturb was last switched on for
    val life360Token = str("life360_token", "") // from life360.com's LIFE360_AUTH_TOKEN cookie (see Family.kt)
    val life360Circles = str("life360_circles", "") // circle ids, comma-separated: Life360 rations the call that lists them
    val life360Me = str("life360_me", "") // your own member id, left off the family card
    val iosMail = Pref("ios_mail", -1, String::toInt, Int::toString) // the Gmail widget stacked under Slack (-1: not added yet)
    val iosAddedOptimize = bool("ios_added_optimize", false) // phone health, added once beside the India clock
    val iosAddedFamily = bool("ios_added_family", false) // the Life360 family card, added once next to the India clock
    val iosAddedIndia = bool("ios_added_india", false) // the India clock, added once on a page of its own
    val iosAddedBrief = bool("ios_added_brief", false) // the Daily Brief widget, added once next to the timer
    val iosAddedTimer = bool("ios_added_timer", false) // the Glow ring timer, added once next to Habits
    val todos = Pref("todos", emptyList<Todo>(), ::parseTodos, ::todosJson) // the handwritten To-Do list (Todos.kt)
    val iosAddedTodo = bool("ios_added_todo", false) // the To-Do list, added once on a page of its own
    val habitHair = bool("habit_hair", false) // "Eat clean" became "Hair and Skin", once
    val iosAddedSun = bool("ios_added_sun", false) // Sun arc + Habits page added once to existing layouts
    val quote = Pref("ios_quote", 0, String::toInt, Int::toString) // Lumen line on the iPhone Quote widget
    val launches = Pref("launches", emptyMap(),
        { s -> JSONObject(s).let { o -> o.keys().asSequence().associateWith(o::getInt) } },
        { m -> JSONObject(m).toString() })

    private fun str(key: String, default: String) = Pref(key, default, { it }, { it })
    private fun bool(key: String, default: Boolean) = Pref(key, default, String::toBoolean, Boolean::toString)
    private fun JSONArray.objects() = List(length(), ::getJSONObject)
}
