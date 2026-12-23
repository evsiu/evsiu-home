package com.evsiu.home

import android.content.Context
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.evsiu.home.core.home.Who
import com.evsiu.home.core.home.WhoIsWatching

/**
 * Who's watching (core/home/WhoIsWatching.kt): the frosted home screen behind, "Who's watching?" above a row of round profile
 * pictures with their names. The focused one lifts and its name lights up (no rings or borders); OK picks it, Back keeps whoever
 * was watching. Pictures are evsiu Media's own (the profile's tile from its server); a coloured disc with the initial stands in
 * until a picture arrives, or when there is none.
 */
class WhoView(
    context: Context,
    backdrop: Backdrop,
    private val u: Float,
    private val images: HomeImages?,
    private val people: List<Who>,
    private val focusId: String?,
    private val picked: (Who) -> Unit,
) : FrameLayout(context) {
    private val spring = PathInterpolator(0.25f, 1.1f, 0.4f, 1f)
    private val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; clipChildren = false; clipToPadding = false }
    private val cells = ArrayList<View>()

    init {
        clipChildren = false
        // the home screen behind, frosted (the same pre-blurred backdrop as the dock glass), then darkened
        addView(GlassView(context, backdrop, 0f, strong = true), LayoutParams(-1, -1))
        addView(View(context).apply { setBackgroundColor(0x8C000000.toInt()) }, LayoutParams(-1, -1))
        addView(TextView(context).apply {
            text = "Who's watching?"
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 64f * u)
            setTextColor(0xFFFFFFFF.toInt())
            typeface = Fonts.medium(context)
            includeFontPadding = false
            gravity = Gravity.CENTER
        }, LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = (300f * u).toInt() })
        addView(row, LayoutParams(-1, -2, Gravity.CENTER_VERTICAL).apply { topMargin = (60f * u).toInt() })
        people.forEach { cells += cell(it) }
    }

    private fun cell(p: Who): View {
        val d = (DIAMETER * u).toInt()
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isFocusable = true
            isFocusableInTouchMode = true
            defaultFocusHighlightOff(this)
            contentDescription = p.name
            clipChildren = false
        }
        val disc = FrameLayout(context).apply {
            outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) { o.setOval(0, 0, v.width, v.height) } }
            clipToOutline = true
            elevation = 0f
        }
        disc.addView(TextView(context).apply {
            text = WhoIsWatching.initial(p.name)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 92f * u)
            setTextColor(0xFFFFFFFF.toInt())
            typeface = Fonts.medium(context)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(WhoIsWatching.color(p.name), 0xFF1C1C1E.toInt())).apply { shape = GradientDrawable.OVAL }
        }, LayoutParams(-1, -1))
        p.picture?.let { url ->
            val img = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
            disc.addView(img, LayoutParams(-1, -1))
            images?.load(url, (d * LIFT).toInt()) { b -> if (b != null) { img.setImageBitmap(b); img.animate().alpha(1f).setDuration(250).start() } }
        }
        val name = TextView(context).apply {
            text = p.name
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 30f * u)
            setTextColor(0xFFFFFFFF.toInt())
            typeface = Fonts.medium(context)
            includeFontPadding = false
            alpha = 0.6f
            gravity = Gravity.CENTER
            maxLines = 1
        }
        box.addView(disc, LinearLayout.LayoutParams(d, d))
        box.addView(name, LinearLayout.LayoutParams((d * 1.3f).toInt(), -2).apply { topMargin = (34f * u).toInt() })
        box.setOnClickListener { picked(p) }
        box.onFocusChangeListener = OnFocusChangeListener { _, has ->
            val s = if (has) LIFT else 1f
            disc.animate().scaleX(s).scaleY(s).translationZ(if (has) 24f * u else 0f).setDuration(260).setInterpolator(spring).start()
            name.animate().alpha(if (has) 1f else 0.6f).translationY(if (has) 22f * u else 0f).setDuration(260).start()
        }
        row.addView(box, LinearLayout.LayoutParams(-2, -2).apply { val g = (GAP * u / 2).toInt(); leftMargin = g; rightMargin = g })
        return box
    }

    fun show() {
        alpha = 0f
        animate().alpha(1f).setDuration(320).start()
        val i = people.indexOfFirst { it.id == focusId }.coerceAtLeast(0)
        cells.getOrNull(i)?.requestFocus()
    }

    fun hide(done: () -> Unit) {
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        animate().alpha(0f).setDuration(260).withEndAction(done).start()
    }

    companion object {
        const val DIAMETER = 220f
        const val GAP = 64f
        const val LIFT = 1.14f
    }
}
