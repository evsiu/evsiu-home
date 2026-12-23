package com.evsiu.home.core

import com.evsiu.home.core.home.AppEntry
import com.evsiu.home.core.home.Dock
import com.evsiu.home.core.home.Folders
import com.evsiu.home.core.home.Glyph
import com.evsiu.home.core.home.GlassMesh
import com.evsiu.home.core.home.TileLooks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** the apps on the real Zidoo Z9X 8K (its own list, 22 Dec 2026) */
class BoxTilesTest {
    private val box = """
        Activity Launcher=de.szalkowski.activitylauncher;ApkInstaller=com.zidoo.usb.install;Apple Music=com.apple.android.music;ClearManager=com.zidoo.clear;
        Chrome=com.android.chrome;CD=com.eversolo.eversolocd;Control Center=com.zidoo.control.center;Google Play Store=com.android.vending;
        Home Theater 5.0=com.zidoo.poster;ImagePlayer=com.zidoo.imageplayer;Installation=com.zidoo.key.installation;Media Center=com.zidoo.fileexplorer;
        Music Player 8.0=com.zidoo.audioplayer;Power=com.zidoo.custom.power;RS-232=com.zidoo.rs232.control;Spotify=com.spotify.tv.android;
        SetUpWizard=com.zidoo.setupwizard;ShortCut keys=com.zidoo.shortcut.key;Settings=com.android.quick.settings;Settings=com.android.tv.settings;
        TIDAL=com.aspiro.tidal;Update=com.zidoo.ota.update;ZIUICancer=com.zidoo.cnc;evsiu Media=com.evsiu.cinema.tv;Zidoo Home=com.zidoo.launcher
    """.split(';').map { it.trim().split('=').let { (l, p) -> AppEntry(p, l) } }

    @Test
    fun noTwoTilesShareAPicture() {
        val got = TileLooks.assign(Dock.arrange(box, emptyList()))
        assertEquals(got.size, got.values.toSet().size)
        val own = setOf("com.apple.android.music", "com.android.chrome", "com.android.vending", "com.spotify.tv.android", "com.aspiro.tidal", "com.evsiu.cinema.tv")
        assertEquals(own, Dock.arrange(box, emptyList()).map { it.pkg }.toSet() - got.keys, "every box app has its own picture, every other app its own art")
        assertEquals(Glyph.HOME, got["com.zidoo.launcher"])
        assertEquals(Glyph.FILES, got["com.zidoo.fileexplorer"], "Media Center browses files; Home Theater has the film picture")
        // an app from elsewhere never takes a known app's picture, and a second one of a kind keeps its own icon
        val more = TileLooks.assign(listOf(AppEntry("com.zidoo.photoalbum", "Photo Album")) + box)
        assertEquals(Glyph.PHOTOS, more["com.zidoo.imageplayer"])
        assertFalse("com.zidoo.photoalbum" in more)
    }

    @Test
    fun firstRowAndToolsFolder() {
        val f = Folders.starter(box)
        assertEquals("Box tools", f.single().name)
        val grid = Dock.arrange(Folders.grid(box, f), emptyList())
        assertEquals(listOf("evsiu Media", "Apple Music", "Spotify", "Home Theater 5.0", "Settings", "Zidoo Home"), grid.take(Dock.SIZE).map { it.label })
        assertEquals(1, grid.count { it.label == "Settings" }, "one Settings tile")
        assertTrue(grid.any { it.label == "Box tools" })
        assertEquals(emptyList(), Folders.starter(box.take(2)))
        assertEquals("Kids", Folders.rename(f, "1", "Kids").single().name)
        // the person's own order decides which settings app stays, so their tile never moves
        val mine = Dock.arrange(box, listOf("com.android.quick.settings", "com.evsiu.cinema.tv"))
        assertEquals("com.android.quick.settings", mine.first().pkg)
        assertFalse(mine.any { it.pkg == "com.android.tv.settings" })
        assertEquals("Zidoo Home", Dock.homeLabel("com.zidoo.ziui.launcher", "ZIUI"))
        assertEquals("Projectivy", Dock.homeLabel("com.spocky.projengmenu", "Projectivy"))
    }

    @Test
    fun emptyPicturesAreNoticed() {
        val w = 160; val h = 90
        val fade = IntArray(w * h) { i -> val v = 60 + (i % w) / 2; (0xFF shl 24) or (v shl 16) or (v shl 8) or 180 }
        assertTrue(TileLooks.blank(IntArray(w * h) { 0xFF336699.toInt() }, w, h))
        assertTrue(TileLooks.blank(fade, w, h))
        val mark = fade.copyOf().also { for (y in 30..60) for (x in 60..100) it[y * w + x] = -1 }
        assertFalse(TileLooks.blank(mark, w, h))
        assertEquals("T", TileLooks.letter("tidal"))
        assertEquals("•", TileLooks.letter("  "))
    }

    @Test
    fun glassBendsAtItsEdgeOnly() {
        val band = 28f; val bend = 40f
        assertEquals(0f, GlassMesh.bendAt(band, band, bend))
        assertEquals(bend, GlassMesh.bendAt(0f, band, bend))
        // deeper in it bends less, all the way
        for (d in 0 until 28) assertTrue(GlassMesh.bendAt(d + 1f, band, bend) < GlassMesh.bendAt(d.toFloat(), band, bend))
        // the rim looks past the middle of the band: the picture runs backwards there, as in a thick lens
        assertTrue(GlassMesh.bendAt(0f, band, bend) > 6f + GlassMesh.bendAt(6f, band, bend))
    }

    @Test
    fun glassMeshCoversItsShape() {
        for ((w, h, r) in listOf(Triple(1838f, 225f, 59f), Triple(177f, 60f, 30f), Triple(94f, 94f, 47f), Triple(1210f, 770f, 48f))) {
            val band = GlassMesh.band(w, h, r, 28f)
            assertTrue(band <= minOf(w, h) / 2 && band <= r)
            val depths = GlassMesh.edgeDepths(band)
            for (i in 1 until depths.size) assertTrue(depths[i] > depths[i - 1], "inwards all the way")
            val e = GlassMesh.ring(w, h, r, depths); val m = GlassMesh.middle(w, h, r, band)
            val look = GlassMesh.look(w, h, r, depths, band, band * 1.6f)
            assertEquals(e.xy.size, look.size)
            assertTrue(e.index.all { it >= 0 && it < e.xy.size / 2 } && m.index.all { it >= 0 && it < m.xy.size / 2 })
            // the triangles add up to the rounded rectangle, with no hole between the edge and the middle
            fun area(q: GlassMesh.Ring): Double {
                var a = 0.0
                for (t in q.index.indices step 3) {
                    fun x(k: Int) = q.xy[q.index[t + k] * 2].toDouble()
                    fun y(k: Int) = q.xy[q.index[t + k] * 2 + 1].toDouble()
                    a += kotlin.math.abs((x(1) - x(0)) * (y(2) - y(0)) - (x(2) - x(0)) * (y(1) - y(0))) / 2
                }
                return a
            }
            val want = w * h - (4 - Math.PI) * r * r
            assertTrue(kotlin.math.abs(want - area(e) - area(m)) < want * 0.03, "$w x $h: ${area(e) + area(m)} for $want")
            // where the edge ends it looks straight through, so it meets the middle without a step
            val last = (e.rings - 1) * e.around * 2
            for (i in last until e.xy.size) assertTrue(kotlin.math.abs(e.xy[i] - look[i]) < 0.01f)
            for (v in look.indices step 2) assertTrue(look[v] >= -0.01f && look[v] <= w + 0.01f && look[v + 1] >= -0.01f && look[v + 1] <= h + 0.01f, "never looks outside itself")
        }
    }

    @Test
    fun glassCatchesLightFromAbove() {
        val w = 300f; val h = 100f
        val e = GlassMesh.ring(w, h, 20f, floatArrayOf(0f, 2f))
        val lit = GlassMesh.facing(w, h, 20f)
        fun at(x: Float, y: Float) = lit[(0 until e.around).minByOrNull { i -> val dx = e.xy[i * 2] - x; val dy = e.xy[i * 2 + 1] - y; dx * dx + dy * dy }!!]
        assertTrue(at(20f, 0f) > at(280f, 100f) && at(280f, 100f) > at(300f, 20f), "top left, then a weaker answer at the bottom right, the corners between them faint")
        assertTrue(lit.all { it > 0.1f && it <= 1.001f })
        val c = GlassMesh.colors(e, 0xFFFFFF, floatArrayOf(1f, 0f), lit)
        assertEquals(e.around * 2, c.size)
        assertTrue(c.drop(e.around).all { it ushr 24 == 0 })
    }

    @Test
    fun tileLight() {
        assertEquals(-1, TileLooks.tint(IntArray(100) { 0xFF808080.toInt() }))
        val red = TileLooks.tint(IntArray(100) { if (it < 40) 0xFFC01020.toInt() else -1 })
        assertTrue((red shr 16 and 255) == 255 && (red shr 8 and 255) < 160)
    }
}
