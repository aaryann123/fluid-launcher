package app.fluid.launcher

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.VibratorManager
import android.service.notification.StatusBarNotification
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private const val NIGHT_START = 23 * 60
private const val NIGHT_END = 6 * 60

/** 11 PM to 6 AM. */
internal fun inNight(minuteOfDay: Int) = minuteOfDay >= NIGHT_START || minuteOfDay < NIGHT_END

/** Remembers each caller's last call; a call within 15 minutes of the one before is a repeat. */
internal class RepeatCalls(private val window: Long = 15 * 60_000L) {
    private val last = HashMap<String, Long>()
    fun isRepeat(caller: String, now: Long): Boolean = (last.put(caller, now)?.let { now - it <= window } ?: false)
}

/** One sound at a time for the whole app (the timer, a repeat WhatsApp call), played as an alarm so it gets through DND. */
internal object Ringer {
    private val main = Handler(Looper.getMainLooper())
    private var tone: Ringtone? = null
    private val quiet = Runnable { stop() }
    val ringing get() = tone != null

    fun start(ctx: Context, type: Int, maxMs: Long) {
        stop()
        tone = RingtoneManager.getRingtone(ctx.applicationContext, RingtoneManager.getDefaultUri(type))?.apply {
            audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
            isLooping = true
            play()
        }
        ctx.getSystemService(VibratorManager::class.java).defaultVibrator
            .vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 250, 400, 250, 400), -1))
        main.postDelayed(quiet, maxMs)
    }

    fun stop() {
        main.removeCallbacks(quiet)
        tone?.stop()
        tone = null
    }
}

/**
 * Do Not Disturb every night from 11 PM to 6 AM. Only repeat callers and alarms get through; repeat WhatsApp calls
 * are rung by [WhatsCalls], since Android's repeat-caller rule only knows phone calls.
 */
object Night {
    private const val ON = "app.fluid.launcher.NIGHT_ON"
    private const val OFF = "app.fluid.launcher.NIGHT_OFF"

    /** Sets both alarms; if it's already night and tonight hasn't been switched on yet (first install), switches on now. */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val now = LocalDateTime.now()
        fun next(min: Int) = now.toLocalDate().atTime(LocalTime.of(min / 60, min % 60)).let { if (it.isAfter(now)) it else it.plusDays(1) }
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // ponytail: inexact 5-minute windows, no exact-alarm permission; DND may start a few minutes after 11.
        am.setWindow(AlarmManager.RTC_WAKEUP, next(NIGHT_START), 5 * 60_000L, pending(ctx, ON))
        am.setWindow(AlarmManager.RTC_WAKEUP, next(NIGHT_END), 5 * 60_000L, pending(ctx, OFF))
        val night = inNight(now.hour * 60 + now.minute)
        if (night && Store.nightOn.value != tonight(now)) set(ctx, true)
        else if (!night && Store.nightOn.value.isNotEmpty()) set(ctx, false) // the phone was off at 6 AM and missed the switch-off
    }

    private fun tonight(now: LocalDateTime): String = (if (now.hour * 60 + now.minute < NIGHT_END) now.toLocalDate().minusDays(1) else now.toLocalDate()).toString()

    private fun pending(ctx: Context, action: String) = PendingIntent.getBroadcast(ctx, action.hashCode(),
        Intent(action).setClass(ctx, NightReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    internal fun onAlarm(ctx: Context, action: String?) {
        when (action) { ON -> set(ctx, true); OFF -> set(ctx, false) }
        schedule(ctx)
    }

    private fun set(ctx: Context, on: Boolean) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) return
        if (on) {
            Store.nightOn.value = tonight(LocalDateTime.now())
            nm.notificationPolicy = NotificationManager.Policy(
                NotificationManager.Policy.PRIORITY_CATEGORY_REPEAT_CALLERS or NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS or
                    NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA, // without this, music and videos are muted too
                NotificationManager.Policy.PRIORITY_SENDERS_ANY, NotificationManager.Policy.PRIORITY_SENDERS_ANY)
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        } else {
            Store.nightOn.value = ""
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        }
    }
}

/** Night alarms, and setting them again after a restart. */
class NightReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Store.init(ctx)
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) Night.schedule(ctx) else Night.onAlarm(ctx, intent.action)
    }
}

/** Rings out loud when the same person calls on WhatsApp twice within 15 minutes while Do Not Disturb is on. */
internal object WhatsCalls {
    private val apps = setOf("com.whatsapp", "com.whatsapp.w4b")
    private val calls = RepeatCalls()
    private val live = HashSet<String>() // incoming-call notifications seen; WhatsApp re-posts the same one while it rings
    private var ringingFor: String? = null

    private fun incoming(sbn: StatusBarNotification) = sbn.packageName in apps &&
        sbn.notification.category == Notification.CATEGORY_CALL && sbn.notification.fullScreenIntent != null

    fun posted(ctx: Context, sbn: StatusBarNotification) {
        if (!incoming(sbn) || !live.add(sbn.key)) return
        val caller = sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val repeat = calls.isRepeat(caller, System.currentTimeMillis())
        val dnd = ctx.getSystemService(NotificationManager::class.java).currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        if (repeat && dnd) {
            ringingFor = sbn.key
            Ringer.start(ctx, RingtoneManager.TYPE_RINGTONE, 45_000)
        }
    }

    /** Answered, declined or missed: the call notification goes, and so does the ring. */
    fun removed(sbn: StatusBarNotification) {
        live.remove(sbn.key)
        if (sbn.key == ringingFor) { ringingFor = null; Ringer.stop() }
    }
}
