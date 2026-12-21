package com.evsiu.home.core.home

/**
 * How a tile looks when the app brings no TV banner of its own (or is one of the box's system apps, whose icons are years old):
 * a layered picture of our own (scripts/tile-art), all drawn the same way, so the grid reads as one set. Third-party apps keep
 * their own TV banner; an app with only an icon gets that icon large on a ground of its own colour (TileArt.kt).
 */
enum class Glyph { SETTINGS, FILES, MUSIC, VIDEO, PHOTOS, BROWSER, STORE, UPDATE, HOME, CAST, REMOTE, DISC, NETWORK, CLOCK, CALENDAR, CALCULATOR, DOWNLOAD, GAME, CAMERA, WEATHER, SEARCH, TV }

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

    /** our own tile for a system app, matched on its name first, then its package; null = no fitting glyph, use the app's icon */
    fun forApp(pkg: String, label: String): Glyph? {
        if (!isSystem(pkg)) return null
        val l = " " + label.lowercase() + " "
        val p = pkg.substringAfter('.').substringAfter('.').lowercase()
        return (RULES.firstOrNull { (_, w) -> w.any { word(l, it) } } ?: RULES.firstOrNull { (_, w) -> w.any { it.length > 3 && p.contains(it) } })?.first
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
