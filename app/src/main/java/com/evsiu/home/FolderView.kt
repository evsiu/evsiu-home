package com.evsiu.home

import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import com.evsiu.home.core.home.AppEntry

/**
 * An open folder: the frosted home screen behind, the folder's name, and its apps as the same tiles as Home, as many to a row. OK opens
 * an app; hold OK offers Remove from folder; Back closes.
 */
class FolderView(
    context: Context,
    backdrop: Backdrop,
    private val u: Float,
    name: String,
    apps: List<AppEntry>,
    art: Map<String, TileArt>,
    private val cols: Int,
    private val w: Float,
    private val open: (AppEntry) -> Unit,
    private val hold: (AppTile) -> Unit,
) : FrameLayout(context) {
    val tiles = ArrayList<AppTile>()
    /** the tile whose menu is open: it stays lifted while the menu has the remote */
    var held: AppTile? = null
    private val spring = PathInterpolator(0.25f, 1.05f, 0.4f, 1f)

    init {
        clipChildren = false
        addView(GlassView(context, backdrop, 0f, strong = true), LayoutParams(-1, -1))
        addView(View(context).apply { setBackgroundColor(0x80000000.toInt()) }, LayoutParams(-1, -1))
        // the folder stands in the middle of the screen: its name, then its apps, centred however few there are
        val rows = (apps.size + cols - 1) / cols
        val tall = (rows.coerceIn(1, 3) * row(w) - (row(w) - w * 0.6f)) * u
        val top = ((1080f * u - tall) / 2 + 40f * u).toInt()
        val left = (1920f - (apps.size.coerceIn(1, cols) * (w + 50f) - 50f)) / 2
        val grid = FrameLayout(context).apply { clipChildren = false }
        addView(grid, LayoutParams(-1, (rows.coerceAtLeast(1) * row(w) * u).toInt()).apply { topMargin = top })
        val title = text(52f).apply { text = name }
        addView(title, LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL).apply { topMargin = top - (130f * u).toInt() })
        for ((i, a) in apps.withIndex()) {
            val row = i / cols
            val x = ((left + (i % cols) * (w + 50f)) * u).toInt(); val y = (row * row(w) * u).toInt()
            val label = text(27f).apply { text = a.label; alpha = 0f; gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            val t = AppTile(context, a, art[a.pkg], w * 0.07f * u)
            t.setOnClickListener { open(a) }
            t.setOnLongClickListener { hold(t); true }
            t.onFocusChangeListener = OnFocusChangeListener { _, has ->
                if (has || t !== held) t.focusChanged(has, 0)
                label.animate().alpha(if (has) 1f else 0f).setDuration(180).start()
                // three rows fit; further down the grid moves up, and the name makes room
                if (has) (row - 2).coerceAtLeast(0).let { up ->
                    grid.animate().translationY(-up * row(w) * u).setDuration(320).setInterpolator(spring).start()
                    title.animate().alpha(if (up == 0) 1f else 0f).setDuration(200).start()
                }
            }
            grid.addView(t, LayoutParams((w * u).toInt(), (w * 0.6f * u).toInt()).apply { leftMargin = x; topMargin = y })
            grid.addView(label, LayoutParams((w * u).toInt(), -2).apply { leftMargin = x; topMargin = y + ((w * 0.6f + 30f) * u).toInt() })
            tiles += t
        }
    }

    private fun text(size: Float) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size * u)
        setTextColor(0xFFFFFFFF.toInt())
        typeface = Fonts.medium(context)
        includeFontPadding = false
    }

    fun show() {
        alpha = 0f
        animate().alpha(1f).setDuration(260).start()
        tiles.firstOrNull()?.requestFocus()
    }

    fun hide(done: () -> Unit) {
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        animate().alpha(0f).setDuration(200).withEndAction(done).start()
    }

    /** a tile, its name and the space to the next row */
    private fun row(w: Float) = w * 0.6f + 90f
}
