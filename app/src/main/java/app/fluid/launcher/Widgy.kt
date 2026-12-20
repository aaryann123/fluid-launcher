package app.fluid.launcher

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.CalendarContract
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Widgy-style widgets: terminal stats, big date, today's timeline, the year in dots, rings, the forecast curve.

/** Today's index in the year (0-based) and how many days the year has. */
fun yearDots(c: Calendar) = c.get(Calendar.DAY_OF_YEAR) - 1 to c.getActualMaximum(Calendar.DAY_OF_YEAR)
fun dayFraction(c: Calendar) = (c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)) / 1440f
fun monthFraction(c: Calendar) = (c.get(Calendar.DAY_OF_MONTH) - 1 + dayFraction(c)) / c.getActualMaximum(Calendar.DAY_OF_MONTH)
fun bar(f: Float, n: Int = 10) = (f.coerceIn(0f, 1f) * n).roundToInt().let { "█".repeat(it) + "░".repeat(n - it) }
/** Where [t] falls between [start] and [end], 0–1. */
fun along(t: Long, start: Long, end: Long) = ((t - start).toFloat() / (end - start)).coerceIn(0f, 1f)
fun uptime(ms: Long): String {
    val m = ms / 60_000; val h = m / 60; val d = h / 24
    return if (d > 0) "${d}d ${h % 24}h" else "${h}h ${m % 60}m"
}

private val Dim = Color.White.copy(alpha = 0.55f)
private val Red = Color(0xFFFF453A)
private fun Modifier.card(w: Dp, h: Dp, bg: Color = Color.Black.copy(alpha = 0.35f)) = size(w, h).clip(RoundedCornerShape(h * 0.22f)).background(bg)
private fun Modifier.glass(w: Dp, h: Dp) = card(w, h, Color.White.copy(alpha = 0.07f)).border(0.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(h * 0.22f))

@Composable
private fun minute() = produceState(System.currentTimeMillis()) {
    while (true) { delay(60_000 - value % 60_000); value = System.currentTimeMillis() }
}

private fun cal(t: Long) = Calendar.getInstance().apply { timeInMillis = t }

private fun openCalendar(view: android.view.View, t: Long) =
    start(view, Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(t.toString()).build()))

@Composable
private fun calendarAccess(): Pair<Boolean, () -> Unit> {
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(Agenda.allowed(ctx)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    return allowed to { ask.launch(Manifest.permission.READ_CALENDAR) }
}

// ---------- Terminal: phone stats as a shell prompt ----------

private data class Stats(val bat: Int, val diskUsed: Long, val disk: Long, val memUsed: Long, val mem: Long, val screen: Long?, val net: String, val up: Long)

private fun stats(ctx: Context): Stats {
    val fs = StatFs(Environment.getDataDirectory().path)
    val mi = ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
    val cm = ctx.getSystemService(ConnectivityManager::class.java)
    val caps = cm.getNetworkCapabilities(cm.activeNetwork)
    val net = when {
        caps == null -> "offline"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi · ${caps.linkDownstreamBandwidthKbps / 1000} Mb/s"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell · ${caps.linkDownstreamBandwidthKbps / 1000} Mb/s"
        else -> "online"
    }
    val screen = if (ScreenTime.allowed(ctx)) runCatching { ScreenTime.today(ctx).total }.getOrNull() else null
    return Stats(battery(ctx).first, fs.totalBytes - fs.availableBytes, fs.totalBytes, mi.totalMem - mi.availMem, mi.totalMem, screen, net, SystemClock.elapsedRealtime())
}

@Composable
internal fun TerminalWidget(side: Dp) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val s by produceState<Stats?>(null) {
        while (true) { value = withContext(Dispatchers.IO) { runCatching { stats(ctx) }.getOrNull() } ?: value; delay(60_000L) }
    }
    val u = (side / 150).value
    val mono = TextStyle(color = Color.White, fontFamily = FontFamily.Monospace, fontSize = (9.5f * u).sp, lineHeight = (14.5f * u).sp)
    val green = Color(0xFF7CFC9A)
    val cursor by rememberInfiniteTransition(label = "cursor")
        .animateFloat(1f, 0f, infiniteRepeatable(tween(1060, easing = Easing { if (it < 0.5f) 0f else 1f }), RepeatMode.Restart), label = "blink")
    @Composable fun line(label: String, value: String) = Text(buildAnnotatedString {
        withStyle(SpanStyle(Dim)) { append("$label ") }; append(value)
    }, style = mono, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
    Column(Modifier.card(side, side, Color.Black.copy(alpha = 0.55f)).clickable { start(view, Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) }.padding((13 * u).dp)) {
        Text(buildAnnotatedString {
            withStyle(SpanStyle(green)) { append("fluid") }; withStyle(SpanStyle(Dim)) { append(" ~ ") }; withStyle(SpanStyle(green)) { append("$ status") }
        }, style = mono, maxLines = 1)
        s?.let { x ->
            val g = 1e9 // storage as the phone's box counts it
            line("bat ", "${bar(x.bat / 100f, 6)} ${x.bat}%")
            line("disk", "${bar(x.diskUsed.toFloat() / x.disk, 6)} ${(x.diskUsed / g).roundToInt()}/${(x.disk / g).roundToInt()}G")
            line("mem ", "${bar(x.memUsed.toFloat() / x.mem, 6)} ${"%.1f".format(x.memUsed / g)}/${(x.mem / g).roundToInt()}G")
            line("scr ", x.screen?.let(ScreenTime::format) ?: "—")
            line("net ", x.net)
            line("up  ", uptime(x.up))
        }
        Text(buildAnnotatedString {
            withStyle(SpanStyle(green)) { append("$ ") }; withStyle(SpanStyle(background = Color.White.copy(alpha = cursor))) { append(" ") }
        }, style = mono)
    }
}

// ---------- Big date: the day in red, a huge thin date, the month's progress, what's next ----------

@Composable
internal fun BigDateWidget(side: Dp) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val now by minute()
    val (allowed, ask) = calendarAccess()
    val next by produceState<Event?>(null, now, allowed) {
        value = if (!allowed) null else withContext(Dispatchers.IO) { Agenda.next(ctx, now, 1).firstOrNull() }
    }
    val c = cal(now)
    val f = monthFraction(c)
    val u = (side / 150).value
    Column(Modifier.glass(side, side).clickable { if (!allowed) ask() else openCalendar(view, now) }.padding((15 * u).dp)) {
        Text(SimpleDateFormat("EEEE", Locale.getDefault()).format(now).uppercase(), style = txt(11.5f * u, FontWeight.SemiBold, Red).copy(letterSpacing = 0.15.em), maxLines = 1)
        Text("${c.get(Calendar.DAY_OF_MONTH)}", style = txt(50 * u, FontWeight.ExtraLight).copy(lineHeight = (54 * u).sp), maxLines = 1)
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth()) {
            Text(SimpleDateFormat("MMMM", Locale.getDefault()).format(now), style = txt(11.5f * u, FontWeight.Medium))
            Spacer(Modifier.weight(1f))
            Text("${(f * 100).roundToInt()}%", style = txt(11.5f * u, color = Dim))
        }
        Spacer(Modifier.height((5 * u).dp))
        Box(Modifier.fillMaxWidth().height((4 * u).dp).clip(CircleShape).background(Color.White.copy(alpha = 0.15f))) {
            Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(CircleShape).background(Color.White))
        }
        Spacer(Modifier.height((7 * u).dp))
        val e = next
        Text(when {
            !allowed -> "Tap to show your next event"
            e == null -> "Nothing coming up"
            else -> "Next · ${e.title}, ${eventWhen(e.begin, now, DateFormat.is24HourFormat(ctx))}"
        }, style = txt(10.5f * u, color = Dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------- Today: events along a 6 AM – midnight line, with a red "now" marker ----------

private val EventColors = listOf(Color(0xFF0A84FF), Color(0xFFBF5AF2), Color(0xFFFF9F0A), Color(0xFF30D158))

@Composable
internal fun TimelineWidget(w: Dp, h: Dp) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val now by minute()
    val (allowed, ask) = calendarAccess()
    val from = cal(now).apply { set(Calendar.HOUR_OF_DAY, 6); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    val to = from + 18 * 3_600_000L
    val events by produceState(emptyList<Event>(), now, allowed) {
        value = if (!allowed) emptyList() else withContext(Dispatchers.IO) { Agenda.next(ctx, from, 8, to) }
    }
    val h24 = DateFormat.is24HourFormat(ctx)
    val u = (h / 150).value
    Column(Modifier.card(w, h).clickable { if (!allowed) ask() else openCalendar(view, now) }.padding((14 * u).dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("Today", style = txt(15 * u, FontWeight.SemiBold))
            Spacer(Modifier.weight(1f))
            Text(when { !allowed -> "Tap to show events"; events.isEmpty() -> "No events"; events.size == 1 -> "1 event"; else -> "${events.size} events" },
                style = txt(12 * u, color = Dim))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = (6 * u).dp)) {
            val labelH = (14 * u).dp
            val area = maxHeight - labelH
            val blockH = area * 0.42f
            // ponytail: two lanes, an event that overlaps the one before drops to the other; three-way overlaps draw over each other
            var lane = 0; var lastEnd = 0L
            val lanes = events.map { e -> (if (e.begin < lastEnd) 1 - lane else 0).also { lane = it; lastEnd = maxOf(lastEnd, e.end) } }
            val twoLanes = lanes.any { it == 1 }
            val gap = (4 * u).dp
            Box(Modifier.offset(y = area / 2).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.15f)))
            events.forEachIndexed { i, e ->
                val x = maxWidth * along(e.begin, from, to)
                val bw = (maxWidth * (along(e.end, from, to) - along(e.begin, from, to))).coerceAtLeast((44 * u).dp).coerceAtMost(maxWidth - x)
                val y = if (twoLanes) area / 2 - blockH - gap / 2 + (blockH + gap) * lanes[i] else area / 2 - blockH / 2
                Column(Modifier.offset(x, y).width(bw).height(blockH).clip(RoundedCornerShape((9 * u).dp)).background(EventColors[i % EventColors.size])
                    .padding(horizontal = (7 * u).dp, vertical = (3 * u).dp), verticalArrangement = Arrangement.Center) {
                    Text(e.title, style = txt(11 * u, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (blockH > (30 * u).dp) Text(DateFormat.getTimeFormat(ctx).format(e.begin), style = txt(10 * u, color = Color.White.copy(alpha = 0.8f)), maxLines = 1)
                }
            }
            if (now in from..to) {
                val x = maxWidth * along(now, from, to)
                Box(Modifier.offset(x - 1.dp, 0.dp).width(2.dp).height(area).background(Red))
                Box(Modifier.offset(x - (4 * u).dp, 0.dp).size((8 * u).dp).clip(CircleShape).background(Red))
            }
            Row(Modifier.align(Alignment.BottomStart).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                (6..24 step 3).forEach { hr -> Text(hourLabel(hr % 24, h24), style = txt(10 * u, color = Dim)) }
            }
        }
    }
}

private fun hourLabel(hr: Int, h24: Boolean) = if (h24) "$hr" else "${(hr + 11) % 12 + 1}${if (hr < 12) "a" else "p"}"

// ---------- The year in dots: one per day, today in red ----------

@Composable
internal fun YearWidget(side: Dp) {
    val now by minute()
    val c = cal(now)
    val (today, total) = yearDots(c)
    val u = (side / 150).value
    Column(Modifier.glass(side, side).padding((14 * u).dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("${c.get(Calendar.YEAR)}", style = txt(20 * u, FontWeight.SemiBold))
            Spacer(Modifier.weight(1f))
            Text("${total - today - 1} left · ${((today + 1) * 100f / total).roundToInt()}%", style = txt(10.5f * u, color = Dim))
        }
        Spacer(Modifier.height((10 * u).dp))
        Canvas(Modifier.weight(1f).fillMaxWidth()) {
            val cols = ceil(sqrt(total * size.width / size.height)).toInt()
            val rows = ceil(total / cols.toFloat()).toInt()
            val cell = min(size.width / cols, size.height / rows)
            val x0 = (size.width - cell * cols) / 2
            for (i in 0 until total) drawCircle(
                when { i < today -> Color.White.copy(alpha = 0.85f); i == today -> Red; else -> Color.White.copy(alpha = 0.15f) },
                cell * 0.32f, Offset(x0 + (i % cols) * cell + cell / 2, (i / cols) * cell + cell / 2),
            )
        }
    }
}

// ---------- Rings: battery, how much of the day has gone, screen time against a goal ----------

private const val SCREEN_GOAL = 8 * 3_600_000L // ponytail: fixed 8h goal; a setting if anyone wants another

@Composable
internal fun RingsWidget(side: Dp) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val now by minute()
    val bat = remember(now) { battery(ctx).first }
    val stAllowed = remember(now) { ScreenTime.allowed(ctx) }
    val screen by produceState<Long?>(null, stAllowed) {
        while (stAllowed) { value = withContext(Dispatchers.IO) { runCatching { ScreenTime.today(ctx).total }.getOrNull() }; delay(5 * 60_000L) }
    }
    val day = dayFraction(cal(now))
    val rings = listOf(Color(0xFFFF375F) to bat / 100f, Color(0xFF30D158) to day, Color(0xFF64D2FF) to (screen ?: 0L).toFloat() / SCREEN_GOAL)
    val u = (side / 150).value
    Column(Modifier.glass(side, side).clickable { if (!stAllowed) start(view, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }.padding((14 * u).dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.weight(1f).aspectRatio(1f)) {
            val sw = size.minDimension * 0.1f
            rings.forEachIndexed { i, (color, f) ->
                val inset = sw / 2 + i * sw * 1.35f
                val tl = Offset(inset, inset)
                val sz = Size(size.width - inset * 2, size.height - inset * 2)
                drawArc(color.copy(alpha = 0.25f), 0f, 360f, false, tl, sz, style = Stroke(sw))
                drawArc(color, -90f, 360f * f.coerceIn(0f, 1f), false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
            }
        }
        Spacer(Modifier.height((8 * u).dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("$bat%", "${(day * 100).roundToInt()}%", screen?.let(ScreenTime::format) ?: "—").forEachIndexed { i, v ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size((6 * u).dp).clip(CircleShape).background(rings[i].first))
                    Text(" $v", style = txt(11 * u, FontWeight.Medium), maxLines = 1)
                }
            }
        }
    }
}

// ---------- Forecast: now, then the temperature curve through the next 12 hours ----------

@Composable
internal fun ForecastWidget(w: Dp, h: Dp) {
    val ctx = LocalContext.current
    val view = LocalView.current
    var allowed by remember { mutableStateOf(ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val wx by weather(allowed)
    val u = (h / 150).value
    Column(Modifier.card(w, h).clickable { if (!allowed) ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) else appKey("Weather")?.let { Apps.launch(view, it, null) } }
        .padding(horizontal = (16 * u).dp, vertical = (14 * u).dp)) {
        val x = wx
        if (!allowed || x == null) {
            Text("Forecast", style = txt(15 * u, FontWeight.SemiBold))
            Spacer(Modifier.weight(1f))
            Text(if (!allowed) "Tap to show the forecast where you are" else "Loading…", style = txt(13 * u, color = Dim))
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${x.temp}°", style = txt(38 * u, FontWeight.ExtraLight))
            Column(Modifier.padding(start = (10 * u).dp).weight(1f)) {
                Text(x.city, style = txt(13 * u, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${condition(x.code)} · H ${x.hi}° L ${x.lo}°", style = txt(11 * u, color = Dim), maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                listOf("Sunrise ${x.rise}", "Sunset ${x.set}", "Rain ${x.rain}%").forEach { Text(it, style = txt(10.5f * u, color = Dim), maxLines = 1) }
            }
        }
        val t = x.hours
        Canvas(Modifier.weight(1f).fillMaxWidth().padding(vertical = (6 * u).dp)) {
            if (t.size < 2) return@Canvas
            val lo = t.min(); val span = (t.max() - lo).coerceAtLeast(1f)
            fun pt(i: Int) = Offset(size.width * i / (t.size - 1), size.height * (0.1f + 0.8f * (1 - (t[i] - lo) / span)))
            val path = Path().apply {
                moveTo(pt(0).x, pt(0).y)
                for (i in 1 until t.size) { val a = pt(i - 1); val b = pt(i); val mx = (a.x + b.x) / 2; cubicTo(mx, a.y, mx, b.y, b.x, b.y) }
            }
            drawPath(path, Color.White, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            drawCircle(Color(0xFFFFD60A), 4.5.dp.toPx(), pt(0))
        }
        val hr = cal(x.at).get(Calendar.HOUR_OF_DAY)
        val h24 = DateFormat.is24HourFormat(ctx)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            (0..12 step 3).forEach { k -> Text(if (k == 0) "Now" else hourLabel((hr + k) % 24, h24), style = txt(10 * u, color = Dim)) }
        }
    }
}
