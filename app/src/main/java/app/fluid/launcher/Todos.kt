package app.fluid.launcher

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

// ---------- To do: a notebook page in handwriting; tap a line and the pen strikes it off ----------

data class Todo(val id: Long, val text: String, val done: Boolean = false)

internal fun parseTodos(s: String): List<Todo> = JSONArray(s).let { a ->
    List(a.length()) { i -> a.getJSONObject(i).let { Todo(it.getLong("id"), it.getString("text"), it.optBoolean("done")) } }
}
internal fun todosJson(l: List<Todo>): String =
    JSONArray(l.map { JSONObject().put("id", it.id).put("text", it.text).put("done", it.done) }).toString()

internal fun addTodo(l: List<Todo>, text: String, now: Long): List<Todo> =
    if (text.isBlank()) l else l + Todo(maxOf(now, (l.maxOfOrNull { it.id } ?: 0) + 1), text.trim())

internal fun strikeTodo(l: List<Todo>, id: Long) = l.map { if (it.id == id) it.copy(done = !it.done) else it }

/** The [n] lines the widget has room for, in their own order: open ones first, then the latest struck ones. */
internal fun pageOf(l: List<Todo>, n: Int): List<Todo> {
    val open = l.filter { !it.done }.take(n)
    val keep = (open + l.filter { it.done }.takeLast(n - open.size)).toSet()
    return l.filter { it in keep }
}

private val Hand = FontFamily(Font(R.font.coming_soon))
private val Paper = Color(0xFFFBFCFE)
private val Ink = Color(0xFF1F3F9B)
private val Rule = Color(0xFFBCD3EE)
private val Margin = Color(0xFFEE8F96)

/** Handwriting sized in dp, not sp: it has to stay on the ruled lines whatever the system font size. */
@Composable
private fun hand(size: Dp, line: Dp, weight: FontWeight = FontWeight.Bold) = with(LocalDensity.current) {
    TextStyle(color = Ink, fontFamily = Hand, fontWeight = weight, fontSize = size.toSp(), lineHeight = line.toSp(),
        // Every line of text is exactly one ruled line tall, first and last included.
        platformStyle = PlatformTextStyle(includeFontPadding = false), lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))
}

/** The first [part] of [p], as if the pen were still moving. */
private fun DrawScope.pen(p: Path, part: Float, width: Float) {
    if (part <= 0f) return
    val shown = if (part >= 1f) p else PathMeasure().run { setPath(p, false); Path().also { getSegment(0f, length * part, it, true) } }
    drawPath(shown, Ink, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** One to-do: an inked box and the text. Striking draws a tick, then a wobbly line through every line of the text. */
@Composable
private fun TodoLine(t: Todo, size: Dp, line: Dp, gutter: Dp, maxLines: Int, modifier: Modifier = Modifier) {
    val view = LocalView.current
    val drawn by animateFloatAsState(if (t.done) 1f else 0f, tween(if (t.done) 550 else 200, easing = FastOutSlowInEasing), label = "strike")
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val r = remember(t.id) { kotlin.random.Random(t.id).let { g -> FloatArray(8) { g.nextFloat() * 2 - 1 } } } // every line gets its own wobble
    Row(modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, role = Role.Checkbox, onClickLabel = if (t.done) "Not done" else "Done") {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        Store.todos.value = strikeTodo(Store.todos.value, t.id)
    }) {
        Box(Modifier.width(gutter).height(line).drawBehind {
            val b = this.size.height * 0.46f
            val x = this.size.width * 0.40f; val y = (this.size.height - b) / 2
            val k = b * 0.07f
            pen(Path().apply {
                moveTo(x + r[0] * k, y + r[1] * k)
                lineTo(x + b + r[2] * k, y + r[3] * k); lineTo(x + b + r[4] * k, y + b + r[5] * k)
                lineTo(x + r[6] * k, y + b + r[7] * k); lineTo(x + r[0] * k, y - k)
            }, 1f, b * 0.1f)
            pen(Path().apply { moveTo(x + b * 0.2f, y + b * 0.5f); lineTo(x + b * 0.45f, y + b * 0.82f); lineTo(x + b * 1.1f, y - b * 0.15f) },
                (drawn * 2.5f).coerceAtMost(1f), b * 0.15f)
        })
        Text(t.text, style = hand(size, line), maxLines = maxLines, overflow = TextOverflow.Ellipsis, onTextLayout = { layout = it },
            modifier = Modifier.weight(1f, fill = false).padding(start = gutter * 0.3f).graphicsLayer { rotationZ = r[0] * 0.35f }.drawWithContent {
                drawContent()
                val l = layout ?: return@drawWithContent
                val n = l.lineCount
                val part = ((drawn - 0.3f) / 0.7f).coerceAtLeast(0f) * n
                for (i in 0 until n) {
                    val a = l.getLineLeft(i) - 4.dp.toPx(); val w = l.getLineRight(i) + 5.dp.toPx() - a
                    val h = l.getLineBottom(i) - l.getLineTop(i); val y = l.getLineTop(i) + h * 0.55f; val k = h * 0.07f
                    pen(Path().apply {
                        moveTo(a, y + r[1] * k)
                        cubicTo(a + w * 0.25f, y + r[2 + i % 3] * k * 2, a + w * 0.45f, y - r[3] * k * 2, a + w * 0.65f, y + r[4] * k)
                        quadraticTo(a + w * 0.85f, y + r[5] * k * 2, a + w, y + r[6] * k)
                    }, (part - i).coerceIn(0f, 1f), h * 0.065f)
                }
            })
    }
}

/** Ruled paper: a line every [line] from [first] down, and the red margin at [margin]. */
private fun Modifier.ruled(first: Dp, line: Dp, margin: Dp) = background(Paper).drawBehind {
    var y = first.toPx()
    while (y < size.height) { drawLine(Rule, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()); y += line.toPx() }
    drawLine(Margin, Offset(margin.toPx(), 0f), Offset(margin.toPx(), size.height), 1.2.dp.toPx())
}

private const val LINES = 5

@Composable
internal fun TodoWidget(w: Dp, h: Dp) {
    val all = Store.todos.value
    var writing by remember { mutableStateOf(false) }
    // When the page is full a struck line makes room for the next one, but only after its strike has been seen.
    var ids by remember { mutableStateOf(pageOf(all, LINES).map { it.id }) }
    LaunchedEffect(all) {
        val next = pageOf(all, LINES).map { it.id }
        if (next != ids && ids.size == LINES && all.count { it.id in ids } == LINES) delay(1200)
        ids = next
    }
    val u = h / 150
    val line = u * 21
    Box(Modifier.size(w, h).clip(RoundedCornerShape(h * 0.22f)).ruled(u * 35, line, u * 40)
        .clickable(onClickLabel = "Write a to-do") { writing = true }) {
        Row(Modifier.fillMaxWidth().padding(start = u * 48, end = u * 20, top = u * 9), verticalAlignment = Alignment.CenterVertically) {
            Text("To do", style = hand(u * 18, u * 26), modifier = Modifier.weight(1f))
            val open = all.count { !it.done }
            Text(if (all.isEmpty()) "" else if (open == 0) "all done!" else "$open left", style = hand(u * 12, u * 26, FontWeight.Normal))
            Text("+", style = hand(u * 22, u * 26), modifier = Modifier.padding(start = u * 12))
        }
        Column(Modifier.padding(top = u * 35, end = u * 20)) {
            if (all.isEmpty()) Text("Tap to write something…", style = hand(u * 14, line, FontWeight.Normal), modifier = Modifier.padding(start = u * 48))
            all.filter { it.id in ids }.forEach { key(it.id) { TodoLine(it, u * 14.5f, line, u * 40, 1, Modifier.height(line)) } }
        }
    }
    if (writing) TodoPage { writing = false }
}

/** The whole page: write on the next line, tap to strike off, ✕ to erase. */
@Composable
private fun TodoPage(onDone: () -> Unit) {
    val all = Store.todos.value
    var draft by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val list = rememberLazyListState()
    val line = 40.dp
    fun add() { Store.todos.value = addTodo(Store.todos.value, draft, System.currentTimeMillis()); draft = "" }
    fun close() { add(); onDone() } // whatever is half written is kept
    Dialog({ close() }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        LaunchedEffect(Unit) { delay(150); focus.requestFocus() }
        LaunchedEffect(all.size) { list.animateScrollToItem(all.size) }
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { close() }.safeDrawingPadding().padding(16.dp), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = 620.dp).fillMaxHeight().clip(RoundedCornerShape(28.dp))
                .ruled(64.dp, line, 52.dp).clickable(remember { MutableInteractionSource() }, null) { focus.requestFocus() }) {
                Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 62.dp, end = 12.dp), verticalAlignment = Alignment.Bottom) {
                    Text("To do", style = hand(28.dp, 40.dp), modifier = Modifier.weight(1f))
                    if (all.any { it.done }) Text("Clear done", style = hand(15.dp, 40.dp),
                        modifier = Modifier.clickable { Store.todos.value = all.filter { !it.done } }.padding(horizontal = 10.dp))
                    Text("Close", style = hand(15.dp, 40.dp), modifier = Modifier.clickable { close() }.padding(horizontal = 10.dp))
                }
                // Rows scroll over the printed lines, so each brings its own paper and rules.
                LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list) {
                    items(all, { it.id }) { t ->
                        Row(Modifier.fillMaxWidth().ruled(line, line, 52.dp)) {
                            TodoLine(t, 21.dp, line, 52.dp, 4, Modifier.weight(1f))
                            Text("✕", style = TextStyle(color = Ink.copy(alpha = 0.45f), fontSize = hand(16.dp, line).fontSize, lineHeight = hand(16.dp, line).lineHeight),
                                modifier = Modifier.clickable(onClickLabel = "Erase") { Store.todos.value = Store.todos.value.filter { it.id != t.id } }.padding(horizontal = 14.dp))
                        }
                    }
                    item("draft") {
                        Row(Modifier.fillMaxWidth().ruled(line, line, 52.dp).padding(start = 67.dp, end = 14.dp)) {
                            Box(Modifier.weight(1f).height(line)) {
                                if (draft.isEmpty()) Text("Write here…", style = hand(21.dp, line).copy(color = Ink.copy(alpha = 0.35f)))
                                BasicTextField(draft, { draft = it.take(120) }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                                    textStyle = hand(21.dp, line), cursorBrush = SolidColor(Ink),
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                                    keyboardActions = KeyboardActions(onNext = { add() }))
                            }
                            if (draft.isNotBlank()) Text("Add", style = hand(17.dp, line), modifier = Modifier.clickable { add() }.padding(start = 12.dp))
                        }
                    }
                }
            }
        }
    }
}
