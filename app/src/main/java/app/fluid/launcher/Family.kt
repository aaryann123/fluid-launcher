package app.fluid.launcher

import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ColorFilter
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.tan
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color as AColor
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

// ---------- Life360: where the family is ----------
// Life360 has no public API. This is the private one its Android app uses, as kept working by the open-source
// Home Assistant integration (pnbruckner/life360). Sign-in happens on life360.com itself, in a WebView; Fluid keeps only
// the token the site leaves in its LIFE360_AUTH_TOKEN cookie, never the password.

internal data class Member(
    val id: String, val name: String, val avatar: String, val place: String, val since: Long,
    val lat: Double? = null, val lon: Double? = null, val driving: Boolean = false,
)

private fun JSONObject.s(k: String) = optString(k).takeUnless { it == "null" }.orEmpty()

/** Everyone in the circle but you, with where they are: a place name, else the street, else driving, else why not known. */
internal fun parseMembers(json: String, selfId: String): List<Member> {
    val a = JSONObject(json).getJSONArray("members")
    return (0 until a.length()).map(a::getJSONObject).filter { it.s("id") != selfId }.map { m ->
        val loc = m.optJSONObject("location")
        val place = when {
            loc == null -> m.optJSONObject("issues")?.s("title")?.ifEmpty { null } ?: "Location off"
            loc.s("isDriving") == "1" -> "Driving · ${((loc.s("speed").toDoubleOrNull() ?: 0.0) * 2.25).toInt()} mph"
            loc.s("name").isNotBlank() -> loc.s("name")
            loc.s("address1").isNotBlank() -> loc.s("address1")
            else -> loc.s("address2").ifEmpty { "Somewhere" }
        }
        Member(m.s("id"), m.s("firstName"), m.s("avatar"), place, loc?.s("since")?.toLongOrNull() ?: 0L,
            loc?.s("latitude")?.toDoubleOrNull(), loc?.s("longitude")?.toDoubleOrNull(), loc?.s("isDriving") == "1")
    }
}

/** How long ago [then], both unix seconds: "now", "5m", "3h", "2d"; "" when unknown. */
internal fun ago(then: Long, now: Long): String {
    if (then <= 0 || now - then > 86400L * 365) return ""
    val s = now - then
    return when { s < 60 -> "now"; s < 3600 -> "${s / 60}m"; s < 86400 -> "${s / 3600}h"; else -> "${s / 86400}d" }
}

private object Life360 {
    private const val HOST = "https://api-cloudfront.life360.com"
    private const val UA = "com.life360.android.safetymapd/KOKO/23.50.0 android/13"
    // OkHttp offers h2 + http/1.1 in the TLS handshake; Life360's Cloudflare turns away clients offering only http/1.1.
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    class Unauthorized : Exception()
    class Backoff(val seconds: Long) : Exception()

    private fun get(path: String): String {
        val token = Store.life360Token.value.ifEmpty { throw Unauthorized() }
        val req = Request.Builder().url(HOST + path).header("accept", "application/json").header("cache-control", "no-cache")
            .header("user-agent", UA).header("authorization", "Bearer $token").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) android.util.Log.w("Life360", "$path -> ${r.code} ${r.header("content-type")}")
            when (r.code) {
                401 -> { Store.life360Token.value = ""; throw Unauthorized() }
                403 -> throw Backoff(5 * 60)
                429 -> throw Backoff((r.header("retry-after")?.toDoubleOrNull()?.toLong() ?: 0) + 10)
            }
            if (!r.isSuccessful) throw Backoff(60)
            return r.body!!.string()
        }
    }

    /** Your circles (cached: Life360 rations this call hard) and your own id, then everyone in them. */
    fun family(): List<Member> {
        if (Store.life360Me.value.isEmpty()) Store.life360Me.value = JSONObject(get("/v3/users/me")).s("id")
        if (Store.life360Circles.value.isEmpty()) {
            val c = JSONObject(get("/v4/circles")).getJSONArray("circles")
            Store.life360Circles.value = (0 until c.length()).joinToString(",") { c.getJSONObject(it).s("id") }
        }
        return Store.life360Circles.value.split(",").filter { it.isNotBlank() }
            .flatMap { parseMembers(get("/v3/circles/$it/members"), Store.life360Me.value) }
            .distinctBy { it.id }
    }

    var last: List<Member>? = null
    var at = 0L
}

// ---------- The map: Web Mercator, as every slippy map, at 256 px tiles ----------

/** [lat], [lon] as pixels on the world map at zoom [z]: x east, y south, 256·2^z across. */
internal fun project(lat: Double, lon: Double, z: Int): Pair<Double, Double> {
    val world = 256.0 * (1 shl z)
    val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
    return (lon + 180) / 360 * world to (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * world
}

/** The closest zoom (14 at most: streets) that fits every point in [w] x [h] with [pad] left round the edge for the pins. */
internal fun fitZoom(points: List<Pair<Double, Double>>, w: Double, h: Double, pad: Double): Int {
    if (points.size < 2) return 14
    return (14 downTo 2).firstOrNull { z ->
        val xy = points.map { project(it.first, it.second, z) }
        xy.maxOf { it.first } - xy.minOf { it.first } <= w - 2 * pad && xy.maxOf { it.second } - xy.minOf { it.second } <= h - 2 * pad
    } ?: 2
}

// OpenStreetMap's own tiles: free for light use by an identified app, with the credit shown on the map. Each refresh
// needs a dozen tiles at most, kept in memory, so this stays well inside its usage policy.
private object Tiles {
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    private val cache = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 48
    }

    fun cached(z: Int, x: Int, y: Int) = synchronized(cache) { cache["$z/$x/$y"] }

    suspend fun load(z: Int, x: Int, y: Int): ImageBitmap? = cached(z, x, y) ?: withContext(Dispatchers.IO) {
        val n = 1 shl z
        runCatching {
            val req = Request.Builder().url("https://tile.openstreetmap.org/$z/${x.mod(n)}/$y.png").header("user-agent", "FluidLauncher/1.0 (personal home-screen widget)").build()
            http.newCall(req).execute().use { r -> r.body?.bytes()?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
        }.getOrNull()?.also { synchronized(cache) { cache["$z/$x/$y"] = it } }
    }
}

// OpenStreetMap's light map turned dark: colours inverted, hues turned back round (so water stays blue, parks green),
// then softened and dimmed. A ColorMatrix product applies right to left, so the inversion is last in the chain.
private val DarkMap = ColorFilter.colorMatrix(
    ColorMatrix(floatArrayOf(0.75f, 0f, 0f, 0f, 0f, 0f, 0.78f, 0f, 0f, 0f, 0f, 0f, 0.85f, 0f, 6f, 0f, 0f, 0f, 1f, 0f)).apply {
        timesAssign(ColorMatrix().apply { setToSaturation(0.55f) })
        timesAssign(ColorMatrix(floatArrayOf(-0.574f, 1.43f, 0.144f, 0f, 0f, 0.426f, 0.43f, 0.144f, 0f, 0f, 0.426f, 1.43f, -0.856f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))) // hue 180°
        timesAssign(ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f))) // invert
    },
)

private val RING = listOf(Color(0xFF8E6CFF), Color(0xFF0A84FF), Color(0xFFFF375F), Color(0xFF30D158), Color(0xFFFF9F0A))

/** Where everyone is: a dark street map zoomed to fit the family, each face pinned with where they are. Tap opens Life360. */
@Composable
internal fun FamilyWidget(w: Dp, h: Dp) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val token = Store.life360Token.value
    val fam by produceState(Life360.last, token) {
        while (token.isNotEmpty()) {
            val wait = try {
                if (System.currentTimeMillis() - Life360.at > 4 * 60_000) {
                    value = withContext(Dispatchers.IO) { Life360.family() }.also { Life360.last = it; Life360.at = System.currentTimeMillis() }
                }
                5 * 60_000L
            } catch (e: Life360.Backoff) { e.seconds * 1000 } catch (_: Life360.Unauthorized) { return@produceState } catch (_: Exception) { 60_000L }
            delay(wait)
        }
    }
    val u = (h / 150).value
    val shape = RoundedCornerShape(h * 0.22f)
    Box(
        Modifier.size(w, h).clip(shape).background(Color(0xFF1B1F26)).border(0.5.dp, Color.White.copy(alpha = 0.14f), shape)
            .clickable {
                if (token.isEmpty()) start(view, Intent(ctx, FamilySignIn::class.java))
                else ctx.packageManager.getLaunchIntentForPackage(LIFE360_PKG)?.let { start(view, it) }
            },
    ) {
        val list = fam
        val pad = Modifier.padding(horizontal = (16 * u).dp, vertical = (12 * u).dp)
        when {
            token.isEmpty() -> Column(pad.align(Alignment.CenterStart)) {
                Text("FAMILY", style = txt(10 * u, FontWeight.Bold, Color(0xFF8E6CFF)))
                Text("Tap to sign in to Life360", style = txt(17 * u, FontWeight.Medium), modifier = Modifier.padding(top = (4 * u).dp))
                Text("on life360.com, once", style = txt(11.5f * u, color = Color.White.copy(alpha = 0.55f)))
            }
            list == null -> Text("Finding everyone…", style = txt(13 * u, color = Color.White.copy(alpha = 0.55f)), modifier = Modifier.align(Alignment.Center))
            else -> FamilyMap(list, w, h, u)
        }
    }
}

@Composable
private fun FamilyMap(list: List<Member>, w: Dp, h: Dp, u: Float) {
    val here = list.filter { it.lat != null && it.lon != null }
    val pin = 40 * u
    val z = fitZoom(here.map { it.lat!! to it.lon!! }, w.value.toDouble(), h.value.toDouble(), pad = pin * 1.1)
    val xy = here.map { project(it.lat!!, it.lon!!, z) }
    // Centre on everyone, nudged down a little so the header has room.
    val cx = if (xy.isEmpty()) 0.0 else (xy.minOf { it.first } + xy.maxOf { it.first }) / 2
    val cy = if (xy.isEmpty()) 0.0 else (xy.minOf { it.second } + xy.maxOf { it.second }) / 2 - 8 * u
    val left = cx - w.value / 2; val top = cy - h.value / 2
    // Tiles from one zoom closer, each drawn at 128 dp, so the map stays sharp on a dense screen.
    val zt = z + 1
    val tiles = (floor(left / 128).toInt()..floor((left + w.value) / 128).toInt()).flatMap { x ->
        (floor(top / 128).toInt()..floor((top + h.value) / 128).toInt()).filter { it in 0 until (1 shl zt) }.map { y -> x to y }
    }
    val loaded by produceState(tiles.associateWith { (x, y) -> Tiles.cached(zt, x, y) }, zt, tiles) {
        tiles.forEach { (x, y) -> if (value[x to y] == null) Tiles.load(zt, x, y)?.let { b -> value = value + ((x to y) to b) } }
    }
    Box(Modifier.fillMaxSize()) {
        if (xy.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
            val k = size.width / w.value // px per map pixel (map pixels are dp)
            loaded.forEach { (t, b) ->
                if (b != null) drawImage(b, dstOffset = IntOffset(((t.first * 128 - left) * k).roundToInt(), ((t.second * 128 - top) * k).roundToInt()),
                    dstSize = IntSize((128 * k).roundToInt() + 1, (128 * k).roundToInt() + 1), colorFilter = DarkMap)
            }
        }
        // Each face, pinned: a ring in their colour, their photo or initial, and a label under it.
        here.forEachIndexed { i, m ->
            val (x, y) = xy[i]
            Column(Modifier.offset((x - left - pin * 1.4).dp, (y - top - pin / 2).dp).width((pin * 2.8f).dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Face(m, pin, RING[i % RING.size], u)
                Text(if (m.driving) m.place.removePrefix("Driving · ") else m.place, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = txt(9.5f * u, FontWeight.SemiBold),
                    modifier = Modifier.padding(top = (3 * u).dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = (6 * u).dp, vertical = (1 * u).dp))
            }
        }
        // Header over a soft shade, the people without a location, and the map's credit.
        Box(Modifier.fillMaxWidth().height((44 * u).dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))))
        val newest = list.maxOfOrNull { it.since } ?: 0L
        Text("FAMILY" + ago(Life360.at / 1000, System.currentTimeMillis() / 1000).let { if (it.isEmpty() || newest == 0L) "" else " · $it ago".replace("now ago", "now") },
            style = txt(10 * u, FontWeight.Bold, Color.White.copy(alpha = 0.85f)), modifier = Modifier.padding(start = (18 * u).dp, top = (14 * u).dp))
        val lost = list.filter { it.lat == null }
        if (lost.isNotEmpty()) Text(lost.joinToString("  ·  ") { "${it.name}: ${it.place}" }, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = txt(9.5f * u, color = Color.White.copy(alpha = 0.75f)),
            modifier = Modifier.align(Alignment.BottomStart).padding(start = (16 * u).dp, bottom = (10 * u).dp).width(w * 0.6f))
        if (here.isEmpty()) Text(if (list.isEmpty()) "No one else in your circle" else "No locations yet", style = txt(13 * u, color = Color.White.copy(alpha = 0.6f)),
            modifier = Modifier.align(Alignment.Center))
        Text("© OpenStreetMap contributors", style = txt(7 * u, color = Color.White.copy(alpha = 0.4f)),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = (16 * u).dp, bottom = (6 * u).dp))
    }
}

@Composable
private fun Face(m: Member, size: Float, ring: Color, u: Float) {
    val pic by produceState<ImageBitmap?>(null, m.avatar) { if (m.avatar.startsWith("http")) value = image(m.avatar) }
    Box(Modifier.size(size.dp).clip(CircleShape).background(Color.White).padding((2.5f * u).dp).clip(CircleShape).background(ring),
        contentAlignment = Alignment.Center) {
        pic?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Text(m.name.take(1).uppercase(), style = txt(size * 0.42f, FontWeight.Bold))
    }
}

internal const val LIFE360_PKG = "com.life360.android.safetymapd"

/** life360.com's own sign-in page. Once it has set its auth cookie, Fluid keeps that token and closes. */
class FamilySignIn : Activity() {
    private val hosts = listOf("https://life360.com", "https://www.life360.com", "https://app.life360.com", "https://intl.life360.com")

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val web = WebView(this).apply {
            setBackgroundColor(AColor.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) { check() }
            }
        }
        CookieManager.getInstance().setAcceptCookie(true)
        setContentView(web)
        web.loadUrl("https://life360.com/login")
        // The site signs in with scripts, often without loading a new page: look for the cookie every second too.
        web.postDelayed(object : Runnable { override fun run() { if (!check()) web.postDelayed(this, 1000) } }, 1000)
    }

    private fun check(): Boolean {
        if (isFinishing) return true
        val token = hosts.firstNotNullOfOrNull { h ->
            CookieManager.getInstance().getCookie(h)?.split(";")?.map { it.trim() }
                ?.firstOrNull { it.startsWith("LIFE360_AUTH_TOKEN=") }?.substringAfter("=")?.takeIf { it.isNotBlank() }
        } ?: return false
        Store.life360Token.value = token
        Store.life360Circles.value = ""
        Store.life360Me.value = ""
        finish()
        return true
    }
}
