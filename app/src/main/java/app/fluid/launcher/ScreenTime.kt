package app.fluid.launcher

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import java.util.Calendar

/** Today's screen time from Android's usage events: the total, per app, and per hour for the chart. */
object ScreenTime {
    data class Day(val total: Long, val hours: LongArray, val top: List<Pair<String, Long>>)

    fun allowed(ctx: Context) = ctx.getSystemService(AppOpsManager::class.java)
        .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) == AppOpsManager.MODE_ALLOWED

    /** Adds the part of [from]..[to] that falls on today (from [dayStart]) to each hour's bar. */
    fun spread(hours: LongArray, from: Long, to: Long, dayStart: Long) {
        var t = maxOf(from, dayStart)
        while (t < to) {
            val hour = ((t - dayStart) / 3_600_000L).toInt()
            if (hour >= hours.size) return
            val end = minOf(to, dayStart + (hour + 1) * 3_600_000L)
            hours[hour] += end - t
            t = end
        }
    }

    fun today(ctx: Context): Day {
        val now = System.currentTimeMillis()
        val dayStart = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        // Home screens and system UI aren't "using an app".
        val home = ctx.packageManager.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }.toSet() + setOf("com.android.systemui", "com.sec.android.app.launcher", ctx.packageName)
        val events = ctx.getSystemService(UsageStatsManager::class.java).queryEvents(dayStart - 3_600_000L, now) // an hour early: catch apps already open at midnight
        val e = UsageEvents.Event()
        val open = HashMap<String, Long>()
        val perApp = HashMap<String, Long>()
        val hours = LongArray(24)
        fun close(pkg: String, from: Long, to: Long) {
            spread(hours, from, to, dayStart)
            perApp[pkg] = (perApp[pkg] ?: 0) + (to - maxOf(from, dayStart)).coerceAtLeast(0)
        }
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val pkg = e.packageName ?: continue
            if (pkg in home) continue
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> open.putIfAbsent(pkg, e.timeStamp)
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> open.remove(pkg)?.let { close(pkg, it, e.timeStamp) }
            }
        }
        open.forEach { (pkg, from) -> close(pkg, from, now) } // still on screen
        return Day(hours.sum(), hours, perApp.entries.sortedByDescending { it.value }.take(3).map { it.key to it.value })
    }

    fun format(ms: Long): String {
        val m = ms / 60_000
        return if (m < 60) "${m}m" else "${m / 60}h ${m % 60}m"
    }
}
