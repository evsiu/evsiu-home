package com.evsiu.home.core.home

/**
 * Now Playing in Control Center (21 Dec 2026, Apple TV parity): what is playing in any app (Qobuz, evsiu Media, YouTube …), read
 * from Android's media sessions, with play / pause and next. Android lets a home screen read other apps' sessions only after the
 * person turns on Notification access for it once (Control Center opens that screen). These are the wording rules.
 */
object NowPlaying {
    /** the row's two lines: the title, then "artist · app" (whatever of those is known) */
    fun lines(title: String?, artist: String?, app: String?): Pair<String, String>? {
        val t = title?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val sub = listOfNotNull(artist?.trim()?.takeIf { it.isNotEmpty() }, app?.trim()?.takeIf { it.isNotEmpty() && !it.equals(artist?.trim(), true) })
        return t.take(80) to sub.joinToString(" · ").take(80)
    }

    /** the one to show when several apps have a session: playing beats paused, then the most recently active */
    fun <T> pick(sessions: List<T>, playing: (T) -> Boolean): T? = sessions.firstOrNull(playing) ?: sessions.firstOrNull()
}
