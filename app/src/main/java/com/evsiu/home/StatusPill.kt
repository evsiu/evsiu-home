package com.evsiu.home

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import com.evsiu.home.core.home.Who
import com.evsiu.home.core.home.WhoIsWatching

/** the small glass capsule at the top right of the home screen: the time and the profile that is watching */
@SuppressLint("ViewConstructor")
class StatusPill(context: Context, backdrop: Backdrop, private val u: Float) : FrameLayout(context) {
    private val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val face = Avatar(context, u, 40f)
    private var shown: Who? = null

    init {
        addView(GlassView(context, backdrop, 30f * u), LayoutParams(-1, -1))
        row.addView(TextClock(context).apply {
            format12Hour = "h:mm a"; format24Hour = "HH:mm"
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 25f * u)
            setTextColor(-1)
            typeface = Fonts.medium(context)
            includeFontPadding = false
            setShadowLayer(6f * u, 0f, u, 0x66000000)
        }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = (24f * u).toInt(); rightMargin = (24f * u).toInt() })
        row.addView(face, LinearLayout.LayoutParams((40f * u).toInt(), (40f * u).toInt()).apply { rightMargin = (12f * u).toInt(); leftMargin = (-8f * u).toInt() })
        face.visibility = View.GONE
        addView(row, LayoutParams(-2, -1))
    }

    fun person(p: Who?, images: HomeImages?) {
        if (p == shown) return
        shown = p
        face.visibility = if (p == null) View.GONE else View.VISIBLE
        if (p != null) face.set(p, images)
    }
}

/** a profile's round picture; a coloured disc with the initial until it arrives, or when there is none */
@SuppressLint("ViewConstructor")
class Avatar(context: Context, u: Float, size: Float) : FrameLayout(context) {
    private val letter = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size * 0.44f * u)
        setTextColor(-1)
        typeface = Fonts.medium(context)
        includeFontPadding = false
    }
    private val picture = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }

    init {
        outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) { o.setOval(0, 0, v.width, v.height) } }
        clipToOutline = true
        addView(letter, LayoutParams(-1, -1))
        addView(picture, LayoutParams(-1, -1))
    }

    fun set(p: Who, images: HomeImages?) {
        letter.text = WhoIsWatching.initial(p.name)
        letter.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(WhoIsWatching.color(p.name), 0xFF1C1C1E.toInt())).apply { shape = GradientDrawable.OVAL }
        picture.setImageDrawable(null)
        p.picture?.let { url -> images?.load(url) { b -> if (b != null) picture.setImageBitmap(b) } }
    }
}
