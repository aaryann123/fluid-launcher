package app.fluid.launcher

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.produceState
import android.provider.Settings
import android.os.Process
import android.content.Intent
import android.content.Context
import android.app.usage.UsageStatsManager
import android.app.AppOpsManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FloatExponentialDecaySpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker1D
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** One orbit: apps [start] until [start] + [count] of the sorted list, [icon] dp wide, on a ring [radius] dp out. */
data class Ring(val radius: Float, val icon: Float, val start: Int, val count: Int)

/** Rings outward from the centre, the most-used apps on the innermost and largest; each ring holds what fits. */
fun orbitRings(total: Int, first: Float = 78f, icon: Float = 50f, gap: Float = 6f, minIcon: Float = 38f): List<Ring> {
    val rings = ArrayList<Ring>()
    var r = first
    var s = icon
    var start = 0
    while (start < total) {
        val fits = max(6, floor(2 * PI * r / (s + gap)).toInt())
        val n = min(fits, total - start)
        rings += Ring(r, s, start, n)
        start += n
        val next = max(minIcon, s - 3f)
        r += s / 2 + next / 2 + gap
        s = next
    }
    return rings
}

/** [scale]: how far to zoom out so every ring fits on screen (1 when they already do); [stretch]: upright on a tall one. */
data class OrbitFit(val scale: Float, val stretch: Float)

fun orbitFit(rings: List<Ring>, halfW: Float, halfH: Float): OrbitFit {
    val stretch = (halfH / halfW).coerceIn(1f, 1.5f)
    val reach = rings.last().let { it.radius + it.icon / 2 } + 6f
    val k = minOf(1f, halfW / reach, halfH / (reach * stretch))
    return OrbitFit(k, stretch)
}

/** Last use and screen time per package over the past two weeks, from any app; null without Usage access. */
object Usage {
    data class Stat(val last: Long, val time: Long)

    fun allowed(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) == AppOpsManager.MODE_ALLOWED
    }

    fun stats(ctx: Context): Map<String, Stat>? {
        if (!allowed(ctx)) return null
        val now = System.currentTimeMillis()
        return ctx.getSystemService(UsageStatsManager::class.java).queryAndAggregateUsageStats(now - 14 * 86_400_000L, now)
            .mapValues { Stat(it.value.lastTimeUsed, it.value.totalTimeInForeground) }
    }

    fun ask(ctx: Context) = ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/**
 * Orbit order: the [recent] most recently used apps first (the inner ring), then by screen time, then by launches
 * from Fluid, then A-Z. Without usage stats it's launches from Fluid, then A-Z.
 */
fun <T : Hit> orbitOrder(apps: List<T>, pkg: (T) -> String, usage: Map<String, Usage.Stat>?, launches: Map<String, Int>, recent: Int = 8): List<T> {
    val byUse = apps.sortedWith(
        compareByDescending<T> { usage?.get(pkg(it))?.time ?: 0L }
            .thenByDescending { launches[it.key] ?: 0 }
            .thenBy { it.label.lowercase() }
    )
    if (usage == null) return byUse
    val first = apps.filter { (usage[pkg(it)]?.last ?: 0L) > 0L }.sortedByDescending { usage[pkg(it)]!!.last }.take(recent)
    return first + (byUse - first.toSet())
}

/** Where app [i] of [ring] sits, as an angle: the first app at 12 o'clock, then clockwise, turned by [turn]. */
fun orbitAngle(ring: Ring, i: Int, turn: Float) = (-PI / 2 + turn + i * 2 * PI / ring.count).toFloat()

/**
 * The drawer as orbits: apps on rings around a centre, most-used innermost. Drag a ring around the centre to spin
 * it like a dial (it keeps spinning after a flick); tap an app to open it, hold for its menu. Pulling down from the
 * centre closes the drawer. Ring turns are read only in layout and draw, so spinning never recomposes.
 * Odd rings run the other way when they sweep in, so opening the drawer looks like gears meshing.
 */
@Composable
fun Orbits(
    ui: HomeState,
    apps: List<AppEntry>,
    launches: Map<String, Int>,
    open: (AppEntry, LayoutCoordinates?) -> Unit,
    pull: (Float) -> Unit,
    release: (Float) -> Unit,
    modifier: Modifier,
) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val ctx = LocalContext.current
    // Read fresh each time the drawer opens, off the main thread.
    val usage by produceState<Map<String, Usage.Stat>?>(null, ui.drawerOpen) {
        if (ui.drawerOpen) value = withContext(Dispatchers.IO) { Usage.stats(ctx) }
    }
    val sorted = remember(apps, launches, usage) { orbitOrder(apps, { it.component.packageName }, usage, launches) }
    if (sorted.isEmpty()) return
    val base = remember(sorted.size) { orbitRings(sorted.size) }
    val turns = remember(base) { base.map { mutableFloatStateOf(0f) } }
    val coords = remember(sorted) { arrayOfNulls<LayoutCoordinates>(sorted.size) }
    var focus by remember { mutableStateOf<AppEntry?>(null) } // pressed, or at 12 o'clock of the ring being spun
    var spinning by remember { mutableStateOf(-1) }
    val scope = rememberCoroutineScope()
    val flings = remember(base) { arrayOfNulls<Job>(base.size) }

    // Opening: each ring sweeps in a beat after the one inside it, and every open starts with the most-used on top.
    val appear = remember { Animatable(1f) }
    LaunchedEffect(ui.drawerOpen) {
        if (!ui.drawerOpen) return@LaunchedEffect
        turns.forEach { it.floatValue = 0f }
        appear.snapTo(0f)
        appear.animateTo(1f, tween(700, easing = LinearEasing))
    }
    fun ringIn(r: Int) = stage(appear.value, r * 0.08f, 0.6f)
    fun sweep(r: Int) = (1f - ringIn(r)) * 1.1f * (if (r % 2 == 0) 1 else -1)

    BoxWithConstraints(modifier.clipToBounds()) {
        val cx = constraints.maxWidth / 2f
        val cy = constraints.maxHeight / 2f
        val dp = density.density
        val fit = remember(base, cx, cy) { orbitFit(base, cx / dp, cy / dp) }
        val rings = base
        val stretch = fit.stretch
        // Zoom: opens at full size (big icons, the outer rings off screen); pinching out shrinks it until every ring
        // fits. Read only in layout, draw and touch, like the turns.
        val zoom = remember(fit) { mutableFloatStateOf(1f) }
        LaunchedEffect(ui.drawerOpen) { if (ui.drawerOpen) zoom.floatValue = 1f }
        fun center(r: Int, i: Int): Offset {
            val ring = rings[r]
            val a = orbitAngle(ring, i, turns[r].floatValue + sweep(r))
            val rad = ring.radius * zoom.floatValue * dp
            return Offset(cx + rad * cos(a), cy + rad * stretch * sin(a))
        }
        fun hit(at: Offset): Pair<Int, Int>? {
            var best: Pair<Int, Int>? = null
            var bestD = Float.MAX_VALUE
            rings.forEachIndexed { r, ring ->
                for (i in 0 until ring.count) {
                    val d = (center(r, i) - at).getDistance()
                    if (d < ring.icon * zoom.floatValue * dp * 0.65f && d < bestD) { bestD = d; best = r to i }
                }
            }
            return best
        }
        fun ringAt(at: Offset): Int { // the ring whose path runs nearest the finger; -1 for the centre
            val dx = at.x - cx
            val dy = (at.y - cy) / stretch
            val d = hypot(dx, dy) / dp / zoom.floatValue
            if (d < rings[0].radius - rings[0].icon * 0.7f) return -1
            return rings.indices.minBy { abs(rings[it].radius - d) }
        }
        val faint = p.text.copy(alpha = 0.06f)
        Box(
            Modifier.matchParentSize()
                .drawBehind { // the orbits themselves, hairlines
                    rings.forEach { ring ->
                        val rx = ring.radius * zoom.floatValue * dp
                        drawOval(faint, Offset(cx - rx, cy - rx * stretch), Size(2 * rx, 2 * rx * stretch), style = Stroke(1f))
                    }
                }
                .pointerInput(rings, sorted) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val r = ringAt(down.position)
                        val pressed = hit(down.position)
                        if (r >= 0) flings[r]?.cancel()
                        focus = pressed?.let { sorted[rings[it.first].start + it.second] }
                        val tracker = VelocityTracker1D(isDataDifferential = true)
                        var last = down.position
                        var lastAngle = atan2((last.y - cy) / stretch, last.x - cx)
                        var dragging = false
                        var up = false
                        // Until it moves or lifts: a finger held still on an app past the timeout opens its menu.
                        val moved = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            while (true) {
                                val e = awaitPointerEvent()
                                val c = e.changes.firstOrNull { it.id == down.id }
                                if (c == null || !c.pressed) { up = true; return@withTimeoutOrNull true }
                                if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull true
                                if (e.changes.count { it.pressed } > 1) return@withTimeoutOrNull true // a second finger: pinch
                            }
                            @Suppress("UNREACHABLE_CODE") true
                        }
                        val held = moved == null && pressed != null
                        if (held) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            ui.menu = Menu.App(sorted[rings[pressed!!.first].start + pressed.second])
                        }
                        var pinched = false
                        var spread = 0f
                        while (!up) {
                            val event = awaitPointerEvent()
                            val c = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            if (held) continue
                            val fingers = event.changes.filter { it.pressed }
                            if (fingers.size > 1) { // pinch: zoom between full size and everything on screen
                                val now = (fingers[0].position - fingers[1].position).getDistance()
                                if (pinched && spread > 0f) zoom.floatValue = (zoom.floatValue * now / spread).coerceIn(fit.scale, 1f)
                                pinched = true
                                dragging = false
                                spread = now
                                fingers.forEach { it.consume() }
                                continue
                            }
                            if (pinched) continue // one finger left after a pinch: nothing until it lifts
                            if (!dragging && (c.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                dragging = true
                                spinning = r
                            }
                            if (dragging) {
                                c.consume()
                                if (r < 0) {
                                    val dy = c.position.y - last.y
                                    tracker.addDataPoint(c.uptimeMillis, dy)
                                    pull(dy)
                                } else {
                                    val a = atan2((c.position.y - cy) / stretch, c.position.x - cx)
                                    var d = a - lastAngle
                                    if (d > PI) d -= (2 * PI).toFloat()
                                    if (d < -PI) d += (2 * PI).toFloat()
                                    turns[r].floatValue += d
                                    tracker.addDataPoint(c.uptimeMillis, d)
                                    lastAngle = a
                                }
                                last = c.position
                            }
                        }
                        when {
                            held || pinched -> Unit
                            dragging && r < 0 -> release(tracker.calculateVelocity())
                            dragging -> {
                                val v = tracker.calculateVelocity().coerceIn(-30f, 30f) // radians per second
                                val ring = turns[r]
                                flings[r] = scope.launch {
                                    animateDecay(ring.floatValue, v, FloatExponentialDecaySpec(1.6f)) { value, _ -> ring.floatValue = value }
                                }
                            }
                            !dragging && up && r < 0 && usage == null -> Usage.ask(ctx) // the centre's "show recent apps"
                            pressed != null && up -> {
                                haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                                val k = rings[pressed.first].start + pressed.second
                                open(sorted[k], coords[k])
                            }
                        }
                        spinning = -1
                        if (!held) focus = null
                    }
                }
        )

        rings.forEachIndexed { r, ring ->
            val size = ring.icon.dp
            val half = ring.icon * dp / 2
            val iconPx = (ring.icon * dp).roundToInt() * 2
            for (i in 0 until ring.count) {
                val k = ring.start + i
                val app = sorted[k]
                Box(
                    Modifier.offset { center(r, i).let { IntOffset((it.x - half).roundToInt(), (it.y - half).roundToInt()) } }
                        .size(size)
                        .onPlaced { coords[k] = it }
                        .graphicsLayer {
                            val t = ringIn(r)
                            alpha = t
                            scaleX = (0.6f + 0.4f * t) * zoom.floatValue
                            scaleY = scaleX
                        }
                ) {
                    DockIcon(Favorite(app.key, app.label), iconPx, Modifier.matchParentSize())
                    if (Dots.has(app)) Dot(Modifier.align(Alignment.TopEnd))
                    AppMenu(ui, app)
                }
            }
        }

        // The centre: what's under your thumb, or the app at 12 o'clock of the ring you're spinning.
        val top by remember(rings, sorted) {
            derivedStateOf {
                val r = spinning
                if (r < 0) null else {
                    val ring = rings[r]
                    val step = 2 * PI / ring.count
                    val i = Math.floorMod(-((turns[r].floatValue) / step).roundToInt(), ring.count)
                    sorted[ring.start + i]
                }
            }
        }
        val label = focus ?: top
        Text(
            label?.label ?: if (usage == null) "TAP FOR\nRECENT\nAPPS" else "${sorted.size}\nAPPS",
            style = if (label != null) p.style(17.sp, FontWeight.ExtraBold)
                else p.style(9.sp, FontWeight.Medium, color = p.dim).copy(letterSpacing = 1.5.sp),
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.Center).size(((rings[0].radius - rings[0].icon / 2 - 3f) * 2).dp)
                .graphicsLayer {
                    alpha = ringIn(0)
                    scaleX = zoom.floatValue
                    scaleY = zoom.floatValue
                }
                .wrapContentSize(Alignment.Center),
        )
    }
}

