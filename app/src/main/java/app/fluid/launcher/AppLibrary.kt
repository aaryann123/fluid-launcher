package app.fluid.launcher

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

private class Group(val name: String, val apps: List<AppEntry>)

/**
 * iOS App Library, the page after the last home page: a search field, then every app sorted into category
 * folders (Suggestions and Recently Added first). A folder's three big icons open their app; its small
 * cluster opens the whole folder. Tapping the field lists every app A to Z.
 */
@Composable
fun AppLibrary(ui: HomeState, index: Int, current: Boolean) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val focusManager = LocalFocusManager.current
    val apps = remember(Apps.all, Store.hidden.value) { Apps.all.filterNot { it.key in Store.hidden.value } }
    val launches = Store.launches.value
    val groups = remember(apps, launches, Store.recent.value) { groups(ctx, apps, launches) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var folder by remember { mutableStateOf<Group?>(null) }
    val focus = remember { FocusRequester() }
    fun open(a: AppEntry) = Apps.launch(view, a.key, null)
    if (!current) LaunchedEffect(Unit) { searching = false; query = ""; folder = null; focusManager.clearFocus() }
    BackHandler(current && (searching || folder != null)) { if (folder != null) folder = null else { searching = false; query = ""; focusManager.clearFocus() } }
    BackHandler(current && !searching && folder == null) { ui.iosPage.animateTo((index - 1).coerceAtLeast(0).toFloat()) }

    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        val cols = if (maxWidth > 560.dp) 4 else 2
        val gap = 18.dp
        val tile = (maxWidth - gap * (cols - 1)) / cols
        Column(Modifier.fillMaxSize()) {
            // The search field
            Row(
                Modifier.padding(top = 10.dp, bottom = 14.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(IosGlass)
                    .clickable(MutableInteractionSource(), null) { focus.requestFocus() }.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_search), null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                Box(Modifier.weight(1f).padding(start = 8.dp)) {
                    if (query.isEmpty()) Text("App Library", style = LibText.copy(color = Color.White.copy(alpha = 0.65f)))
                    BasicTextField(query, { query = it }, Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { if (it.isFocused) searching = true },
                        singleLine = true, textStyle = LibText, cursorBrush = SolidColor(Color(0xFF0A84FF)))
                }
                if (searching) Text("Cancel", style = LibText.copy(color = Color(0xFF0A84FF)), modifier = Modifier.clickable {
                    searching = false; query = ""; focusManager.clearFocus()
                })
            }
            if (searching) {
                val list = if (query.isBlank()) apps.sortedBy { it.label.lowercase() } else rank(apps, query, AppEntry::label) { launches[it.key] ?: 0 }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).imePadding()) {
                    list.forEach { a ->
                        Row(Modifier.fillMaxWidth().clickable { open(a) }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            IosIcon(a.key, 40.dp, 40.dp, Modifier)
                            Text(a.label, style = LibText, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 14.dp))
                        }
                    }
                }
            } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                groups.chunked(cols).forEach { row ->
                    Row(Modifier.padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEach { g -> Folder(g, tile, ::open) { folder = g } }
                    }
                }
            }
        }
    }
    folder?.let { g -> OpenFolder(g, ::open) { folder = null } }
}

private val LibText = IosLabel.copy(fontSize = 16.sp, textAlign = TextAlign.Start, shadow = null)

/** A category: a glass square with three big icons and, in the last corner, a cluster of the rest. */
@Composable
private fun Folder(g: Group, tile: Dp, open: (AppEntry) -> Unit, expand: () -> Unit) {
    Column(Modifier.width(tile), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(tile).clip(RoundedCornerShape(tile * 0.16f)).background(Color.White.copy(alpha = 0.16f)).padding(tile * 0.07f)) {
            val cell = (tile * 0.86f) / 2
            val big = cell * 0.84f
            val bigCount = if (g.apps.size <= 4) 4 else 3
            g.apps.take(bigCount).forEachIndexed { i, a ->
                Box(Modifier.offset(cell * (i % 2), cell * (i / 2)).size(cell), contentAlignment = Alignment.Center) {
                    IosIcon(a.key, big, big, Modifier.clickable(MutableInteractionSource(), null) { open(a) })
                }
            }
            if (g.apps.size > 4) Box(Modifier.offset(cell, cell).size(cell).clickable(MutableInteractionSource(), null, onClick = expand), contentAlignment = Alignment.Center) {
                val small = big / 2 - 2.dp
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    g.apps.drop(3).take(4).chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { pair.forEach { IosIcon(it.key, small, small, Modifier) } }
                    }
                }
            }
        }
        Text(g.name, style = IosLabel.copy(fontSize = 13.sp), maxLines = 1, modifier = Modifier.padding(top = 6.dp))
    }
}

/** A whole folder, opened over the Library. */
@Composable
private fun OpenFolder(g: Group, open: (AppEntry) -> Unit, close: () -> Unit) = Dialog(onDismissRequest = close) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(36.dp)).background(Color(0xE6303034)).padding(18.dp)) {
        Text(g.name, style = IosLabel.copy(fontSize = 24.sp, textAlign = TextAlign.Start, shadow = null), modifier = Modifier.padding(start = 6.dp, bottom = 14.dp))
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
            g.apps.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    row.forEach { a ->
                        Column(Modifier.weight(1f).clickable(MutableInteractionSource(), null) { close(); open(a) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            IosIcon(a.key, 56.dp, 56.dp, Modifier)
                            Text(a.label, style = IosLabel.copy(fontSize = 12.sp, shadow = null), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp, start = 3.dp, end = 3.dp))
                        }
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Apps built in FUN_WORK, gathered in their own folder (and out of the category guesses). */
private val OURS = setOf(
    "app.fluid.launcher", // Fluid
    "app.lumen", // Lumen
    "app.verse", // Verse
    "com.metrolist.music", // Raaga
    "dev.martucc.raybanclaude", // Claude Glasses
)

private fun groups(ctx: Context, apps: List<AppEntry>, launches: Map<String, Int>): List<Group> {
    val pm = ctx.packageManager
    val installed = apps.associateWith { runCatching { pm.getPackageInfo(it.component.packageName, 0).firstInstallTime }.getOrDefault(0L) }
    // Aria's id carries a personal namespace, so it's matched by its last part instead of listed.
    fun ours(pkg: String) = pkg in OURS || pkg.endsWith(".aria")
    val ours = apps.filter { ours(it.component.packageName) }.sortedBy { it.label.lowercase() }
    val byCat = apps.filterNot { ours(it.component.packageName) }.groupBy { category(ctx, it) }
        .map { (name, list) -> Group(name, list.sortedByDescending { launches[it.key] ?: 0 }) }
        .sortedWith(compareBy({ it.name == "Other" }, { -it.apps.size }))
    return listOf(
        Group("Suggestions", Apps.suggestions(apps)),
        Group("Our Apps", ours),
        Group("Recently Added", apps.sortedByDescending { installed[it] }.take(8)),
    ).filter { it.apps.isNotEmpty() } + byCat
}

// ponytail: keyword guesses first (most apps never declare a category), then the app's own category, then system/other.
private val KEYWORDS = listOf(
    "Social" to listOf("instagram", "whatsapp", "facebook.katana", "snapchat", "twitter", "reddit", "discord", "orca", "messenger", "linkedin", "pinterest", "telegram", "threads", "tiktok", "musically", "beli", "bereal"),
    "Finance" to listOf("chase", "bankofamerica", "americanexpress", "amex", "squareup.cash", "venmo", "paypal", "kalshi", "robinhood", "zelle", "spay", "wallet", "remitly", "capitalone", "coinbase", "fidelity", "schwab", "citi", "discover"),
    "Shopping & Food" to listOf("amazon.mShop", "ebay", "shop", "doordash", "ubereats", "instacart", "walmart", "target", "grubhub", "starbucks", "costco", "etsy"),
    "Travel" to listOf("ubercab", "uber", "lyft", "maps", "airbnb", "expedia", "delta", "united", "waze", "booking", "american.airlines", "southwest"),
    "Entertainment" to listOf("youtube", "netflix", "spotify", "music", "hulu", "disney", "avod", "twitch", "firetv", "metrolist", "primevideo", "hbo", "max", "pandora", "audible"),
    "Photo & Video" to listOf("camera", "gallery", "photos", "instashot", "lightroom", "dji", "snapseed", "capcut"),
    "Productivity" to listOf("gm", "email", "calendar", "docs", "sheets", "slack", "notion", "outlook", "teams", "zoom", "claude", "anthropic", "openai", "notes", "keep", "termux", "office", "drive"),
    "Utilities" to listOf("settings", "clock", "calculator", "files", "myfiles", "documentsui", "contacts", "dialer", "voicenote", "wearable", "wyze", "chrome", "browser", "authenticator", "vpn"),
)

private val cats = HashMap<String, String>()

private fun category(ctx: Context, a: AppEntry): String = cats.getOrPut(a.component.packageName) {
    val pkg = a.component.packageName.lowercase()
    val words = pkg.split('.') + a.label.lowercase().split(' ')
    KEYWORDS.firstOrNull { (_, keys) -> keys.any { k -> if ('.' in k) k.lowercase() in pkg else k in words || (k.length > 4 && k in pkg) } }?.first
        ?: runCatching { ctx.packageManager.getApplicationInfo(a.component.packageName, 0) }.getOrNull()?.let { info ->
            when (info.category) {
                ApplicationInfo.CATEGORY_GAME -> "Games"
                ApplicationInfo.CATEGORY_AUDIO, ApplicationInfo.CATEGORY_VIDEO -> "Entertainment"
                ApplicationInfo.CATEGORY_IMAGE -> "Photo & Video"
                ApplicationInfo.CATEGORY_SOCIAL -> "Social"
                ApplicationInfo.CATEGORY_NEWS -> "Reading"
                ApplicationInfo.CATEGORY_MAPS -> "Travel"
                ApplicationInfo.CATEGORY_PRODUCTIVITY -> "Productivity"
                else -> if (info.flags and ApplicationInfo.FLAG_SYSTEM != 0) "Utilities" else null
            }
        } ?: "Other"
}
