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
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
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
    // Hold the hourly line and slide: the sky and the numbers play that hour's weather. -1 = now.
    var at by remember { mutableIntStateOf(-1) }
    val x = wx
    val f = fahrenheit()
    Box(Modifier.size(w, h).clip(RoundedCornerShape(h * 0.22f)).background(Color.Black.copy(alpha = 0.35f))) {
        if (allowed && x != null) {
            val i = at.coerceAtMost(x.hours.lastIndex)
            val temp = if (i > 0) x.hours[i].roundToInt() else x.temp
            val celsius = if (f) (temp - 32) * 5 / 9f else temp.toFloat()
            val scene = if (i > 0 && i < x.hourCodes.size)
                sceneOf(x.hourCodes[i], celsius, x.hourCloud.getOrElse(i) { 0 }, x.hourWind.getOrElse(i) { 0f }, x.hourDay.getOrElse(i) { true })
            else sceneOf(x.code, celsius, x.cloud, x.wind, x.day)
            val c = cal(x.at)
            val m = (c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE) + 60 * i.coerceAtLeast(0)) % 1440
            LivingSky(scene, golden(m, x.riseMin, x.setMin), Modifier.matchParentSize())
        }
        ForecastFace(x, allowed, at, f, u, ask, view, ctx) { at = it }
    }
}

private val Lift = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, 1f), 6f)
private fun sky(size: Float, weight: FontWeight = FontWeight.Normal, alpha: Float = 1f) = txt(size, weight, Color.White.copy(alpha = alpha)).copy(shadow = Lift)

@Composable
private fun ForecastFace(x: Weather?, allowed: Boolean, at: Int, f: Boolean, u: Float,
                         ask: androidx.activity.compose.ManagedActivityResultLauncher<String, Boolean>, view: android.view.View, ctx: android.content.Context, scrub: (Int) -> Unit) {
    Column(Modifier.fillMaxSize().clickable { if (!allowed) ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) else appKey("Weather")?.let { Apps.launch(view, it, null) } }
        .padding(horizontal = (16 * u).dp, vertical = (14 * u).dp)) {
        if (!allowed || x == null) {
            Text("Forecast", style = txt(15 * u, FontWeight.SemiBold))
            Spacer(Modifier.weight(1f))
            Text(if (!allowed) "Tap to show the forecast where you are" else "Loading…", style = txt(13 * u, color = Dim))
            return@Column
        }
        val i = at.coerceAtMost(x.hours.lastIndex)
        val hr = cal(x.at).get(Calendar.HOUR_OF_DAY)
        val h24 = DateFormat.is24HourFormat(ctx)
        val temp = if (i > 0) x.hours[i].roundToInt() else x.temp
        val code = if (i > 0) x.hourCodes.getOrElse(i) { x.code } else x.code
        fun c(t: Int) = otherUnit(t, f).dropLast(1) // "16°", the unit is shown once, under the big number
        Row(verticalAlignment = Alignment.CenterVertically) {
            // The big reading, with the other unit tucked under it.
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$temp°", style = sky(38 * u, FontWeight.ExtraLight).copy(lineHeight = (40 * u).sp))
                Text(otherUnit(temp, f), style = sky(11 * u, FontWeight.Medium, 0.8f))
            }
            Column(Modifier.padding(start = (12 * u).dp).weight(1f)) {
                Text(x.city, style = sky(13 * u, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(condition(code) + if (i > 0) " · ${hourLabel((hr + i) % 24, h24)}" else "", style = sky(11 * u, alpha = 0.85f), maxLines = 1)
                Text(buildAnnotatedString {
                    append("H ${x.hi}° "); withStyle(SpanStyle(color = Color.White.copy(alpha = 0.6f))) { append("(${c(x.hi)})") }
                    append("  L ${x.lo}° "); withStyle(SpanStyle(color = Color.White.copy(alpha = 0.6f))) { append("(${c(x.lo)})") }
                }, style = sky(11 * u, alpha = 0.85f), maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                listOf("Sunrise ${x.rise}", "Sunset ${x.set}", "Rain ${x.rain}%").forEach { Text(it, style = sky(10.5f * u, alpha = 0.85f), maxLines = 1) }
            }
        }
        val t = x.hours
        Canvas(Modifier.weight(1f).fillMaxWidth().padding(vertical = (6 * u).dp).pointerInput(t.size) {
            fun idx(px: Float) = ((px / size.width) * (t.size - 1)).roundToInt().coerceIn(0, (t.size - 1).coerceAtLeast(0))
            detectDragGesturesAfterLongPress(
                onDragStart = { scrub(idx(it.x)) },
                onDrag = { ch, _ -> ch.consume(); scrub(idx(ch.position.x)) },
                onDragEnd = { scrub(-1) }, onDragCancel = { scrub(-1) },
            )
        }) {
            if (t.size < 2) return@Canvas
            val lo = t.min(); val span = (t.max() - lo).coerceAtLeast(1f)
            fun pt(k: Int) = Offset(size.width * k / (t.size - 1), size.height * (0.1f + 0.8f * (1 - (t[k] - lo) / span)))
            val path = Path().apply {
                moveTo(pt(0).x, pt(0).y)
                for (k in 1 until t.size) { val a = pt(k - 1); val b = pt(k); val mx = (a.x + b.x) / 2; cubicTo(mx, a.y, mx, b.y, b.x, b.y) }
            }
            drawPath(path, Color.White, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            val dot = pt(i.coerceAtLeast(0))
            if (i > 0) drawLine(Color.White.copy(alpha = 0.4f), Offset(dot.x, 0f), Offset(dot.x, size.height), 1.dp.toPx())
            drawCircle(Color(0xFFFFD60A), 4.5.dp.toPx(), dot)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            (0..12 step 3).forEach { k -> Text(if (k == 0) "Now" else hourLabel((hr + k) % 24, h24), style = sky(10 * u, alpha = 0.75f)) }
        }
    }
}

// ---------- Sun arc: where the sun is in today's sky ----------

/** "07:14" -> 434, or -1. */
internal fun minutesOf(hhmm: String): Int = runCatching { hhmm.substringBefore(':').toInt() * 60 + hhmm.substringAfter(':').take(2).toInt() }.getOrDefault(-1)

/** How far the sun is from sunrise (0) to sunset (1); -1 at night. */
internal fun sunAlong(now: Int, rise: Int, set: Int): Float = if (now < rise || now > set || set <= rise) -1f else (now - rise) / (set - rise).toFloat()

internal fun span(min: Int) = "${if (min >= 60) "${min / 60}h" else ""}${if (min % 60 > 0 || min < 60) " ${min % 60}m" else ""}".trim()

private val Sun = Color(0xFFFFD60A)

@Composable
internal fun SunWidget(side: Dp) {
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val wx by weather(allowed)
    val now by minute()
    val c = cal(now)
    val m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    val u = (side / 150).value
    Column(Modifier.glass(side, side).clickable(enabled = !allowed) { ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
        .padding(horizontal = (14 * u).dp, vertical = (13 * u).dp)) {
        val x = wx?.takeIf { it.riseMin >= 0 }
        val t = x?.let { sunAlong(m, it.riseMin, it.setMin) } ?: -1f
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("SUN", style = txt(9.5f * u, FontWeight.Medium, Dim).copy(letterSpacing = 0.12.em))
            Spacer(Modifier.weight(1f))
            if (x != null) Text(when {
                t >= 0f -> "${span(x.setMin - m)} left"
                m < x.riseMin -> "rises in ${span(x.riseMin - m)}"
                else -> "rises in ${span(24 * 60 - m + x.riseMin)}"
            }, style = txt(10 * u, color = if (t >= 0f) Sun else Dim), maxLines = 1)
        }
        if (x == null) {
            Spacer(Modifier.weight(1f))
            Text(if (!allowed) "Tap to follow the sun where you are" else "Loading…", style = txt(12 * u, color = Dim))
            return@Column
        }
        Canvas(Modifier.weight(1f).fillMaxWidth().padding(top = (6 * u).dp)) {
            val base = size.height * 0.9f
            val top = -size.height * 0.75f // control point above the box: the arc peaks near the top edge
            fun at(f: Float) = Offset((1 - f) * (1 - f) * 0f + 2 * (1 - f) * f * size.width / 2 + f * f * size.width,
                (1 - f) * (1 - f) * base + 2 * (1 - f) * f * top + f * f * base)
            val arc = Path().apply { moveTo(0f, base); quadraticTo(size.width / 2, top, size.width, base) }
            drawPath(arc, Color.White.copy(alpha = 0.2f), style = Stroke((1.5f * u).dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(3 * u * density, 4 * u * density))))
            drawLine(Color.White.copy(alpha = 0.25f), Offset(0f, base), Offset(size.width, base), 1f)
            if (t >= 0f) {
                val done = Path().apply { moveTo(0f, base); var f = 0f; while (f < t) { f = minOf(t, f + 0.02f); at(f).let { lineTo(it.x, it.y) } } }
                drawPath(done, Sun, style = Stroke((2.5f * u).dp.toPx(), cap = StrokeCap.Round))
                val p = at(t)
                drawCircle(Sun.copy(alpha = 0.18f), (15 * u).dp.toPx(), p)
                drawCircle(Sun, (8 * u).dp.toPx(), p)
            } else drawCircle(Color.White.copy(alpha = 0.35f), (5 * u).dp.toPx(), Offset(if (m < x.riseMin) 0f else size.width, base))
        }
        Row(Modifier.fillMaxWidth().padding(top = (4 * u).dp), verticalAlignment = Alignment.CenterVertically) {
            Text("↑ ${x.rise}", style = txt(11 * u))
            Spacer(Modifier.weight(1f))
            Text("↓ ${x.set}", style = txt(11 * u))
        }
    }
}

// ---------- Habits: a stack of two cards, this week's dots and the last 30 days as one score ----------

/** The last seven days, oldest first, as "2026-12-20". */
internal fun habitWeek(today: java.time.LocalDate): List<String> = (6 downTo 0).map { today.minusDays(it.toLong()).toString() }

/** The last 30 days, oldest first. */
internal fun habitMonth(today: java.time.LocalDate): List<String> = (29 downTo 0).map { today.minusDays(it.toLong()).toString() }

/** Ticks or unticks [row] on [day]; ticks older than 30 days fall away. */
internal fun toggleTick(ticks: Set<String>, row: Int, day: String, today: java.time.LocalDate): Set<String> {
    val month = habitMonth(today).toSet()
    val key = "$row@$day"
    return ticks.filter { it.substringAfter('@') in month }.toSet().let { if (key in it) it - key else it + key }
}

/** Days ticked in the last 30, for each of [rows] habits. */
internal fun habitCounts(ticks: Set<String>, rows: Int, today: java.time.LocalDate): List<Int> {
    val month = habitMonth(today).toSet()
    return List(rows) { r -> ticks.count { it.substringBefore('@') == "$r" && it.substringAfter('@') in month } }
}

private val HabitColors = listOf(Color(0xFFFF9F0A), Color(0xFF30D158), Color(0xFF64D2FF))

private val Orange = Color(0xFFFF9F0A)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun HabitsWidget(side: Dp) {
    val now by minute()
    val today = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    val week = habitWeek(today)
    val names = Store.habits.value.filter { it.isNotBlank() }.take(3)
    val ticks = Store.habitTicks.value
    val view = LocalView.current
    var editing by remember { mutableStateOf(false) }
    val u = (side / 150).value
    val dot = (12 * u).dp
    var card by remember { mutableIntStateOf(0) } // 0 this week, 1 last 30 days
    var pulled by remember { mutableFloatStateOf(0f) }
    val flip = with(androidx.compose.ui.platform.LocalDensity.current) { 30.dp.toPx() }
    // Like an iPhone Smart Stack: a vertical swipe on the widget flips between its two cards.
    Box(Modifier.glass(side, side).combinedClickable(onLongClick = { editing = true }) { if (names.isEmpty()) editing = true }
        .draggable(rememberDraggableState { pulled += it }, androidx.compose.foundation.gestures.Orientation.Vertical,
            onDragStopped = { if (kotlin.math.abs(pulled) > flip) card = 1 - card; pulled = 0f })) {
    androidx.compose.animation.AnimatedContent(card, label = "habit card", transitionSpec = {
        val dir = if (targetState > initialState) 1 else -1
        (androidx.compose.animation.slideInVertically { it * dir } + androidx.compose.animation.fadeIn()) togetherWith
            (androidx.compose.animation.slideOutVertically { -it * dir } + androidx.compose.animation.fadeOut())
    }) { c -> if (c == 1) HabitScore(names, ticks, today, u) else
    Column(Modifier.fillMaxSize().padding(horizontal = (12 * u).dp, vertical = (13 * u).dp)) {
        // Header and day letters share the dots' columns; the last column is today.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("THIS WEEK", style = txt(9.5f * u, FontWeight.Medium, Dim).copy(letterSpacing = 0.12.em), modifier = Modifier.weight(1f))
        }
        Row(Modifier.padding(top = (5 * u).dp)) {
            week.forEach { d ->
                Text(java.time.LocalDate.parse(d).dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, Locale.getDefault()),
                    style = txt(8.5f * u, if (d == week.last()) FontWeight.Bold else FontWeight.Normal, if (d == week.last()) Orange else Dim),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        if (names.isEmpty()) Text("Long-press to add habits", style = txt(11 * u, color = Dim), modifier = Modifier.padding(top = (8 * u).dp))
        names.forEachIndexed { row, name ->
            Spacer(Modifier.weight(1f))
            Text(name, style = txt(10.5f * u, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = (3 * u).dp, bottom = (2 * u).dp))
            Row {
                week.forEach { d ->
                    val on = "$row@$d" in ticks
                    Box(Modifier.weight(1f).height((16 * u).dp).clickable {
                        view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                        Store.habitTicks.value = toggleTick(Store.habitTicks.value, row, d, today)
                    }, contentAlignment = Alignment.Center) {
                        Box(Modifier.size(dot).clip(CircleShape).then(
                            when {
                                on -> Modifier.background(Orange)
                                d == week.last() -> Modifier.border((1.5f * u).dp, Orange, CircleShape)
                                else -> Modifier.background(Color.White.copy(alpha = 0.12f))
                            }))
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
    }
    }
        // Which card: a tall pill for the one showing, like the iPhone stack's indicator.
        Column(Modifier.align(Alignment.CenterEnd).padding(end = (5 * u).dp), verticalArrangement = Arrangement.spacedBy((3 * u).dp)) {
            repeat(2) { i -> Box(Modifier.size((3 * u).dp, ((if (i == card) 10 else 3) * u).dp).clip(CircleShape).background(Color.White.copy(alpha = if (i == card) 0.9f else 0.3f))) }
        }
    }
    if (editing) HabitNames(onDone = { editing = false })
}

/** The last 30 days as one score: every habit's check-ins over all possible ones, and a bar split by habit. */
@Composable
private fun HabitScore(names: List<String>, ticks: Set<String>, today: java.time.LocalDate, u: Float) {
    val counts = habitCounts(ticks, names.size, today)
    val total = 30 * names.size
    val done = counts.sum()
    Column(Modifier.fillMaxSize().padding(horizontal = (14 * u).dp, vertical = (13 * u).dp)) {
        Text("LAST 30 DAYS", style = txt(9.5f * u, FontWeight.Medium, Dim).copy(letterSpacing = 0.12.em))
        Spacer(Modifier.weight(1f))
        Text(buildAnnotatedString {
            append("${if (total == 0) 0 else (done * 100f / total).roundToInt()}")
            withStyle(SpanStyle(fontSize = (16 * u).sp, color = Dim)) { append("%") }
        }, style = txt(40 * u, FontWeight.ExtraLight))
        Text("$done of $total check-ins", style = txt(10 * u, color = Dim))
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth().height((8 * u).dp).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy((2 * u).dp)) {
            counts.forEachIndexed { i, n -> if (n > 0) Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(HabitColors[i])) }
            if (total - done > 0) Box(Modifier.weight((total - done).toFloat()).fillMaxHeight().background(Color.White.copy(alpha = 0.12f)))
        }
        Row(Modifier.fillMaxWidth().padding(top = (6 * u).dp), horizontalArrangement = Arrangement.SpaceBetween) {
            names.forEachIndexed { i, n -> Text("${n.substringBefore(' ')} ${counts[i]}", style = txt(9.5f * u, FontWeight.Medium, HabitColors[i]), maxLines = 1) }
        }
    }
}

/** Rename the three habits; a blank row hides it. */
@Composable
private fun HabitNames(onDone: () -> Unit) {
    val start = Store.habits.value + List(3) { "" }
    val names = remember { mutableStateListOf(start[0], start[1], start[2]) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Habits") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Up to three. Leave one blank to hide it.", style = txt(13f, color = Dim))
                names.forEachIndexed { i, n ->
                    androidx.compose.material3.OutlinedTextField(n, { names[i] = it.take(14) }, Modifier.fillMaxWidth(),
                        label = { Text("Habit ${i + 1}") }, singleLine = true)
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton({
                // A renamed row keeps its ticks; ticks follow the row, not the name.
                Store.habits.value = names.map { it.trim() }
                onDone()
            }) { Text("Save") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onDone) { Text("Cancel") } },
    )
}
