package com.evsiu.home

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.evsiu.home.core.home.Aerial
import com.evsiu.home.core.home.Aerials
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * The screensaver picture (core/home/Aerials.kt): titles' backdrops one after another, each drifting slowly (scale + slide on the
 * RenderThread, nothing redrawn per frame) and cross-fading into the next, with the title small in the lower left. Used by the
 * box's own screen saver (EvsiuDream.kt) and by evsiu Home itself when the box's firmware never starts one.
 */
class ScreenSaverView(context: Context, private val media: MediaLink) : FrameLayout(context) {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "evsiu-saver").also { it.isDaemon = true } }
    private val u = resources.displayMetrics.widthPixels / 1920f
    private val a = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
    private val b = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
    private val name = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 29f * u)
        setTextColor(0xD9FFFFFF.toInt())
        typeface = Fonts.medium(context)
        setShadowLayer(10f * u, 0f, 2f * u, 0x99000000.toInt())
        alpha = 0f
    }
    private var images: HomeImages? = null
    private var list: List<Aerial> = emptyList()
    private var n = 0
    private var front = true
    private var running = false

    private val next = object : Runnable {
        override fun run() {
            if (!running || list.isEmpty()) return
            val item = list[n % list.size]
            val k = n
            n++
            images?.loadArt(item.backdrop) { pic ->
                if (!running) return@loadArt
                if (pic == null) { main.postDelayed(this, 1000); return@loadArt }
                val inV = if (front) b else a
                val outV = if (front) a else b
                front = !front
                inV.setImageBitmap(pic.bitmap)
                val d = Aerials.drift(k)
                inV.scaleX = d[0]; inV.scaleY = d[0]; inV.translationX = 0f; inV.translationY = 0f
                inV.animate().alpha(1f).setDuration(Aerials.FADE_MS).setInterpolator(LinearInterpolator()).start()
                // the drift runs a little longer than the picture is shown, so it never stops before the fade
                inV.animate().scaleX(d[1]).scaleY(d[1]).translationX(d[2] * width).translationY(d[3] * height)
                    .setDuration(Aerials.SHOW_MS + Aerials.FADE_MS * 2).setInterpolator(LinearInterpolator()).start()
                outV.animate().alpha(0f).setDuration(Aerials.FADE_MS).setInterpolator(LinearInterpolator()).start()
                name.animate().alpha(0f).setDuration(600).withEndAction {
                    name.text = item.title
                    name.animate().alpha(1f).setDuration(1200).start()
                }.start()
                // warm the one after
                list.getOrNull((k + 1) % list.size)?.let { images?.loadArt(it.backdrop) { } }
                main.postDelayed(this, Aerials.SHOW_MS)
            }
        }
    }

    init {
        setBackgroundColor(0xFF000000.toInt())
        addView(a, LayoutParams(-1, -1))
        addView(b, LayoutParams(-1, -1))
        addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0x8C000000.toInt(), 0x00000000))
        }, LayoutParams(-1, (300f * u).toInt(), Gravity.BOTTOM))
        addView(name, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { leftMargin = (80f * u).toInt(); bottomMargin = (60f * u).toInt() })
        isFocusable = false
    }

    /** reads the pictures from evsiu Media's Home page and starts; nothing to show (not set up, server away) = a calm black screen */
    fun start() {
        if (running) return
        running = true
        io.execute {
            val cfg = media.config()
            val srv = cfg?.server ?: return@execute
            val got = try {
                val c = URL("$srv/api/home").openConnection() as HttpURLConnection
                c.connectTimeout = 6000; c.readTimeout = 12000
                c.setRequestProperty("Accept", "application/json")
                cfg.session?.let { c.setRequestProperty("x-evsiu-session", it) }
                try { if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null } finally { c.disconnect() }
            } catch (_: Exception) { null } ?: return@execute
            val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date()).toLong()
            val parsed = Aerials.parse(got, srv, day)
            main.post {
                if (!running) return@post
                images = HomeImages({ it.startsWith("$srv/") }, resources.displayMetrics.widthPixels.coerceAtMost(3840))
                list = parsed
                main.post(next)
            }
        }
    }

    fun stop() {
        running = false
        main.removeCallbacks(next)
        a.animate().cancel(); b.animate().cancel(); name.animate().cancel()
        images?.close()
        images = null
        io.shutdownNow()
    }
}
