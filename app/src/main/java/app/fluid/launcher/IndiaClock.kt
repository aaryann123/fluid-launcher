package app.fluid.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

internal enum class Phase(val label: String) { MORNING("Morning"), AFTERNOON("Afternoon"), EVENING("Evening"), NIGHT("Night") }

/** The part of the day at [min] minutes past midnight, Indian time. */
internal fun phaseAt(min: Int): Phase = when (min / 60) {
    in 5..11 -> Phase.MORNING
    in 12..16 -> Phase.AFTERNOON
    in 17..19 -> Phase.EVENING
    else -> Phase.NIGHT
}

/** How far India is ahead of here: "+13h 30m", "−30m", "same time". */
internal fun offsetText(min: Int): String {
    if (min == 0) return "same time"
    val a = abs(min)
    val h = if (a >= 60) "${a / 60}h" else ""
    val m = if (a % 60 != 0) "${a % 60}m" else ""
    return (if (min > 0) "+" else "−") + listOf(h, m).filter { it.isNotEmpty() }.joinToString(" ")
}

private val IST = ZoneId.of("Asia/Kolkata")

private class Look(val sky: List<Color>, val taj: Color, val arch: Color, val ink: Color, val dim: Color)

private val LOOKS = mapOf(
    Phase.MORNING to Look(listOf(Color(0xFF7FB8F0), Color(0xFFF7B9A6), Color(0xFFFFE0AE)), Color(0xFFFBF1E8), Color(0xFFE6CDBE), Color.White, Color.White.copy(alpha = 0.85f)),
    Phase.AFTERNOON to Look(listOf(Color(0xFF2B86F5), Color(0xFF7CC6FF), Color(0xFFCDEBFF)), Color(0xFFF7F4EE), Color(0xFFD8D2C6), Color.White, Color.White.copy(alpha = 0.85f)),
    Phase.EVENING to Look(listOf(Color(0xFF2E2A6E), Color(0xFFB4507C), Color(0xFFFF9248)), Color(0xFF3B2340), Color(0xFFFFB36B), Color.White, Color.White.copy(alpha = 0.8f)),
    Phase.NIGHT to Look(listOf(Color(0xFF050A24), Color(0xFF141A45), Color(0xFF2A2858)), Color(0xFF0B0E28), Color(0xFFFFCF6B), Color.White, Color.White.copy(alpha = 0.65f)),
)

private val STARS = Random(3).let { r -> List(26) { Triple(r.nextFloat(), r.nextFloat() * 0.62f, 0.35f + r.nextFloat() * 0.65f) } }

/** India's time over the Taj Mahal, with the sky of the hour there: sunrise, midday, sunset or stars. Tap opens the clock. */
@Composable
internal fun IndiaClock(side: Dp) {
    val view = LocalView.current
    var now by remember { mutableStateOf(ZonedDateTime.now(IST)) }
    LaunchedEffect(Unit) { while (true) { now = ZonedDateTime.now(IST); delay(60_000L - System.currentTimeMillis() % 60_000L) } }
    val min = now.hour * 60 + now.minute
    val phase = phaseAt(min)
    val look = LOOKS.getValue(phase)
    val ahead = (now.offset.totalSeconds - ZonedDateTime.now().offset.totalSeconds) / 60
    val u = (side / 150).value
    val shape = RoundedCornerShape(side * 0.22f)
    Box(Modifier.size(side).clip(shape).border(0.5.dp, Color.White.copy(alpha = 0.18f), shape).clickable { openClock(view) }) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(look.sky))
            val w = size.width; val h = size.height
            if (phase == Phase.NIGHT) {
                STARS.forEach { (x, y, a) ->
                    if (x > 0.62f || y > 0.42f) drawCircle(Color.White.copy(alpha = a), radius = w * 0.008f, center = Offset(w * x, h * y)) // clear of the time
                }
                val c = Offset(w * 0.8f, h * 0.2f); val r = w * 0.085f
                val moon = Path().apply {
                    op(Path().apply { addOval(Rect(c, r)) }, Path().apply { addOval(Rect(c + Offset(-r * 0.45f, -r * 0.3f), r * 0.92f)) }, PathOperation.Difference)
                }
                drawCircle(Brush.radialGradient(listOf(Color(0x33F6F1D5), Color.Transparent), c, r * 2.6f), r * 2.6f, c)
                drawPath(moon, Color(0xFFF6F1D5))
            } else {
                // The sun crosses the right side of the sky from 5 am to 8 pm, highest at midday, clear of the time.
                val f = ((min - 300) / 900f).coerceIn(0f, 1f)
                val c = Offset(w * (0.7f + 0.17f * f), h * (0.5f - 0.32f * sin(PI * f).toFloat()))
                val sun = if (phase == Phase.EVENING) Color(0xFFFFC46B) else Color(0xFFFFD84A)
                drawCircle(Brush.radialGradient(listOf(sun.copy(alpha = 0.55f), Color.Transparent), c, w * 0.22f), w * 0.22f, c)
                drawCircle(sun, w * (if (phase == Phase.EVENING) 0.11f else 0.085f), c)
            }
            taj(look, phase == Phase.NIGHT || phase == Phase.EVENING)
        }
        Column(Modifier.padding(start = (15 * u).dp, top = (13 * u).dp)) {
            Text("INDIA", style = txt(9.5f * u, FontWeight.Bold, look.dim))
            Text(
                "%d:%02d".format((now.hour + 11) % 12 + 1, now.minute),
                style = txt(36 * u, FontWeight.Light, look.ink),
            )
            Text("${phase.label} · ${offsetText(ahead)}", style = txt(10.5f * u, color = look.dim))
        }
    }
}

/**
 * The Taj Mahal from the front, across the bottom of the card, in a 100 x 46 box: plinth, four minarets, the main
 * hall with its tall arched gateway, two side domes and the great onion dome with its spire. [lit] lights the arches.
 */
private fun DrawScope.taj(look: Look, lit: Boolean) {
    val k = size.width * 0.9f / 100f
    val ox = size.width * 0.05f
    val oy = size.height - 46 * k
    fun p(x: Float, y: Float) = Offset(ox + x * k, oy + y * k)
    fun path(block: Path.() -> Unit) = Path().apply(block)
    fun Path.m(x: Float, y: Float) = moveTo(ox + x * k, oy + y * k)
    fun Path.l(x: Float, y: Float) = lineTo(ox + x * k, oy + y * k)
    fun Path.c(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) = cubicTo(ox + x1 * k, oy + y1 * k, ox + x2 * k, oy + y2 * k, ox + x * k, oy + y * k)
    fun Path.rect(x0: Float, y0: Float, x1: Float, y1: Float) { m(x0, y0); l(x1, y0); l(x1, y1); l(x0, y1); close() }
    // An onion dome on a drum: base [x0..x1] at [y], swelling past its base and rising to a point at [top].
    fun Path.onion(x0: Float, x1: Float, y: Float, top: Float) {
        val mid = (x0 + x1) / 2; val sw = (x1 - x0) * 0.16f; val hgt = y - top
        m(x0, y); c(x0 - sw, y - hgt * 0.35f, x0 + sw * 0.6f, y - hgt * 0.8f, mid, top)
        c(x1 - sw * 0.6f, y - hgt * 0.8f, x1 + sw, y - hgt * 0.35f, x1, y); close()
    }
    // A minaret: three tapering stages, balconies, and a little domed kiosk on top.
    fun Path.minaret(x: Float, top: Float) {
        rect(x - 1.5f, top + 6, x + 1.5f, 43f)
        rect(x - 2.2f, top + 15, x + 2.2f, top + 16)
        rect(x - 2.2f, top + 24, x + 2.2f, top + 25)
        rect(x - 2.3f, top + 5, x + 2.3f, top + 6.2f)
        rect(x - 1.6f, top + 3, x + 1.6f, top + 5)
        onion(x - 1.8f, x + 1.8f, top + 3, top)
    }
    val body = path {
        rect(2f, 43f, 98f, 46f) // plinth
        minaret(6f, 10f); minaret(94f, 10f) // front corners
        minaret(18f, 14f); minaret(82f, 14f) // rear corners, further away
        m(27f, 43f); l(27f, 26f); l(30f, 24f); l(70f, 24f); l(73f, 26f); l(73f, 43f); close() // main hall, chamfered
        rect(40f, 20f, 60f, 43f) // the gateway (pishtaq), taller than the hall
        rect(39.5f, 19f, 60.5f, 20.2f)
        rect(41f, 16f, 59f, 19f) // drum
        onion(39.5f, 60.5f, 16f, 2f) // great dome
        rect(49.6f, -1.5f, 50.4f, 2.5f) // spire
        rect(29.5f, 20f, 36.5f, 24f); onion(29f, 37f, 20f, 13f) // side domes (chhatris)
        rect(63.5f, 20f, 70.5f, 24f); onion(63f, 71f, 20f, 13f)
    }
    drawPath(body, look.taj)
    drawCircle(look.taj, 0.9f * k, p(50f, -1.8f))
    // Arches: the great pointed one in the gateway, and two storeys of small ones either side.
    fun arch(x0: Float, x1: Float, y: Float, top: Float) = path {
        val mid = (x0 + x1) / 2; val sh = top + (x1 - x0) * 0.55f
        m(x0, y); l(x0, sh); c(x0, sh - (sh - top) * 0.6f, mid - (x1 - x0) * 0.15f, top + 0.4f, mid, top)
        c(mid + (x1 - x0) * 0.15f, top + 0.4f, x1, sh - (sh - top) * 0.6f, x1, sh); l(x1, y); close()
    }
    val shade = look.arch
    drawPath(arch(45f, 55f, 43f, 25f), shade)
    for (x in listOf(30f, 34.5f, 61f, 65.5f)) {
        drawPath(arch(x, x + 3.5f, 33f, 27f), shade.copy(alpha = if (lit) 0.85f else 1f))
        drawPath(arch(x, x + 3.5f, 42.5f, 36f), shade.copy(alpha = if (lit) 0.85f else 1f))
    }
}
