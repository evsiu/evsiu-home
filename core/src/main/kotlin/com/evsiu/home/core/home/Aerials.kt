package com.evsiu.home.core.home

import com.evsiu.home.core.Json

/**
 * The screensaver (21 Dec 2026, Apple TV parity): after a set idle time the screen fills with slow, drifting full-screen pictures,
 * the way tvOS shows its aerial films. Ours are the backdrops of titles you can watch now, from evsiu Media's Home page (hero and
 * every row), each shown with its title small in the corner. These are the rules; ScreenSaverView.kt draws them.
 */
data class Aerial(val id: String, val title: String, val backdrop: String)

object Aerials {
    const val MAX = 60
    /** each picture stays this long, cross-fading into the next */
    const val SHOW_MS = 14_000L
    const val FADE_MS = 2_400L
    /** idle minutes before it starts (tvOS offers 2, 5, 10, 15, 30); 0 = never */
    val CHOICES = listOf(2, 5, 10, 15, 30, 0)
    const val DEFAULT_MIN = 10

    fun parse(json: String, server: String, seed: Long): List<Aerial> {
        val root = try { Json.parse(json) } catch (_: Exception) { return emptyList() } as? Map<*, *> ?: return emptyList()
        val out = LinkedHashMap<String, Aerial>()
        fun add(t: Map<*, *>?) {
            if (t == null || out.size >= MAX) return
            val id = t["id"] as? String ?: return
            val kind = t["kind"] as? String
            if (kind != "movie" && kind != "show") return
            val title = (t["title"] as? String)?.trim().orEmpty().ifEmpty { return }
            val bd = Shelf.art(t["backdrop"], server) ?: return
            // a title-level picture only (an episode still or a person's photo is not scenery)
            if (!bd.contains("/api/img")) return
            out.putIfAbsent(id, Aerial(id, title, bd))
        }
        for (t in (root["hero"] as? List<*>).orEmpty()) add(t as? Map<*, *>)
        for (r in (root["rows"] as? List<*>).orEmpty()) {
            val row = r as? Map<*, *> ?: continue
            for (it in (row["items"] as? List<*>).orEmpty()) add((it as? Map<*, *>)?.get("title") as? Map<*, *>)
        }
        // a different order each day, the same all day (no picture twice in a row across restarts of the saver)
        return out.values.shuffled(java.util.Random(seed))
    }

    /** the slow drift of one picture: start and end scale and offset (fractions of the screen), alternating direction */
    fun drift(n: Int): FloatArray {
        val dirs = arrayOf(floatArrayOf(-1f, -0.5f), floatArrayOf(1f, 0.4f), floatArrayOf(-0.6f, 0.6f), floatArrayOf(0.7f, -0.6f))
        val d = dirs[Math.floorMod(n, dirs.size)]
        // from 1.04 to 1.12: a gentle push in while sliding about 2.5% of the screen
        return floatArrayOf(1.04f, 1.12f, d[0] * 0.025f, d[1] * 0.025f)
    }

    fun label(min: Int): String = if (min == 0) "Never" else "After $min minutes"
}
