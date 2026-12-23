package com.evsiu.home

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The hold-OK menu on an app tile (tvOS: hold Select): a small clear-glass card beside the tile with Move, Hide from Home and
 * App info. The focused choice is a white pill with black text, the way tvOS draws it.
 */
class TileMenu(context: Context, backdrop: Backdrop, private val u: Float, choices: List<Pair<String, () -> Unit>>) : android.widget.FrameLayout(context) {
    private val spring = PathInterpolator(0.25f, 1.1f, 0.4f, 1f)
    private val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val rows = ArrayList<View>()

    init {
        clipChildren = false
        addView(GlassView(context, backdrop, 36f * u, strong = true), LayoutParams(-1, -1))
        val p = (16f * u).toInt()
        addView(list, LayoutParams(-1, -2).apply { setMargins(p, p, p, p) })
        for ((label, act) in choices) {
            val idle = GradientDrawable().apply { cornerRadius = 37f * u; setColor(0x00000000) }
            val lit = GradientDrawable().apply { cornerRadius = 37f * u; setColor(0xFFFFFFFF.toInt()) }
            val r = TextView(context).apply {
                text = label
                contentDescription = label
                setTextSize(TypedValue.COMPLEX_UNIT_PX, 31f * u)
                setTextColor(0xFFFFFFFF.toInt())
                typeface = Fonts.medium(context)
                gravity = Gravity.CENTER_VERTICAL
                val h = (30f * u).toInt()
                setPadding(h, 0, h, 0)
                minimumHeight = (74f * u).toInt()
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                background = idle
                isFocusable = true
                isFocusableInTouchMode = true
                defaultFocusHighlightOff(this)
                setOnClickListener { act() }
                onFocusChangeListener = OnFocusChangeListener { v, has ->
                    (v as TextView).background = if (has) lit else idle
                    v.setTextColor(if (has) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
                }
            }
            list.addView(r, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (6f * u).toInt() })
            rows += r
        }
    }

    fun show() {
        alpha = 0f; scaleX = 0.92f; scaleY = 0.92f
        animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(spring).start()
        rows.firstOrNull()?.requestFocus()
    }

    fun hide(done: () -> Unit) {
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        animate().alpha(0f).scaleX(0.95f).scaleY(0.95f).setDuration(160).withEndAction(done).start()
    }

    companion object {
        const val WIDTH = 470f
    }
}
