package app.fluid.launcher

import android.content.Context
import android.media.AudioManager
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// ---------- Click wheel: the music card as a pocket player. Turn for volume, press to play and skip ----------

internal enum class Zone { Middle, Menu, Play, Prev, Next }

private const val TAU = (2 * PI).toFloat()

/** From angle [a] to [b], the short way round: clockwise is positive. */
internal fun turn(a: Float, b: Float): Float {
    val d = (b - a) % TAU
    return if (d > PI) d - TAU else if (d < -PI) d + TAU else d
}

/** Whole volume steps in [angle] when one full turn covers all [max] of them, and the angle left over. */
internal fun clicks(angle: Float, max: Int): Pair<Int, Float> {
    val step = TAU / max.coerceAtLeast(1)
    val n = ((angle + 1e-4f * (if (angle < 0) -1 else 1)) / step).toInt()
    return n to angle - n * step
}

/** What a press at ([x], [y]) from the wheel's centre hits. */
internal fun zoneAt(x: Float, y: Float, inner: Float, outer: Float): Zone? {
    val d = hypot(x, y)
    return when {
        d > outer -> null
        d <= inner -> Zone.Middle
        abs(x) > abs(y) -> if (x < 0) Zone.Prev else Zone.Next
        else -> if (y < 0) Zone.Menu else Zone.Play
    }
}

/** Where the wheel is on screen. The home's own swipes stand back inside it, or turning it would flip the page. */
internal object WheelBounds {
    var coords: LayoutCoordinates? = null
    operator fun contains(p: Offset) = coords?.takeIf { it.isAttached }?.boundsInWindow()?.contains(p) == true
}

private val Lcd = Color(0xFFDFE9E2)
private val LcdInk = Color(0xFF16211B)

@Composable
internal fun WheelWidget(w: Dp, h: Dp) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val t = Media.track
    val u = (h / 204).value
    val raaga = appKey("Raaga")
    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }
    var volume by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    var turned by remember { mutableIntStateOf(0) } // counts wheel moves, so the volume bar shows for a moment after the last
    var turning by remember { mutableStateOf(false) }
    var thumb by remember { mutableFloatStateOf((-PI / 2).toFloat()) }
    LaunchedEffect(turned) { if (turned > 0) { turning = true; delay(1500); turning = false } }
    val along by produceState<Float?>(null, t?.title, t?.playing) { while (true) { value = Media.progress(); if (t?.playing != true) break; delay(1000) } }

    // With nothing playing: the skull sleeps, the wheel wakes it into a menu, and choosing music wakes it up properly.
    var row by remember { mutableStateOf<Int?>(null) } // null while the skull is asleep
    var touched by remember { mutableIntStateOf(0) }
    var waking by remember { mutableStateOf(false) }
    val home = LocalLifecycleOwner.current.lifecycle // never pull Raaga up over another app
    val playing = t?.playing == true
    LaunchedEffect(touched, row != null) { if (row != null) { delay(12_000); row = null } }
    LaunchedEffect(playing) { if (playing) { waking = false; row = null } }
    LaunchedEffect(waking) { if (waking) { repeat(24) { delay(500); Media.init(ctx) } /* the system does not always announce a new player */; if (Media.track?.playing != true && home.currentState.isAtLeast(Lifecycle.State.RESUMED)) Raaga.page(view, RaagaItem.Resume); waking = false } }
    val idle = t == null || waking && !playing
    fun choose(item: RaagaItem) {
        if (raaga == null) return
        row = null
        if (item == RaagaItem.Resume || item == RaagaItem.Shuffle) { waking = true; Raaga.play(ctx, item == RaagaItem.Shuffle) }
        else Raaga.page(view, item)
    }

    fun openPlayer() { if (t != null) Media.open(view) else raaga?.let { Apps.launch(view, it, null) } }
    fun press(z: Zone, tapped: Int? = null) {
        if (tapped != null) row = tapped
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        touched++
        if (idle) return when (z) {
            Zone.Middle -> { if (row == null) row = 0 else choose(RaagaItem.entries[row!!]) }
            Zone.Play -> choose(RaagaItem.Resume)
            Zone.Menu -> { row = if (row == null) 0 else null }
            Zone.Prev -> { row = menuMove(row ?: 1, -1) }
            Zone.Next -> { row = menuMove(row ?: -1, 1) }
        }
        when (z) {
            Zone.Middle, Zone.Play -> if (t != null) Media.playPause() else openPlayer()
            Zone.Menu -> openPlayer()
            Zone.Prev -> Media.prev()
            Zone.Next -> Media.next()
        }
    }
    fun nudge(n: Int) {
        if (idle) {
            touched++
            val to = row?.let { menuMove(it, n) } ?: 0
            if (to != row) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            row = to
            return
        }
        volume = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) + n).coerceIn(0, max)
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0) }
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    val shape = RoundedCornerShape(h * 0.22f)
    Row(Modifier.size(w, h).clip(shape).background(Color(0xFF1B1B1F)).border(0.5.dp, Color.White.copy(alpha = 0.14f), shape)
        .padding(start = (24 * u).dp, end = (26 * u).dp), verticalAlignment = Alignment.CenterVertically) {
        // The little screen
        Column(Modifier.weight(1f).height((156 * u).dp).clip(RoundedCornerShape((16 * u).dp)).background(Lcd)
            .clickable { if (!idle) openPlayer() else if (row == null && !waking) press(Zone.Middle) }) {
            if (idle) {
                val at = row
                if (at != null) RaagaMenu(at, u) { press(Zone.Middle, it) } else SleepingSkull(waking, raaga != null, u)
                return@Column
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = (14 * u).dp, vertical = (7 * u).dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (playing) "Now playing" else "Paused", style = lcd(13 * u, FontWeight.SemiBold), modifier = Modifier.weight(1f))
                Icon(painterResource(if (playing) R.drawable.ic_play else R.drawable.ic_pause), null, tint = LcdInk, modifier = Modifier.size((14 * u).dp))
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(LcdInk.copy(alpha = 0.25f)))
            Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = (14 * u).dp), verticalAlignment = Alignment.CenterVertically) {
                val art = t?.art
                Box(Modifier.size((58 * u).dp).clip(RoundedCornerShape((6 * u).dp)).background(LcdInk.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
                    if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else raaga?.let { IosIcon(it, (38 * u).dp, (38 * u).dp, Modifier) }
                }
                Column(Modifier.padding(start = (10 * u).dp)) {
                    Text(t?.title.orEmpty(), style = lcd(15 * u, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!t?.artist.isNullOrBlank()) Text(t?.artist.orEmpty(), style = lcd(13 * u).copy(color = LcdInk.copy(alpha = 0.65f)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            // Along the bottom: how far into the song, or the volume while the wheel turns.
            Row(Modifier.fillMaxWidth().padding(start = (14 * u).dp, end = (14 * u).dp, bottom = (12 * u).dp), verticalAlignment = Alignment.CenterVertically) {
                if (turning) Text("Vol", style = lcd(11 * u, FontWeight.SemiBold), modifier = Modifier.padding(end = (8 * u).dp))
                val part = if (turning) volume / max.toFloat() else along ?: 0f
                Box(Modifier.weight(1f).height((9 * u).dp).clip(CircleShape).background(LcdInk.copy(alpha = 0.18f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(part.coerceIn(0f, 1f)).clip(CircleShape).background(LcdInk))
                }
            }
        }
        Spacer(Modifier.width((22 * u).dp))
        // The wheel
        val size = (160 * u).dp
        Box(Modifier.size(size).onGloballyPositioned { WheelBounds.coords = it }
            .semantics {
                contentDescription = "Music wheel"
                customActions = listOf(
                    CustomAccessibilityAction("Play or pause") { press(Zone.Middle); true }, CustomAccessibilityAction("Next") { press(Zone.Next); true },
                    CustomAccessibilityAction("Previous") { press(Zone.Prev); true }, CustomAccessibilityAction("Volume up") { nudge(1); true },
                    CustomAccessibilityAction("Volume down") { nudge(-1); true })
            }
            .pointerInput(idle, t?.playing, raaga) {
                val c = this.size.width / 2f
                fun angle(p: Offset) = atan2(p.y - c, p.x - c)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val zone = zoneAt(down.position.x - c, down.position.y - c, c * 0.36f, c) ?: return@awaitEachGesture
                    down.consume()
                    var last = angle(down.position); var left = 0f; var moved = false
                    while (true) {
                        val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                        if (!ch.pressed) { ch.consume(); break }
                        ch.consume()
                        if (zone == Zone.Middle) continue
                        if (!moved && (ch.position - down.position).getDistance() < viewConfiguration.touchSlop) continue
                        moved = true
                        val a = angle(ch.position)
                        val (n, rest) = clicks(left + turn(last, a), if (idle) 12 else max) // a menu row every 30 degrees
                        last = a; left = rest; thumb = a; turned++
                        if (n != 0) nudge(n)
                    }
                    if (!moved) press(zone)
                }
            }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val r = this.size.width / 2
                drawCircle(Color(0xFF2C2C32), r)
                drawCircle(Color(0xFF1B1B1F), r * 0.36f)
                if (turning) drawCircle(Color(0xFFFF9F0A), r * 0.1f, center + Offset(cos(thumb), sin(thumb)) * (r * 0.68f))
            }
            if (!turning) {
                val soft = Color(0xFFC9C9CF)
                Text("MENU", style = txt(11 * u, FontWeight.Bold, soft).copy(shadow = null), modifier = Modifier.align(Alignment.TopCenter).padding(top = (15 * u).dp))
                Icon(painterResource(R.drawable.ic_prev), null, tint = soft, modifier = Modifier.align(Alignment.CenterStart).padding(start = (13 * u).dp).size((22 * u).dp))
                Icon(painterResource(R.drawable.ic_next), null, tint = soft, modifier = Modifier.align(Alignment.CenterEnd).padding(end = (13 * u).dp).size((22 * u).dp))
                Icon(painterResource(if (t?.playing == true) R.drawable.ic_pause else R.drawable.ic_play), null, tint = soft,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = (12 * u).dp).size((22 * u).dp))
            }
        }
    }
}

@Composable
private fun RaagaMenu(at: Int, u: Float, onTap: (Int) -> Unit) =
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
        RaagaItem.entries.forEachIndexed { i, item ->
            val ink = if (i == at) Lcd else LcdInk
            Row(Modifier.fillMaxWidth().height((28 * u).dp).background(if (i == at) LcdInk else Color.Transparent).clickable { onTap(i) }
                .padding(horizontal = (14 * u).dp), verticalAlignment = Alignment.CenterVertically) {
                Text(item.label, style = lcd(15 * u, FontWeight.SemiBold).copy(color = ink), maxLines = 1, modifier = Modifier.weight(1f))
                Text(if (item == RaagaItem.Resume || item == RaagaItem.Shuffle) "♪" else "›", style = lcd(15 * u, FontWeight.SemiBold).copy(color = ink))
            }
        }
    }

/** Raaga's skull dozing with its headphones on; [awake] opens its eyes while the music loads. */
@Composable
private fun SleepingSkull(awake: Boolean, installed: Boolean, u: Float) {
    val life = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // Twelve steps a second is plenty for a little LCD, and costs far less than a full-speed animation.
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            val b = coords[0]?.takeIf { it.isAttached }?.boundsInWindow()
            val shown = b != null && b.right > 0 && b.left < view.width && b.width > 0 && life.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (shown) t += 0.083f
            delay(if (shown) 83 else 500)
        }
    }
    Column(Modifier.fillMaxSize().onGloballyPositioned { coords[0] = it }.padding(bottom = (12 * u).dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val zs = rememberTextMeasurer()
        val zStyle = lcd(20 * u, FontWeight.Bold)
        Canvas(Modifier.weight(1f).fillMaxWidth()) {
            val k = size.height / 122f // drawn on a 122-high grid, centred on x = 0
            withTransform({ translate(size.width / 2, 0f); scale(k, k, Offset.Zero) }) {
                rotate(if (awake) sin(t * 9f) * 5f else sin(t * 2.4f) * 4f, Offset(0f, 108f)) { skull(awake) }
            }
            if (!awake) repeat(3) { i ->
                val p = (t / 2.6f + i / 3f) % 1f
                val z = zs.measure("z", zStyle.copy(fontSize = zStyle.fontSize * (0.6f + 0.45f * p)))
                drawText(z, alpha = (if (p < 0.2f) p / 0.2f else (1 - p) / 0.8f).coerceIn(0f, 1f),
                    topLeft = Offset(size.width / 2 + (44 + 26 * p) * k, (52 - 44 * p) * k))
            }
        }
        Text(if (!installed) "Raaga isn't installed" else if (awake) "Waking up…" else "Turn to wake me", style = lcd(13 * u, FontWeight.SemiBold), maxLines = 1)
    }
}

private fun DrawScope.skull(awake: Boolean) {
    val line = { w: Float -> Stroke(w, cap = StrokeCap.Round) }
    drawArc(LcdInk, 180f, 180f, false, Offset(-34f, 20f), Size(68f, 74f), style = line(6f)) // headband
    drawOval(LcdInk, Offset(-29f, 28f), Size(58f, 56f))
    drawRoundRect(LcdInk, Offset(-18f, 72f), Size(36f, 24f), CornerRadius(6f))
    for (x in floatArrayOf(-12f, 12f)) {
        if (awake) { drawCircle(Lcd, 7.5f, Offset(x, 58f)); drawCircle(LcdInk, 3f, Offset(x, 58f)) }
        else drawArc(Lcd, 20f, 140f, false, Offset(x - 8f, 50f), Size(16f, 12f), style = line(3.5f))
    }
    drawPath(Path().apply { moveTo(0f, 67f); lineTo(-4f, 74f); lineTo(4f, 74f); close() }, Lcd)
    for (x in floatArrayOf(-8f, 0f, 8f)) drawLine(Lcd, Offset(x, 85f), Offset(x, 96f), 2.5f)
    for (x in floatArrayOf(-41f, 28f)) drawRoundRect(Color(0xFFE4712F), Offset(x, 46f), Size(13f, 28f), CornerRadius(6f))
}

private fun lcd(size: Float, weight: FontWeight = FontWeight.Normal) = txt(size, weight, LcdInk).copy(shadow = null)
