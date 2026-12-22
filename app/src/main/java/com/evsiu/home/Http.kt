package com.evsiu.home

import com.evsiu.home.core.home.Who
import com.evsiu.home.core.home.WhoIsWatching
import java.net.HttpURLConnection
import java.net.URL

/** Short text answers over HTTP. Blocking: call it off the main thread. A failed connection throws. */
object Http {
    /** [body] is read only when the server answered 200 */
    class Answer(val code: Int, val body: String?)

    /** GET [url], as the profile signed in to evsiu Media when [session] is given */
    fun get(url: String, session: String? = null, connectMs: Int = 5000, readMs: Int = 10_000): Answer {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = connectMs
            c.readTimeout = readMs
            c.setRequestProperty("Accept", "application/json")
            session?.let { c.setRequestProperty("x-evsiu-session", it) }
            val code = c.responseCode
            return Answer(code, if (code == 200) c.inputStream.bufferedReader().use { it.readText() } else null)
        } finally {
            c.disconnect()
        }
    }

    /** evsiu Media's Home page (the Top Shelf and the screensaver are made from it) */
    fun home(server: String, session: String?): Answer = get("$server/api/home", session, 6000, 12_000)

    /** evsiu Media's profiles, or null when they can't be read */
    fun people(server: String, session: String?): List<Who>? = try {
        get(server + WhoIsWatching.PATH, session, 5000, 8000).body?.let { WhoIsWatching.parse(it, server) }
    } catch (_: Exception) { null }
}
