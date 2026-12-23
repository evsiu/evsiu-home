package com.evsiu.home

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.DisplayMetrics
import com.evsiu.home.core.home.Glyph
import com.evsiu.home.core.home.HomeLink
import com.evsiu.home.core.home.StackBlur
import com.evsiu.home.core.home.TileLooks

/**
 * One tile's picture, drawn once off the main thread at the size it is shown (grown, so a focused tile stays sharp) and kept as GPU
 * bitmaps, so moving over the grid only moves finished pictures. Two layers where there is something to lift: [back] is the ground,
 * [front] the glyph or icon, which shifts a little as the tile takes focus. [frost] is the soft full-screen picture and the glass
 * for this app (Backdrop), made at the same time instead of on every focus move.
 */
class TileArt(val back: Bitmap, val front: Bitmap?, val frost: Frost?) {
    companion object {
        /** the focused tile's growth: pictures are drawn this much larger than the tile */
        const val GROW = 1.22f

        /** [wPx] x [hPx]: the tile's size on screen; [glyph] = our own picture for it (TileLooks.assign), null = the app's own art */
        fun make(c: Context, pkg: String, label: String, glyph: Glyph?, wPx: Int, hPx: Int, keep: Boolean = true): TileArt {
            val w = (wPx * GROW).toInt().coerceAtLeast(2)
            val h = (hPx * GROW).toInt().coerceAtLeast(2)
            if (HomeLink.MEDIA_PACKAGES.contains(pkg)) return stamp(c, w, h)
            glyph?.let { return glyph(c, it, w, h) }
            if (!keep) return own(c, pkg, label, w, h).let { (b, f) -> done(b, f) }
            val name = TileCache.name(c, pkg, w, h)
            TileCache.load(c, name)?.let { (b, f) -> return done(b, f) }
            val (b, f) = own(c, pkg, label, w, h)
            TileCache.save(c, name, b, f)
            return done(b, f)
        }

        /**
         * The app's mark, large, for the screen above the bar when the app has no shelf of its own (tvOS shows the app's glyph there);
         * drawn at this size, not a tile blown up, and smaller when the app brings no picture that large: sharp counts more than size. Second value: true = a loose mark, false = a whole picture (a banner) that needs corners.
         */
        fun hero(c: Context, pkg: String, label: String, glyph: Glyph?, w: Int, h: Int): Pair<Bitmap, Boolean> {
            val (b, f) = if (glyph != null) null to blank(w, h).also { x -> c.getDrawable(pictures(glyph).second)?.let { cover(Canvas(x), it, w, h) } }
            else own(c, pkg, label, w, h, large = true)
            if (f == null) return gpu(b!!) to false
            b?.recycle()
            val s = Bitmap.createScaledBitmap(f, TW, TH, true)
            val px = IntArray(TW * TH).also { s.getPixels(it, 0, TW, 0, 0, TW, TH) }
            if (TileLooks.darkMark(px)) Canvas(f).drawColor(0xF2FFFFFF.toInt(), android.graphics.PorterDuff.Mode.SRC_ATOP)
            return gpu(f) to true
        }

        /** the app's own art, the best of what it brings that really shows something: TV banner, icon in layers, whole icon, its letter */
        private fun own(c: Context, pkg: String, label: String, wMax: Int, hMax: Int, large: Boolean = false): Pair<Bitmap, Bitmap?> {
            val pm = c.packageManager
            val banner = banner(c, pm, pkg)
            val icon = Demo.icon(pkg) ?: icon(pm, pkg)
            // a banner made for old 720p boxes is blurry on a 4K TV: the app's layered icon, when it has one, makes the sharper picture
            val soft = native(banner)?.let { it < wMax * 0.75f } == true
            var w = wMax; var h = hMax
            /** [has] pixels stand [shown] wide at full size: a large picture shrinks until they are enough (a third more is not seen) */
            fun fit(has: Int?, shown: Float) {
                val k = if (large && has != null) (has * 1.33f / shown).coerceIn(0.42f, 1f) else 1f
                w = (wMax * k).toInt(); h = (hMax * k).toInt()
            }
            fun fromBanner() = banner?.let { d -> fit(native(d), wMax.toFloat()); blank(w, h).also { cover(Canvas(it), d, w, h) } to null }
            val tries = listOf<() -> Pair<Bitmap, Bitmap?>?>(
                { if (soft && layered(icon)) null else fromBanner() },
                { icon?.let { fit(native(it), hMax * (if (layered(it)) 1.4f else 1f)); icon(it, w, h, layers = true) } },
                { fromBanner() },
                { icon?.let { fit(native(it), hMax.toFloat()); icon(it, w, h, layers = false) } },
            )
            for (t in tries) {
                val got = try { t() } catch (_: Exception) { null } ?: continue
                val (b, f) = got
                val small = thumb(b, f)
                val px = IntArray(TW * TH).also { small.getPixels(it, 0, TW, 0, 0, TW, TH) }
                if (!TileLooks.blank(px, TW, TH)) return got
                b.recycle(); f?.recycle()
            }
            return letter(c, pkg, label, wMax, hMax)
        }

        /** how many pixels wide a drawable's own picture is; null for one drawn from shapes, sharp at any size */
        private fun native(d: Drawable?): Int? = when {
            d is android.graphics.drawable.BitmapDrawable -> d.bitmap?.width
            d is android.graphics.drawable.DrawableWrapper -> native(d.drawable)
            Build.VERSION.SDK_INT >= 26 && d is AdaptiveIconDrawable -> native(d.foreground)
            d is android.graphics.drawable.LayerDrawable -> (0 until d.numberOfLayers).mapNotNull { native(d.getDrawable(it)) }.minOrNull()
            else -> null
        }

        /** an app that brings no picture at all: its first letter, large, on a colour of its own */
        private fun letter(c: Context, pkg: String, label: String, w: Int, h: Int): Pair<Bitmap, Bitmap?> {
            val b = blank(w, h)
            val (top, bottom) = TileLooks.letterGround(pkg)
            ground(Canvas(b), w, h, top, bottom)
            val f = blank(w, h)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; textAlign = Paint.Align.CENTER; textSize = h * 0.58f; typeface = Fonts.medium(c) }
            Canvas(f).drawText(TileLooks.letter(label), w / 2f, h / 2f - (p.ascent() + p.descent()) / 2, p)
            return b to f
        }

        /** a folder's tile: its first four apps' pictures in a 2 x 2 on dark glass */
        fun folder(kids: List<TileArt>, wPx: Int, hPx: Int): TileArt {
            val w = (wPx * GROW).toInt(); val h = (hPx * GROW).toInt()
            val b = blank(w, h)
            val c = Canvas(b)
            ground(c, w, h, 0xFF3E424D.toInt(), 0xFF1E2027.toInt())
            val bare = thumb(b, null)
            val pad = w * 0.075f; val gap = w * 0.035f
            val kw = (w - pad * 2 - gap) / 2; val kh = (h - pad * 2 - gap) / 2
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            for ((i, k) in kids.take(4).withIndex()) {
                val x = pad + (i % 2) * (kw + gap); val y = pad + (i / 2) * (kh + gap)
                val r = RectF(x, y, x + kw, y + kh)
                val clip = android.graphics.Path().apply { addRoundRect(r, kw * 0.09f, kw * 0.09f, android.graphics.Path.Direction.CW) }
                c.save(); c.clipPath(clip)
                soft(k.back)?.let { c.drawBitmap(it, null, r, p) }
                k.front?.let { f -> soft(f)?.let { c.drawBitmap(it, null, r, p) } }
                c.restore()
            }
            return done(b, null, bare)
        }

        private fun soft(b: Bitmap): Bitmap? = if (Build.VERSION.SDK_INT >= 26 && b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b

        private fun blank(w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)

        private fun ground(c: Canvas, w: Int, h: Int, top: Int, bottom: Int) {
            val p = Paint(Paint.DITHER_FLAG)
            p.shader = LinearGradient(0f, 0f, w * 0.25f, h.toFloat(), top, bottom, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            // a soft light from above, so a flat colour still looks like a lit surface
            p.shader = RadialGradient(w * 0.35f, -h * 0.25f, w * 0.85f, intArrayOf(0x4DFFFFFF, 0x14FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        }

        /** one of our own tiles (scripts/tile-art): the ground, and the mark that lifts off it */
        private fun glyph(c: Context, g: Glyph, w: Int, h: Int): TileArt {
            val (back, front) = pictures(g)
            fun layer(res: Int) = blank(w, h).also { b -> c.getDrawable(res)?.let { cover(Canvas(b), it, w, h) } }
            return done(layer(back), layer(front))
        }

        /** evsiu Media: Edison's red seal and "media" as their own layer over a deep red ground, so the seal lifts like the glyphs do */
        private fun stamp(c: Context, w: Int, h: Int): TileArt {
            val b = blank(w, h)
            ground(Canvas(b), w, h, 0xFF6A1A12.toInt(), 0xFF1E0706.toInt())
            val f = blank(w, h)
            c.getDrawable(R.drawable.tile_evsiu_media)?.let { cover(Canvas(f), it, w, h) }
            return done(b, f)
        }

        private fun pictures(g: Glyph): Pair<Int, Int> = when (g) {
            Glyph.SETTINGS -> R.drawable.t_settings_b to R.drawable.t_settings_f
            Glyph.FILES -> R.drawable.t_files_b to R.drawable.t_files_f
            Glyph.MUSIC -> R.drawable.t_music_b to R.drawable.t_music_f
            Glyph.VIDEO -> R.drawable.t_video_b to R.drawable.t_video_f
            Glyph.PHOTOS -> R.drawable.t_photos_b to R.drawable.t_photos_f
            Glyph.BROWSER -> R.drawable.t_browser_b to R.drawable.t_browser_f
            Glyph.STORE -> R.drawable.t_store_b to R.drawable.t_store_f
            Glyph.UPDATE -> R.drawable.t_update_b to R.drawable.t_update_f
            Glyph.HOME -> R.drawable.t_home_b to R.drawable.t_home_f
            Glyph.CAST -> R.drawable.t_cast_b to R.drawable.t_cast_f
            Glyph.REMOTE -> R.drawable.t_remote_b to R.drawable.t_remote_f
            Glyph.DISC -> R.drawable.t_disc_b to R.drawable.t_disc_f
            Glyph.NETWORK -> R.drawable.t_network_b to R.drawable.t_network_f
            Glyph.CLOCK -> R.drawable.t_clock_b to R.drawable.t_clock_f
            Glyph.CALENDAR -> R.drawable.t_calendar_b to R.drawable.t_calendar_f
            Glyph.CALCULATOR -> R.drawable.t_calculator_b to R.drawable.t_calculator_f
            Glyph.DOWNLOAD -> R.drawable.t_download_b to R.drawable.t_download_f
            Glyph.GAME -> R.drawable.t_game_b to R.drawable.t_game_f
            Glyph.CAMERA -> R.drawable.t_camera_b to R.drawable.t_camera_f
            Glyph.WEATHER -> R.drawable.t_weather_b to R.drawable.t_weather_f
            Glyph.SEARCH -> R.drawable.t_search_b to R.drawable.t_search_f
            Glyph.TV -> R.drawable.t_tv_b to R.drawable.t_tv_f
            Glyph.APPS -> R.drawable.t_apps_b to R.drawable.t_apps_f
            Glyph.INSTALL -> R.drawable.t_install_b to R.drawable.t_install_f
            Glyph.CLEAN -> R.drawable.t_clean_b to R.drawable.t_clean_f
            Glyph.SLIDERS -> R.drawable.t_sliders_b to R.drawable.t_sliders_f
            Glyph.POWER -> R.drawable.t_power_b to R.drawable.t_power_f
            Glyph.KEYS -> R.drawable.t_keys_b to R.drawable.t_keys_f
            Glyph.SERIAL -> R.drawable.t_serial_b to R.drawable.t_serial_f
            Glyph.WAND -> R.drawable.t_wand_b to R.drawable.t_wand_f
            Glyph.TOOLS -> R.drawable.t_tools_b to R.drawable.t_tools_f
            Glyph.WINDOW -> R.drawable.t_window_b to R.drawable.t_window_f
        }

        /** the app's own TV banner, at the sharpest density it ships (the box's own density picks a small one) */
        private fun banner(c: Context, pm: PackageManager, pkg: String): Drawable? {
            val i = try { pm.getLeanbackLaunchIntentForPackage(pkg)?.let { pm.resolveActivity(it, 0)?.activityInfo } } catch (_: Exception) { null }
            val app = try { pm.getApplicationInfo(pkg, 0) } catch (_: Exception) { return null }
            val id = i?.bannerResource?.takeIf { it != 0 } ?: app.banner
            return if (id != 0) sharp(pm, pkg, id) else null
        }

        private fun sharp(pm: PackageManager, pkg: String, id: Int): Drawable? {
            val r = try { pm.getResourcesForApplication(pkg) } catch (_: Exception) { return null }
            for (d in intArrayOf(DisplayMetrics.DENSITY_XXXHIGH, 0)) {
                try { r.getDrawableForDensity(id, d, null)?.let { return it } } catch (_: Exception) { } catch (_: OutOfMemoryError) { }
            }
            return null
        }

        private fun cover(c: Canvas, d: Drawable, w: Int, h: Int) {
            val iw = d.intrinsicWidth.takeIf { it > 0 } ?: w
            val ih = d.intrinsicHeight.takeIf { it > 0 } ?: h
            val s = maxOf(w.toFloat() / iw, h.toFloat() / ih)
            val dw = (iw * s).toInt() + 1; val dh = (ih * s).toInt() + 1
            (d as? android.graphics.drawable.BitmapDrawable)?.setFilterBitmap(true)
            d.setBounds((w - dw) / 2, (h - dh) / 2, (w - dw) / 2 + dw, (h - dh) / 2 + dh)
            d.draw(c)
        }

        private fun icon(pm: PackageManager, pkg: String): Drawable? {
            val info = try { pm.getApplicationInfo(pkg, 0) } catch (_: Exception) { null }
            return info?.icon?.takeIf { it != 0 }?.let { sharp(pm, pkg, it) } ?: try { pm.getApplicationIcon(pkg) } catch (_: Exception) { null }
        }

        private fun layered(d: Drawable?) = Build.VERSION.SDK_INT >= 26 && d is AdaptiveIconDrawable && d.foreground != null && d.background != null

        /** [layers] false: the whole icon as the phone draws it, for one whose separate layers show nothing. A TV tile for any app that only brings a phone icon (most of Google Play): the icon's ground fills the tile, its mark stands large on it */
        private fun icon(d: Drawable, w: Int, h: Int, layers: Boolean): Pair<Bitmap, Bitmap?> {
            val b = blank(w, h)
            val bc = Canvas(b)
            val f = blank(w, h)
            if (layers && Build.VERSION.SDK_INT >= 26 && d is AdaptiveIconDrawable && d.foreground != null && d.background != null) {
                // Google Play's own two layers; of the 108 dp square 72 are meant to be seen
                val side = (h * 1.4f).toInt()
                flat(bc, w, h, 0xFFFFFFFF.toInt(), 0xFFE4E7EE.toInt())
                val wide = w * 3 / 2
                d.background.setBounds((w - wide) / 2, (h - wide) / 2, (w + wide) / 2, (h + wide) / 2)
                d.background.draw(bc)
                d.foreground.setBounds((w - side) / 2, (h - side) / 2, (w + side) / 2, (h + side) / 2)
                d.foreground.draw(Canvas(f))
                return b to f
            }
            val n = 96
            val small = blank(n, n)
            d.setBounds(0, 0, n, n); d.draw(Canvas(small))
            val px = IntArray(n * n).also { small.getPixels(it, 0, n, 0, 0, n, n) }
            (d as? android.graphics.drawable.BitmapDrawable)?.setFilterBitmap(true)
            val edge = TileLooks.edge(px, n)
            // a filled square or disc grows to the tile's height and melts into the same colours left and right of it; a loose logo stands free
            val s = if (edge != null) h else (h * 0.68f).toInt()
            val (top, bottom) = edge ?: TileLooks.ground(px)
            flat(bc, w, h, top, bottom)
            d.setBounds((w - s) / 2, (h - s) / 2, (w - s) / 2 + s, (h - s) / 2 + s)
            d.draw(Canvas(f))
            return b to f
        }

        private fun flat(c: Canvas, w: Int, h: Int, top: Int, bottom: Int) {
            val p = Paint(Paint.DITHER_FLAG)
            p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), top, bottom, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        }

        private const val TW = 160
        private const val TH = 90

        private fun thumb(back: Bitmap, front: Bitmap?): Bitmap = blank(TW, TH).also { s ->
            val c = Canvas(s)
            val p = Paint(Paint.FILTER_BITMAP_FLAG)
            val r = RectF(0f, 0f, TW.toFloat(), TH.toFloat())
            c.drawBitmap(back, null, r, p)
            front?.let { c.drawBitmap(it, null, r, p) }
        }

        private fun done(back: Bitmap, front: Bitmap?, bare: Bitmap? = null): TileArt {
            // the ground alone colours the screen: a mark in it became a dark cloud behind the large mark
            val s = bare ?: thumb(back, null)
            return TileArt(gpu(back), front?.let { gpu(it) }, Frost.ofTile(s))
        }

        /** moves a finished picture into GPU memory (off the main thread), so the first frame that shows it has nothing to upload */
        fun gpu(b: Bitmap): Bitmap {
            if (Build.VERSION.SDK_INT < 26) return b.also { it.prepareToDraw() }
            val g = try { b.copy(Bitmap.Config.HARDWARE, false) } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
            return if (g != null) { b.recycle(); g } else b
        }
    }
}

/**
 * A picture made ready for glass, off the main thread, once per picture: [clear] is what clear glass shows and bends (just softened,
 * and large enough that it never looks coarse on a 4K screen), [mid] the one under panels and menus, [soft] far out of focus, for
 * full-screen sheets, [picture] the full-screen background of an app that has no shelf, [wall] the picture with only its colours left,
 * behind the scrolled rows.
 */
class Frost(val clear: Bitmap, val mid: Bitmap, val soft: Bitmap, private val px: IntArray, val picture: Bitmap?, val wall: Bitmap) {
    /** the colour the app throws on the glass bar; white = a screen of artwork has none of its own */
    var tint = -1

    /** how bright the picture is inside a part of the screen (fractions of it) */
    fun luma(x0: Float, y0: Float, x1: Float, y1: Float): Double {
        val a = (x0 * W).toInt().coerceIn(0, W - 1); val b = (y0 * H).toInt().coerceIn(0, H - 1)
        return StackBlur.luma(px, W, a, b, (x1 * W).toInt().coerceIn(a, W - 1), (y1 * H).toInt().coerceIn(b, H - 1))
    }

    companion object {
        private const val W = 240
        private const val H = 135
        const val CLEAR_W = 960
        const val CLEAR_H = 540

        /** halving first: one big step down from 4K would skip most of the picture and shimmer */
        private fun small(src: Bitmap, w: Int, h: Int): Bitmap {
            var b = src
            while (b.width >= w * 4) { val n = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true); if (b != src) b.recycle(); b = n }
            val s = Bitmap.createScaledBitmap(b, w, h, true)
            if (b != src && s != b) b.recycle()
            return s
        }

        private fun pixels(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

        private fun bitmap(px: IntArray, w: Int, h: Int) = TileArt.gpu(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.setPixels(px, 0, w, 0, 0, w, h) })

        /** full-screen artwork, or a picture of the screen itself (no [wall] needed then) */
        fun of(src: Bitmap, wall: Boolean = true): Frost? = try {
            val a = small(src, CLEAR_W, CLEAR_H)
            val b = small(a, W * 2, H * 2)
            val c = small(b, W, H)
            val soft = StackBlur.rich(StackBlur.blur(pixels(c), W, H, 9))
            // twice as fine as the numbers need: stretched over a whole 4K screen a coarser one shows its grid
            val s = bitmap(StackBlur.rich(StackBlur.blur(pixels(b), W * 2, H * 2, 18)), W * 2, H * 2)
            Frost(
                bitmap(StackBlur.rich(StackBlur.blur(pixels(a), CLEAR_W, CLEAR_H, 3, 2)), CLEAR_W, CLEAR_H),
                bitmap(StackBlur.rich(StackBlur.blur(pixels(b), W * 2, H * 2, 7)), W * 2, H * 2),
                s, soft, null, if (wall) bitmap(StackBlur.blur(soft.copyOf(), W, H, 34), W, H) else s,
            )
        } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }

        /** an app without a shelf: its tile's colours, very soft, fill the screen; the glass bends exactly that picture, nothing brighter */
        fun ofTile(src: Bitmap): Frost? = try {
            val px = pixels(small(src, W, H))
            for (i in px.indices) {
                val c = px[i]; val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
                val grey = (r * 54 + g * 183 + b * 19) shr 8
                // white and grey art (a white banner) goes darker: lit grey behind the row looks like fog, a colour does not
                val sat = (maxOf(r, g, b) - minOf(r, g, b)) / 255f
                val k = 0.24f + 0.38f * sat
                fun ch(v: Int) = ((v * 7 + grey) / 8 * k).toInt()
                px[i] = (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
            }
            val soft = StackBlur.blur(px, W, H, 16)
            val b = bitmap(soft, W, H)
            Frost(b, b, b, soft, b, b).also { it.tint = TileLooks.tint(pixels(small(src, 40, 24))) }
        } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
    }
}
