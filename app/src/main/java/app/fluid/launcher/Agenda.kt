package app.fluid.launcher

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.provider.CalendarContract.Instances
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

data class Event(val id: Long, val title: String, val begin: Long, val end: Long)

/** "now", "3:30 PM", "tomorrow 10 AM", "Sat 9:15 AM": short enough for one line under the title. */
internal fun eventWhen(begin: Long, now: Long, h24: Boolean): String {
    if (begin <= now) return "now"
    val cal = Calendar.getInstance()
    fun day(t: Long) = cal.apply { timeInMillis = t }.let { it.get(Calendar.YEAR) * 1000 + it.get(Calendar.DAY_OF_YEAR) }
    val minutes = cal.apply { timeInMillis = begin }.get(Calendar.MINUTE)
    val time = SimpleDateFormat(if (h24) "H:mm" else if (minutes == 0) "h a" else "h:mm a", Locale.getDefault()).format(begin)
    val today = day(now)
    return when (day(begin)) {
        today -> time
        day(now + 86_400_000L) -> "tomorrow $time"
        else -> "${SimpleDateFormat("EEE", Locale.getDefault()).format(begin)} $time"
    }
}

object Agenda {
    fun allowed(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** The next [max] timed events in the coming week, from every visible calendar. */
    // ponytail: all-day events are skipped (holidays, birthdays crowd out the meetings); add them if missed
    fun next(ctx: Context, now: Long, max: Int = 2, until: Long = now + 7 * 86_400_000L): List<Event> {
        if (!allowed(ctx)) return emptyList()
        val uri = Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now)
            ContentUris.appendId(it, until)
        }.build()
        val cols = arrayOf(Instances.EVENT_ID, Instances.TITLE, Instances.BEGIN, Instances.END)
        val where = "${Instances.ALL_DAY} = 0 AND ${Instances.VISIBLE} = 1 AND ${Instances.END} > ? AND " +
            "${Instances.SELF_ATTENDEE_STATUS} != ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED}"
        return runCatching {
            ctx.contentResolver.query(uri, cols, where, arrayOf(now.toString()), "${Instances.BEGIN} ASC")?.use { c ->
                buildList {
                    while (c.moveToNext() && size < max) add(Event(c.getLong(0), c.getString(1).orEmpty().ifBlank { "Busy" }, c.getLong(2), c.getLong(3)))
                }
            }
        }.getOrNull().orEmpty()
    }
}

/**
 * Look A, inner screen only: "NEXT" in spaced caps, then the next event in Montserrat with its time in heavy,
 * the one after it smaller and dimmer. Tap opens the event. Without calendar access, one line asks for it.
 */
@Composable
fun NextEvents(align: Alignment.Horizontal) {
    if (!Store.showAgenda.value) return
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val view = LocalView.current
    val scale = Store.textScale.value
    var allowed by remember { mutableStateOf(Agenda.allowed(ctx)) }
    var events by remember { mutableStateOf(emptyList<Event>()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, allowed) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                allowed = Agenda.allowed(ctx) // granted in Settings meanwhile?
                val now = System.currentTimeMillis()
                events = withContext(Dispatchers.IO) { Agenda.next(ctx, now) }
                delay(60_000 - now % 60_000) // with the clock's minute tick, so "now" flips on time
            }
        }
    }
    val caps = p.style(11.sp * scale, FontWeight.Medium, p.dim).copy(letterSpacing = 0.2.em)
    if (!allowed) {
        Text("SHOW YOUR NEXT EVENTS", style = caps, modifier = Modifier.padding(top = 28.dp)
            .clickable(null, null) { ask.launch(Manifest.permission.READ_CALENDAR) })
        return
    }
    if (events.isEmpty()) return
    val h24 = DateFormat.is24HourFormat(ctx)
    val now = System.currentTimeMillis()
    fun open(e: Event) = start(view, Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id))
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, e.begin).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, e.end))
    Column(Modifier.padding(top = 32.dp), horizontalAlignment = align) {
        Text("NEXT", style = caps)
        events.forEachIndexed { i, e ->
            val size = if (i == 0) 17.sp else 13.sp
            val color = if (i == 0) p.text else p.dim
            Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    append(e.title)
                    append("  ·  ")
                    pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = if (i == 0) FontWeight.ExtraBold else FontWeight.Medium))
                    append(eventWhen(e.begin, now, h24))
                    pop()
                },
                style = p.style(size * scale, color = color), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = if (i == 0) 6.dp else 2.dp).clickable(null, null) { open(e) },
            )
        }
    }
}
