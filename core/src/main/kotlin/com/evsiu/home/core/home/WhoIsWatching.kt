package com.evsiu.home.core.home

import com.evsiu.home.core.Json
import java.net.URLEncoder

/** one evsiu Media profile on the Who's watching screen */
data class Who(val id: String, val name: String, val picture: String?)

/**
 * Who's watching when the box wakes (21 Dec 2026, Apple TV parity): tvOS asks who is watching each time the TV wakes, when the
 * box has more than one user. Ours lists evsiu Media's profiles (GET /api/profiles, each with its picture as the app draws it,
 * `tile`), and the pick is handed to evsiu Media with its next link wrapped as evsiu://profiles?pick=<id>&next=<path> (evsiu
 * Media's core/VoiceLink.kt): that profile is signed in at once and the app goes straight on. These are the rules; WhoView.kt draws it.
 */
object WhoIsWatching {
    const val PATH = "/api/profiles"
    /** at most this many on the screen (tvOS shows a row; evsiu Media allows a handful of profiles) */
    const val MAX = 8
    private val ID = Regex("[A-Za-z0-9_-]{1,64}")

    fun parse(json: String, server: String): List<Who> {
        val list = try { Json.parse(json) } catch (_: Exception) { return emptyList() } as? List<*> ?: return emptyList()
        val out = ArrayList<Who>()
        for (x in list) {
            val m = x as? Map<*, *> ?: continue
            val id = (m["id"] as? String)?.takeIf { ID.matches(it) } ?: continue
            val name = (m["name"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            if (out.any { it.id == id }) continue
            out.add(Who(id, name.take(40), Shelf.art(m["tile"] ?: m["image"], server)))
            if (out.size >= MAX) break
        }
        return out
    }

    /** only worth asking with two or more profiles, and only when the person has it on (Control Center) */
    fun shouldAsk(profiles: Int, enabled: Boolean) = enabled && profiles >= 2

    /** the first letter of the name, for a profile whose picture is missing or still loading */
    fun initial(name: String): String = name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"

    /** a steady colour per name for that fallback disc (no picture yet) */
    fun color(name: String): Int {
        val palette = intArrayOf(0xFF3E6DB5.toInt(), 0xFF7A4FB0.toInt(), 0xFFB5476B.toInt(), 0xFF2F8F83.toInt(), 0xFFC07A2C.toInt(), 0xFF5B8C3A.toInt())
        var h = 0
        for (c in name) h = h * 31 + c.code
        return palette[Math.floorMod(h, palette.size)]
    }

    /**
     * An evsiu Media link with a profile pick wrapped around it: evsiu://play/<id> and evsiu://title/<kind>/<id> keep going to
     * that place, anything else (opening the app from its tile) goes to Home. No pick = the link unchanged.
     */
    fun wrap(uri: String?, pick: String?): String? {
        if (pick == null || !ID.matches(pick)) return uri
        val next = uri?.takeIf { it.startsWith("evsiu://", ignoreCase = true) }?.substring(8)?.substringBefore('?')?.trim('/')?.let { p ->
            val s = p.split('/')
            when {
                s.size == 2 && s[0] == "play" && ID.matches(s[1]) -> "/play/${s[1]}"
                s.size == 3 && s[0] == "title" && (s[1] == "movie" || s[1] == "show") && ID.matches(s[2]) -> "/title/${s[1]}/${s[2]}"
                else -> null
            }
        } ?: "/"
        return "evsiu://profiles?pick=" + enc(pick) + "&next=" + enc(next)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
