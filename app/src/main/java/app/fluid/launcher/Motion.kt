package app.fluid.launcher

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

// ---------- Coming home: the home assembles itself ----------

/** The home's return progress, 0..1 over [ENTER_MS], linear; each part eases its own slice of it. */
val LocalEnter = compositionLocalOf<() -> Float> { { 1f } }

const val ENTER_MS = 620

/** One part's progress: starts at [delay] (fraction of the whole return), takes [length], eased. */
fun stage(enter: Float, delay: Float, length: Float = 0.5f) =
    FastOutSlowInEasing.transform(((enter - delay) / length).coerceIn(0f, 1f))

/** Rise in: fades up from 14dp below, starting at [delay]. Draw-only. */
fun Modifier.rise(enter: () -> Float, delay: Float) = graphicsLayer {
    val t = stage(enter(), delay)
    alpha = t
    translationY = (1f - t) * 14.dp.toPx()
}

/** The hairline draws itself from the side the column is aligned to. */
fun Modifier.drawIn(enter: () -> Float, delay: Float, align: Alignment.Horizontal) = graphicsLayer {
    scaleX = stage(enter(), delay)
    transformOrigin = TransformOrigin(when (align) { Alignment.End -> 1f; Alignment.CenterHorizontally -> 0.5f; else -> 0f }, 0.5f)
}

// ---------- Tilt depth ----------

/**
 * Turns the gravity direction (device x and y of "up", from the game rotation vector) into a parallax tilt in
 * -1..1. A slow baseline follows however you hold the phone, so only changes in tilt move things, and they
 * drift back home when you hold still; a light low-pass takes out sensor jitter.
 */
class TiltFilter(private val range: Float = 0.18f, private val follow: Float = 0.012f, private val smooth: Float = 0.25f) {
    private var baseX = Float.NaN
    private var baseY = Float.NaN
    var x = 0f; private set
    var y = 0f; private set

    fun feed(gx: Float, gy: Float) {
        if (baseX.isNaN()) { baseX = gx; baseY = gy }
        baseX += (gx - baseX) * follow
        baseY += (gy - baseY) * follow
        x += (((gx - baseX) / range).coerceIn(-1f, 1f) - x) * smooth
        y += (((gy - baseY) / range).coerceIn(-1f, 1f) - y) * smooth
    }

    fun reset() { baseX = Float.NaN; x = 0f; y = 0f }
}

/**
 * Feeds [ui]'s tilt while the home is resumed (the sensor is off whenever an app covers the home or the screen
 * is off). Nothing runs when Tilt depth is off or the system's animations are switched off.
 */
@Composable
fun TiltSensor(ui: HomeState) {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val on = Store.tilt.value && animationsOn(ctx)
    DisposableEffect(lifecycle, on) {
        val sensors = ctx.getSystemService(SensorManager::class.java)
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        if (!on || sensor == null) {
            ui.tiltX = 0f; ui.tiltY = 0f
            return@DisposableEffect onDispose {}
        }
        val filter = TiltFilter()
        val m = FloatArray(9)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(m, e.values)
                filter.feed(m[6], m[7]) // world "up" seen from the device: x across, y along the screen
                ui.tiltX = filter.x
                ui.tiltY = filter.y
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
                Lifecycle.Event.ON_PAUSE -> { sensors.unregisterListener(listener); filter.reset(); ui.tiltX = 0f; ui.tiltY = 0f }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            sensors.unregisterListener(listener)
        }
    }
}

/** Respects Settings > Accessibility > Remove animations. */
fun animationsOn(ctx: Context) = Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
