package com.evsiu.home.core.home

/**
 * How a tile looks when the app brings no TV banner of its own (or is one of the box's system apps, whose icons are years old):
 * a wide gradient with one large white glyph, the same for every system app, so the grid reads as one set. Third-party apps keep
 * their own TV banner; an app with only an icon gets that icon large on a ground of its own colour (TileArt.kt).
 */
enum class Glyph { SETTINGS, FILES, MUSIC, VIDEO, PHOTOS, BROWSER, STORE, UPDATE, HOME, CAST, REMOTE, DISC, NETWORK, CLOCK, CALENDAR, CALCULATOR, DOWNLOAD, GAME, CAMERA, WEATHER, SEARCH, TV }

data class TileLook(val glyph: Glyph, val top: Int, val bottom: Int)

object TileLooks {
    private val SYSTEM = listOf("com.zidoo.", "com.android.", "com.droidlogic.", "com.amlogic.", "android.", "com.google.android.documentsui", "com.google.android.tv.settings")
    /** Google / vendor apps with good art of their own that merely start with a system prefix */
    private val OWN_ART = setOf("com.android.vending", "com.android.chrome")

    fun isSystem(pkg: String): Boolean = pkg !in OWN_ART && SYSTEM.any { pkg.startsWith(it) }

    // first match wins, so the more specific words come first
    private val RULES: List<Pair<Glyph, List<String>>> = listOf(
        Glyph.SETTINGS to listOf("settings", "setting", "setup"),
        Glyph.UPDATE to listOf("update", "upgrade", "ota"),
        Glyph.CAST to listOf("cast", "airplay", "dlna", "miracast", "mirror", "airpin", "screen share"),
        Glyph.REMOTE to listOf("remote", "control"),
        Glyph.DOWNLOAD to listOf("download", "torrent"),
        Glyph.DISC to listOf("blu-ray", "bluray", "disc", "sacd"),
        Glyph.MUSIC to listOf("music", "audio", "radio"),
        Glyph.PHOTOS to listOf("photo", "gallery", "picture", "image", "album"),
        Glyph.CAMERA to listOf("camera"),
        Glyph.VIDEO to listOf("video", "movie", "theater", "theatre", "cinema", "poster", "media center", "media centre", "media player", "player"),
        Glyph.FILES to listOf("file", "explorer", "document", "storage", "nas", "samba", "smb"),
        Glyph.BROWSER to listOf("browser", "web", "internet"),
        Glyph.STORE to listOf("store", "market", "app center"),
        Glyph.NETWORK to listOf("network", "wifi", "wi-fi", "ethernet", "speed"),
        Glyph.CALENDAR to listOf("calendar"),
        Glyph.CALCULATOR to listOf("calculator"),
        Glyph.CLOCK to listOf("clock", "alarm"),
        Glyph.WEATHER to listOf("weather"),
        Glyph.GAME to listOf("game"),
        Glyph.SEARCH to listOf("search"),
        Glyph.HOME to listOf("launcher", "home screen", "home"),
        Glyph.TV to listOf("tv", "live", "hdmi"),
    )

    private val COLORS: Map<Glyph, Pair<Long, Long>> = mapOf(
        Glyph.SETTINGS to (0xFF8E929C to 0xFF4A4D56), Glyph.UPDATE to (0xFF4FC3B0 to 0xFF14786C), Glyph.CAST to (0xFF6AA8FF to 0xFF2258C9),
        Glyph.REMOTE to (0xFF7C8496 to 0xFF363C4A), Glyph.DOWNLOAD to (0xFF53C7E8 to 0xFF15739A), Glyph.DISC to (0xFF5B6CF0 to 0xFF2A2F9A),
        Glyph.MUSIC to (0xFFFF6F91 to 0xFFC2224F), Glyph.PHOTOS to (0xFFFFB057 to 0xFFDB5A2B), Glyph.CAMERA to (0xFF8A8F9B to 0xFF41454F),
        Glyph.VIDEO to (0xFF9A7BFF to 0xFF4B2BB8), Glyph.FILES to (0xFF58B4FF to 0xFF1467C7), Glyph.BROWSER to (0xFF56D0F5 to 0xFF1B6FD0),
        Glyph.STORE to (0xFF5FD48A to 0xFF16834A), Glyph.NETWORK to (0xFF4FC6D6 to 0xFF14727F), Glyph.CALENDAR to (0xFFFF8A73 to 0xFFC43A2C),
        Glyph.CALCULATOR to (0xFFFFB057 to 0xFFB8661A), Glyph.CLOCK to (0xFF6C7080 to 0xFF2A2D38), Glyph.WEATHER to (0xFF6FC4FF to 0xFF2A6FD6),
        Glyph.GAME to (0xFFB57BFF to 0xFF5E2BB0), Glyph.SEARCH to (0xFF8E929C to 0xFF4A4D56), Glyph.HOME to (0xFF6D8BFF to 0xFF2D46B8),
        Glyph.TV to (0xFFFF7E6B to 0xFFB92D3A),
    )

    fun of(g: Glyph): TileLook = COLORS.getValue(g).let { TileLook(g, it.first.toInt(), it.second.toInt()) }

    /** our own tile for a system app, matched on its name first, then its package; null = no fitting glyph, use the app's icon */
    fun forApp(pkg: String, label: String): TileLook? {
        if (!isSystem(pkg)) return null
        val l = " " + label.lowercase() + " "
        val p = pkg.substringAfter('.').substringAfter('.').lowercase()
        val g = RULES.firstOrNull { (_, w) -> w.any { word(l, it) } }?.first ?: RULES.firstOrNull { (_, w) -> w.any { it.length > 3 && p.contains(it) } }?.first ?: return null
        return of(g)
    }

    /** short words only count whole ("tv", "ota"), longer ones also inside another ("filemanager") */
    private fun word(l: String, w: String): Boolean = if (w.length > 3) l.contains(w) else Regex("[^a-z]" + Regex.escape(w) + "[^a-z]").containsMatchIn(l)

    /** the ground for an icon-only app: the icon's own average colour, kept in a range where a white label and the icon both read */
    fun ground(px: IntArray): Pair<Int, Int> {
        var r = 0.0; var g = 0.0; var b = 0.0; var w = 0.0
        for (c in px) {
            val a = (c ushr 24) / 255.0
            if (a < 0.5) continue
            val cr = (c shr 16) and 255; val cg = (c shr 8) and 255; val cb = c and 255
            // colourful pixels decide; white and black areas of an icon say nothing about its colour
            val sat = (maxOf(cr, cg, cb) - minOf(cr, cg, cb)) / 255.0
            val k = a * (0.02 + sat * sat)
            r += cr * k; g += cg * k; b += cb * k; w += k
        }
        if (w <= 0.0) return 0xFF3A3D46.toInt() to 0xFF1B1D23.toInt()
        val m = maxOf(r, g, b) / w
        val lift = if (m < 1.0) 1.0 else (150.0 / m).coerceIn(0.4, 1.6)
        fun mix(k: Double) = (0xFF shl 24) or (ch(r / w * lift * k) shl 16) or (ch(g / w * lift * k) shl 8) or ch(b / w * lift * k)
        return mix(1.0) to mix(0.42)
    }

    private fun ch(v: Double) = Math.round(v).toInt().coerceIn(0, 255)
}
