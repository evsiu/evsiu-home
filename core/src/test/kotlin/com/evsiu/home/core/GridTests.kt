package com.evsiu.home.core

import com.evsiu.home.core.home.Dock
import com.evsiu.home.core.home.Dock.Dir
import com.evsiu.home.core.home.Glyph
import com.evsiu.home.core.home.TileLooks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GridMoveTest {
    @Test
    fun movesInEveryDirection() {
        assertEquals(1, Dock.neighbour(0, Dir.RIGHT, 12, 5))
        assertEquals(0, Dock.neighbour(1, Dir.LEFT, 12, 5))
        assertEquals(6, Dock.neighbour(1, Dir.DOWN, 12, 5))
        assertEquals(1, Dock.neighbour(6, Dir.UP, 12, 5))
        assertEquals(Dock.SHELF, Dock.neighbour(3, Dir.UP, 12, 5))
    }

    @Test
    fun edgesStayPut() {
        assertEquals(0, Dock.neighbour(0, Dir.LEFT, 12, 5))
        assertEquals(4, Dock.neighbour(4, Dir.RIGHT, 12, 5))
        assertEquals(5, Dock.neighbour(5, Dir.LEFT, 12, 5))
        assertEquals(11, Dock.neighbour(11, Dir.RIGHT, 12, 5))
        assertEquals(11, Dock.neighbour(11, Dir.DOWN, 12, 5))
    }

    @Test
    fun downOntoAShortLastRow() {
        assertEquals(11, Dock.neighbour(9, Dir.DOWN, 12, 5)) // 12 tiles: the last row holds 10 and 11
        assertEquals(10, Dock.neighbour(5, Dir.DOWN, 12, 5))
        assertEquals(2, Dock.neighbour(2, Dir.DOWN, 3, 5))
    }

    @Test
    fun everyTileIsReachable() {
        for (count in 1..23) {
            val seen = HashSet<Int>()
            val todo = ArrayDeque(listOf(0))
            while (todo.isNotEmpty()) {
                val i = todo.removeFirst()
                if (!seen.add(i)) continue
                for (d in Dir.entries) Dock.neighbour(i, d, count, 5).let { if (it != Dock.SHELF) { assertTrue(it in 0 until count); todo += it } }
            }
            assertEquals(count, seen.size, "count=$count")
        }
    }
}

class TileLookTest {
    @Test
    fun systemAppsGetOurTiles() {
        assertEquals(Glyph.SETTINGS, TileLooks.forApp("com.android.tv.settings", "Settings"))
        assertEquals(Glyph.MUSIC, TileLooks.forApp("com.zidoo.music", "HiRes Music"))
        assertEquals(Glyph.FILES, TileLooks.forApp("com.zidoo.fileexplorer", "File Manager"))
        assertEquals(Glyph.VIDEO, TileLooks.forApp("com.zidoo.poster", "Home Theater 4.0"))
        assertEquals(Glyph.PHOTOS, TileLooks.forApp("com.android.gallery3d", "Gallery"))
        assertEquals(Glyph.HOME, TileLooks.forApp("com.zidoo.launcher", "ZIDOO"))
    }

    @Test
    fun otherAppsKeepTheirOwnArt() {
        assertNull(TileLooks.forApp("com.google.android.youtube.tv", "YouTube"))
        assertNull(TileLooks.forApp("com.qobuz.music", "Qobuz"))
        assertNull(TileLooks.forApp("com.android.vending", "Play Store"))
        assertNull(TileLooks.forApp("com.zidoo.xyz", "Xyz"))
    }

    /** a 48 x 48 icon: [at] gives the colour of a pixel */
    private fun icon(at: (Int, Int) -> Long) = IntArray(48 * 48) { at(it % 48, it / 48).toInt() }

    @Test
    fun aFilledIconCarriesOnOverTheTile() {
        val flat = icon { x, y -> if (x in 16..31 && y in 16..31) 0xFFFFFFFF else 0xFF2060C0 }
        assertEquals(0xFF2060C0.toInt() to 0xFF2060C0.toInt(), TileLooks.edge(flat, 48))
        val disc = icon { x, y -> if ((x - 23.5) * (x - 23.5) + (y - 23.5) * (y - 23.5) < 23 * 23) 0xFF20A050 else 0 }
        assertEquals(0xFF20A050.toInt(), TileLooks.edge(disc, 48)?.first)
        val fade = icon { _, y -> 0xFF000000 or ((200L - y * 2) shl 16) or 0x2040 }
        val (top, bottom) = TileLooks.edge(fade, 48)!!
        assertTrue(((top shr 16) and 255) in 192..204 && ((bottom shr 16) and 255) in 100..112, "the fade runs on: %x %x".format(top, bottom))
    }

    @Test
    fun aLooseLogoOrAPictureHasNoEdge() {
        assertNull(TileLooks.edge(icon { x, y -> if (x in 18..29 && y in 6..41) 0xFFE01020 else 0 }, 48))
        assertNull(TileLooks.edge(icon { x, _ -> if (x < 24) 0xFFE01020 else 0xFF1020E0 }, 48))
        assertNull(TileLooks.edge(icon { _, y -> if (y % 12 < 6) 0xFFFFFFFF else 0xFF000000 }, 48))
        assertNull(TileLooks.edge(IntArray(48 * 48), 48))
    }

    @Test
    fun groundUnderALooseLogo() {
        assertEquals(0xFFFFFFFF.toInt(), TileLooks.ground(intArrayOf(0xFFE01020.toInt(), 0)).first, "a red logo stands on white")
        assertEquals(0xFF3A3D46.toInt(), TileLooks.ground(intArrayOf(0xFFFFFFFF.toInt())).first, "a white one on charcoal")
        val (top, _) = TileLooks.ground(intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFFE01020.toInt()))
        assertTrue(((top shr 16) and 255) > 150 && (top and 255) < 60, "a white and red one on its red")
        assertEquals(0xFF3A3D46.toInt(), TileLooks.ground(intArrayOf(0)).first)
    }

    @Test fun aDarkGreyMarkTurnsWhiteOnTheDarkScreen() {
        val none = 0
        assertEquals(true, TileLooks.darkMark(intArrayOf(none, 0xFF3A3D45.toInt(), 0xFF2A2C33.toInt(), none))) // the Settings gear
        assertEquals(false, TileLooks.darkMark(intArrayOf(none, 0xFF1D3FB8.toInt(), 0xFF1D3FB8.toInt()))) // a blue folder keeps its colour
        assertEquals(false, TileLooks.darkMark(intArrayOf(-1, -1, none))) // white already
        assertEquals(false, TileLooks.darkMark(intArrayOf(none, none)))
    }
}
