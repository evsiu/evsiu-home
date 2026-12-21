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
        assertTrue(s is Trailer.Status.Ready)
        s as Trailer.Status.Ready
        assertEquals("$server/api/preview/movie/tmdb-movie-1?t=abc", s.url)
        assertEquals(7.5, s.startSec)
        assertEquals(52.0, s.endSec)
        assertEquals(0.12f, s.bars[0])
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
