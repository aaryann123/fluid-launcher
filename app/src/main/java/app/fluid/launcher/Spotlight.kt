package app.fluid.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * iPhone-style search over the frosted home: Suggestions (recently opened apps) when empty, then Top Hit,
 * matching apps and Search Web as you type. The field sits just above the keyboard, as on iOS.
 */
@Composable
fun Spotlight(ui: HomeState) {
    val s = ui.spot.value
    if (s <= 0.001f && !ui.spotlight) return
    val view = LocalView.current
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val q = ui.spotQuery
    val apps = remember(Apps.all, Store.hidden.value) { Apps.all.filterNot { it.key in Store.hidden.value } }
    val launches = Store.launches.value
    val recent = Store.recent.value
    val hits = remember(q, apps, launches, recent) {
        if (q.isBlank()) Apps.suggestions(apps)
        else rank(apps, q, AppEntry::label) { launches[it.key] ?: 0 }.take(9)
    }

    LaunchedEffect(ui.spotlight) {
        if (ui.spotlight) { focus.requestFocus(); keyboard?.show() } else { focusManager.clearFocus(); keyboard?.hide() }
    }
    BackHandler(ui.spotlight) { ui.closeSpotlight() }
    fun open(key: String) = Apps.launch(view, key, null)
    fun go() { hits.firstOrNull()?.takeIf { q.isNotBlank() }?.let { open(it.key) } ?: q.takeIf { it.isNotBlank() }?.let { searchWeb(view, it) } }

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = ui.spot.value.coerceIn(0f, 1f) }
            .background(Color.Black.copy(alpha = 0.28f))
            .clickable(MutableInteractionSource(), null) { ui.closeSpotlight() }, // tap the frosted background: back home
    ) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).imePadding()
                .widthIn(max = 640.dp).align(Alignment.TopCenter).padding(horizontal = 16.dp)
                .graphicsLayer { translationY = (1f - ui.spot.value) * -40.dp.toPx() },
        ) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 12.dp)) {
                if (q.isBlank()) {
                    Header("Suggestions")
                    Card { AppGrid(hits, ::open) }
                } else {
                    hits.firstOrNull()?.let { top ->
                        Header("Top Hit")
                        Card {
                            Row(Modifier.fillMaxWidth().clickable { open(top.key) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                IosIcon(top.key, 52.dp, 52.dp, Modifier)
                                Text(top.label, style = Left.copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(start = 14.dp))
                            }
                        }
                    }
                    if (hits.size > 1) { Header("Apps"); Card { AppGrid(hits.drop(1), ::open) } }
                    Header("Search Web")
                    Card {
                        Row(Modifier.fillMaxWidth().clickable { searchWeb(view, q) }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.ic_search), null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Text(q, style = Left.copy(fontSize = 17.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }
            // The search field, just above the keyboard.
            Row(
                Modifier.padding(vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(IosGlass)
                    .clickable(MutableInteractionSource(), null) {}.padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_search), null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
                Box(Modifier.weight(1f).padding(start = 8.dp)) {
                    if (q.isEmpty()) Text("Search", style = Left.copy(fontSize = 17.sp, color = Color.White.copy(alpha = 0.6f), shadow = null))
                    BasicTextField(
                        q, { ui.spotQuery = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                        textStyle = Left.copy(fontSize = 17.sp, shadow = null), cursorBrush = SolidColor(Color(0xFF0A84FF)),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { go() }),
                    )
                }
                if (q.isNotEmpty()) Text("✕", style = Left.copy(fontSize = 15.sp, color = Color.White.copy(alpha = 0.7f)),
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { ui.spotQuery = "" }.padding(horizontal = 6.dp))
            }
        }
    }
}

private val Left = IosLabel.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Start)

@Composable
private fun Header(text: String) =
    Text(text, style = Left.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(start = 6.dp, top = 14.dp, bottom = 6.dp))

@Composable
private fun Card(content: @Composable () -> Unit) =
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = 0.16f))) { content() }

/** Rows of four iPhone icons with names. */
@Composable
private fun AppGrid(apps: List<AppEntry>, open: (String) -> Unit, icon: Dp = 58.dp) {
    Column(Modifier.padding(vertical = 12.dp)) {
        apps.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                row.forEach { a ->
                    Column(Modifier.weight(1f).clickable(MutableInteractionSource(), null) { open(a.key) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        IosIcon(a.key, icon, icon, Modifier)
                        Text(a.label, style = IosLabel.copy(fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp, start = 4.dp, end = 4.dp))
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
