package com.evsiu.home.core.home

/**
 * How a tile looks when the app brings no TV banner of its own (or is one of the box's system apps, whose icons are years old):
 * a layered picture of our own (scripts/tile-art), all drawn the same way, so the grid reads as one set. Third-party apps keep
 * their own TV banner; an app with only an icon gets a tile made from it: the icon's own ground carried on over the whole tile
 * (TileArt.kt).
 */
enum class Glyph { SETTINGS, FILES, MUSIC, VIDEO, PHOTOS, BROWSER, STORE, UPDATE, HOME, CAST, REMOTE, DISC, NETWORK, CLOCK, CALENDAR, CALCULATOR, DOWNLOAD, GAME, CAMERA, WEATHER, SEARCH, TV, APPS, INSTALL, CLEAN, SLIDERS, POWER, KEYS, SERIAL, WAND, TOOLS, WINDOW }

object TileLooks {
    private val SYSTEM = listOf("com.zidoo.", "com.android.", "com.droidlogic.", "com.amlogic.", "android.", "com.eversolo.", "de.szalkowski.activitylauncher", "com.google.android.documentsui", "com.google.android.tv.settings")
    /** Google / vendor apps with good art of their own that merely start with a system prefix */
    private val OWN_ART = setOf("com.android.vending", "com.android.chrome")

    fun isSystem(pkg: String): Boolean = pkg !in OWN_ART && SYSTEM.any { pkg.startsWith(it) }

    /** the apps this box is known to bring, each with a picture of its own (their names alone gave several the same one) */
    private val KNOWN = mapOf(
        "de.szalkowski.activitylauncher" to Glyph.APPS, "com.zidoo.usb.install" to Glyph.INSTALL, "com.zidoo.clear" to Glyph.CLEAN,
        "com.eversolo.eversolocd" to Glyph.DISC, "com.zidoo.control.center" to Glyph.SLIDERS, "com.zidoo.poster" to Glyph.VIDEO,
        "com.zidoo.imageplayer" to Glyph.PHOTOS, "com.zidoo.key.installation" to Glyph.TOOLS, "com.zidoo.fileexplorer" to Glyph.FILES,
        "com.zidoo.audioplayer" to Glyph.MUSIC, "com.zidoo.custom.power" to Glyph.POWER, "com.zidoo.rs232.control" to Glyph.SERIAL,
        "com.zidoo.setupwizard" to Glyph.WAND, "com.zidoo.shortcut.key" to Glyph.KEYS, "com.zidoo.ota.update" to Glyph.UPDATE,
        "com.zidoo.cnc" to Glyph.WINDOW,
    )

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
        if (label == Dock.ZIDOO_HOME) return Glyph.HOME
        if (!isSystem(pkg)) return null
        KNOWN[pkg]?.let { return it }
        val l = " " + label.lowercase() + " "
        val p = pkg.substringAfter('.').substringAfter('.').lowercase()
        return (RULES.firstOrNull { (_, w) -> w.any { word(l, it) } } ?: RULES.firstOrNull { (_, w) -> w.any { it.length > 3 && p.contains(it) } })?.first
    }

    /**
     * The pictures for a whole grid, no two alike: an app that would repeat one already taken keeps its own icon instead (it is
     * missing from the answer). The apps we know by package choose first, then the rest in the order given.
     */
    fun assign(apps: List<AppEntry>): Map<String, Glyph> {
        val out = LinkedHashMap<String, Glyph>()
        for (a in apps.sortedBy { if (it.label == Dock.ZIDOO_HOME || it.pkg in KNOWN || it.pkg in Dock.SETTINGS) 0 else 1 }) {
            val g = forApp(a.pkg, a.label) ?: continue
            if (g !in out.values) out[a.pkg] = g
        }
        return out
    }

    /**
     * Nothing to see: a [w] x [h] picture that is one colour or a smooth fade (an app whose banner is only a ground, an icon whose
     * mark did not draw). Looks for edges: a drawing has them, a gradient does not.
     */
    fun blank(px: IntArray, w: Int, h: Int): Boolean {
        var edges = 0
        for (y in 0 until h) for (x in 0 until w - 2) if (far(px[y * w + x], px[y * w + x + 2]) > 22) edges++
        return edges < w * h / 250
    }

    /** a mark drawn dark and grey for its light tile (a charcoal gear): alone on the dark screen behind the bar it would not be seen */
    fun darkMark(px: IntArray): Boolean {
        var n = 0; var light = 0.0; var colour = 0.0
        for (c in px) {
            if (alpha(c) < 128) continue
            n++
            light += (red(c) * 54 + green(c) * 183 + blue(c) * 19) / 256.0 / 255
            colour += (maxOf(red(c), green(c), blue(c)) - minOf(red(c), green(c), blue(c))) / 255.0
        }
        return n > 0 && light / n < 0.38 && colour / n < 0.2
    }

    /** the letter for an app with no usable picture at all, and its ground (its own colour, always the same for one app) */
    fun letter(label: String): String = label.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•"
    fun letterGround(pkg: String): Pair<Int, Int> = LETTERS[(pkg.hashCode() and 0x7FFFFFFF) % LETTERS.size]
    private val LETTERS = listOf(
        0xFF4D8DFF.toInt() to 0xFF1D3FB8.toInt(), 0xFF37C6B4.toInt() to 0xFF0B6B66.toInt(), 0xFFFF9A5A.toInt() to 0xFFC7432B.toInt(),
        0xFFB982FF.toInt() to 0xFF5A24B0.toInt(), 0xFFFF7FA8.toInt() to 0xFFB02460.toInt(), 0xFF7CCB62.toInt() to 0xFF2C7434.toInt(),
    )

    /** short words only count whole ("tv", "ota"), longer ones also inside another ("filemanager") */
    private fun word(l: String, w: String): Boolean = if (w.length > 3) l.contains(w) else Regex("[^a-z]" + Regex.escape(w) + "[^a-z]").containsMatchIn(l)

    /**
     * An icon that is a filled shape (a square, a rounded square, a disc): the colours along its upper and lower edge, so the wide
     * tile can carry on where the icon stops and the shape disappears into it. Null for a loose logo with nothing behind it, or an
     * edge that is a picture. [px] is the icon at [n] x [n].
     */
    fun edge(px: IntArray, n: Int): Pair<Int, Int>? {
        val rows = ArrayList<IntArray>()
        val inset = maxOf(1, n / 24)
        for (y in n / 5..n - 1 - n / 5 step maxOf(1, n / 24)) {
            var l = 0; while (l < n && alpha(px[y * n + l]) < 250) l++
            var r = n - 1; while (r >= 0 && alpha(px[y * n + r]) < 250) r--
            if (r - l < n * 0.6) return null
            val cl = px[y * n + l + inset]; val cr = px[y * n + r - inset]
            if (alpha(cl) < 250 || alpha(cr) < 250 || far(cl, cr) > 48) return null
            rows += intArrayOf((red(cl) + red(cr)) / 2, (green(cl) + green(cr)) / 2, (blue(cl) + blue(cr)) / 2)
        }
        if (rows.size < 4) return null
        // a straight line through the rows, carried on to the icon's own top and bottom
        val k = (rows.size - 1).toDouble(); val mean = k / 2
        val top = IntArray(3); val bottom = IntArray(3)
        for (c in 0..2) {
            val avg = rows.sumOf { it[c].toDouble() } / rows.size
            val slope = rows.withIndex().sumOf { (i, v) -> (i - mean) * (v[c] - avg) } / rows.indices.sumOf { (it - mean) * (it - mean) }
            for ((i, v) in rows.withIndex()) if (kotlin.math.abs(avg + slope * (i - mean) - v[c]) > 28) return null
            top[c] = Math.round(avg - slope * mean * 5 / 3).toInt().coerceIn(0, 255)
            bottom[c] = Math.round(avg + slope * mean * 5 / 3).toInt().coerceIn(0, 255)
        }
        return rgb(top) to rgb(bottom)
    }

    /** the ground for a loose logo: clean white under a colourful or dark one, its own colour (or charcoal) under a pale one */
    fun ground(px: IntArray): Pair<Int, Int> {
        var r = 0.0; var g = 0.0; var b = 0.0; var w = 0.0; var pale = 0; var n = 0
        for (c in px) {
            if (alpha(c) < 128) continue
            val cr = red(c); val cg = green(c); val cb = blue(c)
            n++
            if (cr * 0.21 + cg * 0.72 + cb * 0.07 > 200) pale++
            // colourful pixels decide; white and black areas of an icon say nothing about its colour
            val sat = (maxOf(cr, cg, cb) - minOf(cr, cg, cb)) / 255.0
            val k = if (sat < 0.15) 0.0 else sat * sat
            r += cr * k; g += cg * k; b += cb * k; w += k
        }
        if (n == 0) return CHARCOAL
        if (pale < n * 0.4) return 0xFFFFFFFF.toInt() to 0xFFE4E7EE.toInt()
        if (w < n * 0.02) return CHARCOAL
        val lift = 190.0 / maxOf(r, g, b) * w
        fun mix(k: Double) = rgb(intArrayOf(ch(r / w * lift * k), ch(g / w * lift * k), ch(b / w * lift * k)))
        return mix(1.0) to mix(0.55)
    }

    /** the light an app's picture throws on the glass it stands on: its own colour, bright; white when it has none */
    fun tint(px: IntArray): Int {
        var r = 0.0; var g = 0.0; var b = 0.0; var w = 0.0
        for (c in px) {
            val hi = maxOf(red(c), green(c), blue(c)); val sat = (hi - minOf(red(c), green(c), blue(c))) / 255.0
            val k = sat * sat
            r += red(c) * k; g += green(c) * k; b += blue(c) * k; w += k
        }
        if (w < px.size * 0.02) return -1
        val lift = 255.0 / maxOf(r, g, b)
        // a third of the way to white: light, not paint
        fun c(v: Double) = ch(v * lift * 0.7 + 255 * 0.3)
        return rgb(intArrayOf(c(r), c(g), c(b)))
    }

    private val CHARCOAL = 0xFF3A3D46.toInt() to 0xFF15161A.toInt()
    private fun alpha(c: Int) = c ushr 24
    private fun red(c: Int) = (c shr 16) and 255
    private fun green(c: Int) = (c shr 8) and 255
    private fun blue(c: Int) = c and 255
    private fun far(a: Int, b: Int) = maxOf(kotlin.math.abs(red(a) - red(b)), kotlin.math.abs(green(a) - green(b)), kotlin.math.abs(blue(a) - blue(b)))
    private fun rgb(v: IntArray) = (0xFF shl 24) or (v[0] shl 16) or (v[1] shl 8) or v[2]
    private fun ch(v: Double) = Math.round(v).toInt().coerceIn(0, 255)
}
