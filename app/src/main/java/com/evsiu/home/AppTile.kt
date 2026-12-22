package com.evsiu.home

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import com.evsiu.home.core.home.AppEntry

/**
 * One app on the home screen: its finished picture (TileArt.kt) on a 5:3 rounded tile. Focus works the tvOS way: no border; the
 * tile grows (TileArt.GROW, Apple's 1.22x), lifts with a deep soft shadow, tilts a little toward the way the remote moved and settles, its glass edge
 * catches light, and the glyph or icon layer lifts off its ground a little further than the tile itself.
 */
@SuppressLint("ViewConstructor")
class AppTile(context: Context, val app: AppEntry, art: TileArt?, private val radiusPx: Float, private val grow: Float = TileArt.GROW) : FrameLayout(context) {
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lit = 0f
    private val spring = PathInterpolator(0.25f, 1.2f, 0.4f, 1f) // a short spring: ~1-2 % overshoot, settles in ~0.3 s
    private val back = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_XY }
    private val front = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_XY }
    private var slide: ObjectAnimator? = null

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightOff(this)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
        setBackgroundColor(0xFF1C1D22.toInt())
        contentDescription = app.label
        addView(back, LayoutParams(-1, -1))
        addView(front, LayoutParams(-1, -1))
        setArt(art, fade = false)
        setWillNotDraw(false)
        elevation = 4f * resources.displayMetrics.density
    }

    /** the tile's picture; one that arrives after the tile is on screen comes up softly */
    fun setArt(art: TileArt?, fade: Boolean) {
        back.setImageBitmap(art?.back)
        front.setImageBitmap(art?.front)
        front.visibility = if (art?.front == null) GONE else VISIBLE
        if (!fade) return
        for (v in listOf(back, front)) ObjectAnimator.ofFloat(v, ALPHA, 0f, 1f).setDuration(180).start()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        cameraDistance = w * 8f // a tilt that turns the tile, not one that stretches its near edge
        rim.strokeWidth = 1.5f * resources.displayMetrics.density
        rim.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), intArrayOf(0x8CFFFFFF.toInt(), 0x14FFFFFF, 0x0AFFFFFF, 0x40FFFFFF), floatArrayOf(0f, 0.4f, 0.6f, 1f), Shader.TileMode.CLAMP)
        sheen.shader = RadialGradient(w * 0.3f, -h * 0.2f, w * 0.9f, intArrayOf(0x73FFFFFF, 0x1AFFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.4f, 0.65f), Shader.TileMode.CLAMP)
    }

    override fun dispatchDraw(c: Canvas) {
        super.dispatchDraw(c)
        if (lit > 0f) {
            sheen.alpha = (lit * 255).toInt().coerceIn(0, 255)
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), sheen)
        }
        rim.alpha = (140 + 115 * lit).toInt().coerceIn(0, 255)
        val i = rim.strokeWidth / 2
        c.drawRoundRect(i, i, width - i, height - i, radiusPx, radiusPx, rim)
    }

    /** [dir]: -1 = came from the left, 1 = from the right, 0 = from above / below */
    fun focusChanged(focused: Boolean, dir: Int) {
        val d = resources.displayMetrics.density
        animate().cancel()
        front.animate().cancel()
        val from = lit
        if (focused) {
            rotationY = (dir * 6).toFloat()
            front.translationX = -dir * width * 0.03f
            front.animate().scaleX(1.07f).scaleY(1.07f).translationX(0f).setDuration(360).setInterpolator(spring).start()
            animate().scaleX(grow).scaleY(grow).translationZ(22f * d).rotationY(0f).setDuration(320).setInterpolator(spring)
                .setUpdateListener { lit = from + (1f - from) * it.animatedFraction; invalidate() }.start()
        } else {
            front.animate().scaleX(1f).scaleY(1f).translationX(0f).setDuration(220).setInterpolator(spring).start()
            animate().scaleX(1f).scaleY(1f).translationZ(0f).rotationY(0f).setDuration(220).setInterpolator(spring)
                .setUpdateListener { lit = from * (1f - it.animatedFraction); invalidate() }.start()
        }
    }

    /** steps back while another tile's menu is open (its own animator: animate() still carries the focus light's listener) */
    fun quiet(on: Boolean) { ObjectAnimator.ofFloat(this, ALPHA, alpha, if (on) 0.3f else 1f).setDuration(200).start() }

    /** Move mode: the tile already has its new place in the layout; it slides there from [dx], [dy] away */
    fun slideFrom(dx: Float, dy: Float) {
        slide?.cancel()
        if (dx == 0f && dy == 0f) { translationX = 0f; translationY = 0f; return }
        slide = ObjectAnimator.ofPropertyValuesHolder(this, PropertyValuesHolder.ofFloat(TRANSLATION_X, dx, 0f), PropertyValuesHolder.ofFloat(TRANSLATION_Y, dy, 0f)).apply {
            duration = 260
            interpolator = PathInterpolator(0.25f, 1.05f, 0.4f, 1f)
            addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(a: Animator) { if (slide === a) slide = null } })
            start()
        }
    }
}

/** Android 8+ draws its own grey focus box over focusable views; ours show focus by themselves */
fun defaultFocusHighlightOff(v: View) { if (android.os.Build.VERSION.SDK_INT >= 26) v.defaultFocusHighlightEnabled = false }
