package com.evsiu.home

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import com.evsiu.home.core.home.AppEntry

/**
 * The emulator check in CI (scripts/emulator-check.sh): a DEBUG build can be started with a made-up app list and a test server, so
 * every page is photographed the way it looks on the real box. A release build ignores all of it.
 */
object Demo {
    private fun debug(c: Context) = c.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    fun take(c: Context, i: Intent?) {
        if (!debug(c) || i == null) return
        val e = c.getSharedPreferences("demo", Context.MODE_PRIVATE).edit()
        i.getStringExtra("demoApps")?.let { e.putString("apps", it) }
        i.getStringExtra("demoServer")?.let { e.putString("server", it) }
        e.commit()
    }

    /** "package=Name;package=Name" */
    fun apps(c: Context): List<AppEntry>? = if (!debug(c)) null else
        c.getSharedPreferences("demo", Context.MODE_PRIVATE).getString("apps", null)?.split(';')?.mapNotNull { p -> p.split('=').takeIf { it.size == 2 }?.let { AppEntry(it[0], it[1]) } }

    fun server(c: Context): String? = if (!debug(c)) null else c.getSharedPreferences("demo", Context.MODE_PRIVATE).getString("server", null)

    /** what the remote is on, for the check to read from the log */
    fun watchFocus(c: Context, root: android.view.View) {
        if (debug(c)) root.viewTreeObserver.addOnGlobalFocusChangeListener { _, new -> android.util.Log.i("evsiuFocus", "[" + (new?.contentDescription ?: "none") + "]") }
    }
}
