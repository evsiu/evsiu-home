package com.evsiu.home

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.HandlerThread

/**
 * The soft tick as focus moves (tvOS plays one on every move; Control Center turns it off). Our own sound (res/raw/focus_tick.wav,
 * made for evsiu), played from memory by SoundPool so a fast run of presses never lags. Played from its own thread: on some
 * boxes the audio service answers slowly, and that wait must never sit between two presses.
 */
class Clicks(context: Context) {
    private val prefs = HomePrefs(context)
    private val thread = HandlerThread("evsiu-clicks").apply { start() }
    private val h = Handler(thread.looper)
    private val pool = SoundPool.Builder().setMaxStreams(2)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        .build()
    private val tick = pool.load(context, R.raw.focus_tick, 1)
    private var last = 0L

    fun focus() {
        if (!prefs.clicks) return
        val now = android.os.SystemClock.uptimeMillis()
        if (now - last < 45) return // a held key: one tick per step the eye can follow
        last = now
        h.post { try { pool.play(tick, 0.5f, 0.5f, 1, 0, 1f) } catch (_: Exception) { } }
    }

    fun release() { h.post { pool.release() }; thread.quitSafely() }
}
