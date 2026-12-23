package com.evsiu.home

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import com.evsiu.home.core.home.AppEntry

/**
 * The emulator check in CI (scripts/emulator-check.sh): on an emulator the app can be started with a made-up app list and a test
 * server, so every page of the very build that ships is checked and photographed. On a real box all of it is ignored.
 */
object Demo {
    private fun debug(c: Context) = c.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 || Build.HARDWARE in setOf("ranchu", "goldfish")

    fun take(c: Context, i: Intent?) {
        if (!debug(c) || i == null) return
        val e = c.getSharedPreferences("demo", Context.MODE_PRIVATE).edit()
        i.getStringExtra("demoApps")?.let { e.putString("apps", it) }
        i.getStringExtra("demoServer")?.let { e.putString("server", it) }
        e.commit()
    }

    /** "package=Name;package=Name" */
    fun apps(c: Context): List<AppEntry>? = if (!debug(c)) null else
        c.getSharedPreferences("demo", Context.MODE_PRIVATE).getString("apps", null)?.split(';')?.mapNotNull { p -> p.split('=').takeIf { it.size == 2 }?.let { AppEntry(it[0], it[1]) } }

    /** three made-up phone icons, the kinds Google Play apps bring: a filled square, a loose logo and a layered one */
    fun icon(pkg: String): Drawable? {
        if (!pkg.startsWith("demo.icon.")) return null
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun art(draw: (Canvas) -> Unit) = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888).let { b -> draw(Canvas(b)); BitmapDrawable(null as android.content.res.Resources?, b) }
        fun wave(c: Canvas, color: Int, s: Float) {
            paint.shader = null; paint.color = color
            for ((i, t) in floatArrayOf(.3f, .62f, 1f, .5f, .78f).withIndex()) { val x = 96 + (i - 2) * 24f * s; c.drawRoundRect(x - 8 * s, 96 - 46 * t * s, x + 8 * s, 96 + 46 * t * s, 8 * s, 8 * s, paint) }
        }
        return when (pkg) {
            "demo.icon.square" -> art { c ->
                paint.shader = LinearGradient(0f, 0f, 0f, 192f, 0xFFFFA23A.toInt(), 0xFFE8432E.toInt(), Shader.TileMode.CLAMP)
                c.drawRoundRect(0f, 0f, 192f, 192f, 40f, 40f, paint); wave(c, 0xFFFFFFFF.toInt(), 1f)
            }
            "demo.icon.logo" -> art { c -> wave(c, 0xFF1E9E63.toInt(), 1.7f) }
            else -> if (android.os.Build.VERSION.SDK_INT >= 26) android.graphics.drawable.AdaptiveIconDrawable(android.graphics.drawable.ColorDrawable(0xFF26215C.toInt()), art { c -> wave(c, 0xFF8FE3FF.toInt(), 1f) }) else null
        }
    }

    fun server(c: Context): String? = if (!debug(c)) null else c.getSharedPreferences("demo", Context.MODE_PRIVATE).getString("server", null)

    /** which title a press opened, for the check to read from the log (the emulator has no evsiu Media to open it) */
    fun opened(c: Context, uri: String) { if (debug(c)) android.util.Log.i("evsiuOpen", "[$uri]") }

    /** what the remote is on, for the check to read from the log */
    fun watchFocus(c: Context, root: android.view.View) {
        if (debug(c)) root.viewTreeObserver.addOnGlobalFocusChangeListener { _, new -> android.util.Log.i("evsiuFocus", "[" + (new?.contentDescription ?: "none") + "]") }
    }
}
