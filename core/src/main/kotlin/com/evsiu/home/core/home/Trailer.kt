package com.evsiu.home.core.home

import com.evsiu.home.core.Json
import com.evsiu.home.core.num
import com.evsiu.home.core.obj
import com.evsiu.home.core.str

/**
 * Top Shelf trailers (21 Dec 2026, Edison: evsiu Home must work exactly like the Apple TV): with evsiu Media focused in the first
 * row, the shown title's trailer starts full screen behind the text after a short pause, and the app row slides away while it
 * plays, as tvOS does with its TV app. The clip is evsiu Media's own preview (GET /api/preview/:kind/:id/status, the same 60 s
 * clip the web banner plays, cut past the studio logos and ending before the closing card). These are the rules; TrailerLayer.kt
 * on the box plays it.
 */
object Trailer {
    /** how long a title rests before its trailer starts (the web banner's own delay, HERO_DELAY_MS) */
    const val DELAY_MS = 1800L
    /** the app row slides away this long after the picture starts with no key pressed */
    const val DOCK_AWAY_MS = 4000L
    /** a not-ready clip is asked for again this often, this many times (the server is cutting it) */
    const val RETRY_MS = 2200L
    const val RETRIES = 4
    /** no remote use for this long: no new trailers (the screensaver's time; a box left on doesn't stream all night) */
    const val UNATTENDED_MS = 10 * 60_000L

    sealed class Status {
        data class Ready(val url: String, val startSec: Double, val endSec: Double?, val bars: FloatArray) : Status()
        /** the server is still cutting the clip: ask again */
        object Pending : Status()
        /** no trailer for this title (or the server can't make one): the artwork stays */
        object None : Status()
    }

    /** the status request: the tallest picture the TV shows and the VP9 the box decodes in hardware ([vp9] 0 = H.264 only) */
    fun statusPath(kind: String, id: String, screenHeight: Int, vp9: Int): String {
        val h = screenHeight.coerceIn(720, 2160)
        return "/api/preview/${enc(kind)}/${enc(id)}/status?prebuffer=1&h=$h&v=${vp9.coerceIn(0, 2160)}&n=1"
    }

    fun parse(json: String, server: String): Status {
        val o = try { Json.parse(json).obj() } catch (_: Exception) { null } ?: return Status.None
        val kind = o.str("kind")
        if (kind == "none" || kind == "local") return Status.None // a library trailer plays only in evsiu Media itself
        val ready = o["ready"] == true
        val url = o.str("url")
        if (ready && url != null) {
            val abs = Shelf.art(mapOf("kind" to "url", "url" to url), server) ?: return Status.None
            val b = o["bars"].obj()
            val bars = floatArrayOf(b?.num("top")?.toFloat() ?: 0f, b?.num("bottom")?.toFloat() ?: 0f, b?.num("left")?.toFloat() ?: 0f, b?.num("right")?.toFloat() ?: 0f)
                .map { it.coerceIn(0f, 0.35f) }.toFloatArray()
            return Status.Ready(abs, (o.num("startSec") ?: 0.0).coerceAtLeast(0.0), o.num("endSec")?.takeIf { it > 5.0 }, bars)
        }
        return if (o.str("state") == "pending" || o.str("state") == "idle") Status.Pending else Status.None
    }

    /**
     * The clip's size on the screen: it covers the whole screen (W x H) with its measured black bars cropped away, centred on its
     * picture (not its frame). Returns width, height, left, top in px.
     */
    fun cover(W: Float, H: Float, videoW: Float, videoH: Float, bars: FloatArray): FloatArray {
        val vw = if (videoW > 0f) videoW else 16f
        val vh = if (videoH > 0f) videoH else 9f
        val cw = vw * (1f - bars[2] - bars[3]).coerceAtLeast(0.3f)
        val ch = vh * (1f - bars[0] - bars[1]).coerceAtLeast(0.3f)
        val s = maxOf(W / cw, H / ch)
        val fw = vw * s
        val fh = vh * s
        val cx = (bars[2] + (1f - bars[2] - bars[3]) / 2f) * fw
        val cy = (bars[0] + (1f - bars[0] - bars[1]) / 2f) * fh
        return floatArrayOf(fw, fh, W / 2f - cx, H / 2f - cy)
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
