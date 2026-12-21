package com.evsiu.home

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import com.evsiu.home.core.home.DevShortcut
import com.evsiu.home.core.home.DevShortcuts
import com.evsiu.home.core.home.HomeLink
import java.util.concurrent.ExecutorService

/**
 * The Control Center: a tall clear-glass panel on the right (Menu on the remote opens it, Back closes it), like tvOS's. The time
 * lives here, not on the home screen. Pages:
 *  - Device info: what the box, TV and soundbar really support (measured by evsiu Media, the same report its server logs).
 *  - Developer: the settings screens this firmware hides from its menus but still has (only ones that open here are listed).
 *    No app can switch network debugging on by itself; Android keeps that for the system.
 *  - Who's watching (switch profile now, ask on wake on/off), Sleep, Sleep timer, Wi-Fi and network.
 *  - Screen saver (idle time, start now, the box's own screen saver settings), Settings, Choose home app.
 */
class ControlPanel(private val a: Activity, backdrop: Backdrop, private val u: Float, private val media: MediaLink, private val io: ExecutorService, private val close: () -> Unit, private val saverNow: () -> Unit = {}, private val whoNow: () -> Unit = {}, private val appsChanged: () -> Unit = {}) {
    val view = FrameLayout(a)
    private val glass = GlassView(a, backdrop, 40f * u, strong = true)
    private val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private val main = Handler(Looper.getMainLooper())
    private val spring = PathInterpolator(0.25f, 1.05f, 0.4f, 1f)
    private var page = "home"

    init {
        view.addView(glass, FrameLayout.LayoutParams(-1, -1))
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false; isFillViewport = true }
        scroll.addView(list, FrameLayout.LayoutParams(-1, -2))
        view.addView(scroll, FrameLayout.LayoutParams(-1, -1).apply {
            val m = (40f * u).toInt(); leftMargin = m; rightMargin = m; topMargin = m; bottomMargin = m
        })
        home()
    }

    fun show() {
        view.translationX = WIDTH * u * 1.1f
        view.animate().translationX(0f).setDuration(380).setInterpolator(spring).start()
    }

    fun hide(done: () -> Unit) {
        updateListener?.let { HomeUpdate.unlisten(it) }
        updateListener = null
        view.animate().translationX(WIDTH * u * 1.1f).setDuration(300).withEndAction(done).start()
    }

    /** true when the panel used the key */
    fun back() { if (page == "home") close() else home() }

    fun key(e: KeyEvent): Boolean = when (e.keyCode) {
        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS -> { close(); true }
        else -> false
    }

    private fun tv(sizePt: Float, color: Int) = TextView(a).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePt * u)
        setTextColor(color)
        typeface = Fonts.medium(context)
        includeFontPadding = false
    }

    private fun heading(t: String) {
        list.addView(tv(38f, 0xFFFFFFFF.toInt()).apply { text = t }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = (24f * u).toInt() })
    }

    private fun note(t: String) {
        list.addView(tv(23f, 0xB3FFFFFF.toInt()).apply { text = t }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (18f * u).toInt() })
    }

    /** one glass row; focused = opaque white with black text (tvOS) */
    private fun row(t: String, sub: String? = null, onClick: () -> Unit): TextView {
        val idle = GradientDrawable().apply { cornerRadius = 22f * u; setColor(0x1FFFFFFF) }
        val lit = GradientDrawable().apply { cornerRadius = 22f * u; setColor(0xFFFFFFFF.toInt()) }
        val r = tv(28f, 0xFFFFFFFF.toInt()).apply {
            text = if (sub == null) t else "$t\n$sub"
            gravity = Gravity.CENTER_VERTICAL
            setLineSpacing(6f * u, 1f)
            val p = (26f * u).toInt()
            setPadding(p, (20f * u).toInt(), p, (20f * u).toInt())
            isFocusable = true
            background = idle
            setOnClickListener { onClick() }
            onFocusChangeListener = View.OnFocusChangeListener { v, has ->
                (v as TextView).background = if (has) lit else idle
                v.setTextColor(if (has) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
                v.animate().scaleX(if (has) 1.03f else 1f).scaleY(if (has) 1.03f else 1f).setDuration(200).setInterpolator(spring).start()
            }
        }
        list.addView(r, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (14f * u).toInt() })
        return r
    }

    private fun home() {
        page = "home"
        list.removeAllViews()
        list.addView(TextClock(a).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 76f * u)
            setTextColor(0xFFFFFFFF.toInt())
            typeface = Fonts.medium(context)
            includeFontPadding = false
        }, LinearLayout.LayoutParams(-2, -2))
        list.addView(TextClock(a).apply {
            format12Hour = "EEEE, MMMM d"; format24Hour = "EEEE, d MMMM"
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 26f * u)
            setTextColor(0xB3FFFFFF.toInt())
        }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = (40f * u).toInt() })
        // tvOS keeps the person switcher at the top of Control Center
        val first = row("Who's watching", "Switch to another evsiu Media profile") { close(); whoNow() }
        nowPlayingRows()
        whoRow()
        sleepRows()
        row("Wi-Fi and network") { start(Intent(Settings.ACTION_WIFI_SETTINGS)) ?: start(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
        row("Device info", "Picture, sound and network, measured") { deviceInfo() }
        clicksRow()
        val hiddenCount = HomePrefs(a).hidden.size
        if (hiddenCount > 0) row("Hidden apps", if (hiddenCount == 1) "1 app" else "$hiddenCount apps") { hiddenApps() }
        row("Developer", "Hidden settings this box still has") { developer() }
        dvRow()
        updateRow()
        saverRow()
        row("Start screen saver now") { close(); saverNow() }
        row("Box screen saver settings", "Pick evsiu there to use it in every app") { start(Intent(Settings.ACTION_DREAM_SETTINGS)) ?: dream() }
        row("Settings") { start(Intent(Settings.ACTION_SETTINGS)) }
        row("Choose home app", "Switch back to the Zidoo home screen") { start(Intent(Settings.ACTION_HOME_SETTINGS)) }
        first.requestFocus()
    }

    private var updateListener: ((HomeUpdate.State) -> Unit)? = null

    /** evsiu Home's own update (HomeUpdate.kt): the row shows where it is; OK checks, or installs what was found */
    private fun updateRow() {
        lateinit var r: TextView
        r = row("Software update", HomeUpdate.label(HomeUpdate.state)) {
            when (HomeUpdate.state) {
                is HomeUpdate.State.Available, is HomeUpdate.State.NeedsPermission, is HomeUpdate.State.Installing -> HomeUpdate.install(a)
                is HomeUpdate.State.Failed -> if ((HomeUpdate.state as HomeUpdate.State.Failed).info != null) HomeUpdate.install(a) else checkNow()
                is HomeUpdate.State.Checking, is HomeUpdate.State.Downloading -> Unit
                else -> checkNow()
            }
        }
        updateListener?.let { HomeUpdate.unlisten(it) }
        val l: (HomeUpdate.State) -> Unit = { st -> if (page == "home") r.text = "Software update\n" + HomeUpdate.label(st) }
        updateListener = l
        HomeUpdate.listen(l)
    }

    private fun checkNow() {
        io.execute {
            val server = media.config()?.server
            main.post { if (server != null) HomeUpdate.check(a, server, force = true) else r0("Open evsiu Media once first") }
        }
    }

    private fun r0(msg: String) { android.widget.Toast.makeText(a, msg, android.widget.Toast.LENGTH_LONG).show() }

    /** the Dolby Vision A/B switch for the picture test: base layer (HDR10 / HDR10+) or the box's Dolby decoder with VS10 */
    private fun dvRow() {
        fun sub(dv: String?) = when (dv) {
            null -> "Open evsiu Media once first"
            HomeLink.DV_VS10 -> "Box's Dolby decoder (VS10 to HDR10)"
            else -> "HDR10+ base layer (default)"
        }
        // evsiu Media answers over Binder; when it is not running it starts first, so never on the main thread
        var now: String? = null
        var busy = true
        lateinit var r: TextView
        r = row("Dolby Vision", "Reading…") {
            if (busy) return@row
            busy = true
            val want = if (now == HomeLink.DV_VS10) HomeLink.DV_BASE else HomeLink.DV_VS10
            io.execute {
                val got = media.setDv(want)
                main.post { now = got; busy = false; r.text = "Dolby Vision\n" + sub(got) }
            }
        }
        io.execute {
            val got = media.config()?.dv
            main.post { now = got; busy = false; r.text = "Dolby Vision\n" + sub(got) }
        }
    }

    private fun deviceInfo() {
        page = "info"
        list.removeAllViews()
        heading("Device info")
        note("Measuring…")
        io.execute {
            val lines = media.deviceInfo()
            main.post {
                if (page != "info") return@post
                list.removeAllViews()
                heading("Device info")
                if (lines.isEmpty()) note("Open evsiu Media once, then try again.")
                var first: View? = null
                for ((k, v) in lines) {
                    val r = row(k, v) { }
                    if (first == null) first = r
                }
                first?.requestFocus()
            }
        }
    }

    private fun developer() {
        page = "dev"
        list.removeAllViews()
        heading("Developer")
        val pm = a.packageManager
        val ok = DevShortcuts.usable { s -> intentFor(s).resolveActivity(pm) != null }
        note("Network debugging (adb) can only be switched on by the box's own firmware. These are the hidden screens this firmware still opens.")
        var first: View? = null
        for (s in ok) {
            val r = row(s.label) { start(intentFor(s)) }
            if (first == null) first = r
        }
        if (ok.isEmpty()) note("This firmware has none of them.")
        first?.requestFocus()
    }

    private fun intentFor(s: DevShortcut): Intent =
        s.cls?.let { c -> Intent(Intent.ACTION_MAIN).setComponent(ComponentName(s.pkg, c)) } ?: Intent(s.action)

    /** starts [i]; null when nothing on the box opens it */
    private fun start(i: Intent): Unit? = try {
        a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Unit
    } catch (_: Exception) { null }

    /** how long without a key before the screensaver starts; OK steps through tvOS's choices */
    private fun saverRow() {
        val prefs = HomePrefs(a)
        lateinit var r: TextView
        r = row("Screen saver", com.evsiu.home.core.home.Aerials.label(prefs.saverMin)) {
            val c = com.evsiu.home.core.home.Aerials.CHOICES
            val next = c[(c.indexOf(prefs.saverMin) + 1).mod(c.size)]
            prefs.saverMin = next
            r.text = "Screen saver\n" + com.evsiu.home.core.home.Aerials.label(next)
        }
    }

    private fun clicksRow() {
        val prefs = HomePrefs(a)
        fun label(on: Boolean) = if (on) "On" else "Off"
        lateinit var r: TextView
        r = row("Click sounds", label(prefs.clicks)) {
            prefs.clicks = !prefs.clicks
            r.text = "Click sounds\n" + label(prefs.clicks)
        }
    }

    /** apps hidden from Home; OK brings one back */
    private fun hiddenApps() {
        page = "hidden"
        list.removeAllViews()
        heading("Hidden apps")
        note("OK puts an app back on Home.")
        val prefs = HomePrefs(a)
        val pm = a.packageManager
        var first: View? = null
        for (p in prefs.hidden.sorted()) {
            val label = try { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() } catch (_: Exception) { p }
            lateinit var r: TextView
            r = row(label, "Hidden") {
                prefs.hidden = prefs.hidden - p
                r.text = "$label\nBack on Home"
                appsChanged()
            }
            if (first == null) first = r
        }
        if (first == null) note("Nothing is hidden.")
        first?.requestFocus()
    }

    /** what is playing in any app, with play / pause and next (NowPlayingAccess.kt); a one-time Notification access row otherwise */
    private fun nowPlayingRows() {
        if (!NowPlayingAccess.allowed(a)) {
            row("Now Playing", "Turn on Notification access for evsiu Home once") {
                start(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) ?: developer()
            }
            return
        }
        val n = NowPlayingAccess.current(a) ?: return
        lateinit var r: TextView
        fun label(playing: Boolean) = "${n.title}\n${n.sub.ifEmpty { "Now Playing" }}  ·  ${if (playing) "Pause" else "Play"}"
        var playing = n.playing
        r = row(n.title, null) {
            val t = n.controller.transportControls
            if (playing) t.pause() else t.play()
            playing = !playing
            r.text = label(playing)
        }
        r.text = label(playing)
        row("Next") { n.controller.transportControls.skipToNext() }
    }

    /** Sleep now (the box and, over HDMI-CEC, the TV) and the sleep timer, through the Zidoo's own service (Box.kt) */
    private fun sleepRows() {
        lateinit var now: TextView
        now = row("Sleep", "The box and TV") {
            io.execute {
                val ok = Box.sleepNow()
                if (!ok) a.runOnUiThread { now.text = "Sleep\nThe box didn't take it. Use the remote's power key" }
            }
        }
        val prefs = HomePrefs(a)
        // a timer already running: the first press turns it off; then 15, 30, 60, 90, 120 min
        var min = if (prefs.sleepAt > System.currentTimeMillis()) com.evsiu.home.core.home.BoxPower.TIMER.last() else 0
        lateinit var t: TextView
        t = row("Sleep timer", com.evsiu.home.core.home.BoxPower.label(prefs.sleepAt, System.currentTimeMillis())) {
            min = com.evsiu.home.core.home.BoxPower.next(min)
            SleepTimer.set(a, min)
            t.text = "Sleep timer\n" + com.evsiu.home.core.home.BoxPower.label(prefs.sleepAt, System.currentTimeMillis())
        }
    }

    /** Who's watching each time the box wakes (core/home/WhoIsWatching.kt), on by default like tvOS */
    private fun whoRow() {
        val prefs = HomePrefs(a)
        fun label(on: Boolean) = if (on) "Ask when the box wakes: On" else "Ask when the box wakes: Off"
        lateinit var r: TextView
        r = row("Who's watching on wake", label(prefs.whoOnWake)) {
            prefs.whoOnWake = !prefs.whoOnWake
            r.text = "Who's watching on wake\n" + label(prefs.whoOnWake)
        }
    }

    /** the system screen saver right now, where the box has one */
    private fun dream() {
        start(Intent(Intent.ACTION_MAIN).setComponent(ComponentName("com.android.systemui", "com.android.systemui.Somnambulator")))
    }

    companion object {
        const val WIDTH = 620f
    }
}
