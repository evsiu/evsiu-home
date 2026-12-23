package com.evsiu.home

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.ImageView
import android.widget.TextView

/** the small pieces every page of evsiu Home is made of; [u] = pixels per point on the 1920-wide grid */
class Ui(val c: Context, val u: Float) {
    val spring = PathInterpolator(0.25f, 1.05f, 0.4f, 1f)

    fun px(v: Float) = (v * u).toInt()

    fun text(sizePt: Float, color: Int = WHITE) = TextView(c).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePt * u)
        setTextColor(color)
        typeface = Fonts.medium(c)
        includeFontPadding = false
    }

    fun icon(res: Int, color: Int = WHITE) = ImageView(c).apply { setImageResource(res); imageTintList = ColorStateList.valueOf(color) }

    fun plate(color: Int, radiusPt: Float) = GradientDrawable().apply { cornerRadius = radiusPt * u; setColor(color) }

    /** tvOS focus for a button: opaque white, black text and icon, a little larger; [paint] gets the ink colours */
    fun focusable(v: View, radiusPt: Float, idleColor: Int, grow: Float, paint: (ink: Int, soft: Int) -> Unit) {
        val idle = GlassPlate(radiusPt * u, u, idleColor)
        val lit = plate(WHITE, radiusPt)
        v.background = idle
        v.isFocusable = true
        v.isFocusableInTouchMode = true
        defaultFocusHighlightOff(v)
        v.setOnFocusChangeListener { _, has ->
            v.background = if (has) lit else idle
            if (has) paint(BLACK, 0x99000000.toInt()) else paint(WHITE, SOFT)
            v.animate().scaleX(if (has) grow else 1f).scaleY(if (has) grow else 1f).translationZ(if (has) 14f * u else 0f).setDuration(200).setInterpolator(spring).start()
        }
    }

    companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val BLACK = 0xFF000000.toInt()
        const val SOFT = 0xA6FFFFFF.toInt()
        const val PLATE = 0x24FFFFFF
    }
}

/** small text straight on a picture: a soft dark halo, so it also reads on a bright or busy one */
fun TextView.halo(u: Float) = setShadowLayer(12f * u, 0f, 0f, 0xE6000000.toInt())
