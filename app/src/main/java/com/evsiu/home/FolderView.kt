package com.evsiu.home

import android.content.Context
import android.graphics.Outline
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import com.evsiu.home.core.home.AppEntry

/**
 * An open folder, as tvOS 27 draws it (measured 22 Dec 2026): Home far out of focus and dark behind, the folder's name in a glass
 * capsule at the top, and one large glass panel, always the same size, with the apps three to a row. A name shows only under the app
 * the remote is on. OK opens an app; hold OK offers Remove from folder; Back closes.
 */
class FolderView(
    context: Context,
    backdrop: Backdrop,
    private val u: Float,
    name: String,
    apps: List<AppEntry>,
    art: Map<String, TileArt>,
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
        val panel = FrameLayout(context).apply { outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, 48f * u)
        }; clipToOutline = true }
        addView(GlassView(context, backdrop, 48f * u, frosted = true), LayoutParams((PANEL_W * u).toInt(), (PANEL_H * u).toInt()).apply { leftMargin = (PANEL_X * u).toInt(); topMargin = (PANEL_Y * u).toInt() })
        addView(panel, LayoutParams((PANEL_W * u).toInt(), (PANEL_H * u).toInt()).apply { leftMargin = (PANEL_X * u).toInt(); topMargin = (PANEL_Y * u).toInt() })
        val rows = (apps.size + COLS - 1) / COLS
        val grid = FrameLayout(context).apply { clipChildren = false }
        panel.addView(grid, LayoutParams(-1, ((rows.coerceAtLeast(1) * row(w) + INSET) * u).toInt()))
        // as many whole rows as the panel holds: three, or two of the large tiles
        val fit = ((PANEL_H - INSET + 42f) / row(w)).toInt().coerceAtLeast(1)
        val gap = (PANEL_W - COLS * w) / (COLS + 1)
        val capsule = FrameLayout(context).apply { clipChildren = false }
        capsule.addView(GlassView(context, backdrop, 40f * u, frosted = true), LayoutParams(-1, -1))
        capsule.addView(text(42f).apply { text = name; gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding((70f * u).toInt(), 0, (70f * u).toInt(), 0); minWidth = (400f * u).toInt() }, LayoutParams(-2, -1))
        addView(capsule, LayoutParams(-2, (80f * u).toInt(), Gravity.CENTER_HORIZONTAL).apply { topMargin = (50f * u).toInt() })
        for ((i, a) in apps.withIndex()) {
            val row = i / COLS
            val x = ((gap + (i % COLS) * (w + gap)) * u).toInt(); val y = ((INSET + row * row(w)) * u).toInt()
            val label = text(27f).apply { text = a.label; alpha = 0f; gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            val t = AppTile(context, a, art[a.pkg], w * 0.07f * u)
            t.setOnClickListener { open(a) }
            t.setOnLongClickListener { hold(t); true }
            t.onFocusChangeListener = OnFocusChangeListener { _, has ->
                if (has || t !== held) t.focusChanged(has, 0)
                label.animate().alpha(if (has) 1f else 0f).setDuration(180).start()
                // further down only the grid moves, inside the panel
                if (has) grid.animate().translationY(-(row - fit + 1).coerceAtLeast(0) * row(w) * u).setDuration(320).setInterpolator(spring).start()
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

    private companion object {
        const val COLS = 3
        const val PANEL_X = 350f
        const val PANEL_Y = 160f
        const val PANEL_W = 1210f
        const val PANEL_H = 770f
        const val INSET = 80f
    }
}
