package app.fluid.launcher

import android.content.Context
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/** "2:30", counting a started second as still there. */
internal fun timerText(ms: Long): String {
    val s = ceil(ms.coerceAtLeast(0) / 1000.0).toLong()
    return "%d:%02d".format(s / 60, s % 60)
}

/** Time left: from [endAt] while running, else the paused amount. */
internal fun timerLeft(endAt: Long, paused: Long, now: Long): Long = if (endAt > 0) (endAt - now).coerceAtLeast(0) else paused

/**
 * One 2:30 countdown for the whole app. It rings from a Handler in the launcher's own process, so it still goes
 * off while another app is open.
 */
// ponytail: in-process timer, no exact alarm; it is lost if Android kills the launcher mid-countdown. An AlarmManager
// alarm (with the exact-alarm permission) if that ever matters.
internal object Countdown {
    const val TOTAL = 150_000L // ponytail: the fixed 2:30 preset; a setting if another length is wanted
    var endAt by mutableLongStateOf(0L); private set
    var paused by mutableLongStateOf(TOTAL); private set
    var ringing by mutableStateOf(false); private set
    private val main = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private val done = Runnable { ring() }
    private val quiet = Runnable { ringing = false }

    val running get() = endAt > 0

    fun tap(ctx: Context) {
        app = ctx.applicationContext
        when {
            ringing -> silence()
            running -> { paused = timerLeft(endAt, 0, System.currentTimeMillis()); endAt = 0; main.removeCallbacks(done) }
            else -> { endAt = System.currentTimeMillis() + paused; main.postDelayed(done, paused) }
        }
    }

    fun reset() {
        main.removeCallbacks(done)
        silence()
        endAt = 0
        paused = TOTAL
    }

    private fun ring() {
        endAt = 0
        paused = TOTAL
        ringing = true
        Ringer.start(app, RingtoneManager.TYPE_ALARM, 30_000) // stops by itself if nobody taps it
        main.postDelayed(quiet, 30_000)
    }

    private fun silence() {
        main.removeCallbacks(quiet)
        if (ringing) Ringer.stop()
        ringing = false
    }
}

private val Amber = Color(0xFFFF9F0A)
private val Pink = Color(0xFFFF375F)

/** The Glow ring: an orange-to-pink ring that drains as 2:30 counts down. Tap starts, pauses or stops the ring; ↺ (or a long-press) resets. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TimerWidget(side: Dp) {
    val ctx = LocalContext.current
    var now by androidx.compose.runtime.remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Countdown.running) { while (Countdown.running) withFrameMillis { now = System.currentTimeMillis() } }
    val left = timerLeft(Countdown.endAt, Countdown.paused, if (Countdown.running) now else System.currentTimeMillis())
    val f = left / Countdown.TOTAL.toFloat()
    val u = (side / 150).value
    val shape = RoundedCornerShape(side * 0.22f)
    Box(
        Modifier.size(side).clip(shape).background(Color.White.copy(alpha = 0.07f)).border(0.5.dp, Color.White.copy(alpha = 0.14f), shape)
            .combinedClickable(onLongClick = Countdown::reset) { Countdown.tap(ctx) }
            .semantics { contentDescription = "Timer ${timerText(left)}" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize().padding((17 * u).dp)) {
            val w = 9.5f * u * density
            val inset = w * 1.4f // room for the glow
            val tl = Offset(inset, inset)
            val sz = Size(size.width - inset * 2, size.height - inset * 2)
            val brush = Brush.linearGradient(listOf(Amber, Pink), Offset.Zero, Offset(size.width, size.height))
            drawArc(Color.White.copy(alpha = 0.08f), 0f, 360f, false, tl, sz, style = Stroke(w))
            val sweep = 360f * (if (Countdown.ringing) 1f else f)
            if (sweep > 0.5f) {
                if (Countdown.running || Countdown.ringing) { // the glow: the same arc, wider and faint
                    drawArc(brush, -90f, sweep, false, tl, sz, alpha = 0.12f, style = Stroke(w * 2.6f, cap = StrokeCap.Round))
                    drawArc(brush, -90f, sweep, false, tl, sz, alpha = 0.18f, style = Stroke(w * 1.7f, cap = StrokeCap.Round))
                }
                drawArc(brush, -90f, sweep, false, tl, sz, style = Stroke(w, cap = StrokeCap.Round))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (Countdown.ringing) "Done" else timerText(left), style = txt(if (Countdown.ringing) 24 * u else 30 * u, FontWeight.ExtraLight))
            Text(
                when {
                    Countdown.ringing -> "tap to stop"
                    Countdown.running -> "❚❚ of 2:30"
                    left < Countdown.TOTAL -> "▶ paused"
                    else -> "▶ tap to start"
                },
                style = txt(9.5f * u, color = Color.White.copy(alpha = 0.55f)),
            )
        }
        // Reset, once the timer has been started (long-press anywhere does the same).
        if (left < Countdown.TOTAL && !Countdown.ringing) Box(
            Modifier.align(Alignment.BottomEnd).padding((9 * u).dp).size((26 * u).dp).clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f)).clickable(onClick = Countdown::reset)
                .semantics { contentDescription = "Reset timer" },
            contentAlignment = Alignment.Center,
        ) { Text("↺", style = txt(15 * u, FontWeight.Medium)) }
    }
}
