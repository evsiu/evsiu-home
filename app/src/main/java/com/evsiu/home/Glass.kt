package com.evsiu.home

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import com.evsiu.home.core.home.GlassMesh

/**
 * The home screen's Liquid-Glass-style material. Android 11 has no live blur or shaders for apps, but this app knows the picture behind
 * its glass, so the glass is drawn from it, by the drawing chip and at full sharpness: straight through in the middle, bent along
 * the thick rounded edge with a trace of colour fringe (core/home/GlassMesh.kt), then lit: a crisp bright rim where the edge faces
 * the light, a soft glow inside it, a shade on the far side and a soft shadow under it all. The picture stays where it is while
 * the glass moves over it. Three kinds: clear (the app row, the capsules), [GlassView.strong] (panels and menus with text:
 * more blur, a dark tint), and full-screen sheets (radius 0: no edge) with the frosted panel that lies on one (an open folder: whatever
 * is behind is only colour, so it never mixes with the apps on it).
 */
class Backdrop(start: Frost? = null) {
    var frost: Frost? = start
        private set
    var previous: Frost? = null
        private set
    var mix = 1f
        private set
    private val views = LinkedHashSet<GlassView>()
    private var anim: ValueAnimator? = null

    fun attach(v: GlassView) { views += v }
    fun detach(v: GlassView) { views -= v }

    private fun redraw() { for (v in views) v.invalidate() }

    /** a new artwork, already blurred off the main thread (Frost); the glass cross-fades to it over [fadeMs] */
    fun set(next: Frost?, fadeMs: Long = 400) {
        if (next === frost) return
        previous = frost
        frost = next
        anim?.cancel()
        views.forEach { it.adapt() }
        if (fadeMs <= 0 || previous == null) { previous = null; mix = 1f; redraw(); return }
        fade(0f, fadeMs)
    }

    /** another picture is waiting: finish this change quickly */
    fun hurry(ms: Long) {
        if (previous == null) return
        anim?.cancel()
        fade(mix, ms)
    }

    private fun fade(from: Float, ms: Long) {
        mix = from
        anim = ValueAnimator.ofFloat(from, 1f).setDuration(ms).apply {
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { mix = it.animatedValue as Float; if (mix >= 1f) previous = null; redraw() }
            start()
        }
    }

    /**
     * the backdrop for something about to be laid over the screen: what the screen shows this moment, tiles and all, out of focus. The
     * artwork stands in for the few frames until the picture of the screen is ready.
     */
    fun scene(w: Window): Backdrop {
        val b = Backdrop(frost)
        if (Build.VERSION.SDK_INT < 26 || w.decorView.width == 0) return b
        val main = Handler(Looper.getMainLooper())
        try {
            val shot = Bitmap.createBitmap(Frost.CLEAR_W, Frost.CLEAR_H, Bitmap.Config.ARGB_8888)
            PixelCopy.request(w, shot, { ok ->
                if (ok == PixelCopy.SUCCESS) worker.execute { Frost.of(shot, wall = false)?.let { f -> main.post { b.set(f, 180) } } }
            }, main)
        } catch (_: Exception) { } catch (_: OutOfMemoryError) { }
        return b
    }

    companion object {
        val worker: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "evsiu-glass").also { it.isDaemon = true } }
    }
}

@SuppressLint("ViewConstructor")
class GlassView(context: Context, private val backdrop: Backdrop, private val radius: Float, private val strong: Boolean = false, private val text: Boolean = false, private val frosted: Boolean = false) : View(context) {
    /** a full-screen sheet: no edge, so nothing to bend or to light */
    private val flat = radius <= 0f
    private val meshes = !flat && Build.VERSION.SDK_INT >= 29 // the first Android whose drawing chip takes triangles

    private val body = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val adds = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val veil = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val spill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val matrix = Matrix()

    // the shape, worked out once per size
    private var middle: GlassMesh.Ring? = null
    private var edge: GlassMesh.Ring? = null
    private var looks: Array<FloatArray> = emptyArray()
    /** the edge ring in pure red, green and blue: each lets only its own colour of the picture through */
    private var channels: Array<IntArray> = emptyArray()
    private var under: GlassLight.Lit? = null
    private var over: List<GlassLight.Lit> = emptyList()

    /**
     * how much of the softened artwork shows in it: none when something else is behind the glass, which then shows through by itself (the
     * soft dark wall under the scrolled rows, a running preview)
     */
    private var through = 1f
    private var throughAnim: ValueAnimator? = null

    // the light the focused app throws on the bar
    private var glowX = 0f
    private var glowOn = 0f
    private var glowColor = -1
    private var glowAnim: ValueAnimator? = null

    private val at = IntArray(2)
    private var atX = Int.MIN_VALUE
    private var atY = Int.MIN_VALUE
    /** the picture stays put while the glass slides over it: drawn again in every frame that finds it somewhere else */
    private val watch = ViewTreeObserver.OnPreDrawListener {
        if (isShown && !flat) { getLocationInWindow(at); if (at[0] != atX || at[1] != atY) { atX = at[0]; atY = at[1]; invalidate() } }
        true
    }

    /** parts that look the same in every frame until the picture, the place or the size changes: recorded once, then only replayed */
    private val lower = Kept("glass-under")
    private val upper = Kept("glass-over")
    private val now = Kept("glass-now")
    private val before = Kept("glass-before")

    init { setWillNotDraw(false) }

    private var throughTo = 1f

    fun through(k: Float, ms: Long) {
        if (k == throughTo) return
        throughTo = k
        throughAnim?.cancel()
        throughAnim = ValueAnimator.ofFloat(through, k).setDuration(ms).apply { addUpdateListener { through = it.animatedValue as Float; invalidate() }; start() }
    }

    /** the focused app's colour falls on the glass around [x] (in this view); null = no app on it */
    fun glow(x: Float?, color: Int, ms: Long = 320) {
        val x0 = if (glowOn < 0.05f && x != null) x else glowX
        val on0 = glowOn; val c0 = if (glowOn < 0.05f) color else glowColor
        val x1 = x ?: glowX; val on1 = if (x == null) 0f else 1f; val c1 = if (x == null) glowColor else color
        glowAnim?.cancel()
        glowAnim = ValueAnimator.ofFloat(0f, 1f).setDuration(ms).apply {
            interpolator = EASE
            addUpdateListener { val k = it.animatedValue as Float; glowX = x0 + (x1 - x0) * k; glowOn = on0 + (on1 - on0) * k; glowColor = mix(c0, c1, k); invalidate() }
            start()
        }
    }

    /** glass takes its card's size, it never sets it (a plain View asks for all the room there is, which stretched menus to the screen's edge) */
    override fun onMeasure(w: Int, h: Int) {
        fun size(s: Int) = if (MeasureSpec.getMode(s) == MeasureSpec.EXACTLY) MeasureSpec.getSize(s) else 0
        setMeasuredDimension(size(w), size(h))
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); backdrop.attach(this); viewTreeObserver.addOnPreDrawListener(watch) }
    override fun onDetachedFromWindow() {
        backdrop.detach(this)
        viewTreeObserver.removeOnPreDrawListener(watch)
        throughAnim?.cancel(); glowAnim?.cancel()
        super.onDetachedFromWindow()
    }

    private var pt = 1f // px per point of the 1920 grid

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        pt = resources.displayMetrics.widthPixels / 1920f
        if (w == 0 || h == 0) return
        val fw = w.toFloat(); val fh = h.toFloat()
        if (meshes) {
            val band = GlassMesh.band(fw, fh, radius, GlassLight.BAND * pt)
            val bend = band * (if (strong) 1.25f else 1.6f)
            val depths = GlassMesh.edgeDepths(band)
            val e = GlassMesh.ring(fw, fh, radius, depths)
            edge = e
            middle = GlassMesh.middle(fw, fh, radius, band)
            looks = Array(3) { i -> GlassMesh.look(fw, fh, radius, depths, band, bend * (1f + (i - 1) * 0.06f)) }
            channels = Array(3) { i -> GlassMesh.colors(e, 0xFF0000 shr (8 * i), FloatArray(depths.size) { if (it == 0) 0f else 1f }) }
            under = GlassLight.shadow(fw, fh, radius, pt)
            over = GlassLight.edge(fw, fh, radius, pt, if (strong) 0.6f else 1f)
            lower.drop(); upper.drop(); now.drop(); before.drop()
        } else if (!flat) {
            rim.strokeWidth = maxOf(1.5f, 1.5f * pt)
            rim.shader = LinearGradient(0f, 0f, 0f, fh, intArrayOf(0x8CFFFFFF.toInt(), 0x2EFFFFFF, 0x1AFFFFFF, 0x33FFFFFF), floatArrayOf(0f, 0.25f, 0.75f, 1f), Shader.TileMode.CLAMP)
        }
        post { adapt(); invalidate() } // its place on the screen is known after this layout
    }

    /** the tint for what is behind it right now: clear glass is lifted over dark pictures and calmed over bright ones, so white text always reads */
    fun adapt() {
        val f = backdrop.frost
        val h = height.toFloat()
        if (h == 0f || flat) { veil.shader = null; veil.color = SHEET; return }
        getLocationInWindow(at)
        val rw = rootView.width.coerceAtLeast(1); val rh = rootView.height.coerceAtLeast(1)
        val l = f?.luma(at[0].toFloat() / rw, at[1].toFloat() / rh, (at[0] + width).toFloat() / rw, (at[1] + height).toFloat() / rh) ?: 0.1
        val bright = ((l - 0.30) / 0.40).coerceIn(0.0, 1.0).toFloat()
        val (top, bottom) = if (frosted) {
            argb(0.10f + 0.10f * bright, 0x2A2D35) to argb(0.34f + 0.16f * bright, 0x14161B)
        } else if (strong) {
            val a = 0.40f + 0.22f * bright
            argb(a - 0.05f, 0x1A1C22) to argb(a + 0.05f, 0x101116)
        } else {
            val dark = if (text) 0.36f else 0.16f
            mix(argb(0.15f, 0xFFFFFF), argb(dark * 0.8f, 0x0C0E12), bright) to mix(argb(0.05f, 0xFFFFFF), argb(dark, 0x0C0E12), bright)
        }
        veil.shader = LinearGradient(0f, 0f, 0f, h, top, bottom, Shader.TileMode.CLAMP)
    }

    private fun shader(b: Bitmap): BitmapShader {
        matrix.setScale(rootView.width.toFloat() / b.width, rootView.height.toFloat() / b.height)
        matrix.postTranslate(-at[0].toFloat(), -at[1].toFloat())
        return BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(matrix) }
    }

    /** a picture at full strength is replayed from [kept]; only a fading one is worked out again in each frame */
    private fun whole(c: Canvas, kept: Kept, b: Bitmap, alpha: Float) {
        if (alpha < 0.996f || !meshes) picture(c, b, alpha)
        else kept.draw(c, width.toFloat(), height.toFloat(), b, at[0], at[1]) { picture(it, b, 1f) }
    }

    private fun picture(c: Canvas, b: Bitmap, alpha: Float) {
        if (alpha <= 0.004f) return
        val s = shader(b)
        val a = (alpha * 255).toInt().coerceIn(0, 255)
        body.shader = s; body.alpha = a
        val m = middle; val e = edge
        if (!meshes || m == null || e == null) { c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, body); return }
        tri(c, m, m.xy, null, body)
        // red, green and blue bend a hair apart, as in real glass: the first replaces what is there, the other two add their colour
        adds.shader = s; adds.alpha = a
        for (i in 0..2) tri(c, e, looks[i], channels[i], if (i == 0) body else adds)
    }

    private fun tri(c: Canvas, r: GlassMesh.Ring, look: FloatArray?, colors: IntArray?, p: Paint) =
        c.drawVertices(Canvas.VertexMode.TRIANGLES, r.xy.size, r.xy, 0, look, 0, colors, 0, r.index, 0, r.index.size, p)

    override fun onDraw(c: Canvas) {
        if (width == 0 || height == 0) return
        getLocationInWindow(at)
        val w = width.toFloat(); val h = height.toFloat()
        under?.let { u -> lower.draw(c, w, h, null, 0, 0) { u.draw(it) } }
        fun of(f: Frost) = if (flat || frosted) f.soft else if (strong) f.mid else f.clear
        val p = backdrop.previous
        if (p != null) whole(c, before, of(p), through) else before.drop()
        backdrop.frost?.let { whole(c, now, of(it), through * (if (p != null) backdrop.mix else 1f)) }
        body.shader = null; adds.shader = null
        if (flat) { c.drawColor(SHEET); return }
        c.drawRoundRect(0f, 0f, w, h, radius, radius, veil)
        if (glowOn > 0.01f) {
            val r = 330f * pt
            val a = glowOn * 0.34f
            spill.shader = RadialGradient(glowX, h * 0.5f, r, intArrayOf(argb(a, glowColor), argb(a * 0.45f, glowColor), argb(0f, glowColor)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            c.drawRoundRect(0f, 0f, w, h, radius, radius, spill)
        }
        if (over.isNotEmpty()) upper.draw(c, w, h, null, 0, 0) { for (l in over) l.draw(it) }
        if (!meshes) { val i = rim.strokeWidth / 2; c.drawRoundRect(i, i, w - i, h - i, radius, radius, rim) }
    }

    private companion object {
        const val SHEET = 0x4D0B0C10
        val EASE = android.view.animation.PathInterpolator(0.25f, 1f, 0.4f, 1f)

        fun argb(a: Float, rgb: Int) = ((a * 255 + 0.5f).toInt().coerceIn(0, 255) shl 24) or (rgb and 0xFFFFFF)

        fun mix(a: Int, b: Int, k: Float): Int {
            fun ch(s: Int): Int { val x = (a ushr s) and 255; val y = (b ushr s) and 255; return ((x + (y - x) * k).toInt()) shl s }
            return ch(24) or ch(16) or ch(8) or ch(0)
        }
    }
}

/** a piece of drawing recorded for the drawing chip and replayed until [draw] is asked for another picture, place or size */
private class Kept(private val name: String) {
    private var node: Any? = null
    private var of: Any? = null
    private var x = 0
    private var y = 0

    fun drop() { of = null; if (Build.VERSION.SDK_INT >= 29) (node as? RenderNode)?.discardDisplayList() }

    fun draw(c: Canvas, w: Float, h: Float, what: Any?, atX: Int, atY: Int, record: (Canvas) -> Unit) {
        if (Build.VERSION.SDK_INT < 29 || !c.isHardwareAccelerated) { record(c); return }
        val n = node as? RenderNode ?: RenderNode(name).also { it.setClipToBounds(false); node = it }
        if (!n.hasDisplayList() || of !== what || x != atX || y != atY) {
            n.setPosition(0, 0, w.toInt(), h.toInt())
            val r = n.beginRecording()
            try { record(r) } finally { n.endRecording() }
            of = what; x = atX; y = atY
        }
        c.drawRenderNode(n)
    }
}

/** the light on a piece of glass, as colour meshes: worked out once per size, drawn by the chip */
object GlassLight {
    /** the thickness of the bent edge, in points of the 1920 grid */
    const val BAND = 28f

    class Lit(private val ring: GlassMesh.Ring, private val colors: IntArray) {
        fun draw(c: Canvas) = c.drawVertices(Canvas.VertexMode.TRIANGLES, ring.xy.size, ring.xy, 0, null, 0, colors, 0, ring.index, 0, ring.index.size, WHITE)
    }

    private val WHITE = Paint().apply { color = -1 }

    private fun lit(w: Float, h: Float, r: Float, rgb: Int, depth: FloatArray, alpha: FloatArray, around: FloatArray? = null, dy: Float = 0f) =
        GlassMesh.ring(w, h, r, depth, dy).let { Lit(it, GlassMesh.colors(it, rgb, alpha, around)) }

    /** a wide soft shadow, a little below the glass */
    fun shadow(w: Float, h: Float, r: Float, pt: Float): Lit {
        val reach = 30f * pt; val n = 8
        // ends well inside the glass, which covers it
        val depth = FloatArray(n + 1) { i -> -reach + (reach + 1f) * i / n }
        return lit(w, h, r, 0x000000, depth, FloatArray(n + 1) { i -> val t = i / n.toFloat(); 0.17f * t * t }, null, 5f * pt)
    }

    fun edge(w: Float, h: Float, r: Float, pt: Float, k: Float): List<Lit> {
        val band = GlassMesh.band(w, h, r, BAND * pt)
        val facing = GlassMesh.facing(w, h, r)
        val line = maxOf(1.1f, 1.25f * pt)
        return listOf(
            // the far side of the edge is in its own shade
            lit(w, h, r, 0x000000, floatArrayOf(0f, band * 0.35f, band), floatArrayOf(0.20f, 0.10f, 0f), GlassMesh.away(w, h, r)),
            // light caught inside the thickness of the edge
            lit(w, h, r, 0xFFFFFF, floatArrayOf(0f, band * 0.2f, band * 0.7f), floatArrayOf(0.30f * k, 0.12f * k, 0f), facing),
            // the rim itself: one crisp line
            lit(w, h, r, 0xFFFFFF, floatArrayOf(-0.5f, 0.5f, line, line + 1f), floatArrayOf(0f, 0.92f * k, 0.75f * k, 0f), facing),
        )
    }
}

/**
 * Glass lying on something already far out of focus (the rows of Settings, the buttons on a card): there is nothing left to bend, so it is
 * only its tint and its light.
 */
class GlassPlate(private val radius: Float, private val pt: Float, tint: Int = 0x1FFFFFFF) : android.graphics.drawable.Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint }
    private var edge: List<GlassLight.Lit> = emptyList()
    private var r = 0f

    override fun onBoundsChange(b: android.graphics.Rect) {
        r = minOf(radius, b.width() / 2f, b.height() / 2f)
        edge = if (Build.VERSION.SDK_INT >= 29 && !b.isEmpty) GlassLight.edge(b.width().toFloat(), b.height().toFloat(), r, pt, 0.5f) else emptyList()
    }

    override fun draw(c: Canvas) {
        val b = bounds
        c.save()
        c.translate(b.left.toFloat(), b.top.toFloat())
        c.drawRoundRect(0f, 0f, b.width().toFloat(), b.height().toFloat(), r, r, fill)
        for (l in edge) l.draw(c)
        c.restore()
    }

    override fun getOutline(o: android.graphics.Outline) { o.setRoundRect(bounds, r); o.alpha = 0f }
    override fun setAlpha(a: Int) { }
    override fun setColorFilter(f: android.graphics.ColorFilter?) { }
    @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

/** a line of text in a glass capsule; [button] = it takes the remote: opaque white with dark ink and a little larger, as on tvOS */
@SuppressLint("ViewConstructor")
class GlassLabel(context: Context, backdrop: Backdrop, u: Float, size: Float, side: Float, height: Float, button: Boolean) : android.widget.FrameLayout(context) {
    private val ui = Ui(context, u)
    private val words = ui.text(size).apply { gravity = android.view.Gravity.CENTER; setPadding(ui.px(side), 0, ui.px(side), 0) }
    val glass = GlassView(context, backdrop, height / 2 * u, text = true)
    /** a FrameLayout, not a plain View: that one asks for all the room there is */
    private val lit = android.widget.FrameLayout(context).apply { background = ui.plate(Ui.WHITE, height / 2); alpha = 0f }
    var text: CharSequence
        get() = words.text
        set(v) { words.text = v; contentDescription = v }

    init {
        clipChildren = false
        addView(glass, LayoutParams(-1, -1))
        addView(lit, LayoutParams(-1, -1))
        addView(words, LayoutParams(-2, ui.px(height)))
        if (button) {
            isFocusable = true
            isFocusableInTouchMode = true
            defaultFocusHighlightOff(this)
            setOnFocusChangeListener { _, f ->
                lit.animate().alpha(if (f) 1f else 0f).setDuration(120).start()
                words.setTextColor(if (f) Ui.BLACK else Ui.WHITE)
                animate().scaleX(if (f) 1.08f else 1f).scaleY(if (f) 1.08f else 1f).setDuration(220).setInterpolator(ui.spring).start()
            }
        }
    }
}
