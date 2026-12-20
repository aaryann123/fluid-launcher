package app.fluid.launcher

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.os.StatFs
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Phone health out of 100. A roomy phone scores 100: storage only costs once past 60 % full (up to 40 points), memory
 * once past half (up to 30).
 */
internal fun healthScore(storage: Float, ram: Float): Int =
    (100 - 40 * ((storage - 0.6f) / 0.4f).coerceIn(0f, 1f) - 30 * ((ram - 0.5f) / 0.5f).coerceIn(0f, 1f)).roundToInt()

internal fun healthLabel(score: Int) = when { score >= 90 -> "Excellent"; score >= 75 -> "Good"; score >= 50 -> "Fair"; else -> "Poor" }

private fun healthColor(score: Int) = when { score >= 75 -> Color(0xFF30D158); score >= 50 -> Color(0xFFFF9F0A); else -> Color(0xFFFF453A) }

private class Fill(val usedGb: Float, val totalGb: Float) { val frac get() = if (totalGb > 0) usedGb / totalGb else 0f }

private const val GB = 1_000_000_000f

private fun storage(): Fill = StatFs(Environment.getDataDirectory().path).let { Fill((it.totalBytes - it.availableBytes) / GB, it.totalBytes / GB) }

private fun memory(ctx: Context): Fill = ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
    .let { Fill((it.totalMem - it.availMem) / GB, it.totalMem / GB) }

/** Closes every other app's background processes, as Samsung's Optimize does; Android may start some again later. */
private fun clean(ctx: Context) {
    val am = ctx.getSystemService(ActivityManager::class.java)
    Apps.all.map { it.component.packageName }.distinct().filter { it != ctx.packageName }.forEach { runCatching { am.killBackgroundProcesses(it) } }
}

private const val DEVICE_CARE = "com.samsung.android.lool"

/** Phone health: a score on a gauge from storage and memory. Tap to clean up; long-press opens Device Care. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun OptimizeWidget(side: Dp) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var disk by remember { mutableStateOf(storage()) }
    var mem by remember { mutableStateOf(memory(ctx)) }
    var note by remember { mutableStateOf("") }
    val shown = remember { Animatable(0f) }
    val score = healthScore(disk.frac, mem.frac)
    LaunchedEffect(Unit) { while (true) { disk = storage(); mem = memory(ctx); delay(30_000) } }
    LaunchedEffect(score) { shown.animateTo(score.toFloat(), tween(900)) }
    val s = shown.value.roundToInt()
    val tint = healthColor(s)
    val u = (side / 150).value
    val shape = RoundedCornerShape(side * 0.22f)
    Box(
        Modifier.size(side).clip(shape)
            .background(Brush.linearGradient(listOf(tint.copy(alpha = 0.22f).compositeOver(Color(0xFF0E1110)), Color(0xFF0B0E0D))))
            .border(0.5.dp, Color.White.copy(alpha = 0.14f), shape)
            .combinedClickable(
                onLongClick = { ctx.packageManager.getLaunchIntentForPackage(DEVICE_CARE)?.let { start(view, it) } },
            ) {
                if (note == "Cleaning…") return@combinedClickable
                note = "Cleaning…"
                scope.launch {
                    val before = memory(ctx).usedGb
                    withContext(Dispatchers.Default) { clean(ctx) }
                    delay(1500)
                    mem = memory(ctx)
                    val freed = ((before - mem.usedGb) * 1000).roundToInt()
                    note = if (freed > 20) "Freed $freed MB" else "All clean"
                    delay(4000)
                    note = ""
                }
            }
            .padding(horizontal = (14 * u).dp, vertical = (12 * u).dp),
    ) {
        Text("PHONE HEALTH", style = txt(9.5f * u, FontWeight.Bold, Color.White.copy(alpha = 0.6f)))
        // The gauge: a 200° arc, filled to the score.
        Canvas(Modifier.align(Alignment.TopCenter).padding(top = (26 * u).dp).size((112 * u).dp, (66 * u).dp)) {
            val st = 9 * u * density
            val d = size.width - st
            val tl = Offset(st / 2, st / 2)
            drawArc(Color.White.copy(alpha = 0.12f), 170f, 200f, false, tl, Size(d, d), style = Stroke(st, cap = StrokeCap.Round))
            drawArc(tint, 170f, 200f * s / 100f, false, tl, Size(d, d), style = Stroke(st, cap = StrokeCap.Round))
        }
        Column(Modifier.align(Alignment.TopCenter).padding(top = (54 * u).dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$s", style = txt(36 * u, FontWeight.Light))
            Text(note.ifEmpty { healthLabel(s) }, style = txt(10.5f * u, FontWeight.Medium, tint))
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            Text("%.0f / %.0f GB".format(disk.usedGb, disk.totalGb), style = txt(9.5f * u, color = Color.White.copy(alpha = 0.6f)))
            Spacer(Modifier.weight(1f))
            Text("%.1f / %.0f GB".format(mem.usedGb, mem.totalGb), style = txt(9.5f * u, color = Color.White.copy(alpha = 0.6f)))
        }
    }
}

private fun Color.compositeOver(bg: Color) = Color(
    red * alpha + bg.red * (1 - alpha), green * alpha + bg.green * (1 - alpha), blue * alpha + bg.blue * (1 - alpha), 1f,
)
