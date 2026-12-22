package com.evsiu.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.evsiu.home.core.home.AppEntry
import com.evsiu.home.core.home.HomeLink

/**
 * evsiu Home's line to evsiu Media (core/home/HomeLink.kt, the media app's HomeLinkProvider): which media app is installed,
 * its server and session, Device info, and the Dolby Vision switch. Every call is a short Binder call; Device info runs the
 * media app's probe (codec list walk), so call it off the main thread.
 */
class MediaLink(private val context: Context) {
    /** the installed evsiu Media package (release first), or null; looked up each time, it can be removed and installed again while Home runs */
    val pkg: String? get() = HomeLink.MEDIA_PACKAGES.firstOrNull { p ->
        try { context.packageManager.getPackageInfo(p, 0); true } catch (_: Exception) { false }
    }

    private fun call(method: String, arg: String? = null): Bundle? {
        val p = pkg ?: return null
        return try {
            context.contentResolver.call(Uri.parse("content://" + HomeLink.authority(p)), method, arg, null)
        } catch (_: Exception) { null }
    }

    data class Config(val server: String?, val session: String?, val dv: String)

    fun config(): Config? = Demo.server(context)?.let { Config(it, "demo", HomeLink.DV_BASE) } ?: call(HomeLink.CONFIG)?.let {
        Config(it.getString(HomeLink.KEY_SERVER)?.trimEnd('/'), it.getString(HomeLink.KEY_SESSION), it.getString(HomeLink.KEY_DV) ?: HomeLink.DV_BASE)
    }

    fun setDv(mode: String): String? = call(HomeLink.SET_DV, mode)?.getString(HomeLink.KEY_DV)

    fun deviceInfo(): List<Pair<String, String>> = HomeLink.unpackLines(call(HomeLink.DEVICE_INFO)?.getStringArrayList(HomeLink.KEY_LINES))

    /** evsiu://play/<id> or evsiu://title/<kind>/<id> inside evsiu Media (core/VoiceLink.kt) */
    fun open(uri: String): Boolean {
        val p = pkg ?: return false
        return try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(p).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
        } catch (_: Exception) { false }
    }
}

/** the home screen's own settings: the person's app order (core/home/Dock.kt) */
class HomePrefs(context: Context) {
    private val sp = context.getSharedPreferences("evsiu-home", Context.MODE_PRIVATE)
    var order: List<String>
        get() = sp.getString("order", null)?.split(',')?.filter { it.isNotBlank() } ?: emptyList()
        set(v) = sp.edit().putString("order", v.joinToString(",")).apply()
    /** when evsiu Home crashed last (core/home/HomeKeeper.kt); written at once, the process is about to end */
    var crashes: List<Long>
        get() = com.evsiu.home.core.home.HomeKeeper.parse(sp.getString("crashes", null))
        @android.annotation.SuppressLint("ApplySharedPref") set(v) { sp.edit().putString("crashes", com.evsiu.home.core.home.HomeKeeper.format(v)).commit() }
    /** evsiu Home has been the box's home screen; and whether losing that has been asked about already */
    var wasDefault: Boolean
        get() = sp.getBoolean("wasDefault", false)
        set(v) = sp.edit().putBoolean("wasDefault", v).apply()
    var askedDefault: Boolean
        get() = sp.getBoolean("askedDefault", false)
        set(v) = sp.edit().putBoolean("askedDefault", v).apply()
    /** minutes without a key before evsiu Home shows the screensaver itself (core/home/Aerials.kt CHOICES; 0 = never) */
    var saverMin: Int
        get() = sp.getInt("saverMin", com.evsiu.home.core.home.Aerials.DEFAULT_MIN)
        set(v) = sp.edit().putInt("saverMin", v).apply()
    /** Who's watching when the box wakes (core/home/WhoIsWatching.kt); on unless turned off in Control Center */
    var whoOnWake: Boolean
        get() = sp.getBoolean("whoOnWake", true)
        set(v) = sp.edit().putBoolean("whoOnWake", v).apply()
    /** the profile picked last (focused first next time) */
    var lastWho: String?
        get() = sp.getString("lastWho", null)
        set(v) = sp.edit().putString("lastWho", v).apply()
    /** the focus tick (Clicks.kt), on by default like tvOS */
    var clicks: Boolean
        get() = sp.getBoolean("clicks", true)
        set(v) = sp.edit().putBoolean("clicks", v).apply()
    /** apps hidden from Home (hold OK > Hide from Home); Control Center lists them to bring back */
    var hidden: Set<String>
        get() = sp.getString("hidden", null)?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
        set(v) = sp.edit().putString("hidden", v.joinToString(",")).apply()
    /** folders on the grid (core/home/Folders.kt encoding) */
    var folders: String?
        get() = sp.getString("folders", null)
        set(v) = sp.edit().putString("folders", v).apply()
    /** apps opened from Home, most recent first (the app switcher) */
    var recents: List<String>
        get() = sp.getString("recents", null)?.split(',')?.filter { it.isNotBlank() } ?: emptyList()
        set(v) = sp.edit().putString("recents", v.joinToString(",")).apply()
    /** Large app tiles: five to a row instead of six (Settings > General > App size) */
    var largeTiles: Boolean
        get() = sp.getBoolean("largeTiles", false)
        set(v) = sp.edit().putBoolean("largeTiles", v).apply()
    /** the box's helper apps were offered their folder once (core/home/Folders.kt starter) */
    var tidied: Boolean
        get() = sp.getBoolean("tidied", false)
        set(v) = sp.edit().putBoolean("tidied", v).apply()
    /** the apps found last time, so the grid is there on the first frame; read again right after */
    var known: List<AppEntry>
        get() = sp.getString("known", null)?.split('\n')?.mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { AppEntry(it[0], it[1]) } } ?: emptyList()
        set(v) = sp.edit().putString("known", v.joinToString("\n") { it.pkg + "\t" + it.label.replace('\n', ' ').replace('\t', ' ') }).apply()
    /** when the sleep timer puts the box to sleep (wall clock ms), 0 = off (Box.kt SleepTimer) */
    var sleepAt: Long
        get() = sp.getLong("sleepAt", 0L)
        set(v) = sp.edit().putLong("sleepAt", v).apply()
    /** a pick evsiu Media has not been told about yet: handed over with the next link into it */
    var pendingWho: String?
        get() = sp.getString("pendingWho", null)
        set(v) = sp.edit().putString("pendingWho", v).apply()
}
