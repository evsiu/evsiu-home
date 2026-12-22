package com.evsiu.home.core.home

/**
 * Keeping evsiu Home the box's home screen. Android forgets which home the person picked with "Always" when that app crashes
 * (ActivityTaskManager clears the "preferred" home of a crashed home app that is not part of the firmware), and the box's own
 * launcher takes over. So a crash of ours is written down and the process simply ends: Android starts the home screen again and
 * the choice stays. A build that crashes over and over is handed to Android as before, so the box always has a home that works.
 */
object HomeKeeper {
    const val QUIET = 3
    const val WITHIN_MS = 60_000L

    /** the crashes before this one that still count */
    fun recent(now: Long, before: List<Long>): List<Long> = before.filter { now - it in 0 until WITHIN_MS }

    /** may this crash end quietly (true), or does Android get to deal with it (false)? */
    fun quiet(now: Long, before: List<Long>): Boolean = recent(now, before).size < QUIET

    fun parse(s: String?): List<Long> = s?.split(',')?.mapNotNull { it.toLongOrNull() } ?: emptyList()
    fun format(l: List<Long>): String = l.joinToString(",")

    /** should the person be asked to make evsiu Home the box's home again? Only after it was the default once, once per loss */
    fun ask(isDefault: Boolean, wasDefault: Boolean, asked: Boolean): Boolean = !isDefault && wasDefault && !asked
}
