package app.fluid.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------- Living sky: the forecast card's animated weather ----------

/** What the sky is doing, built from the forecast's numbers so conditions mix (windy rain, a cloudy cold night). */
internal data class Scene(
    val rain: Float = 0f, val snow: Float = 0f, val bolt: Boolean = false, val fog: Boolean = false,
    val cloud: Float = 0f, val wind: Boolean = false, val heat: Boolean = false, val frost: Boolean = false, val night: Boolean = false,
)

/** [code]: a WMO weather code as Open-Meteo reports it; [cloud]: cover in %. */
internal fun sceneOf(code: Int, celsius: Float, cloud: Int, windKmh: Float, day: Boolean): Scene {
    val rain = when (code) {
        in 51..57 -> 0.35f
        61, 80 -> 0.6f
        63, 66, 81 -> 1f
        65, 67, 82 -> 1.4f
        in 95..99 -> 1.5f
        else -> 0f
    }
    val snow = when (code) { 77 -> 0.4f; 71, 85 -> 0.5f; 73 -> 0.8f; 75, 86 -> 1.2f; else -> 0f }
    val byCode = when { rain > 0 || snow > 0 -> 0.95f; code == 3 -> 0.9f; code in 1..2 -> 0.4f; else -> 0f }
    return Scene(
        rain = rain, snow = snow, bolt = code in 95..99, fog = code == 45 || code == 48,
        cloud = maxOf(cloud.coerceIn(0, 100) / 100f, byCode), wind = windKmh >= 25f,
        heat = day && celsius >= 32f, frost = celsius <= 0f, night = !day,
    )
}

/** How strongly sunrise or sunset colours the sky: 1 at the moment, fading to 0 an hour either side. */
internal fun golden(min: Int, rise: Int, set: Int): Float {
    if (rise < 0 || set < 0) return 0f
    val d = minOf(abs(min - rise), abs(min - set))
    return (1f - d / 60f).coerceAtLeast(0f)
}

/** Where the moon is in its cycle: 0 new, 0.5 full. */
internal fun moonPhase(ms: Long): Double {
    val synodic = 29.530589 * 86_400_000
    return (((ms - 947182440000L) % synodic + synodic) % synodic) / synodic
}

private fun sky(s: Scene, glow: Float): Pair<Color, Color> {
    val base = when {
        s.night && s.bolt -> Color(0xFF0B0D16) to Color(0xFF262A3B)
        s.night -> if (s.cloud > 0.6f || s.rain > 0 || s.snow > 0) Color(0xFF14171F) to Color(0xFF30353F) else Color(0xFF070B1F) to Color(0xFF1B2347)
        s.bolt -> Color(0xFF1B1F2E) to Color(0xFF3D4257)
        s.rain > 0 -> Color(0xFF2F3E4F) to Color(0xFF5D6F80)
        s.snow > 0 -> Color(0xFF55657A) to Color(0xFFAAB6C4)
        s.fog -> Color(0xFF7D8590) to Color(0xFFB9BFC6)
        s.cloud > 0.7f -> Color(0xFF5C6B7A) to Color(0xFF9AA7B3)
        s.heat -> Color(0xFFE8742C) to Color(0xFFF7C55A)
        s.frost -> Color(0xFF7F9FBF) to Color(0xFFD5E3EE)
        else -> Color(0xFF3A8FD9) to Color(0xFF8CC8F2)
    }
    // Dawn and dusk: warm the horizon unless rain or overcast hides it.
    val g = if (s.rain > 0 || s.snow > 0 || s.cloud > 0.8f) glow * 0.3f else glow
    return lerp(base.first, Color(0xFF4B4F8F), g) to lerp(base.second, Color(0xFFF4A060), g)
}

/** Particles: x, y, depth, each 0..1. Fixed seed so the scene doesn't reshuffle on every recomposition. */
private class Field(n: Int, seed: Int) {
    val r = kotlin.random.Random(seed)
    val x = FloatArray(n) { r.nextFloat() }; val y = FloatArray(n) { r.nextFloat() }; val z = FloatArray(n) { r.nextFloat() }
}

private val Drops = Field(140, 1); private val Flakes = Field(90, 2); private val Stars = Field(60, 3)
private val Puffs = Field(6, 4); private val Streaks = Field(14, 5)

/**
 * The animated sky behind the forecast. It only animates while it's on screen and Fluid is in front;
 * otherwise it holds still and checks again twice a second.
 */
@Composable
internal fun LivingSky(scene: Scene, glow: Float, modifier: Modifier = Modifier) {
    var t by remember { mutableFloatStateOf(0f) }
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val view = LocalView.current
    val life = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            val c = coords[0]
            val b = c?.takeIf { it.isAttached }?.boundsInWindow()
            val shown = b != null && b.right > 0 && b.left < view.width && b.width > 0 && life.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (!shown) { last = 0L; delay(500); continue }
            withFrameNanos { n -> if (last != 0L) t += ((n - last) / 1e9f).coerceAtMost(0.1f); last = n }
        }
    }
    val (top, bottom) = sky(scene, glow)
    val moon = remember { moonPhase(System.currentTimeMillis()) }
    Canvas(modifier.onGloballyPositioned { coords[0] = it }) {
        drawRect(Brush.verticalGradient(listOf(top, bottom)))
        draw(scene, t, moon)
        // A soft shade on the left keeps the numbers readable over a bright sky.
        drawRect(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.32f), 0.55f to Color.Transparent, 0.8f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.22f)))
    }
}

private fun DrawScope.draw(s: Scene, t: Float, moon: Double) {
    val W = size.width; val H = size.height; val u = H / 230f
    if (s.night && s.cloud < 0.8f) for (i in Stars.x.indices) {
        val a = (0.3f + 0.6f * abs(sin(t * 1.5f + Stars.z[i] * 9))) * (1 - s.cloud)
        drawCircle(Color.White.copy(alpha = a), (1 + Stars.z[i] * 1.6f) * u, Offset(Stars.x[i] * W, Stars.y[i] * H * 0.7f))
    }
    val bx = W * 0.7f; val by = H * 0.3f // between the forecast text and the sunrise column
    if (s.night && s.cloud < 0.9f) {
        // The moon, in tonight's phase: a disc with the sky's colour slid across it.
        val r = 30 * u
        drawCircle(Brush.radialGradient(listOf(Color(0x30FFFAE0), Color.Transparent), Offset(bx, by), r * 2.4f), r * 2.4f, Offset(bx, by))
        // The lit part: the disc minus a shadow disc slid across it, so the sky shows through the dark side.
        val p = moon.toFloat()
        val dx = if (p < 0.5f) -4 * r * p else 4 * r * (1 - p)
        val disc = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(bx, by), r)) }
        val shadow = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(bx + dx, by), r * 1.02f)) }
        drawPath(if (abs(dx) < 2 * r) Path().apply { op(disc, shadow, androidx.compose.ui.graphics.PathOperation.Difference) } else disc, Color(0xFFFDF6DC))
    } else if (!s.night && s.cloud < 0.85f && s.rain == 0f && s.snow == 0f && !s.fog) {
        val col = if (s.heat) Color(0xFFFFF3C4) else Color(0xFFFFE27A)
        val glowR = 170 * u * (if (s.heat) 1.3f else 1f)
        drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.55f * (1 - s.cloud)), Color.Transparent), Offset(bx, by), glowR), glowR, Offset(bx, by))
        drawCircle(col, (36 + 3 * sin(t * 2)) * u, Offset(bx, by))
    }
    if (s.heat) for (i in 0 until 6) {
        val path = Path()
        var px = 0f
        while (px <= W) { val py = H * 0.72f + i * 14 * u + sin(px / (60 * u) + t * 3 + i) * 6 * u; if (px == 0f) path.moveTo(px, py) else path.lineTo(px, py); px += 20 * u }
        drawPath(path, Color.White.copy(alpha = 0.07f), style = Stroke(10 * u))
    }
    // Clouds drift; wind sends them racing.
    val speed = if (s.wind) 4f else 1f
    val n = (s.cloud * Puffs.x.size).roundToInt()
    val shade = when { s.bolt -> Color(0xFF282C3C); s.rain > 0 || s.snow > 0 -> Color(0xFF78828F); s.night -> Color(0xFF3A4150); else -> Color.White }
    for (i in 0 until n) {
        val cx = ((Puffs.x[i] * W * 1.4f + t * (12 + Puffs.z[i] * 14) * speed * u) % (W * 1.4f)) - W * 0.2f
        // Clouds fade out over the left, where the big temperature sits.
        val clear = ((cx / W - 0.2f) / 0.35f).coerceIn(0.06f, 1f)
        cloud(cx, H * (0.1f + Puffs.y[i] * 0.4f), (30 + Puffs.z[i] * 34) * u, shade.copy(alpha = (if (s.night) 0.75f else 0.85f) * clear))
    }
    if (s.bolt && t % 4f < 0.12f) {
        drawRect(Color.White.copy(alpha = 0.3f))
        val path = Path(); var x = W * (0.45f + 0.3f * ((t / 4).toInt() % 3) / 2f); var y = H * 0.2f
        path.moveTo(x, y)
        repeat(5) { k -> x += (if (k % 2 == 1) 18 else -14) * u; y += H * 0.13f; path.lineTo(x, y) }
        drawPath(path, Color(0xFFFFF7B0), style = Stroke(4 * u, cap = StrokeCap.Round))
    }
    if (s.rain > 0) {
        val slant = if (s.wind || s.bolt) -0.3f else -0.1f
        for (i in 0 until (Drops.x.size * minOf(1f, s.rain * 0.7f)).roundToInt()) {
            val len = (18 + Drops.z[i] * 22) * u
            val y = ((Drops.y[i] * H + t * (500 + Drops.z[i] * 500) * u) % (H + 40 * u)) - 20 * u
            val x = ((Drops.x[i] * W - y * slant) % W + W) % W
            drawLine(Color(0xFFC8E1FF).copy(alpha = 0.3f + Drops.z[i] * 0.4f), Offset(x, y), Offset(x + slant * len, y + len), (1.2f + Drops.z[i]) * u)
        }
    }
    if (s.snow > 0) for (i in 0 until (Flakes.x.size * minOf(1f, s.snow)).roundToInt()) {
        val y = ((Flakes.y[i] * H + t * (30 + Flakes.z[i] * 50) * u) % (H + 20 * u)) - 10 * u
        val drift = if (s.wind) t * 60 * u else 0f
        val x = ((Flakes.x[i] * W + sin(t * 1.2f + Flakes.z[i] * 10) * 18 * u + drift) % W + W) % W
        drawCircle(Color.White.copy(alpha = 0.55f + Flakes.z[i] * 0.4f), (2 + Flakes.z[i] * 3.5f) * u, Offset(x, y))
    }
    if (s.wind) for (i in Streaks.x.indices) {
        val x = ((Streaks.x[i] * W + t * (600 + Streaks.z[i] * 400) * u) % (W + 300 * u)) - 150 * u
        val y = H * (0.2f + Streaks.y[i] * 0.7f)
        val p = Path().apply { moveTo(x, y); cubicTo(x + 50 * u, y - 6 * u, x + 90 * u, y + 6 * u, x + 140 * u, y) }
        drawPath(p, Color.White.copy(alpha = 0.22f), style = Stroke(2 * u, cap = StrokeCap.Round))
    }
    if (s.fog) for (i in 0 until 5) {
        val off = sin(t * 0.4f + i) * 60 * u
        drawOval(Color(0xFFE6E8EC).copy(alpha = 0.16f), Offset(W / 2 + off - W * 0.7f, H * (0.3f + i * 0.15f) - 22 * u), Size(W * 1.4f, 44 * u))
    }
    if (s.frost) for ((fx, fy) in listOf(0f to 0f, W to 0f, 0f to H, W to H)) for (k in 0 until 6) {
        val ang = atan2(H / 2 - fy, W / 2 - fx) + (k - 2.5f) * 0.25f
        val len = (40 + 20 * sin(k * 3f)) * u
        drawLine(Color.White.copy(alpha = 0.3f), Offset(fx, fy), Offset(fx + cos(ang) * len, fy + sin(ang) * len), 2 * u)
    }
}

private val PuffShape = listOf(Triple(0f, 0f, 1f), Triple(-0.9f, 0.25f, 0.7f), Triple(0.9f, 0.25f, 0.75f), Triple(-0.4f, -0.35f, 0.75f), Triple(0.45f, -0.3f, 0.65f))

/** One path for the whole cloud, so its see-through puffs don't darken where they overlap. */
private fun DrawScope.cloud(cx: Float, cy: Float, r: Float, c: Color) {
    val p = Path()
    for ((dx, dy, k) in PuffShape) p.addOval(androidx.compose.ui.geometry.Rect(Offset(cx + dx * r, cy + dy * r), k * r))
    drawPath(p, c)
}
