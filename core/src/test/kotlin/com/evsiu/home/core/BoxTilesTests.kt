package com.evsiu.home.core

import com.evsiu.home.core.home.AppEntry
import com.evsiu.home.core.home.Dock
import com.evsiu.home.core.home.Folders
import com.evsiu.home.core.home.Glyph
import com.evsiu.home.core.home.Lens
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
        val w = 200; val h = 100
        val ramp = IntArray(w * h) { i -> val v = i % w; (0xFF shl 24) or (v shl 16) or (v shl 8) or v } // brighter to the right
        val g = Lens.render(ramp, w, h, 0f, 0f, w.toFloat(), h.toFloat(), w, h, 20f, 16f, 24f, shine = 0f)
        fun at(x: Int, y: Int) = g[y * w + x] and 255
        for (x in 20 until 180) assertTrue(kotlin.math.abs(at(x, 50) - x) <= 1, "straight through in the middle")
        assertTrue(at(1, 50) > 12, "the left edge looks inward: ${at(1, 50)}")
        assertTrue(at(198, 50) < 187, "the right edge too: ${at(198, 50)}")
        val lit = Lens.render(IntArray(w * h) { 0xFF404040.toInt() }, w, h, 0f, 0f, w.toFloat(), h.toFloat(), w, h, 20f, 16f, 24f)
        fun l(x: Int, y: Int) = lit[y * w + x] and 255
        assertTrue(l(100, 0) > l(100, 99) && l(100, 99) > 0x40 && l(100, 50) == 0x40, "light from above, a weaker answer below")
        assertTrue(lit.all { it ushr 24 == 255 })
    }
}
