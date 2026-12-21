package com.evsiu.home

import android.content.Context
import android.graphics.Typeface
import android.os.Build

/**
 * One typeface for the whole home screen: Inter Medium (licenses/Inter-OFL.txt), the weight Apple's tvOS text styles use almost
 * everywhere (Title 1 down to Caption 2). Subset to Latin so it stays small. Falls back to the system's medium sans.
 */
object Fonts {
    @Volatile private var cached: Typeface? = null

    fun medium(c: Context): Typeface = cached ?: load(c).also { cached = it }

    private fun load(c: Context): Typeface =
        if (Build.VERSION.SDK_INT >= 26) try { c.resources.getFont(R.font.inter_medium) } catch (_: Exception) { fallback() } else fallback()

    private fun fallback(): Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
}
