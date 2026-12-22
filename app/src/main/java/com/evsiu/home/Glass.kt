package com.evsiu.home

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View
import com.evsiu.home.core.home.Lens

/**
 * The home screen's Liquid-Glass-style material. Android 11 has no live blur or refraction, but this app knows the picture behind its
 * glass, so each piece of glass gets its own finished picture of it: straight through in the middle, bent and lit along the rounded
 * edge (core/home/Lens.kt), made off the main thread whenever the artwork or the shape changes, then only drawn. Two kinds, as
 * Apple has them: clear (the app row: the picture just softened) and [GlassView.strong] (panels and menus with text: well blurred, darker).
 */
class Backdrop {
    var frost: Frost? = null
        private set
    private var previous: Bitmap? = null
    private val frosted: Bitmap? get() = frost?.glass
    var mix = 1f
        private set
    val luma: Double get() = frost?.luma ?: 0.15
    private val views = LinkedHashSet<GlassView>()
    private var anim: ValueAnimator? = null

    fun attach(v: GlassView) { views += v }
    fun detach(v: GlassView) { views -= v }

    /** a new artwork, already blurred off the main thread (Frost); the glass cross-fades to it over [fadeMs] */
    fun set(next: Frost?, fadeMs: Long = 400) {
        if (next === frost) return
        previous = frosted
        frost = next
        anim?.cancel()
        mix = 0f
        views.forEach { it.bend(fadeMs) }
        anim = ValueAnimator.ofFloat(0f, 1f).setDuration(fadeMs.coerceAtLeast(1)).apply {
            addUpdateListener { mix = it.animatedValue as Float; views.forEach { v -> if (v.flat) v.invalidate() } }
            start()
        }
    }

    /** the plain blurred picture, for a full-screen sheet and until a shape's own bent picture is ready */
    fun drawInto(c: Canvas, v: View, path: Path, paint: Paint) {
        val rootW = v.rootView.width.toFloat().coerceAtLeast(1f)
        val rootH = v.rootView.height.toFloat().coerceAtLeast(1f)
        val at = place(v)
        fun one(b: Bitmap, alpha: Float) {
            val m = Matrix()
            m.setScale(rootW / b.width, rootH / b.height)
            m.postTranslate(-at[0], -at[1])
            paint.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(m) }
            paint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
            c.drawPath(path, paint)
        }
        val p = previous
        if (p != null && mix < 1f) one(p, 1f)
        frosted?.let { one(it, if (p != null) mix else 1f) }
        paint.shader = null
        paint.alpha = 255
    }

    companion object {
        /** saturation lift of the glass (Liquid Glass lets colour through, a little richer than the art) */
        val SATURATE = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.3f) })
        val worker: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "evsiu-glass").also { it.isDaemon = true } }

        /** where [v] rests on the screen: its layout place, without the growing and sliding of the moment */
        fun place(v: View): FloatArray {
            var x = 0f; var y = 0f
            var at: View? = v
            while (at != null) { x += at.left; y += at.top; at = at.parent as? View }
            return floatArrayOf(x, y)
        }
    }
}

@SuppressLint("ViewConstructor")
class GlassView(context: Context, private val backdrop: Backdrop, private val radius: Float, private val strong: Boolean = false) : View(context) {
    private val path = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply { colorFilter = Backdrop.SATURATE }
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    /** a full-screen sheet: no edge, so nothing to bend */
    val flat = radius <= 0f

    private var now: Bitmap? = null
    private var before: Bitmap? = null
    private var mix = 1f
    private var fade: ValueAnimator? = null
    private var job = 0
    /** how much of the picture shows in it: the bar that rode up with the grid stands on a soft dark ground, not on the artwork any more */
    private var through = 1f

    fun through(k: Float, ms: Long) {
        ValueAnimator.ofFloat(through, k).setDuration(ms).apply { addUpdateListener { through = it.animatedValue as Float; invalidate() }; start() }
    }

    init { setWillNotDraw(false) }

    /** glass takes its card's size, it never sets it (a plain View asks for all the room there is, which stretched menus to the screen's edge) */
    override fun onMeasure(w: Int, h: Int) {
        fun size(s: Int) = if (MeasureSpec.getMode(s) == MeasureSpec.EXACTLY) MeasureSpec.getSize(s) else 0
        setMeasuredDimension(size(w), size(h))
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); backdrop.attach(this) }
    override fun onDetachedFromWindow() { backdrop.detach(this); fade?.cancel(); job++; super.onDetachedFromWindow() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        path.reset(); path.addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), radius, radius, Path.Direction.CW)
        rim.strokeWidth = maxOf(1.5f, rootView.width / 1920f * 1.5f)
        // light from above: a thin bright line along the top, faint at the sides, a weak answer at the bottom
        rim.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0x8CFFFFFF.toInt(), 0x2EFFFFFF, 0x1AFFFFFF, 0x33FFFFFF), floatArrayOf(0f, 0.25f, 0.75f, 1f), Shader.TileMode.CLAMP)
        post { bend(0) } // its place on the screen is known after this layout
    }

    /** works out this shape's own view of the artwork behind it, then fades over to it */
    fun bend(fadeMs: Long) {
        val f = backdrop.frost
        val id = ++job
        if (flat || width == 0 || height == 0 || rootView.width == 0) return
        if (f == null) { now = null; before = null; invalidate(); return }
        val src = if (strong) f.soft else f.clear
        val at = Backdrop.place(this)
        val kx = src.w / rootView.width.toFloat(); val ky = src.h / rootView.height.toFloat()
        val pt = rootView.width / 1920f
        val s = 0.5f / pt // the bent picture at half the 1920 grid: it is soft, its fine rim is drawn at full sharpness
        val ow = (width * s).toInt().coerceAtLeast(2); val oh = (height * s).toInt().coerceAtLeast(2)
        val w = width * kx; val h = height * ky; val x = at[0] * kx; val y = at[1] * ky
        Backdrop.worker.execute {
            if (id != job) return@execute
            val b = try {
                val px = Lens.render(src.px, src.w, src.h, x, y, w, h, ow, oh, radius * s, band = 15f, bend = if (strong) 14f else 26f, shine = if (strong) 0.45f else 0.7f)
                TileArt.gpu(Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888).also { it.setPixels(px, 0, ow, 0, 0, ow, oh) })
            } catch (_: OutOfMemoryError) { null } ?: return@execute
            post { if (id == job) take(b, fadeMs) }
        }
    }

    private fun take(b: Bitmap, fadeMs: Long) {
        before = now
        now = b
        fade?.cancel()
        if (before == null || fadeMs <= 0) { before = null; mix = 1f; invalidate(); return }
        mix = 0f
        fade = ValueAnimator.ofFloat(0f, 1f).setDuration(fadeMs).apply {
            addUpdateListener { mix = it.animatedValue as Float; if (mix >= 1f) before = null; invalidate() }
            start()
        }
    }

    private fun draw(c: Canvas, b: Bitmap, alpha: Float) {
        val m = Matrix().apply { setScale(width.toFloat() / b.width, height.toFloat() / b.height) }
        fill.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(m) }
        fill.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        c.drawPath(path, fill)
        fill.shader = null
        fill.alpha = 255
    }

    override fun onDraw(c: Canvas) {
        if (width == 0 || height == 0) return
        val n = now
        if (n == null) backdrop.drawInto(c, this, path, fill)
        else {
            before?.let { draw(c, it, through) }
            draw(c, n, through * (if (before != null) mix else 1f))
        }
        tint.color = when {
            strong -> 0x73141418
            else -> 0x2EFFFFFF // clear glass is lifted, a neutral white veil over the softened picture (measured on tvOS 27)
        }
        c.drawPath(path, tint)
        if (flat) return // no edge to catch light
        val inset = rim.strokeWidth / 2
        c.drawRoundRect(inset, inset, width - inset, height - inset, radius, radius, rim)
    }
}
