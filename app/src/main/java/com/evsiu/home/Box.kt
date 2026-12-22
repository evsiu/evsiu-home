package com.evsiu.home

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.evsiu.home.core.home.BoxPower
import com.evsiu.home.core.home.SoundOutput
import java.net.HttpURLConnection
import java.net.URL

/** Sleep and the sound plug, through the Zidoo's own control service on the box (core/home/BoxPower.kt). Blocking: call it off the main thread. */
object Box {
    fun sleepNow(): Boolean {
        val url = BoxPower.keyUrl(BoxPower.STANDBY) ?: return false
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 3000; c.readTimeout = 5000
            try { c.responseCode == 200 && BoxPower.accepted(c.inputStream.bufferedReader().use { it.readText() }) } finally { c.disconnect() }
        } catch (_: Exception) { false }
    }

    /** the plug the box sends its sound to, or null when it doesn't say (core/home/SoundOutput.kt). Only reads. */
    fun soundOutput(): String? = try {
        val c = URL(SoundOutput.URL).openConnection() as HttpURLConnection
        c.connectTimeout = 1500; c.readTimeout = 3000
        try { if (c.responseCode == 200) SoundOutput.selected(c.inputStream.bufferedReader().use { it.readText() }) else null } finally { c.disconnect() }
    } catch (_: Exception) { null }
}

/** the sleep timer (Control Center): one alarm, kept by the system while evsiu Home is in the background */
object SleepTimer {
    private fun pending(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(ctx, 0, Intent(ctx, SleepReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** [min] minutes from now, or 0 to turn it off */
    fun set(ctx: Context, min: Int) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val prefs = HomePrefs(ctx)
        am.cancel(pending(ctx))
        if (min <= 0) { prefs.sleepAt = 0L; return }
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + min * 60_000L, pending(ctx))
        prefs.sleepAt = System.currentTimeMillis() + min * 60_000L
    }
}

class SleepReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        HomePrefs(context).sleepAt = 0L
        val r = goAsync()
        Thread({ try { Box.sleepNow() } finally { r.finish() } }, "evsiu-sleep").start()
    }
}
