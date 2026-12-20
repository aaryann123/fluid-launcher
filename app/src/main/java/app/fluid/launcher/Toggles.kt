package app.fluid.launcher

import android.app.NotificationManager
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Four one-tap switches: flashlight, Do Not Disturb, auto-rotate, Wi-Fi. */
@Composable
internal fun TogglesWidget(side: Dp) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val cam = remember { ctx.getSystemService(CameraManager::class.java) }
    val camId = remember { runCatching { cam.cameraIdList.firstOrNull { cam.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } }.getOrNull() }
    var torch by remember { mutableStateOf(false) }
    DisposableEffect(camId) {
        val cb = object : CameraManager.TorchCallback() { override fun onTorchModeChanged(id: String, on: Boolean) { if (id == camId) torch = on } }
        cam.registerTorchCallback(cb, null)
        onDispose { cam.unregisterTorchCallback(cb) }
    }
    // Do Not Disturb and auto-rotate can change elsewhere (the shade, Settings): look again every few seconds.
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(3_000); tick++ } }
    val nm = remember { ctx.getSystemService(NotificationManager::class.java) }
    val dnd = remember(tick) { nm.currentInterruptionFilter.let { it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN } }
    val rotate = remember(tick) { Settings.System.getInt(ctx.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1 }

    val wifi = remember(tick) { ctx.getSystemService(WifiManager::class.java).isWifiEnabled }

    val u = (side / 150).value
    val gap = (10 * u).dp
    val pad = (14 * u).dp
    val t = (side - pad * 2 - gap) / 2
    Column(Modifier.size(side).clip(RoundedCornerShape(side * 0.22f)).background(Color.White.copy(alpha = 0.07f))
        .border(0.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(side * 0.22f)).padding(pad), verticalArrangement = Arrangement.spacedBy(gap)) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            Toggle(t, "Flashlight", "flashlight", torch, Color(0xFFFFD60A), Color.Black) {
                camId?.let { runCatching { cam.setTorchMode(it, !torch) } }
            }
            Toggle(t, "Do Not Disturb", "moon", dnd, Color(0xFF5E5CE6)) {
                if (nm.isNotificationPolicyAccessGranted) { nm.setInterruptionFilter(if (dnd) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY); tick++ }
                else start(view, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            Toggle(t, "Auto-rotate", "device-rotate", rotate, Color(0xFF30D158)) {
                if (Settings.System.canWrite(ctx)) { Settings.System.putInt(ctx.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (rotate) 0 else 1); tick++ }
                else start(view, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}")))
            }
            // Apps can't switch Wi-Fi since Android 10: the tile shows it and opens the system's Wi-Fi panel.
            Toggle(t, "Wi-Fi", "wifi-high", wifi, Color(0xFF0A84FF)) { start(view, Intent(Settings.Panel.ACTION_WIFI)) }
        }
    }
}

@Composable
private fun Toggle(t: Dp, label: String, glyph: String, on: Boolean, color: Color, ink: Color = Color.White, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val path = remember(glyph) { IPhoneIcons.glyph(ctx, glyph)?.asComposePath() }
    val tint = if (on) ink else Color.White
    Box(Modifier.size(t).clip(RoundedCornerShape(t * 0.3f)).background(if (on) color else Color.White.copy(alpha = 0.14f))
        .clickable(onClick = onClick)
        .semantics { contentDescription = label; role = Role.Switch; stateDescription = if (on) "On" else "Off" },
        contentAlignment = Alignment.Center) {
        if (path != null) Canvas(Modifier.size(t * 0.46f)) {
            scale(size.width / 256f, pivot = Offset.Zero) { drawPath(path, tint) }
        }
    }
}
