@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.fluid.launcher

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.runtime.DisposableEffect
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import android.view.MotionEvent
import android.provider.CalendarContract
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.input.pointer.motionEventSpy
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.round
import kotlin.math.sin
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Sizes of the iPhone grid for the current screen: same 4×6 layout on both screens, just bigger on the inner one. */
data class IosMetrics(val colW: Dp, val rowH: Dp, val icon: Dp, val top: Dp, val gridH: Dp, val decode: Dp = icon)

internal val IosLabel = TextStyle(color = Color.White, shadow = Shadow(Color(0x66000000), Offset(0f, 1f), 4f), textAlign = TextAlign.Center)

/**
 * The one background every plain widget card shares: clear glass. A light sheen from the top left and a bright rim keep
 * it visible on black, and the wallpaper shows through. Cards with their own scene (weather, maps, stories, paper) draw that.
 */
internal fun Modifier.iosCard(w: Dp, h: Dp = w): Modifier {
    val shape = RoundedCornerShape(h * 0.22f)
    return size(w, h).clip(shape)
        .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.09f))))
        .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.32f))), shape)
}

/** Glass on the wallpaper, iOS-style: the dock, the Search pill. */
internal val IosGlass = Color.White.copy(alpha = 0.22f)

fun IPhoneBoard.label(key: String) = Apps.find(key)?.label ?: Store.favorites.value.firstOrNull { it.key == key }?.label ?: ""

/** The iPhone-style home, in place of HomePane when Settings > Look > iPhone style is on. */
@Composable
fun IPhoneHome(ui: HomeState, widgets: Widgets, modifier: Modifier) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val saved = IPhoneBoard.board
    var origin by remember { mutableStateOf(Offset.Zero) }
    var target by remember { mutableStateOf<Slot?>(null) }
    val drag = ui.iosDrag
    // Read the swipe position through derived state, so a swipe frame only moves layers instead of recomposing the home.
    val near by remember { derivedStateOf { ui.iosPage.value.roundToInt() } }
    val moving by remember { derivedStateOf { abs(ui.iosPage.value - ui.iosPage.value.roundToInt()) > 0.01f } }
    if (drag == null) target = null
    // While dragging, the others already stand where the drop would put them.
    val board = if (drag != null && target != null) Springboard.move(saved, drag.key, target!!, tidy = false) else saved
    // The App Library is the page after the last; it steps aside while you rearrange icons.
    val lib = if (drag == null && !ui.jiggling) board.pages.size else -1
    SideEffect { ui.iosLib = lib; ui.iosPages = board.pages.size + if (lib >= 0) 1 else 0 }
    val homeShown = { if (lib < 0) 1f else (lib - ui.iosPage.value).coerceIn(0f, 1f) } // dock and pill fade out onto the Library

    var rootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val scope = rememberCoroutineScope()
    BoxWithConstraints(
        modifier
            .onGloballyPositioned { rootCoords = it }
            // Once an icon is picked up, the home follows the finger: the icon's own cell may move or vanish
            // mid-drag (it leaves its page, the page scrolls away), so it can't own the gesture.
            // A cancelled touch (system gesture, fold, palm) puts the icon back; Compose reports it as a lift too.
            .motionEventSpy { if (it.actionMasked == MotionEvent.ACTION_CANCEL && ui.iosDrag != null) ui.iosDropped(false) }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val d = ui.iosDrag ?: continue
                        val c = ev.changes.firstOrNull() ?: continue
                        if (c.pressed) {
                            c.consume()
                            rootCoords?.let { ui.iosDrag = d.copy(finger = it.localToRoot(c.position)) }
                        } else scope.launch {
                            withFrameNanos { } // a frame later, so a cancel seen by the spy wins whichever runs first
                            if (ui.iosDrag === d || ui.iosDrag?.key == d.key) ui.iosDropped(true)
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { if (ui.jiggling) ui.jiggling = false },
                    onDoubleTap = { if (!ui.jiggling && Store.doubleTapLock.value) lockOrExplain(ctx) },
                    onLongPress = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        ui.jiggling = true
                    },
                )
            }
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .onGloballyPositioned { origin = it.positionInRoot() }
    ) {
        val w = maxWidth
        val colW = w / Springboard.COLS
        val top = 12.dp
        val pillH = 44.dp
        val dockExtra = 38.dp // dock padding around its icons + its bottom inset
        // The dock is as tall as an icon, and the icon depends on the row height left over: solve for both.
        // icon = 0.66 * rowH, rowH = (H - top - pill - extra - icon) / ROWS  →  icon = k(H - …) / (1 + k), k = 0.66 / ROWS.
        val k = 0.66f / Springboard.ROWS
        val byHeight = (maxHeight - top - pillH - dockExtra).value * k / (1 + k)
        val iconTarget = min(colW.value * 0.70f, byHeight).dp
        val gridH = maxHeight - top - pillH - dockExtra - iconTarget
        // Rows no further apart than an iPhone's (icon + its name + a small gap); on a tall screen the spare room
        // stays below the grid, above the search pill, rather than spreading the icons apart.
        val rowH = min(gridH.value / Springboard.ROWS, iconTarget.value * 1.55f).dp
        // Fold/unfold changes the size: let it grow or shrink with a spring rather than jump.
        val icon by animateDpAsState(iconTarget, spring(0.8f, 300f), label = "icon")
        val m = IosMetrics(colW, rowH, icon, top, gridH, decode = iconTarget) // decode once at the final size, not per spring frame
        val density = LocalDensity.current
        val widthPx = with(density) { w.toPx() }
        if (drag != null) target = slotAt(ui, drag.finger, origin, m, density)
        // Called by the dragged icon on lift (commit) or cancel; a cancel saves nothing, so the icon goes home.
        ui.iosDropped = { commit ->
            val d = ui.iosDrag
            val t = target
            if (commit && d != null && t != null) IPhoneBoard.set(Springboard.move(saved, d.key, t))
            ui.iosDrag = null
            ui.iosPage.animateTo(ui.iosPage.target.roundToInt().coerceIn(0, IPhoneBoard.board.pages.size - 1).toFloat())
        }

        // Hold at the left/right edge while dragging: flip a page (past the last one: a new page).
        val edge = when {
            drag == null -> 0
            drag.finger.x - origin.x < with(density) { 24.dp.toPx() } -> -1
            drag.finger.x - origin.x > widthPx - with(density) { 24.dp.toPx() } -> 1
            else -> 0
        }
        LaunchedEffect(edge) {
            while (edge != 0) {
                delay(600)
                val to = (ui.iosPage.target.roundToInt() + edge).coerceIn(0, saved.pages.size)
                ui.iosPage.animateTo(to.toFloat(), spec = spring(0.85f, 300f))
                delay(300)
            }
        }

        board.pages.forEachIndexed { p, page ->
            if (abs(p - near) <= 1) Box(Modifier.fillMaxSize().graphicsLayer { translationX = (p - ui.iosPage.value) * widthPx }) {
                IPhoneWidgets(m, p, widgets)
                page.forEachIndexed { i, k ->
                    if (k != drag?.key) key(k) {
                        val s = i + Springboard.COLS * Springboard.widgetRows(p)
                        IosCell(ui, k, m, Modifier.glideTo(m.colW * (s % Springboard.COLS), m.top + m.rowH * (s / Springboard.COLS)))
                    }
                }
            }
        }

        if (lib >= 0 && abs(lib - near) <= 1) Box(Modifier.fillMaxSize().graphicsLayer { translationX = (lib - ui.iosPage.value) * widthPx }) {
            AppLibrary(ui, lib, near == lib)
        }

        // Search pill on a resting page; page dots while swiping, as iOS does.
        Box(Modifier.fillMaxWidth().offset(y = top + gridH).height(pillH).graphicsLayer { alpha = homeShown() }, contentAlignment = Alignment.Center) {
            // iOS keeps the dots up a beat after the page lands, then melts them back into the pill.
            var dots by remember { mutableStateOf(false) }
            LaunchedEffect(moving) { if (moving) dots = true else { delay(650); dots = false } }
            AnimatedContent(
                dots && ui.iosPages > 1,
                transitionSpec = {
                    (fadeIn(tween(220, delayMillis = 60)) + scaleIn(tween(260), initialScale = 0.85f)) togetherWith
                        (fadeOut(tween(160)) + scaleOut(tween(200), targetScale = 0.85f)) using SizeTransform(clip = false)
                },
                contentAlignment = Alignment.Center, label = "dots",
            ) { if (it) PageDots(ui.iosPages) { ui.iosPage.value } else SearchPill { ui.openSpotlight() } }
        }

        IosDock(ui, board.dock, drag?.key, m, Modifier.align(Alignment.BottomCenter).graphicsLayer {
            val h = homeShown(); alpha = h; translationY = (1f - h) * size.height // slides down off the Library
        })
        JiggleBar(ui, Modifier.align(Alignment.TopCenter))
        if (drag != null) IosIcon(drag.key, m.icon, m.decode, Modifier
            .offset { (drag.finger - origin - drag.grab).round() }
            .graphicsLayer { scaleX = 1.1f; scaleY = 1.1f })
        ui.iosConfirm?.let { RemoveDialog(ui, it) }
    }
}

/** Which slot a finger at [finger] (root px) would drop into; [origin] is the home content's top-left in root px. */
private fun slotAt(ui: HomeState, finger: Offset, origin: Offset, m: IosMetrics, d: androidx.compose.ui.unit.Density): Slot = with(d) {
    ui.iosDockBounds?.takeIf { it.contains(finger.x.roundToInt(), finger.y.roundToInt()) }?.let { r ->
        return Slot.Dock(((finger.x - r.left) / (r.width() / Springboard.DOCK.toFloat())).toInt().coerceIn(0, Springboard.DOCK - 1))
    }
    val at = finger - origin
    val page = ui.iosPage.target.roundToInt()
    val col = (at.x / m.colW.toPx()).toInt().coerceIn(0, Springboard.COLS - 1)
    val row = ((at.y - m.top.toPx()) / m.rowH.toPx()).toInt().coerceIn(0, Springboard.ROWS - 1)
    val index = row * Springboard.COLS + col - Springboard.COLS * Springboard.widgetRows(page)
    Slot.Grid(page, index.coerceAtLeast(0))
}

@Composable
private fun PageDots(count: Int, position: () -> Float) {
    // In a glass capsule like the Search pill; the bright dot slides with the finger (read in draw, no recomposition).
    Row(Modifier.clip(RoundedCornerShape(50)).background(IosGlass).padding(horizontal = 12.dp, vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(count) { i ->
            Box(Modifier.size(7.dp).graphicsLayer { alpha = 0.35f + 0.65f * (1f - abs(i - position())).coerceIn(0f, 1f) }.clip(CircleShape).background(Color.White))
        }
    }
}

@Composable
private fun SearchPill(onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(IosGlass).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
        Text("Search", style = IosLabel.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun IosDock(ui: HomeState, dock: List<String>, dragged: String?, m: IosMetrics, modifier: Modifier) {
    Box(
        modifier.padding(horizontal = 10.dp, vertical = 10.dp).fillMaxWidth().height(m.icon + 28.dp)
            .clip(RoundedCornerShape(32.dp)).background(IosGlass)
            .onGloballyPositioned { ui.iosDockBounds = it.toRect() },
    ) {
        val slot = (m.colW * Springboard.COLS - 20.dp) / Springboard.DOCK // four even slots inside the dock's inset
        val dm = m.copy(colW = slot, rowH = m.icon + 28.dp)
        dock.forEachIndexed { i, k ->
            if (k != dragged) key(k) { IosCell(ui, k, dm, Modifier.glideTo(slot * i, 0.dp), label = false, inDock = true) }
        }
    }
}

/** Places an icon at ([x], [y]) and glides it there with a spring when its slot changes (others making room mid-drag). */
@Composable
private fun Modifier.glideTo(x: Dp, y: Dp): Modifier {
    val d = LocalDensity.current
    val target = with(d) { IntOffset(x.roundToPx(), y.roundToPx()) }
    val at by animateIntOffsetAsState(target, spring(0.8f, 500f), label = "glide")
    return offset { at }
}

/** One app on the grid or dock: its iOS icon and, on the grid, its name underneath. */
@Composable
fun IosCell(ui: HomeState, key: String, m: IosMetrics, modifier: Modifier, label: Boolean = true, inDock: Boolean = false) {
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Column(
        modifier.width(m.colW).height(m.rowH).padding(top = if (inDock) 14.dp else 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IosIcon(key, m.icon, m.decode, Modifier
            .onGloballyPositioned { coords = it }
            .graphicsLayer { alpha = if (pressed) 0.55f else 1f }
            .jiggle(ui, key)
            .pointerInput(key) { iosIconGestures(ui, key, { coords }, { pressed = it }, { Apps.launch(view, key, coords.toRect()) }) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            } })
        val name = remember(key, Apps.all, Store.favorites.value) { IPhoneBoard.label(key) }
        if (label) Text(
            name, style = IosLabel.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Light, fontFamily = FontFamily.SansSerif, letterSpacing = 0.1.sp),
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp, start = 4.dp, end = 4.dp),
        )
        if (ui.iosMenu == key) IosMenu(ui, key)
    }
}

/** The icons' superellipse as a Compose shape, for their shadow. */
internal val SquircleShape = GenericShape { size, _ -> addPath(IPhoneIcons.squircle(size.width).asComposePath()) }

@Composable
fun IosIcon(key: String, size: Dp, decode: Dp, modifier: Modifier) {
    val ctx = LocalContext.current
    val step = with(LocalDensity.current) { decode.roundToPx() }
    // Keyed on Apps.all too: an app update reloads the list (and clears the cache), so a changed icon is picked up.
    // produceState keeps showing the old bitmap meanwhile, so nothing flickers.
    val bmp by produceState<ImageBitmap?>(IPhoneIcons.cache["$key@$step"], key, step, Apps.all) { value = IPhoneIcons.load(ctx, key, step) }
    Box(modifier.size(size).shadow(size * 0.08f, SquircleShape, ambientColor = Color.Black, spotColor = Color.Black)) {
        bmp?.let { Image(it, contentDescription = IPhoneBoard.label(key), modifier = Modifier.fillMaxSize()) }
            ?: Box(Modifier.fillMaxSize().clip(RoundedCornerShape(size * 0.225f)).background(IosGlass))
    }
}

/** The icon being dragged in jiggle mode: its key, the finger in root px, and where in the icon it was grabbed. */
data class IosDrag(val key: String, val finger: Offset, val grab: Offset)

/**
 * One gesture for an icon, iOS-style: tap opens; long-press opens its menu; moving after the long-press (or
 * straight away in jiggle mode) picks it up and starts jiggle mode. A swipe before the long-press is left to
 * the home's pager (homeGestures consumes it first, and we step aside).
 */
private suspend fun PointerInputScope.iosIconGestures(
    ui: HomeState, key: String, coords: () -> LayoutCoordinates?, press: (Boolean) -> Unit, open: () -> Unit, buzz: () -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown()
    down.consume() // keeps the home's own long-press (jiggle on empty space) from firing too
    val slop = viewConfiguration.touchSlop
    var held = ui.jiggling // in jiggle mode an icon moves at once
    var total = Offset.Zero
    press(!held)
    try {
        while (true) {
            val left = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis - SystemClock.uptimeMillis() // pointer times use uptime
            val ev = if (held) awaitPointerEvent() else withTimeoutOrNull(left.coerceAtLeast(1)) { awaitPointerEvent() }
            if (ev == null) { // held long enough
                held = true
                press(false)
                buzz()
                ui.iosMenu = key
                continue
            }
            val c = ev.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if (!c.pressed) {
                if (!held && !ui.jiggling) open()
                return@awaitEachGesture
            }
            if (c.isConsumed) return@awaitEachGesture // the pager took this swipe
            total += c.positionChange()
            if (total.getDistance() > slop) {
                if (!held) return@awaitEachGesture // a swipe, not a press
                // Picked up: the home's drag tracker takes it from here (see IPhoneHome).
                val root = coords()?.localToRoot(c.position) ?: c.position
                ui.iosMenu = null
                ui.jiggling = true
                ui.iosDrag = IosDrag(key, root, down.position)
                c.consume()
                return@awaitEachGesture
            }
        }
    } finally {
        press(false)
    }
}

/** Jiggle mode: every icon wobbles a little, each on its own beat, with a "−" badge at its corner. */
@Composable
internal fun Modifier.jiggle(ui: HomeState, key: String): Modifier {
    // Same modifier chain whether jiggling or not: changing its shape would restart the icon's gesture mid-press.
    val on = ui.jiggling
    val a = if (on) { // a State, read inside the layer below: the wobble redraws, it doesn't recompose
        rememberInfiniteTransition(label = "jiggle").animateFloat(0f, 1f, infiniteRepeatable(tween(280, easing = LinearEasing)), label = "a")
    } else null
    val phase = remember(key) { (key.hashCode() and 0xff) / 255f }
    return this
        .graphicsLayer { rotationZ = a?.let { 1.6f * sin((it.value + phase) * 2 * Math.PI).toFloat() } ?: 0f }
        .drawWithContent {
            drawContent()
            if (on) {
                val r = 10.dp.toPx()
                drawCircle(Color(0xE6767680), r, Offset(r * 0.6f, r * 0.6f))
                drawLine(Color.Black, Offset(r * 0.6f - r * 0.45f, r * 0.6f), Offset(r * 0.6f + r * 0.45f, r * 0.6f), 2.dp.toPx())
            }
        }
        .pointerInput(key) {
            // The badge's corner: a tap there asks to remove, before the drag/tap gesture sees it.
            awaitEachGesture {
                val down = awaitFirstDown(pass = PointerEventPass.Initial)
                if (ui.jiggling && down.position.x < 22.dp.toPx() && down.position.y < 22.dp.toPx()) {
                    down.consume()
                    if (waitForUpOrCancellation(PointerEventPass.Initial) != null) ui.iosConfirm = key
                }
            }
        }
}

/** Long-press menu on an icon. */
@Composable
internal fun IosMenu(ui: HomeState, key: String) {
    val ctx = LocalContext.current
    val app = Apps.find(key)
    DropdownMenu(expanded = true, onDismissRequest = { ui.iosMenu = null }, shape = RoundedCornerShape(14.dp)) {
        fun go(action: () -> Unit) { ui.iosMenu = null; action() }
        DropdownMenuItem(text = { Text("Edit Home Screen") }, onClick = { go { ui.jiggling = true } })
        DropdownMenuItem(text = { Text("Remove from Home Screen") }, onClick = { go { IPhoneBoard.removeFromHome(key) } })
        if (key.startsWith("a|")) DropdownMenuItem(text = { Text("App info") }, onClick = { go { Apps.appInfo(key) } })
        if (app != null && !app.isWork) DropdownMenuItem(text = { Text("Delete App", color = Color(0xFFFF3B30)) }, onClick = { go { Apps.uninstall(ctx, app) } })
    }
}

/** Jiggle mode's top bar: Settings on the left (the only way in from this home), Done on the right. */
@Composable
internal fun JiggleBar(ui: HomeState, modifier: Modifier) {
    if (!ui.jiggling) return
    val ctx = LocalContext.current
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        BarPill("Settings") { ui.jiggling = false; ctx.startActivity(Intent(ctx, SettingsActivity::class.java)) }
        BarPill("Done") { ui.jiggling = false }
    }
}

@Composable
private fun BarPill(text: String, onClick: () -> Unit) {
    Text(text, style = IosLabel.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
        modifier = Modifier.clip(RoundedCornerShape(50)).background(IosGlass).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 7.dp))
}

@Composable
private fun RemoveDialog(ui: HomeState, key: String) {
    val ctx = LocalContext.current
    val app = Apps.find(key)
    AlertDialog(
        onDismissRequest = { ui.iosConfirm = null },
        title = { Text("Remove “${IPhoneBoard.label(key)}”?") },
        text = { Text("Removing from Home Screen keeps the app in search and the apps menu.") },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = { ui.iosConfirm = null; IPhoneBoard.removeFromHome(key) }) { Text("Remove from Home Screen") }
                if (app != null && !app.isWork) TextButton(onClick = { ui.iosConfirm = null; Apps.uninstall(ctx, app) }) { Text("Delete App", color = Color(0xFFFF3B30)) }
                TextButton(onClick = { ui.iosConfirm = null }) { Text("Cancel") }
            }
        },
    )
}

/** A page's widgets across the top of its grid: small ones 2×2 in pairs, wide ones (Raaga, Slack) 4×2. */
@Composable
internal fun IPhoneWidgets(m: IosMetrics, page: Int, widgets: Widgets) {
    val ids = Store.iosWidgets.value.getOrElse(page) { emptyList() }
    val side = min((m.colW * 2 - 24.dp).value, (m.rowH * 2 - 16.dp).value).dp
    val wideW = m.colW * Springboard.COLS - 24.dp
    Springboard.pack(ids, IPhoneBoard::isWide).forEach { w ->
        // Centred over its columns, like an iPhone's widgets.
        Box(Modifier.offset(m.colW * w.col, m.top + 4.dp + m.rowH * w.row).width(m.colW * (if (w.wide) 4 else 2)).height(m.rowH * 2),
            contentAlignment = Alignment.TopCenter) {
            when (w.id) {
                "battery" -> BatteryWidget(side)
                "clock" -> ClockWidget(side)
                "raaga" -> WheelWidget(wideW, side)
                "slack" -> SlackStack(wideW, side, widgets)
                "screentime" -> ScreenTimeWidget(wideW, side)
                "quote" -> QuoteWidget(wideW, side)
                "terminal" -> TerminalWidget(side)
                "toggles" -> TogglesWidget(side)
                "wyze" -> AddWyze(side, widgets)
                "bigdate" -> BigDateWidget(side)
                "timeline" -> TimelineWidget(wideW, side)
                "year" -> YearWidget(side)
                "rings" -> RingsWidget(side)
                "forecast" -> ForecastWidget(wideW, side)
                "sun" -> SunWidget(side)
                "habits" -> HabitsWidget(side)
                "timer" -> TimerWidget(side)
                "brief" -> BriefWidget(side)
                "india" -> IndiaClock(side)
                "optimize" -> OptimizeWidget(side)
                "family" -> FamilyWidget(wideW, side)
                "todo" -> TodoWidget(wideW, side)
                else -> w.id.removePrefix("aw:").toIntOrNull()?.let { HostedWidget(it, side, widgets) }
            }
        }
    }
}

@Composable
private fun BatteryWidget(side: Dp) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val state by produceState(battery(ctx)) {
        val r = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { value = battery(ctx, i) } }
        ctx.registerReceiver(r, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        awaitDispose { ctx.unregisterReceiver(r) }
    }
    val (level, charging) = state
    val u = side / 150
    val ring = if (level <= 20 && !charging) Color(0xFFFF3B30) else Color(0xFF34C759)
    Box(
        Modifier.iosCard(side)
            .clickable { start(view, Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(side * 0.62f)) {
            val stroke = Stroke(width = side.toPx() * 0.075f, cap = StrokeCap.Round)
            drawArc(Color.White.copy(alpha = 0.2f), 0f, 360f, false, style = stroke)
            drawArc(ring, -90f, 360f * level / 100f, false, style = stroke)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (charging) Icon(painterResource(R.drawable.ic_bolt), contentDescription = "Charging", tint = Color.White, modifier = Modifier.size(u * 22))
            Text("$level%", style = TextStyle(color = Color.White, fontSize = (u * 22).value.sp, fontWeight = FontWeight.SemiBold))
        }
    }
}

/** Battery level (0–100) and whether it's charging, from the sticky battery broadcast. */
internal fun battery(ctx: Context, i: Intent? = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))): Pair<Int, Boolean> {
    val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val pct = if (level >= 0 && scale > 0) level * 100 / scale else 0
    return pct to (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
}

// ---------- Real Android widgets on the iPhone home (Wyze's own device widget, on the Wyze app's login) ----------

private const val WYZE_PKG = "com.hualai"
// Wyze's "Device" widget, the 2×2 one with the on/off button; its "small" one is only an icon that opens the app.
private const val WYZE_SMALL = "com.wyze.widget.DeviceWidget"

/** Stands where Wyze's widget will go until it's added; tapping runs Wyze's own setup (pick the device). */
@Composable
internal fun AddWyze(side: Dp, widgets: Widgets) {
    val info = remember { widgets.provider(WYZE_PKG, WYZE_SMALL) } ?: return
    val ctx = LocalContext.current
    val bulb = remember { IPhoneIcons.glyph(ctx, "lightbulb")?.asComposePath() }
    val u = (side / 150).value
    Column(
        Modifier.iosCard(side)
            .clickable {
                widgets.add(info) { id -> Store.iosWidgets.value = Store.iosWidgets.value.map { p -> p.map { if (it == "wyze") "aw:$id" else it } } }
            }
            .padding((16 * u).dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (bulb != null) Canvas(Modifier.size((40 * u).dp)) {
            scale(size.width / 256f, pivot = Offset.Zero) { drawPath(bulb, Color(0xFFFF9F0A)) }
        }
        Spacer(Modifier.height((10 * u).dp))
        Text("Add Wyze widget", style = txt(13 * u, FontWeight.SemiBold))
        Text("Tap, then pick your bulb", style = txt(11 * u, color = Color.White.copy(alpha = 0.55f)))
    }
}

/** A bound Android widget, shown at the small widget size. Long-press re-runs its setup if it has one. */
@Composable
internal fun HostedWidget(id: Int, side: Dp, widgets: Widgets, w: Dp = side) {
    val gen = widgets.generation
    val v = remember(id, gen) { widgets.view(id) } ?: return
    val dp = side.value.roundToInt()
    LaunchedEffect(v, dp) { v.reportSize(listOf(w.value.roundToInt()), dp) }
    DisposableEffect(v) {
        v.onLongPress = { if (widgets.canReconfigure(id)) widgets.reconfigure(id) }
        onDispose { v.onLongPress = null }
    }
    // The view is cached across re-layouts, so take it off its old parent before showing it here.
    androidx.compose.ui.viewinterop.AndroidView({ (v.parent as? android.view.ViewGroup)?.removeView(v); v }, Modifier.size(w, side))
}

internal const val GMAIL_PKG = "com.google.android.gm"

/**
 * Slack with your Gmail inbox stacked behind it, like an iPhone Smart Stack. The inbox scrolls by itself, so the cards
 * flip with a swipe up or down on the strip along the right edge (and anywhere on the Slack card).
 */
@Composable
internal fun SlackStack(w: Dp, h: Dp, widgets: Widgets) {
    var card by remember { mutableIntStateOf(0) }
    var pulled by remember { mutableFloatStateOf(0f) }
    val flip = with(LocalDensity.current) { 30.dp.toPx() }
    val drag = Modifier.draggable(rememberDraggableState { pulled += it }, Orientation.Vertical, onDragStopped = {
        if (kotlin.math.abs(pulled) > flip) card = 1 - card
        pulled = 0f
    })
    val u = (h / 150).value
    Box(Modifier.size(w, h).clip(RoundedCornerShape(h * 0.22f))) {
        androidx.compose.animation.AnimatedContent(card, label = "stack", transitionSpec = {
            val dir = if (targetState > initialState) 1 else -1
            (androidx.compose.animation.slideInVertically { it * dir } + androidx.compose.animation.fadeIn()) togetherWith
                (androidx.compose.animation.slideOutVertically { -it * dir } + androidx.compose.animation.fadeOut())
        }) { c ->
            if (c == 0) Box(drag) { SlackWidget(w, h) }
            else Store.iosMail.value.takeIf { it >= 0 }?.let { HostedWidget(it, h, widgets, w) } ?: AddMail(w, h, widgets)
        }
        // The strip that flips the stack (swipe or tap), with an iPhone-style indicator: a tall pill for the card showing.
        // Gmail's inbox scrolls under a swipe, so on that card the strip is the way back: wider and shaded so it shows.
        Box(Modifier.align(Alignment.CenterEnd).size(((if (card == 1) 34 else 22) * u).dp, h)
            .background(if (card == 1) Color.Black.copy(alpha = 0.28f) else Color.Transparent)
            .then(drag).clickable { card = 1 - card }) {
            Column(Modifier.align(Alignment.Center), verticalArrangement = Arrangement.spacedBy((3 * u).dp)) {
                repeat(2) { i -> Box(Modifier.size((3 * u).dp, ((if (i == card) 10 else 3) * u).dp).clip(CircleShape).background(Color.White.copy(alpha = if (i == card) 0.9f else 0.3f))) }
            }
        }
    }
}

/** Until Gmail's widget is set up: a card that adds it. */
@Composable
private fun AddMail(w: Dp, h: Dp, widgets: Widgets) {
    val info = remember { Apps.launcherApps.profiles.flatMap { widgets.manager.getInstalledProvidersForProfile(it) }.firstOrNull { it.provider.packageName == GMAIL_PKG } }
    val u = (h / 150).value
    Column(
        Modifier.iosCard(w, h)
            .clickable { info?.let { i -> widgets.add(i) { id -> Store.iosMail.value = id } } },
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(if (info == null) "Gmail has no widget" else "Add Gmail inbox", style = txt(15 * u, FontWeight.SemiBold))
        Text("Tap, then pick your account", style = txt(11 * u, color = Color.White.copy(alpha = 0.55f)))
    }
}
