package app.fluid.launcher

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat

class FluidApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Apps.init(this)
        Media.init(this)
        widgetHost = FluidWidgetHost(this)
        Night.schedule(this)
        // Lumen's lock screen clock ticks on a non-wakeup alarm that Samsung holds back while Lumen is frozen (seen
        // minutes stale), so screen-on redraws it the moment the lock screen shows. Screen-on only reaches receivers
        // registered at runtime, and the launcher is the one app always running.
        ContextCompat.registerReceiver(this, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                runCatching { sendBroadcast(Intent("app.lumen.TICK").setClassName("app.lumen", "app.lumen.ClockWidget")) }
            }
        }, IntentFilter(Intent.ACTION_SCREEN_ON), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    companion object {
        /** One per process: a second host with the same id that stops listening would cut off the home's updates. */
        lateinit var widgetHost: FluidWidgetHost; private set
    }
}
