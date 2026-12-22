package com.evsiu.home

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.util.Log
import com.evsiu.home.core.Diag
import com.evsiu.home.core.home.HomeKeeper

/** evsiu Home stays the box's home screen (core/home/HomeKeeper.kt says why it could stop being it). */
object DefaultHome {
    private var last: String? = null

    /** the package Android opens for the Home key now; "android" = it would ask */
    fun now(c: Context): String? = try {
        c.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    } catch (_: Exception) { null }

    /** a crash of ours has been written down: end the process without Android's crash handling, which would forget the "Always" */
    fun guard(c: Context) {
        val app = c.applicationContext
        DiagSender.crashed = {
            val prefs = HomePrefs(app)
            val at = System.currentTimeMillis()
            val before = HomeKeeper.recent(at, prefs.crashes)
            val quiet = HomeKeeper.quiet(at, before)
            prefs.crashes = before + at
            if (quiet) {
                Log.w("evsiuHome", "crashed; starting again quietly")
                Process.killProcess(Process.myPid())
            }
            quiet
        }
    }

    /**
     * On every return to Home: reports a change of the default (the box's log then says when and to which), and says whether to ask for
     * it back. Not the default while on screen = opened from the other home, so one press of OK on Android's own question is the repair.
     */
    fun check(c: Context): Boolean {
        val pkg = now(c) ?: return false
        val mine = pkg == c.packageName
        if (pkg != last) {
            if (last != null || !mine) DiagSender.send(Diag.KIND_NOTE, mapOf("where" to "defaultHome", "now" to pkg, "was" to last))
            last = pkg
        }
        val prefs = HomePrefs(c)
        if (mine) { if (!prefs.wasDefault) prefs.wasDefault = true; if (prefs.askedDefault) prefs.askedDefault = false; return false }
        return HomeKeeper.ask(isDefault = false, wasDefault = prefs.wasDefault, asked = prefs.askedDefault)
    }

    /** Android's own question, answered with one press; the list of home apps where the box has no such question */
    fun ask(a: android.app.Activity) {
        HomePrefs(a).askedDefault = true
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = a.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                try { @Suppress("DEPRECATION") a.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 7); return } catch (_: Exception) { }
            }
        }
        ControlPanel.start(a, Intent(Settings.ACTION_HOME_SETTINGS))
    }
}
