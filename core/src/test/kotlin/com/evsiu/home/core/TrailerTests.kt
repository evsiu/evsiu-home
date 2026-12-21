package com.evsiu.home.core

import com.evsiu.home.core.home.Trailer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrailerTest {
    private fun near(a: Float, b: Float) = assertTrue(kotlin.math.abs(a - b) < 1f, "$a vs $b")
    private val server = "http://192.168.1.10:8473"

    @Test
    fun readyClipBecomesAnAbsoluteUrlOnOurServer() {
        val s = Trailer.parse("""{"ready":true,"kind":"youtube","state":"ready","url":"/api/preview/movie/tmdb-movie-1?t=abc","startSec":7.5,"endSec":52,"bars":{"top":0.12,"bottom":0.12,"left":0,"right":0}}""", server)
        val r = s as? Trailer.Status.Ready ?: error("not ready: $s")
        assertEquals("$server/api/preview/movie/tmdb-movie-1?t=abc", r.url)
        assertEquals(7.5, r.startSec)
        assertEquals(52.0, r.endSec)
        assertEquals(0.12f, r.bars[0])
    }

    @Test
    fun otherHostsPendingAndNone() {
        assertEquals(Trailer.Status.None, Trailer.parse("""{"ready":true,"kind":"youtube","url":"https://evil.example/x.mp4"}""", server))
        assertEquals(Trailer.Status.Pending, Trailer.parse("""{"ready":false,"kind":"youtube","state":"pending"}""", server))
        assertEquals(Trailer.Status.None, Trailer.parse("""{"ready":false,"kind":"none"}""", server))
        assertEquals(Trailer.Status.None, Trailer.parse("""{"ready":false,"kind":"local"}""", server))
        assertEquals(Trailer.Status.None, Trailer.parse("not json", server))
    }

    @Test
    fun statusAsksForTheScreensPictureNatively() {
        assertEquals("/api/preview/movie/tmdb-movie-1/status?prebuffer=1&h=2160&v=2160&n=1", Trailer.statusPath("movie", "tmdb-movie-1", 2160, 2160))
        assertEquals("/api/preview/show/a%20b/status?prebuffer=1&h=720&v=0&n=1", Trailer.statusPath("show", "a b", 480, 0))
    }

    @Test
    fun coverCropsTheBarsAndFillsTheScreen() {
        // a 1920x1080 frame with 12% bars top and bottom on a 1920x1080 screen: the picture (1920x816) is scaled to 1080 tall
        val c = Trailer.cover(1920f, 1080f, 1920f, 1080f, floatArrayOf(0.12f, 0.12f, 0f, 0f))
        val scale = 1080f / (1080f * 0.76f)
        near(1920f * scale, c[0])
        near(1080f * scale, c[1])
        // centred: the picture's middle is the screen's middle
        near(1920f / 2f, c[2] + c[0] / 2f)
        near(1080f / 2f, c[3] + c[1] / 2f)
    }
}

class AerialsTest {
    private val server = "http://nas:8473"
    private val json = """{"hero":[{"id":"m1","kind":"movie","title":"Dune","backdrop":{"kind":"url","url":"/api/img?src=tmdb:w1280:%2Fa.jpg"}}],
      "rows":[{"id":"top","items":[{"title":{"id":"m1","kind":"movie","title":"Dune","backdrop":{"kind":"url","url":"/api/img?src=x"}}},
        {"title":{"id":"s2","kind":"show","title":"Severance","backdrop":{"kind":"url","url":"/api/img?src=y"}}},
        {"title":{"id":"live1","kind":"live","title":"CNN","backdrop":{"kind":"url","url":"/api/img?src=z"}}},
        {"title":{"id":"m3","kind":"movie","title":"Odd","backdrop":{"kind":"url","url":"https://elsewhere/x.jpg"}}},
        {"title":{"id":"m4","kind":"movie","title":"Drawn","backdrop":{"kind":"proc","seed":"x"}}}]}]}"""

    @Test
    fun onlyFilmsAndShowsWithOurOwnPicturesOnce() {
        val a = com.evsiu.home.core.home.Aerials.parse(json, server, 1L)
        assertEquals(setOf("m1", "s2"), a.map { it.id }.toSet())
        assertTrue(a.all { it.backdrop.startsWith("$server/api/img") })
    }

    @Test
    fun sameOrderAllDayDifferentNextDay() {
        val big = """{"hero":[""" + (1..30).joinToString(",") { """{"id":"m$it","kind":"movie","title":"T$it","backdrop":{"kind":"url","url":"/api/img?src=$it"}}""" } + "]}"
        val a = com.evsiu.home.core.home.Aerials.parse(big, server, 20261221L).map { it.id }
        assertEquals(a, com.evsiu.home.core.home.Aerials.parse(big, server, 20261221L).map { it.id })
        assertTrue(a != com.evsiu.home.core.home.Aerials.parse(big, server, 20261222L).map { it.id })
    }
}

class WhoIsWatchingTest {
    private val server = "http://192.168.1.10:8473"

    @Test
    fun profilesWithTheirPicturesOnOurServerOnly() {
        val json = """[{"id":"a1b2","name":"Edison","tile":{"kind":"url","url":"/api/img?src=jfu%3Aa1b2%3At1"}},
            {"id":"c3d4","name":" Kids ","image":{"kind":"url","url":"https://evil.example/x.png"}},
            {"id":"bad id","name":"X"},{"id":"e5","name":""},{"id":"a1b2","name":"Again"}]"""
        val w = com.evsiu.home.core.home.WhoIsWatching.parse(json, server)
        assertEquals(listOf("a1b2", "c3d4"), w.map { it.id })
        assertEquals("$server/api/img?src=jfu%3Aa1b2%3At1", w[0].picture)
        assertEquals("Kids", w[1].name)
        assertEquals(null, w[1].picture)
        assertEquals(emptyList(), com.evsiu.home.core.home.WhoIsWatching.parse("{}", server))
    }

    @Test
    fun askOnlyWithTwoOrMoreAndWhenOn() {
        val w = com.evsiu.home.core.home.WhoIsWatching
        assertTrue(w.shouldAsk(2, true))
        assertTrue(!w.shouldAsk(1, true))
        assertTrue(!w.shouldAsk(3, false))
        assertEquals("E", w.initial(" edison"))
        assertEquals(w.color("Edison"), w.color("Edison"))
    }

    @Test
    fun pickWrapsTheNextLink() {
        val w = com.evsiu.home.core.home.WhoIsWatching
        assertEquals("evsiu://profiles?pick=a1b2&next=%2Fplay%2Ftmdb-movie-1", w.wrap("evsiu://play/tmdb-movie-1", "a1b2"))
        assertEquals("evsiu://profiles?pick=a1b2&next=%2Ftitle%2Fshow%2Fx9", w.wrap("evsiu://title/show/x9", "a1b2"))
        assertEquals("evsiu://profiles?pick=a1b2&next=%2F", w.wrap(null, "a1b2"))
        assertEquals("evsiu://profiles?pick=a1b2&next=%2F", w.wrap("evsiu://search?q=x", "a1b2"))
        assertEquals("evsiu://play/x", w.wrap("evsiu://play/x", null))
        assertEquals("evsiu://play/x", w.wrap("evsiu://play/x", "no good"))
    }
}

class BoxPowerTest {
    private val p = com.evsiu.home.core.home.BoxPower

    @Test
    fun onlyStandbyGoesToTheLocalZidooService() {
        assertEquals("http://127.0.0.1:9529/ZidooControlCenter/RemoteControl/sendkey?key=PowerOn.Standby", p.keyUrl(p.STANDBY))
        assertEquals(null, p.keyUrl("PowerOn.Poweroff"))
        assertEquals(null, p.keyUrl("PowerOn.Reboot"))
        assertTrue(p.accepted("""{"status":200,"msg":"ok"}"""))
        assertTrue(!p.accepted("""{"status":801}"""))
        assertTrue(!p.accepted(null))
    }

    @Test
    fun timerStepsAndLabels() {
        assertEquals(15, p.next(0))
        assertEquals(0, p.next(120))
        assertEquals(15, p.next(7)) // an unknown value starts over
        assertEquals("Off", p.label(0, 1000))
        assertEquals("In 15 min", p.label(15 * 60_000L, 0))
        assertEquals("In 1 h", p.label(60 * 60_000L, 0))
        assertEquals("In 1 h 30 min", p.label(90 * 60_000L - 5_000, 0))
    }
}

class DockHideTest {
    private val d = com.evsiu.home.core.home.Dock
    private fun e(p: String, l: String) = com.evsiu.home.core.home.AppEntry(p, l)

    @Test
    fun hiddenAppsLeaveButEvsiuAndSettingsStay() {
        val apps = listOf(e("com.evsiu.cinema.tv", "evsiu Media"), e("com.android.tv.settings", "Settings"), e("com.netflix.ninja", "Netflix"), e("org.x", "X"))
        val got = d.arrange(apps, listOf("com.evsiu.cinema.tv", "com.android.tv.settings", "com.netflix.ninja", "org.x"), setOf("com.netflix.ninja", "com.evsiu.cinema.tv", "com.android.tv.settings"))
        assertEquals(listOf("com.evsiu.cinema.tv", "com.android.tv.settings", "org.x"), got.map { it.pkg })
        assertTrue(!d.canHide("com.evsiu.home"))
        assertTrue(d.canHide("com.netflix.ninja"))
    }

    @Test
    fun recentsMostRecentFirstOnceEach() {
        assertEquals(listOf("b", "a", "c"), d.recent(listOf("a", "b", "c"), "b"))
        assertEquals(listOf("z", "a"), d.recent(listOf("a"), "z"))
        assertEquals(8, d.recent((1..20).map { "p$it" }, "q").size)
    }
}

class FoldersTest {
    private val f = com.evsiu.home.core.home.Folders
    private fun e(p: String) = com.evsiu.home.core.home.AppEntry(p, p.uppercase())

    @Test
    fun createAddRemoveRoundTrip() {
        val (a, first) = f.create(emptyList(), "n")
        assertEquals("Folder", first.name)
        val (b, second) = f.create(a, "y")
        assertEquals("Folder 2", second.name)
        val c = f.add(b, first.id, "y") // y moves from Folder 2 into Folder, Folder 2 is left empty and goes
        assertEquals(listOf("n", "y"), c.single().apps)
        assertEquals(c, f.parse(f.encode(c)))
        assertEquals(emptyList(), f.remove(f.remove(c, "n"), "y"))
        assertEquals(emptyList(), f.parse("junk"))
    }

    @Test
    fun gridShowsFoldersInPlaceOfTheirApps() {
        val folders = listOf(com.evsiu.home.core.home.Folder("1", "Music", listOf("q", "gone")), com.evsiu.home.core.home.Folder("2", "Old", listOf("gone")))
        val g = f.grid(listOf(e("a"), e("q"), e("b")), folders)
        assertEquals(listOf("a", "b", "folder:1"), g.map { it.pkg })
        assertEquals("Music", g.last().label)
        assertEquals(listOf("q"), f.contents(folders[0], listOf(e("a"), e("q"))).map { it.pkg })
        assertTrue(f.isFolder("folder:1"))
    }
}

class NowPlayingTest {
    private val n = com.evsiu.home.core.home.NowPlaying

    @Test
    fun linesAndPick() {
        assertEquals("So What" to "Miles Davis · Qobuz", n.lines(" So What ", "Miles Davis", "Qobuz"))
        assertEquals("Dune" to "evsiu Media", n.lines("Dune", null, "evsiu Media"))
        assertEquals("X" to "YouTube", n.lines("X", "YouTube", "YouTube"))
        assertEquals(null, n.lines("  ", "a", "b"))
        assertEquals("b", n.pick(listOf("a", "b"), { it == "b" }))
        assertEquals("a", n.pick(listOf("a", "b"), { false }))
        assertEquals(null, n.pick(emptyList<String>(), { true }))
    }
}
