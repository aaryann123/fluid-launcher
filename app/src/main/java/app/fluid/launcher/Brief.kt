package app.fluid.launcher

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class Story(val section: String, val headline: String, val source: String, val image: String)
internal data class Edition(val day: LocalDate, val stories: List<Story>)

internal fun parseEdition(json: String): Edition {
    val j = JSONObject(json)
    val cards = j.getJSONArray("cards")
    val stories = (0 until cards.length()).map(cards::getJSONObject).mapNotNull { c ->
        val h = c.optString("headline").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        Story(c.optString("section").uppercase(), h, c.optString("source"), c.optString("image"))
    }
    return Edition(Instant.parse(j.getString("date")).atZone(ZoneId.systemDefault()).toLocalDate(), stories)
}

/** "" for today's edition, else how old it is, so a stuck site shows. */
internal fun briefAge(day: LocalDate, today: LocalDate): String = when (day) {
    today -> ""
    today.minusDays(1) -> "yesterday"
    else -> day.format(DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH))
}

/** The Daily Brief's address lives in a git-ignored asset (brief-url.txt): it carries a personal name. */
internal fun briefUrl(ctx: Context): String? = runCatching { ctx.assets.open("brief-url.txt").bufferedReader().readText().trim() }.getOrNull()?.takeIf { it.startsWith("https://") }

private fun get(url: String): ByteArray = (URL(url).openConnection() as HttpURLConnection).run {
    connectTimeout = 8000; readTimeout = 8000; useCaches = false
    try { inputStream.readBytes() } finally { disconnect() }
}

private object BriefCache { var edition: Edition? = null; var at = 0L; val images = HashMap<String, ImageBitmap>() }

internal suspend fun image(url: String): ImageBitmap? = BriefCache.images[url] ?: withContext(Dispatchers.IO) {
    runCatching {
        val bytes = get(url)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }
        val o = BitmapFactory.Options().apply { inSampleSize = maxOf(1, minOf(bounds.outWidth, bounds.outHeight) / 400) } // ~400 px is plenty for a widget
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)?.asImageBitmap()
    }.getOrNull()
}?.also { if (BriefCache.images.size > 12) BriefCache.images.clear(); BriefCache.images[url] = it }

// Grayscale and dimmed like the Daily Brief's own cards.
private val Gray = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }.also { m ->
    m.timesAssign(ColorMatrix(floatArrayOf(0.55f, 0f, 0f, 0f, 0f, 0f, 0.55f, 0f, 0f, 0f, 0f, 0f, 0.55f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
})

/** Today's Daily Brief stories, one per card: swipe up or down for the next, tap to open the Daily Brief app. */
@Composable
internal fun BriefWidget(side: Dp) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val url = remember { briefUrl(ctx) }
    val edition by produceState(BriefCache.edition, url) {
        while (url != null) {
            val fresh = BriefCache.edition?.takeIf { System.currentTimeMillis() - BriefCache.at < 60 * 60_000 }
            val got = fresh ?: withContext(Dispatchers.IO) { runCatching { parseEdition(String(get("$url/edition.json"))) }.getOrNull() }
                ?.also { BriefCache.edition = it; BriefCache.at = System.currentTimeMillis() }
            value = got ?: value
            delay(if (got == null) 60_000L else 60 * 60_000L)
        }
    }
    var i by remember { mutableIntStateOf(0) }
    var pulled by remember { mutableFloatStateOf(0f) }
    val flip = with(LocalDensity.current) { 30.dp.toPx() }
    val stories = edition?.stories.orEmpty()
    val u = (side / 150).value
    val shape = RoundedCornerShape(side * 0.22f)
    Box(
        Modifier.size(side).clip(shape).background(Color(0xFF111111)).border(0.5.dp, Color.White.copy(alpha = 0.14f), shape)
            .clickable { if (url != null) start(view, Intent(ctx, BriefActivity::class.java)) }
            .draggable(rememberDraggableState { pulled += it }, Orientation.Vertical, onDragStopped = {
                if (stories.isNotEmpty() && kotlin.math.abs(pulled) > flip) i = (i + if (pulled < 0) 1 else stories.size - 1) % stories.size
                pulled = 0f
            }),
    ) {
        if (stories.isEmpty()) {
            Text(if (url == null) "Daily Brief address missing" else "Daily Brief…", style = txt(12 * u, color = Color.White.copy(alpha = 0.55f)),
                modifier = Modifier.align(Alignment.Center))
            return@Box
        }
        val age = briefAge(edition!!.day, LocalDate.now())
        AnimatedContent(i.coerceIn(0, stories.lastIndex), label = "story", transitionSpec = {
            val dir = if (targetState > initialState) 1 else -1
            (slideInVertically { it * dir } + fadeIn()) togetherWith (slideOutVertically { -it * dir } + fadeOut())
        }) { k ->
            val s = stories[k]
            val pic by produceState<ImageBitmap?>(BriefCache.images[s.image], s.image) { if (s.image.isNotBlank()) value = image(s.image) }
            Box(Modifier.fillMaxSize()) {
                pic?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = Gray) }
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.25f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.88f))))
                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = (14 * u).dp, vertical = (13 * u).dp)) {
                    Text("${s.section} · ${k + 1} OF ${stories.size}" + if (age.isNotEmpty()) " · ${age.uppercase()}" else "",
                        style = TextStyle(fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold, fontSize = (8 * u).sp, letterSpacing = 0.18.em,
                            color = if (age.isNotEmpty()) Color(0xFFFF9F0A) else Color.White.copy(alpha = 0.6f)))
                    Text(s.headline.uppercase(), maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = (4 * u).dp),
                        style = TextStyle(fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold, fontSize = (12.5f * u).sp, lineHeight = (14.5f * u).sp, color = Color.White))
                    Text(s.source, style = txt(8.5f * u, color = Color.White.copy(alpha = 0.55f)), modifier = Modifier.padding(top = (4 * u).dp))
                }
            }
        }
    }
}
