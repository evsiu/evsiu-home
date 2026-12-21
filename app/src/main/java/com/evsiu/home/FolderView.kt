package com.evsiu.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.evsiu.home.core.home.AppEntry
import com.evsiu.home.core.home.Dock

/** a folder's tile picture: its first four apps' banners in a 2 x 2, rounded, on the tile's dark glass (tvOS draws a folder this way) */
class FolderArt(private val kids: List<Drawable?>) : Drawable() {
    private val clip = Path()
    override fun draw(c: Canvas) {
        val b = bounds
        val pad = b.width() * 0.07f
        val gap = b.width() * 0.035f
        val w = (b.width() - pad * 2 - gap) / 2
        val h = (b.height() - pad * 2 - gap) / 2
        for ((i, d) in kids.take(4).withIndex()) {
            if (d == null) continue
            val x = b.left + pad + (i % 2) * (w + gap)
            val y = b.top + pad + (i / 2) * (h + gap)
            c.save()
            clip.reset(); clip.addRoundRect(RectF(x, y, x + w, y + h), w * 0.08f, w * 0.08f, Path.Direction.CW)
            c.clipPath(clip)
            d.setBounds(x.toInt(), y.toInt(), (x + w).toInt(), (y + h).toInt())
            d.draw(c)
            c.restore()
        }
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * An open folder: the frosted home screen behind, the folder's name, and its apps as the same tiles as Home, five to a row. OK opens
 * an app; hold OK offers Remove from folder; Back closes.
 */
class FolderView(
    context: Context,
    backdrop: Backdrop,
    private val u: Float,
    name: String,
    apps: List<AppEntry>,
    art: Map<String, Pair<Drawable?, Drawable?>>,
    private val open: (AppEntry) -> Unit,
    private val hold: (AppTile) -> Unit,
) : FrameLayout(context) {
    val tiles = ArrayList<AppTile>()

    init {
        clipChildren = false
        addView(GlassView(context, backdrop, 0f, strong = true), LayoutParams(-1, -1))
        addView(View(context).apply { setBackgroundColor(0x80000000.toInt()) }, LayoutParams(-1, -1))
        addView(TextView(context).apply {
            text = name
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 52f * u)
            setTextColor(0xFFFFFFFF.toInt())
            typeface = Fonts.medium(context)
            includeFontPadding = false
        }, LayoutParams(-2, -2).apply { leftMargin = (80f * u).toInt(); topMargin = (180f * u).toInt() })
        val grid = FrameLayout(context).apply { clipChildren = false }
        addView(grid, LayoutParams(-1, -1).apply { topMargin = (300f * u).toInt() })
        for ((i, a) in apps.withIndex()) {
            val (banner, icon) = art[a.pkg] ?: (null to null)
            val t = AppTile(context, a, banner, icon, 22f * u)
            t.setOnClickListener { open(a) }
            t.setOnLongClickListener { hold(t); true }
            t.onFocusChangeListener = OnFocusChangeListener { v, has -> (v as AppTile).focusChanged(has, 0) }
            grid.addView(t, LayoutParams((320f * u).toInt(), (192f * u).toInt()).apply {
                leftMargin = ((80f + (i % Dock.SIZE) * 360f) * u).toInt()
                topMargin = ((i / Dock.SIZE) * 282f * u).toInt()
            })
            tiles += t
        }
    }

    fun show() {
        alpha = 0f
        animate().alpha(1f).setDuration(260).start()
        tiles.firstOrNull()?.requestFocus()
    }

    fun hide(done: () -> Unit) = animate().alpha(0f).setDuration(200).withEndAction(done).start()
}
