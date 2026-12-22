package com.evsiu.home.core

import com.evsiu.home.core.home.HomeKeeper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeKeeperTest {
    @Test
    fun aCrashEndsQuietlyUntilItKeepsCrashing() {
        val now = 1_000_000L
        assertTrue(HomeKeeper.quiet(now, emptyList()))
        assertTrue(HomeKeeper.quiet(now, listOf(now - 5_000, now - 9_000)))
        assertFalse(HomeKeeper.quiet(now, listOf(now - 5_000, now - 9_000, now - 12_000)))
        assertTrue(HomeKeeper.quiet(now, listOf(now - 61_000, now - 70_000, now - 80_000)), "old crashes don't count")
        assertTrue(HomeKeeper.quiet(now, listOf(now + 5_000, now + 6_000, now + 7_000)), "the clock was set back: nor do these")
    }

    @Test
    fun theListSurvivesTheRestart() {
        assertEquals(listOf(5L, 9L), HomeKeeper.parse(HomeKeeper.format(listOf(5L, 9L))))
        assertEquals(emptyList(), HomeKeeper.parse(null))
        assertEquals(emptyList(), HomeKeeper.parse(""))
    }

    @Test
    fun asksOncePerLoss() {
        assertFalse(HomeKeeper.ask(isDefault = true, wasDefault = true, asked = false))
        assertTrue(HomeKeeper.ask(isDefault = false, wasDefault = true, asked = false))
        assertFalse(HomeKeeper.ask(isDefault = false, wasDefault = true, asked = true))
        assertFalse(HomeKeeper.ask(isDefault = false, wasDefault = false, asked = false), "never picked: the person's choice")
    }
}
