package com.evsiu.home.core.home

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The shape of a piece of Liquid Glass, as triangles the drawing chip bends and lights by itself (app: Glass.kt). Android 11 has no
 * shaders for apps, but it can draw a picture over any triangles, so the thick rounded edge is a ring of them: each point says which
 * point of the picture behind it shows. The middle is flat and shows the picture straight through; toward the edge the glass curves
 * down and looks further and further inward, so close to the rim the picture runs backwards, the way a real lens edge does. Worked out
 * once per size; where the glass stands on the screen is only a matrix, so it can move without any of this being done again.
 */
object GlassMesh {
    /** the light's direction, pointing from the glass to the light: up and a little to the left */
    private const val LX = -0.5f
    private const val LY = -0.866f

    /** [xy] corners (x, y, x, y ...), [index] three per triangle, [rings] rings of [around] points each, outermost first */
    class Ring(val xy: FloatArray, val index: ShortArray, val around: Int, val rings: Int)

    /** the outline of a rounded rectangle: for each point the centre of its corner and the way out from there */
    private class Outline(w: Float, h: Float, val r: Float) {
        val steps = (r / 3f).toInt().coerceIn(8, 28)
        val n = 4 * (steps + 1)
        val cx = FloatArray(n); val cy = FloatArray(n); val nx = FloatArray(n); val ny = FloatArray(n)
        init {
            var i = 0
            // clockwise from the left end of the top left corner
            for (q in 0 until 4) for (s in 0..steps) {
                val a = PI + q * PI / 2 + s * PI / 2 / steps
                nx[i] = cos(a).toFloat(); ny[i] = sin(a).toFloat()
                cx[i] = if (q == 0 || q == 3) r else w - r
                cy[i] = if (q < 2) r else h - r
                i++
            }
        }
    }

    private fun outline(w: Float, h: Float, radius: Float) = Outline(w, h, radius.coerceIn(0.01f, min(w, h) / 2f))

    /** rings at [depths] inside the edge (negative = outside), moved down by [dy] */
    fun ring(w: Float, h: Float, radius: Float, depths: FloatArray, dy: Float = 0f): Ring {
        val o = outline(w, h, radius)
        val xy = FloatArray(o.n * depths.size * 2)
        var k = 0
        for (d in depths) for (i in 0 until o.n) {
            val out = max(0f, o.r - d)
            xy[k++] = o.cx[i] + o.nx[i] * out
            xy[k++] = o.cy[i] + o.ny[i] * out + dy
        }
        return Ring(xy, strip(o.n, depths.size), o.n, depths.size)
    }

    private fun strip(n: Int, rings: Int): ShortArray {
        val ix = ShortArray(n * (rings - 1) * 6)
        var k = 0
        for (j in 0 until rings - 1) for (i in 0 until n) {
            val a = j * n + i; val b = j * n + (i + 1) % n; val c = a + n; val d = b + n
            for (v in intArrayOf(a, b, c, b, d, c)) ix[k++] = v.toShort()
        }
        return ix
    }

    /** how far inward the picture is looked up at [depth] inside the edge: nothing past [band], [bend] at the very rim */
    fun bendAt(depth: Float, band: Float, bend: Float): Float {
        val t = (1f - max(0f, depth) / band).coerceIn(0f, 1f)
        return bend * (1f - sqrt(max(0f, 1f - t * t)))
    }

    /** the depths of the bent edge: a soft half pixel at the outline, then closer together where the glass curves most */
    fun edgeDepths(band: Float, steps: Int = 12): FloatArray =
        floatArrayOf(-0.5f) + FloatArray(steps + 1) { i -> if (i == 0) 0.5f else 0.5f + (band - 0.5f) * (i / steps.toFloat()).pow(1.7f) }

    /** the band that fits this shape: never past the middle of a capsule */
    fun band(w: Float, h: Float, radius: Float, want: Float): Float = min(want, max(1f, min(radius, min(w, h) / 2f)))

    /** where each point of the edge ring looks in the picture, in the glass's own pixels */
    fun look(w: Float, h: Float, radius: Float, depths: FloatArray, band: Float, bend: Float): FloatArray {
        val o = outline(w, h, radius)
        val uv = FloatArray(o.n * depths.size * 2)
        var k = 0
        for (d in depths) for (i in 0 until o.n) {
            val at = max(0f, o.r - max(0f, d)); val go = bendAt(d, band, bend)
            uv[k++] = o.cx[i] + o.nx[i] * (at - go)
            uv[k++] = o.cy[i] + o.ny[i] * (at - go)
        }
        return uv
    }

    /** the flat middle, inside [band], as a fan around the centre */
    fun middle(w: Float, h: Float, radius: Float, band: Float): Ring {
        val o = outline(w, h, radius)
        val xy = FloatArray((o.n + 1) * 2)
        xy[0] = w / 2f; xy[1] = h / 2f
        for (i in 0 until o.n) { xy[2 + i * 2] = o.cx[i] + o.nx[i] * max(0f, o.r - band); xy[3 + i * 2] = o.cy[i] + o.ny[i] * max(0f, o.r - band) }
        val ix = ShortArray(o.n * 3)
        for (i in 0 until o.n) { ix[i * 3] = 0; ix[i * 3 + 1] = (1 + i).toShort(); ix[i * 3 + 2] = (1 + (i + 1) % o.n).toShort() }
        return Ring(xy, ix, o.n, 1)
    }

    /** how much light the edge catches for each point around it: most where it faces the light, a weaker answer on the far side */
    fun facing(w: Float, h: Float, radius: Float): FloatArray {
        val o = outline(w, h, radius)
        return FloatArray(o.n) { i -> val f = o.nx[i] * LX + o.ny[i] * LY; if (f >= 0) 0.22f + 0.78f * f.pow(1.5f) else 0.22f + 0.42f * (-f).pow(1.7f) }
    }

    /** how much the edge turns away from the light: 0 on the lit side, 1 opposite */
    fun away(w: Float, h: Float, radius: Float): FloatArray {
        val o = outline(w, h, radius)
        return FloatArray(o.n) { i -> max(0f, -(o.nx[i] * LX + o.ny[i] * LY)) }
    }

    /** one colour per point: [rgb] with [alpha] of its ring, times [around] for its place on the outline (null = all the same) */
    fun colors(ring: Ring, rgb: Int, alpha: FloatArray, around: FloatArray? = null): IntArray {
        require(alpha.size == ring.rings) { "rings" }
        return IntArray(ring.rings * ring.around) { k ->
            val a = alpha[k / ring.around] * (around?.get(k % ring.around) ?: 1f)
            ((a * 255f + 0.5f).toInt().coerceIn(0, 255) shl 24) or (rgb and 0xFFFFFF)
        }
    }
}
