package com.evsiu.home.core.home

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * What a piece of clear glass shows of the picture behind it: straight through in the middle, bent along its rounded edge (the edge
 * looks further into the glass, the way a thick lens does), and lit where the edge faces the light (top left, with the weaker
 * answer at the bottom right). Worked out once per shape and picture, off the main thread, and then only drawn: Android 11 has no
 * live refraction, and a home screen's glass stands still in front of a picture it knows.
 */
object Lens {
    // the light's direction, pointing from the glass to the light: up and to the left
    private const val LX = -0.5f
    private const val LY = -0.866f

    /**
     * [src] is the picture, [sw] x [sh]. The glass covers [x], [y], [w], [h] of it (in the picture's own pixels) and comes out
     * [ow] x [oh] pixels large; [radius], [band] (how wide the bent edge is) and [bend] (how far it looks inward) are in output
     * pixels. Every pixel is opaque; the caller clips the rounded shape.
     */
    fun render(src: IntArray, sw: Int, sh: Int, x: Float, y: Float, w: Float, h: Float, ow: Int, oh: Int, radius: Float, band: Float, bend: Float, shine: Float = 1f): IntArray {
        require(src.size == sw * sh && ow > 0 && oh > 0) { "size" }
        val out = IntArray(ow * oh)
        val r = radius.coerceIn(0f, min(ow, oh) / 2f)
        val cx = ow / 2f; val cy = oh / 2f
        val kx = w / ow; val ky = h / oh
        for (j in 0 until oh) for (i in 0 until ow) {
            val px = i + 0.5f - cx; val py = j + 0.5f - cy
            // how deep inside the rounded shape, and which way its nearest edge lies
            val qx = abs(px) - (cx - r); val qy = abs(py) - (cy - r)
            val corner = qx > 0 && qy > 0
            val len = if (corner) hypot(qx, qy) else 0f
            val deep = r - (if (corner) len else max(qx, qy))
            var sx = i + 0.5f; var sy = j + 0.5f
            var light = 0f
            if (deep < band) {
                val t = (1f - deep.coerceAtLeast(0f) / band).coerceIn(0f, 1f)
                val sideX = if (px < 0) -1f else 1f; val sideY = if (py < 0) -1f else 1f
                val nx = when { corner -> qx / max(len, 1e-3f) * sideX; qx >= qy -> sideX; else -> 0f }
                val ny = when { corner -> qy / max(len, 1e-3f) * sideY; qx >= qy -> 0f; else -> sideY }
                val go = bend * (1f - sqrt(1f - t * t))
                sx -= nx * go; sy -= ny * go
                val face = nx * LX + ny * LY
                light = shine * t.pow(5) * (if (face > 0) face else -face * 0.55f)
            }
            out[j * ow + i] = lit(sample(src, sw, sh, x + sx * kx - 0.5f, y + sy * ky - 0.5f), light)
        }
        return out
    }

    private fun lit(c: Int, k: Float): Int {
        if (k <= 0.004f) return c or (0xFF shl 24)
        val a = min(k, 1f) * 0.6f
        fun ch(v: Int) = (v + (255 - v) * a).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch((c shr 16) and 255) shl 16) or (ch((c shr 8) and 255) shl 8) or ch(c and 255)
    }

    private fun sample(p: IntArray, w: Int, h: Int, fx: Float, fy: Float): Int {
        val x = fx.coerceIn(0f, w - 1f); val y = fy.coerceIn(0f, h - 1f)
        val x0 = x.toInt(); val y0 = y.toInt()
        val x1 = min(x0 + 1, w - 1); val y1 = min(y0 + 1, h - 1)
        val u = x - x0; val v = y - y0
        val a = p[y0 * w + x0]; val b = p[y0 * w + x1]; val c = p[y1 * w + x0]; val d = p[y1 * w + x1]
        fun ch(s: Int): Int {
            val top = ((a shr s) and 255) * (1 - u) + ((b shr s) and 255) * u
            val low = ((c shr s) and 255) * (1 - u) + ((d shr s) and 255) * u
            return (top * (1 - v) + low * v + 0.5f).toInt()
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
