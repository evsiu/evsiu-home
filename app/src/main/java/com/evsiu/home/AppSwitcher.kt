package com.evsiu.home

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.evsiu.home.core.home.AppEntry

/**
 * The app switcher (tvOS: press the TV button twice): the apps opened last from this home screen, most recent first, as big
 * cards over the frosted home screen. OK opens one; Back closes. Android keeps other apps' live pictures to itself, so the cards
 * show each app's own TV banner, the same art as its tile.
 */
class AppSwitcher(
    context: Context,
    backdrop: Backdrop,
    private val u: Float,
    apps: List<Pair<AppEntry, TileArt?>>,
    private val open: (AppEntry) -> Unit,
) : FrameLayout(context) {
    private val spring = PathInterpolator(0.25f, 1.1f, 0.4f, 1f)
    private val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
    private val cards = ArrayList<View>()
    private val pictures = HashMap<String, AppTile>()

    /** the picture drawn for a card's size takes the place of the tile's */
    fun sharpen(pkg: String, art: TileArt) { pictures[pkg]?.setArt(art, fade = false) }

    init {
        addView(GlassView(context, backdrop, 0f, strong = true), LayoutParams(-1, -1))
        addView(View(context).apply { setBackgroundColor(0x73000000) }, LayoutParams(-1, -1))
        val scroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; isFillViewport = false }
        val side = (80f * u).toInt()
        row.setPadding(side, (60f * u).toInt(), side, (60f * u).toInt())
        scroll.addView(row, LayoutParams(-2, -2))
        addView(scroll, LayoutParams(-1, -2, Gravity.CENTER_VERTICAL))
        for ((a, art) in apps) cards += card(a, art)
    }

    private fun card(a: AppEntry, art: TileArt?): View {
        val w = (CARD_W * u).toInt()
        val h = (CARD_W * 0.6f * u).toInt()
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; isFocusable = true; isFocusableInTouchMode = true; clipChildren = false; defaultFocusHighlightOff(this); contentDescription = a.label }
        // the card (box) takes focus and OK; the tile inside is only its picture
        val tile = AppTile(context, a, art, 30f * u, grow = LIFT).apply { isFocusable = false; isFocusableInTouchMode = false }
        pictures[a.pkg] = tile
        val name = TextView(context).apply {
            text = a.label
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 28f * u)
            setTextColor(0xFFFFFFFF.toInt())
            typeface = Fonts.medium(context)
            gravity = Gravity.CENTER
            alpha = 0.6f
            maxLines = 1
        }
        box.addView(tile, LinearLayout.LayoutParams(w, h))
        box.addView(name, LinearLayout.LayoutParams(w, -2).apply { topMargin = (26f * u).toInt() })
        box.setOnClickListener { open(a) }
        box.onFocusChangeListener = OnFocusChangeListener { _, has ->
            tile.focusChanged(has, 0)
            name.animate().alpha(if (has) 1f else 0.6f).translationY(if (has) h * 0.05f else 0f).setDuration(260).start()
        }
        row.addView(box, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = (56f * u).toInt() })
        return box
    }

    fun show() {
        alpha = 0f
        animate().alpha(1f).setDuration(260).start()
        // the app you came from is first and focused (tvOS centres the current app); one step right is the one before it
        cards.firstOrNull()?.requestFocus()
    }

    fun hide(done: () -> Unit) {
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        animate().alpha(0f).setDuration(200).withEndAction(done).start()
    }

    companion object {
        const val CARD_W = 640f
        const val LIFT = 1.1f
    }
}
