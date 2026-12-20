package app.fluid.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.PathParser
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.UserManager
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/** Colour app icons cut to the iOS rounded square with a liquid-glass shine, for the iPhone-style home. Kept apart from the drawer's Halo icons. */
object IPhoneIcons {
    val cache = mutableStateMapOf<String, ImageBitmap>()

    /** A superellipse |x|^5 + |y|^5 = 1: iOS's continuous corners, not a plain rounded rect. */
    fun squircle(size: Float): Path {
        val r = size / 2f
        val n = 5.0
        return Path().apply {
            for (i in 0 until 128) {
                val t = 2 * Math.PI * i / 128
                val c = cos(t); val s = sin(t)
                val x = r + r * sign(c) * abs(c).pow(2 / n)
                val y = r + r * sign(s) * abs(s).pow(2 / n)
                if (i == 0) moveTo(x.toFloat(), y.toFloat()) else lineTo(x.toFloat(), y.toFloat())
            }
            close()
        }
    }

    suspend fun load(ctx: Context, key: String, px: Int): ImageBitmap? {
        val id = "$key@$px"
        cache[id]?.let { return it }
        val bmp = withContext(Dispatchers.Default) {
            runCatching {
                val pkg = key.split("|").getOrNull(2)?.substringBefore('/')
                (if (key.startsWith("a|") && pkg != null) system(ctx, pkg, px) else null)
                    ?: drawable(ctx, key)?.let { render(it, px) }
            }.getOrNull()
        } ?: return null
        cache[id] = bmp
        return bmp
    }

    private fun drawable(ctx: Context, key: String): Drawable? {
        val parts = key.split("|", limit = 4)
        val la = ctx.getSystemService(LauncherApps::class.java)
        val user = ctx.getSystemService(UserManager::class.java).getUserForSerialNumber(parts[1].toLongOrNull() ?: return null) ?: return null
        val dpi = ctx.resources.displayMetrics.densityDpi
        return when (parts[0]) {
            "a" -> {
                val info = la.resolveActivity(Intent().setComponent(ComponentName.unflattenFromString(parts[2])), user) ?: return null
                // The app's own icon resource first: Samsung's Theme Park icon packs replace what getIcon() returns.
                runCatching {
                    val res = ctx.packageManager.getResourcesForApplication(info.applicationInfo)
                    val icon = info.activityInfo.iconResource.takeIf { it != 0 } ?: info.applicationInfo.icon
                    res.getDrawableForDensity(icon, dpi, null)
                }.getOrNull() ?: info.getIcon(dpi)
            }
            "s" -> {
                val q = LauncherApps.ShortcutQuery().setPackage(parts[2]).setShortcutIds(listOf(parts[3]))
                    .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
                la.getShortcuts(q, user)?.firstOrNull()?.let { la.getShortcutIconDrawable(it, dpi) }
            }
            else -> null
        }
    }

    /** The average colour of an icon's opaque outer ring: what an old-style icon's tile should be filled with. */
    private fun edgeColor(d: Drawable): Int {
        val n = 48
        val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, n, n); d.draw(Canvas(b))
        var r = 0L; var g = 0L; var bl = 0L; var k = 0
        for (i in 0 until 64) {
            val t = 2 * Math.PI * i / 64
            for (rad in listOf(0.44, 0.40, 0.36)) {
                val p = b.getPixel((n / 2 + n * rad * cos(t)).toInt().coerceIn(0, n - 1), (n / 2 + n * rad * sin(t)).toInt().coerceIn(0, n - 1))
                if (Color.alpha(p) > 200) { r += Color.red(p); g += Color.green(p); bl += Color.blue(p); k++; break }
            }
        }
        return if (k < 8) Color.WHITE else Color.rgb((r / k).toInt(), (g / k).toInt(), (bl / k).toInt())
    }

    // ---------- iOS-style tiles for the phone's core apps (a gradient and a white Phosphor fill glyph) ----------

    private class Tile(val top: Int, val bottom: Int, val glyph: String?, val ink: Int = Color.WHITE)

    private fun tile(top: Long, bottom: Long, glyph: String?, ink: Long = 0xFFFFFFFF) = Tile(top.toInt(), bottom.toInt(), glyph, ink.toInt())
    private val TILES: Map<String, Tile> = mapOf(
        "com.samsung.android.dialer" to tile(0xFF65F77F, 0xFF0DBE2C, "phone"),
        "com.google.android.dialer" to tile(0xFF65F77F, 0xFF0DBE2C, "phone"),
        "com.google.android.apps.messaging" to tile(0xFF65F77F, 0xFF0DBE2C, "chat-circle"),
        "com.samsung.android.messaging" to tile(0xFF65F77F, 0xFF0DBE2C, "chat-circle"),
        "com.sec.android.app.camera" to tile(0xFFEDEDF0, 0xFFA5A5AB, "camera", 0xFF2C2C2E),
        "com.google.android.GoogleCamera" to tile(0xFFEDEDF0, 0xFFA5A5AB, "camera", 0xFF2C2C2E),
        "com.android.settings" to tile(0xFFB5B5BB, 0xFF707076, "gear-six"),
        "com.sec.android.app.clockpackage" to tile(0xFF2C2C2E, 0xFF0A0A0A, "clock"),
        "com.google.android.deskclock" to tile(0xFF2C2C2E, 0xFF0A0A0A, "clock"),
        "com.samsung.android.app.contacts" to tile(0xFFDCDCE1, 0xFFA2A2A8, "address-book"),
        "com.google.android.contacts" to tile(0xFFDCDCE1, 0xFFA2A2A8, "address-book"),
        "com.sec.android.app.popupcalculator" to tile(0xFF3A3A3C, 0xFF111111, "calculator", 0xFFFF9F0A),
        "com.google.android.calculator" to tile(0xFF3A3A3C, 0xFF111111, "calculator", 0xFFFF9F0A),
        "com.samsung.android.app.notes" to tile(0xFFFFFFFF, 0xFFF2F2F2, "note-pencil", 0xFFFFC300),
        "com.google.android.keep" to tile(0xFFFFFFFF, 0xFFF2F2F2, "note-pencil", 0xFFFFC300),
        "com.samsung.android.email.provider" to tile(0xFF29A3FF, 0xFF0A63F5, "envelope-simple"),
        "com.sec.android.app.myfiles" to tile(0xFF3DB0FF, 0xFF1569EE, "folder-simple"),
        "com.google.android.apps.nbu.files" to tile(0xFF3DB0FF, 0xFF1569EE, "folder-simple"),
        "com.sec.android.app.voicenote" to tile(0xFF2C2C2E, 0xFF0A0A0A, "microphone", 0xFFFF453A),
        "com.samsung.android.calendar" to tile(0xFFFFFFFF, 0xFFFFFFFF, null),
        "com.google.android.calendar" to tile(0xFFFFFFFF, 0xFFFFFFFF, null),
    )
    private val CALENDARS = setOf("com.samsung.android.calendar", "com.google.android.calendar")

    private var glyphs: Map<String, Path>? = null

    @Synchronized
    fun glyph(ctx: Context, name: String): Path? = (glyphs ?: ctx.assets.open("ios-glyphs.txt").bufferedReader().useLines { lines ->
        lines.filter { it.isNotBlank() && !it.startsWith("#") }
            .mapNotNull { l -> runCatching { l.substringBefore('\t') to PathParser.createPathFromPathData(l.substringAfter('\t')) }.getOrNull() }.toMap()
    }.also { glyphs = it })[name]

    /** An iOS-style tile for one of the phone's core apps, or null for everything else (they keep their own icon). */
    private fun system(ctx: Context, pkg: String, px: Int): ImageBitmap? {
        val t = TILES[pkg] ?: return null
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.clipPath(squircle(px.toFloat()))
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, px.toFloat(), t.top, t.bottom, Shader.TileMode.CLAMP) })
        if (pkg in CALENDARS) { // today's weekday in red over the date, like the iPhone's
            val now = java.util.Calendar.getInstance()
            val day = java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(now.time).uppercase()
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = Color.rgb(255, 59, 48); textSize = px * 0.17f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
            c.drawText(day, px / 2f, px * 0.30f, p)
            p.apply { color = Color.BLACK; textSize = px * 0.52f; typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) }
            c.drawText(now.get(java.util.Calendar.DAY_OF_MONTH).toString(), px / 2f, px * 0.80f, p)
        } else t.glyph?.let { glyph(ctx, it) }?.let { path ->
            val g = px * 0.62f // the glyph's share of the tile
            val m = Matrix().apply { setScale(g / 256f, g / 256f); postTranslate((px - g) / 2, (px - g) / 2) }
            c.drawPath(Path(path).apply { transform(m) }, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.ink })
        }
        gloss(c, px)
        return bmp.asImageBitmap()
    }

    /**
     * Liquid glass over a finished tile (the canvas is still clipped to the squircle): a soft highlight across the
     * top, a faint shade at the bottom, and a bright rim that fades downward.
     */
    private fun gloss(c: Canvas, px: Int) {
        val f = px.toFloat()
        c.drawPaint(Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(f / 2, 0f, f * 0.75f, intArrayOf(Color.argb(105, 255, 255, 255), Color.argb(30, 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(1.25f, 0.7f, f / 2, 0f) }) }
        })
        c.drawPaint(Paint().apply {
            shader = LinearGradient(0f, f * 0.65f, 0f, f, Color.TRANSPARENT, Color.argb(36, 0, 0, 0), Shader.TileMode.CLAMP)
        })
        val w = f * 0.035f
        val rim = Path(squircle(f - w)).apply { transform(Matrix().apply { setTranslate(w / 2, w / 2) }) }
        c.drawPath(rim, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = w
            shader = LinearGradient(0f, 0f, 0f, f, Color.argb(170, 255, 255, 255), Color.argb(40, 255, 255, 255), Shader.TileMode.CLAMP)
        })
    }

    private fun render(d: Drawable, px: Int): ImageBitmap {
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.clipPath(squircle(px.toFloat()))
        if (d is AdaptiveIconDrawable) {
            // Adaptive layers are 108dp with the middle 72dp visible: overhang a quarter on each side. The logo layer
            // overhangs a little less, so it sits larger in the tile, as iOS logos do (Android pads them for masks).
            val o = px / 4
            d.background?.apply { setBounds(-o, -o, px + o, px + o); draw(c) }
            d.foreground?.apply { setBounds(-o, -o, px + o, px + o); draw(c) } // the app's own logo size: iOS logos have room around them
        } else {
            // Old-style icon: its own edge colour behind it instead of a white square, and drawn edge to edge.
            c.drawColor(edgeColor(d))
            d.setBounds(0, 0, px, px)
            d.draw(c)
        }
        gloss(c, px)
        return bmp.asImageBitmap()
    }
}
