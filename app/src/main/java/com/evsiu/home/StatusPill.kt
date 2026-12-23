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

/**
 * The small glass capsule at the top right of the home screen: the time and the profile that is watching. Up from the apps (or from the
 * Top Shelf) lands on it and OK opens the Control Center, so a remote without a Menu key gets there too. On it: white with dark ink,
 * a little larger, its name underneath, like every other button. The capsule itself is [button], so this box can lock it like the other layers.
 */
@SuppressLint("ViewConstructor")
class StatusPill(context: Context, backdrop: Backdrop, private val u: Float, open: () -> Unit) : FrameLayout(context) {
    val button = FrameLayout(context)
    val glass = GlassView(context, backdrop, HEIGHT / 2 * u, text = true)
    private val ui = Ui(context, u)
    private val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val face = Avatar(context, u, 40f)
    /** a FrameLayout, not a plain View: that one asks for all the room there is, and stretched the capsule across the screen */
    private val lit = FrameLayout(context).apply { background = ui.plate(Ui.WHITE, HEIGHT / 2); alpha = 0f }
    private val time = TextClock(context).apply {
        format12Hour = "h:mm a"; format24Hour = "HH:mm"
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 25f * u)
        typeface = Fonts.medium(context)
        includeFontPadding = false
    }
    private val name = ui.text(22f).apply { text = NAME; alpha = 0f; halo(u) }
    private var shown: Who? = null

    init {
        clipChildren = false
        button.clipChildren = false
        button.addView(glass, LayoutParams(-1, -1))
        button.addView(lit, LayoutParams(-1, -1))
        row.addView(time, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = ui.px(24f); rightMargin = ui.px(24f) })
        row.addView(face, LinearLayout.LayoutParams(ui.px(40f), ui.px(40f)).apply { rightMargin = ui.px(12f); leftMargin = ui.px(-8f) })
        face.visibility = View.GONE
        button.addView(row, LayoutParams(-2, -1))
        button.contentDescription = NAME
        button.isFocusable = true
        button.isFocusableInTouchMode = true
        defaultFocusHighlightOff(button)
        button.setOnClickListener { open() }
        button.setOnFocusChangeListener { _, has -> paint(has) }
        addView(button, LayoutParams(-2, ui.px(HEIGHT), Gravity.TOP or Gravity.END))
        addView(name, LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = ui.px(HEIGHT + 16f); rightMargin = ui.px(6f) })
        ink(false)
    }

    private fun ink(on: Boolean) {
        time.setTextColor(if (on) Ui.BLACK else Ui.WHITE)
        if (on) time.setShadowLayer(0f, 0f, 0f, 0) else time.setShadowLayer(6f * u, 0f, u, 0x66000000)
    }

    private fun paint(has: Boolean) {
        ink(has)
        lit.animate().alpha(if (has) 1f else 0f).setDuration(120).start()
        name.animate().alpha(if (has) 1f else 0f).setDuration(180).start()
        button.pivotX = button.width.toFloat(); button.pivotY = 0f // it sits in the corner: it grows inwards
        button.animate().scaleX(if (has) 1.1f else 1f).scaleY(if (has) 1.1f else 1f).setDuration(200).setInterpolator(ui.spring).start()
    }

    fun person(p: Who?, images: HomeImages?) {
        if (p == shown) return
        shown = p
        face.visibility = if (p == null) View.GONE else View.VISIBLE
        if (p != null) face.set(p, images)
    }

    companion object {
        const val NAME = "Control Center"
        private const val HEIGHT = 60f
    }
}

/** a profile's round picture; a coloured disc with the initial until it arrives, or when there is none */
@SuppressLint("ViewConstructor")
class Avatar(context: Context, private val u: Float, private val size: Float) : FrameLayout(context) {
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
        p.picture?.let { url -> images?.load(url, (size * u).toInt()) { b -> if (b != null) picture.setImageBitmap(b) } }
    }
}
