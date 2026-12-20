package app.fluid.launcher

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.provider.AlarmClock
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume

/** A notification-borne message: Slack's channel or sender as [title], the message as [text]. */
data class Msg(val title: String, val text: String, val time: Long)

/** Messages read off notifications by DotService. */
object Inbox {
    var slack by mutableStateOf<List<Msg>>(emptyList())
}

internal val Shade = Shadow(Color(0x88000000), androidx.compose.ui.geometry.Offset(0f, 1f), 6f)
internal fun txt(size: Float, weight: FontWeight = FontWeight.Normal, color: Color = Color.White) =
    TextStyle(color = color, fontSize = size.sp, fontWeight = weight, shadow = Shade)

internal fun appKey(label: String) = Apps.all.firstOrNull { it.label.equals(label, ignoreCase = true) }?.key

// ---------- Raaga: now playing, on faint glass ----------

@Composable
internal fun MusicWidget(w: Dp, h: Dp) {
    val view = LocalView.current
    val t = Media.track
    val u = (h / 150).value
    val raaga = appKey("Raaga")
    val shape = RoundedCornerShape(h * 0.22f)
    Row(
        Modifier.size(w, h).clip(shape).background(Color.White.copy(alpha = 0.07f)).border(0.5.dp, Color.White.copy(alpha = 0.2f), shape)
            .clickable { if (t != null) Media.open(view) else raaga?.let { Apps.launch(view, it, null) } }
            .padding((16 * u).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(h - (32 * u).dp).clip(RoundedCornerShape((14 * u).dp)).background(Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
            val art = t?.art
            if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else raaga?.let { IosIcon(it, h * 0.4f, h * 0.4f, Modifier) }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = (16 * u).dp)) {
            Text(t?.title ?: "Not playing", style = txt(17 * u, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t?.artist?.ifBlank { null } ?: "Raaga", style = txt(14 * u, color = Color.White.copy(alpha = 0.7f)), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Ctrl(R.drawable.ic_prev, 26 * u) { Media.prev() }
                Ctrl(if (t?.playing == true) R.drawable.ic_pause else R.drawable.ic_play, 34 * u) {
                    if (t != null) Media.playPause() else raaga?.let { Apps.launch(view, it, null) }
                }
                Ctrl(R.drawable.ic_next, 26 * u) { Media.next() }
            }
        }
    }
}

@Composable
private fun Ctrl(icon: Int, size: Float, onClick: () -> Unit) =
    Icon(painterResource(icon), null, tint = Color.White, modifier = Modifier.clip(CircleShape).clickable(onClick = onClick).padding(6.dp).size(size.dp))

// ---------- Slack: latest unread messages ----------

@Composable
internal fun SlackWidget(w: Dp, h: Dp) {
    val view = LocalView.current
    val msgs = Inbox.slack
    val u = (h / 150).value
    val slack = appKey("Slack")
    Column(
        Modifier.size(w, h).clip(RoundedCornerShape(h * 0.22f)).background(Color.Black.copy(alpha = 0.35f))
            .clickable { slack?.let { Apps.launch(view, it, null) } }.padding((14 * u).dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            slack?.let { IosIcon(it, (22 * u).dp, (22 * u).dp, Modifier) }
            Text("Slack", style = txt(15 * u, FontWeight.SemiBold), modifier = Modifier.padding(start = (8 * u).dp))
            Text(if (msgs.isEmpty()) "" else "  ·  ${msgs.size} unread", style = txt(13 * u, color = Color.White.copy(alpha = 0.6f)))
        }
        Spacer(Modifier.height((8 * u).dp))
        if (msgs.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("All caught up", style = txt(15 * u, color = Color.White.copy(alpha = 0.6f)))
        } else msgs.take(2).forEach { m ->
            Row(Modifier.fillMaxWidth().padding(vertical = (3 * u).dp)) {
                Column(Modifier.weight(1f)) {
                    Text(m.title, style = txt(14 * u, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(m.text, style = txt(13 * u, color = Color.White.copy(alpha = 0.75f)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(DateUtils.getRelativeTimeSpanString(m.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString(),
                    style = txt(11 * u, color = Color.White.copy(alpha = 0.5f)), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

// ---------- Clock + next alarm ----------

@Composable
internal fun ClockWidget(side: Dp) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val now by produceState(System.currentTimeMillis()) {
        while (true) { delay(60_000 - value % 60_000); value = System.currentTimeMillis() }
    }
    val alarm = remember(now) { (ctx.getSystemService(AlarmManager::class.java)).nextAlarmClock?.triggerTime }
    val u = (side / 150).value
    val time = DateFormat.getTimeFormat(ctx).format(now).replace(Regex("\\s?[AaPp]\\.?[Mm]\\.?$"), "")
    Column(
        Modifier.size(side).clip(RoundedCornerShape(side * 0.22f)).background(Color.Black.copy(alpha = 0.35f))
            .clickable { openClock(view) }.padding((16 * u).dp),
    ) {
        Text(DateFormat.format("EEE d", now).toString().uppercase(), style = txt(13 * u, FontWeight.Bold, Color(0xFFFF9F0A)))
        Text(time, style = txt(44 * u, FontWeight.Light), maxLines = 1)
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_alarm), null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size((14 * u).dp))
            val label = alarm?.let { (if (it - now > 86_400_000) DateFormat.format("EEE ", it) else "").toString() + DateFormat.getTimeFormat(ctx).format(it) } ?: "No alarm"
            Text(label, style = txt(13 * u, FontWeight.Medium, Color.White.copy(alpha = 0.8f)), maxLines = 1, modifier = Modifier.padding(start = (5 * u).dp))
        }
    }
}

// ---------- Weather (Open-Meteo, no key) ----------

/** [hours]: the next 13 hourly temperatures from now; [rain]: the highest chance of rain among them (%); [rise]/[set]: "7:24". */
internal data class Weather(val city: String, val temp: Int, val code: Int, val hi: Int, val lo: Int, val at: Long,
    val hours: List<Float> = emptyList(), val rain: Int = 0, val rise: String = "", val set: String = "",
    val riseMin: Int = -1, val setMin: Int = -1)

private object WeatherCache { var last: Weather? = null }

/** The forecast where you are, fetched at most every 30 minutes and shared by every weather widget. */
@Composable
internal fun weather(allowed: Boolean): State<Weather?> {
    val ctx = LocalContext.current
    return produceState(WeatherCache.last, allowed) {
        while (allowed) {
            val fresh = WeatherCache.last?.takeIf { System.currentTimeMillis() - it.at < 30 * 60_000 && it.hours.isNotEmpty() && it.riseMin >= 0 }
            val got = fresh ?: withContext(Dispatchers.IO) { runCatching { fetch(ctx) }.getOrNull() }?.also { WeatherCache.last = it }
            value = got ?: value
            delay(if (got == null) 60_000L else 30 * 60_000L) // no location or network yet: try again in a minute
        }
    }
}

private suspend fun location(ctx: Context): Location? {
    val lm = ctx.getSystemService(LocationManager::class.java)
    for (p in listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER))
        runCatching { lm.getLastKnownLocation(p) }.getOrNull()?.let { return it }
    return runCatching {
        suspendCancellableCoroutine<Location?> { c -> lm.getCurrentLocation(LocationManager.NETWORK_PROVIDER, null, ctx.mainExecutor) { c.resume(it) } }
    }.getOrNull()
}

private suspend fun fetch(ctx: Context): Weather? {
    val loc = location(ctx) ?: return null
    // ponytail: two decimals (~1 km) is all a forecast needs, so the exact position never leaves the phone.
    val lat = "%.2f".format(Locale.US, loc.latitude)
    val lon = "%.2f".format(Locale.US, loc.longitude)
    val f = Locale.getDefault().country in setOf("US", "LR", "MM")
    val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code" +
        "&hourly=temperature_2m,precipitation_probability&forecast_hours=13" +
        "&daily=temperature_2m_max,temperature_2m_min,sunrise,sunset&forecast_days=1&timezone=auto" + if (f) "&temperature_unit=fahrenheit" else ""
    val body = (URL(url).openConnection() as HttpURLConnection).run {
        connectTimeout = 8000; readTimeout = 8000
        try { inputStream.bufferedReader().readText() } finally { disconnect() }
    }
    val j = JSONObject(body)
    val cur = j.getJSONObject("current")
    val daily = j.getJSONObject("daily")
    @Suppress("DEPRECATION")
    val city = runCatching { Geocoder(ctx).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()?.locality }.getOrNull() ?: "Here"
    val hourly = j.getJSONObject("hourly")
    val temps = hourly.getJSONArray("temperature_2m").let { a -> List(a.length()) { a.getDouble(it).toFloat() } }
    val rain = hourly.getJSONArray("precipitation_probability").let { a -> (0 until a.length()).maxOfOrNull { a.optInt(it) } ?: 0 }
    fun clock(key: String) = daily.getJSONArray(key).getString(0).substringAfter('T').let { t -> // "07:24" -> "7:24" (24h if the phone is)
        if (DateFormat.is24HourFormat(ctx)) t else "${(t.take(2).toInt() + 11) % 12 + 1}${t.drop(2)}" }
    return Weather(city, cur.getDouble("temperature_2m").toInt(), cur.getInt("weather_code"),
        daily.getJSONArray("temperature_2m_max").getDouble(0).toInt(), daily.getJSONArray("temperature_2m_min").getDouble(0).toInt(), System.currentTimeMillis(),
        temps, rain, clock("sunrise"), clock("sunset"),
        minutesOf(daily.getJSONArray("sunrise").getString(0).substringAfter('T')), minutesOf(daily.getJSONArray("sunset").getString(0).substringAfter('T')))
}

/** WMO weather codes, as Open-Meteo reports them. */
internal fun condition(code: Int) = when (code) {
    0 -> "Clear"
    1, 2 -> "Partly Cloudy"
    3 -> "Cloudy"
    45, 48 -> "Fog"
    in 51..57 -> "Drizzle"
    in 61..67, in 80..82 -> "Rain"
    in 71..77, 85, 86 -> "Snow"
    in 95..99 -> "Thunderstorms"
    else -> "—"
}

// ---------- Screen Time ----------

@Composable
internal fun ScreenTimeWidget(w: Dp, h: Dp) {
    val ctx = LocalContext.current
    val view = LocalView.current
    var allowed by remember { mutableStateOf(ScreenTime.allowed(ctx)) }
    // Usage access is granted in Settings, not by a dialog: look again whenever Fluid comes back to the front.
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, ev -> if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME) allowed = ScreenTime.allowed(ctx) }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    val day by produceState<ScreenTime.Day?>(null, allowed) {
        while (allowed) { value = withContext(Dispatchers.IO) { runCatching { ScreenTime.today(ctx) }.getOrNull() }; delay(5 * 60_000L) }
    }
    val u = (h / 150).value
    Column(
        Modifier.size(w, h).clip(RoundedCornerShape(h * 0.22f)).background(Color.Black.copy(alpha = 0.35f))
            .clickable {
                if (!allowed) start(view, Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS))
                else (ctx.packageManager.getLaunchIntentForPackage("com.samsung.android.forest")
                    ?: ctx.packageManager.getLaunchIntentForPackage("com.google.android.apps.wellbeing"))?.let { start(view, it) }
            }
            .padding((14 * u).dp),
    ) {
        val d = day
        Row(verticalAlignment = Alignment.Bottom) {
            Text("Screen Time", style = txt(15 * u, FontWeight.SemiBold))
            if (d != null) Text("  ${ScreenTime.format(d.total)}", style = txt(15 * u, FontWeight.SemiBold, Color(0xFF64D2FF)))
        }
        if (!allowed || d == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(if (!allowed) "Tap, then turn on Fluid to see today's screen time" else "Loading…",
                    style = txt(14 * u, color = Color.White.copy(alpha = 0.7f)))
            }
            return@Column
        }
        // Bars by hour, scaled to the busiest hour (an hour is at most 60 minutes).
        val peak = (d.hours.maxOrNull() ?: 0L).coerceAtLeast(10 * 60_000L)
        val nowHour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        androidx.compose.foundation.Canvas(Modifier.weight(1f).fillMaxWidth().padding(vertical = (8 * u).dp)) {
            val slot = size.width / 24
            d.hours.forEachIndexed { i, ms ->
                val bh = (size.height * ms / peak).coerceAtLeast(if (i <= nowHour) 2f else 0f)
                drawRoundRect(
                    if (i == nowHour) Color(0xFF64D2FF) else Color(0xFF64D2FF).copy(alpha = 0.6f),
                    topLeft = androidx.compose.ui.geometry.Offset(i * slot + slot * 0.18f, size.height - bh),
                    size = androidx.compose.ui.geometry.Size(slot * 0.64f, bh),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(slot * 0.3f),
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((12 * u).dp), verticalAlignment = Alignment.CenterVertically) {
            d.top.forEach { (pkg, ms) ->
                val key = Apps.all.firstOrNull { it.component.packageName == pkg }?.key
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (key != null) IosIcon(key, (20 * u).dp, (20 * u).dp, Modifier)
                    Text(ScreenTime.format(ms), style = txt(13 * u, FontWeight.Medium), modifier = Modifier.padding(start = (5 * u).dp))
                }
            }
        }
    }
}

// ---------- Lumen quote: the next line on every tap ----------

private data class Line(val text: String, val who: String, val film: String, val villain: Boolean)

private var lines: List<Line>? = null

private fun lines(ctx: Context) = lines ?: ctx.assets.open("lumen-quotes.tsv").bufferedReader().readLines()
    .mapNotNull { l -> l.split('\t').takeIf { it.size == 4 }?.let { Line(it[1], it[2], it[3], it[0] == "v") } }
    .also { lines = it }

@Composable
internal fun QuoteWidget(w: Dp, h: Dp) {
    val ctx = LocalContext.current
    val all = remember { lines(ctx) }
    if (all.isEmpty()) return
    // Store.quote counts taps; a fixed shuffle maps them to lines, so every line shows once before any repeats.
    val order = remember(all.size) { all.indices.shuffled(kotlin.random.Random(7)) }
    val i = order[Store.quote.value.mod(all.size)]
    val u = (h / 150).value
    Box(
        Modifier.size(w, h).clip(RoundedCornerShape(h * 0.22f)).background(Color.Black.copy(alpha = 0.35f))
            .clickable(androidx.compose.foundation.interaction.MutableInteractionSource(), null) {
                Store.quote.value = Store.quote.value + 1
            }
            .padding(horizontal = (18 * u).dp, vertical = (14 * u).dp),
    ) {
        androidx.compose.animation.Crossfade(i, animationSpec = androidx.compose.animation.core.tween(350), label = "quote") { k ->
            val q = all[k]
            val size = when { q.text.length < 50 -> 21f; q.text.length < 100 -> 17f; q.text.length < 160 -> 14.5f; else -> 12.5f } * u
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Text("\u201C${q.text}\u201D", style = txt(size, FontWeight.Medium), maxLines = 5, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height((8 * u).dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size((6 * u).dp).clip(CircleShape).background(if (q.villain) Color(0xFFFF453A) else Color(0xFF64D2FF)))
                    Text("  ${q.who} · ${q.film}", style = txt(12.5f * u, color = Color.White.copy(alpha = 0.65f)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
