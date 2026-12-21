package com.evsiu.home.core.home

/**
 * Sleep and the sleep timer in Control Center (21 Dec 2026, Apple TV parity: tvOS Control Center has Sleep, and a sleep timer).
 * No app may put Android to sleep itself, but the Zidoo's own control service on the box (port 9529, no ADB needed, research/
 * zidoo-control.md) takes remote keys, Standby among them, from the box itself (127.0.0.1 only; nothing leaves the box).
 */
object BoxPower {
    private const val BASE = "http://127.0.0.1:9529/ZidooControlCenter/RemoteControl/sendkey?key="
    const val STANDBY = "PowerOn.Standby"

    fun keyUrl(key: String): String? = if (key in KEYS) BASE + key else null

    /** only these are ever sent (never reboot / power off from a timer) */
    private val KEYS = setOf(STANDBY)

    /** the Zidoo service answers {"status":200,...} when it took the key */
    fun accepted(body: String?): Boolean = body != null && Regex("\"status\"\\s*:\\s*200\\b").containsMatchIn(body)

    /** sleep timer minutes, OK steps through them (0 = off) */
    val TIMER = listOf(0, 15, 30, 60, 90, 120)

    fun next(min: Int): Int = TIMER.indexOf(min).let { i -> if (i < 0) TIMER[1] else TIMER[(i + 1) % TIMER.size] }

    /** what the row says: "Off", or the time left ("In 1 h 15 min") */
    fun label(sleepAtMs: Long, nowMs: Long): String {
        if (sleepAtMs <= nowMs) return "Off"
        val min = ((sleepAtMs - nowMs + 59_999) / 60_000).toInt()
        val h = min / 60
        val m = min % 60
        return "In " + when {
            h == 0 -> "$m min"
            m == 0 -> "$h h"
            else -> "$h h $m min"
        }
    }
}
