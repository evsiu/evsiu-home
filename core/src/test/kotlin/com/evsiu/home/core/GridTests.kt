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
        assertEquals(1, Dock.neighbour(0, Dir.RIGHT, 12))
        assertEquals(0, Dock.neighbour(1, Dir.LEFT, 12))
        assertEquals(6, Dock.neighbour(1, Dir.DOWN, 12))
        assertEquals(1, Dock.neighbour(6, Dir.UP, 12))
        assertEquals(Dock.SHELF, Dock.neighbour(3, Dir.UP, 12))
    }

    @Test
    fun edgesStayPut() {
        assertEquals(0, Dock.neighbour(0, Dir.LEFT, 12))
        assertEquals(4, Dock.neighbour(4, Dir.RIGHT, 12))
        assertEquals(5, Dock.neighbour(5, Dir.LEFT, 12))
        assertEquals(11, Dock.neighbour(11, Dir.RIGHT, 12))
        assertEquals(11, Dock.neighbour(11, Dir.DOWN, 12))
    }

    @Test
    fun downOntoAShortLastRow() {
        assertEquals(11, Dock.neighbour(9, Dir.DOWN, 12)) // 12 tiles: the last row holds 10 and 11
        assertEquals(10, Dock.neighbour(5, Dir.DOWN, 12))
        assertEquals(2, Dock.neighbour(2, Dir.DOWN, 3))
    }

    @Test
    fun everyTileIsReachable() {
        for (count in 1..23) {
            val seen = HashSet<Int>()
            val todo = ArrayDeque(listOf(0))
            while (todo.isNotEmpty()) {
                val i = todo.removeFirst()
                if (!seen.add(i)) continue
                for (d in Dir.entries) Dock.neighbour(i, d, count).let { if (it != Dock.SHELF) { assertTrue(it in 0 until count); todo += it } }
            }
            assertEquals(count, seen.size, "count=$count")
        }
    }
}

class TileLookTest {
    @Test
    fun systemAppsGetOurTiles() {
        assertEquals(Glyph.SETTINGS, TileLooks.forApp("com.android.tv.settings", "Settings")?.glyph)
        assertEquals(Glyph.MUSIC, TileLooks.forApp("com.zidoo.music", "HiRes Music")?.glyph)
        assertEquals(Glyph.FILES, TileLooks.forApp("com.zidoo.fileexplorer", "File Manager")?.glyph)
        assertEquals(Glyph.VIDEO, TileLooks.forApp("com.zidoo.poster", "Home Theater 4.0")?.glyph)
        assertEquals(Glyph.PHOTOS, TileLooks.forApp("com.android.gallery3d", "Gallery")?.glyph)
        assertEquals(Glyph.HOME, TileLooks.forApp("com.zidoo.launcher", "ZIDOO")?.glyph)
    }

    @Test
    fun otherAppsKeepTheirOwnArt() {
        assertNull(TileLooks.forApp("com.google.android.youtube.tv", "YouTube"))
        assertNull(TileLooks.forApp("com.qobuz.music", "Qobuz"))
        assertNull(TileLooks.forApp("com.android.vending", "Play Store"))
        assertNull(TileLooks.forApp("com.zidoo.xyz", "Xyz"))
    }

    @Test
    fun groundFollowsTheIconsColour() {
        val (top, bottom) = TileLooks.ground(intArrayOf(0xFFFFFFFF.toInt(), 0xFFE01020.toInt(), 0xFFE01020.toInt(), 0x00000000))
        val r = (top shr 16) and 255
        assertTrue(r > 120 && r > (top and 255) * 2, "red ground")
        assertTrue(((bottom shr 16) and 255) < r, "darker at the bottom")
        assertEquals(0xFF3A3D46.toInt(), TileLooks.ground(intArrayOf(0)).first)
    }
}
