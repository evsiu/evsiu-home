package com.evsiu.home

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.evsiu.home.core.AppUpdate
import com.evsiu.home.core.home.Aerials
import com.evsiu.home.core.home.DevShortcut
import com.evsiu.home.core.home.DevShortcuts
import com.evsiu.home.core.home.HomeLink
import java.util.concurrent.ExecutorService

/**
 * Settings, full screen, laid out the tvOS way: a large picture and a line of explanation for the focused row on the left, the rows
 * on the right (name, current value, an arrow where it opens a page). Opened from the Control Center and from the Settings tile; the
 * box's own settings are the last row, so nothing is out of reach.
 */
@SuppressLint("ViewConstructor")
class SettingsPage(
    private val a: Activity,
    backdrop: Backdrop,
    private val u: Float,
    private val media: MediaLink,
    private val io: ExecutorService,
    private val saverNow: () -> Unit,
    private val appsChanged: () -> Unit,
    private val resized: () -> Unit,
) : FrameLayout(a) {
    private val ui = Ui(a, u)
    private val main = Handler(Looper.getMainLooper())
    private val prefs = HomePrefs(a)
    private val title = ui.text(50f).apply { gravity = Gravity.CENTER }
    private val art = ui.icon(R.drawable.g_settings)
    private val about = ui.text(27f, Ui.SOFT).apply { gravity = Gravity.CENTER_HORIZONTAL; setLineSpacing(8f * u, 1f) }
    private val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
    private val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; isFocusable = false; isVerticalFadingEdgeEnabled = true; setFadingEdgeLength((60f * u).toInt()) }

    /** the open pages, main first, each with the row to come back to */
    private class Page(val draw: () -> Unit, var at: Int = 0)
    private val stack = ArrayList<Page>()
    private val rows = ArrayList<Row>()

    init {
        addView(GlassView(a, backdrop, 0f, strong = true), LayoutParams(-1, -1))
        addView(View(a).apply { setBackgroundColor(0x80000000.toInt()) }, LayoutParams(-1, -1))
        val left = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        art.background = GlassPlate(90f * u, u)
        val p = ui.px(150f); art.setPadding(p, p, p, p)
        left.addView(art, LinearLayout.LayoutParams(ui.px(538f), ui.px(538f)))
        left.addView(about, LinearLayout.LayoutParams(ui.px(620f), ui.px(200f)).apply { topMargin = ui.px(36f) })
        addView(left, LayoutParams(ui.px(860f), -1).apply { leftMargin = ui.px(94f); topMargin = ui.px(236f) })
        list.setPadding(ui.px(39f), ui.px(61f), ui.px(40f), ui.px(110f))
        scroll.addView(list, LayoutParams(-1, -2))
        addView(scroll, LayoutParams(ui.px(859f), -1).apply { leftMargin = ui.px(1020f); topMargin = ui.px(160f) })
        // the title in the middle at the top; the rows scroll under a soft edge that ends below it
        addView(title, LayoutParams(-1, -2).apply { topMargin = ui.px(66f) })
    }

    fun show() {
        alpha = 0f
        animate().alpha(1f).setDuration(260).start()
        stack += Page(::home)
        render()
    }

    fun hide(done: () -> Unit) {
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        HomeUpdate.unlisten(updates)
        animate().alpha(0f).setDuration(200).withEndAction(done).start()
    }

    /** false on the first page: Back closes Settings */
    fun back(): Boolean {
        if (stack.size < 2) return false
        stack.removeAt(stack.size - 1)
        render()
        return true
    }

    private fun open(draw: () -> Unit) {
        stack.last().at = rows.indexOfFirst { it.box.isFocused }.coerceAtLeast(0)
        stack += Page(draw)
        render()
    }

    private fun render() {
        val page = stack.last()
        rows.clear()
        list.removeAllViews()
        scroll.scrollTo(0, 0)
        page.draw()
        list.alpha = 0f
        list.translationX = ui.px(30f).toFloat()
        list.animate().alpha(1f).translationX(0f).setDuration(240).setInterpolator(ui.spring).start()
        focusRow(page.at)
    }

    private fun focusRow(i: Int) { (rows.getOrNull(i) ?: rows.firstOrNull())?.box?.requestFocus() }

    // -------------------------------------------------------------------------------------------------------------- the pieces

    private inner class Row(val icon: Int, name: String, val text: String, value: String?, arrow: Boolean, below: Boolean, act: (Row) -> Unit) {
        private val label = ui.text(29f).apply { this.text = name; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        private val now = ui.text(if (below) 23f else 27f, Ui.SOFT).apply { this.text = value.orEmpty(); if (!below) { maxLines = 1; ellipsize = TextUtils.TruncateAt.END } }
        private val chevron = if (arrow) ui.icon(R.drawable.g_chevron, Ui.SOFT) else null
        val box = LinearLayout(a).apply {
            orientation = if (below) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ui.px(66f)
            setPadding(ui.px(32f), ui.px(if (below) 18f else 0f), ui.px(24f), ui.px(if (below) 18f else 0f))
            contentDescription = name
        }

        init {
            if (below) {
                box.addView(label)
                box.addView(now, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.px(8f) })
            } else {
                box.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
                box.addView(now, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = ui.px(20f) })
                chevron?.let { box.addView(it, LinearLayout.LayoutParams(ui.px(34f), ui.px(34f)).apply { leftMargin = ui.px(10f) }) }
                now.maxWidth = ui.px(460f)
            }
            ui.focusable(box, 33f, 0x1AFFFFFF, 1.03f) { ink, soft ->
                label.setTextColor(ink); now.setTextColor(soft)
                chevron?.imageTintList = ColorStateList.valueOf(soft)
                if (ink == Ui.BLACK) { art.setImageResource(icon); about.text = text }
            }
            box.setOnClickListener { act(this) }
        }

        fun value(v: String) { now.text = v }
    }

    private fun row(icon: Int, name: String, text: String, value: String? = null, arrow: Boolean = false, below: Boolean = false, act: (Row) -> Unit = {}): Row {
        val r = Row(icon, name, text, value, arrow, below, act)
        rows += r
        list.addView(r.box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.px(14f) })
        return r
    }

    private fun onOff(on: Boolean) = if (on) "On" else "Off"

    // -------------------------------------------------------------------------------------------------------------- pages

    /** Apple's own order: General, Profiles, Apps, Remotes, Video and Audio, Screen Saver, Network, System; then the box's own settings */
    private fun home() {
        title.text = "Settings"
        row(R.drawable.g_settings, "General", "App size, click sounds and which home screen the box starts with.", arrow = true) { open(::general) }
        row(R.drawable.g_person, "Profiles", "Who is asked when the box wakes up.", arrow = true) { open(::profiles) }
        val n = prefs.hidden.size
        row(R.drawable.g_apps, "Apps", "Hidden apps, and what each app may do.", if (n == 0) null else "$n hidden", arrow = true) { open(::apps) }
        row(R.drawable.g_bluetooth, "Remotes and Bluetooth", "Pair a remote, headphones or a keyboard.", arrow = true) { ControlPanel.start(a, Intent(Settings.ACTION_BLUETOOTH_SETTINGS), Intent(Settings.ACTION_SETTINGS)) }
        row(R.drawable.g_picture, "Video and Audio", "Dolby Vision, where the sound goes, and what this setup supports.", arrow = true) { open(::videoAudio) }
        row(R.drawable.g_saver, "Screen saver", "Pictures from your films and shows, drifting slowly when nobody is using the remote.", Aerials.label(prefs.saverMin), arrow = true) { open(::saver) }
        row(R.drawable.g_network, "Network", "Wi-Fi and wired network.", ControlPanel.connection(a), arrow = true) { ControlPanel.start(a, Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
        row(R.drawable.g_box, "System", "Software update, developer screens, and sleep.", if (HomeUpdate.state is HomeUpdate.State.Available) "Update ready" else null, arrow = true) { open(::system) }
        row(R.drawable.g_box, "Zidoo settings", "Everything else, in the box's own settings.", arrow = true) { boxSettings() }
    }

    /** the Zidoo's settings app; Android's own on any other box */
    private fun boxSettings() {
        val z = a.packageManager.getLaunchIntentForPackage("com.android.quick.settings")
        if (z != null) ControlPanel.start(a, z, Intent(Settings.ACTION_SETTINGS)) else ControlPanel.start(a, Intent(Settings.ACTION_SETTINGS))
    }

    private fun general() {
        title.text = "General"
        fun size() = if (prefs.largeTiles) "Large" else "Default"
        row(R.drawable.g_apps, "App size", "Default shows six apps in a row, Large shows five.", size()) { prefs.largeTiles = !prefs.largeTiles; it.value(size()); resized() }
        row(if (prefs.clicks) R.drawable.g_sound else R.drawable.g_mute, "Click sounds", "A soft tick as you move around Home.", onOff(prefs.clicks)) { prefs.clicks = !prefs.clicks; it.value(onOff(prefs.clicks)) }
        row(R.drawable.g_music, "Now Playing", "Lets Control Center show and control what is playing in any app. The box asks for Notification access once.", onOff(NowPlayingAccess.allowed(a)), arrow = true) {
            ControlPanel.start(a, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), Intent(Settings.ACTION_SETTINGS))
        }
        row(R.drawable.g_home, "Home app", "Choose which home screen the box starts with: evsiu Home or the Zidoo's own.", arrow = true) { ControlPanel.start(a, Intent(Settings.ACTION_HOME_SETTINGS), Intent(Settings.ACTION_SETTINGS)) }
    }

    private fun profiles() {
        title.text = "Profiles"
        row(R.drawable.g_person, "Ask who's watching", "Shows the profiles each time the box wakes up.", onOff(prefs.whoOnWake)) { prefs.whoOnWake = !prefs.whoOnWake; it.value(onOff(prefs.whoOnWake)) }
    }

    private fun apps() {
        title.text = "Apps"
        val n = prefs.hidden.size
        row(R.drawable.g_eyeoff, "Hidden apps", "Apps you hid from Home. Hold OK on any app to hide it.", if (n == 0) "None" else n.toString(), arrow = true) { open(::hidden) }
        row(R.drawable.g_apps, "All apps", "Storage, permissions and removal, in the box's own list.", arrow = true) { ControlPanel.start(a, Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS), Intent(Settings.ACTION_APPLICATION_SETTINGS), Intent(Settings.ACTION_SETTINGS)) }
    }

    private fun videoAudio() {
        title.text = "Video and Audio"
        dolbyVision()
        val out = row(R.drawable.g_sound, "Sound output", "The plug the box sends its sound to. For a TV and soundbar over HDMI it has to be HDMI; it is changed in the Zidoo's own settings, under Audio.", "", arrow = true) { boxSettings() }
        io.execute {
            val tag = Box.soundOutput()
            main.post { out.value(when (tag) { null -> "Not known"; "SPDIF" -> "Optical"; "AV" -> "Analog"; else -> tag }) }
        }
        row(R.drawable.g_picture, "Match frame rate", "Lets the TV follow each film's own frame rate, so slow pans stay even. In the Zidoo's settings: Display, then Resolution.", arrow = true) { boxSettings() }
        row(R.drawable.g_info, "What this setup supports", "The picture and sound formats your box, TV and soundbar really take, measured by evsiu Media.", arrow = true) { open(::deviceInfo) }
    }

    private fun system() {
        title.text = "System"
        update()
        row(R.drawable.g_moon, "Sleep now", "Turns the box off. The power key wakes it.") { r -> io.execute { if (!Box.sleepNow()) main.post { r.value("Use the power key") } } }
        row(R.drawable.g_code, "Developer", "Hidden settings screens this box still has.", arrow = true) { open(::developer) }
    }

    /** the Dolby Vision A/B switch for the picture test: base layer (HDR10 / HDR10+) or the box's Dolby decoder with VS10 */
    private fun dolbyVision() {
        fun name(dv: String?) = when (dv) { null -> "Open evsiu Media first"; HomeLink.DV_VS10 -> "VS10"; else -> "HDR10+ base layer" }
        var now: String? = null
        var busy = true
        val r = row(R.drawable.g_picture, "Dolby Vision", "VS10 lets the box's own Dolby decoder turn Dolby Vision into HDR10 for your TV. The base layer plays the film's HDR10 or HDR10+ picture as it is.", "") {
            if (busy) return@row
            busy = true
            val want = if (now == HomeLink.DV_VS10) HomeLink.DV_BASE else HomeLink.DV_VS10
            io.execute { val got = media.setDv(want); main.post { now = got; busy = false; it.value(name(got)) } }
        }
        // evsiu Media answers over Binder and starts first when it is not running, so never on the main thread
        io.execute { val got = media.config()?.dv; main.post { now = got; busy = false; r.value(name(got)) } }
    }

    private var updateRow: Row? = null
    private val updates: (HomeUpdate.State) -> Unit = { updateRow?.value(HomeUpdate.label(it)) }

    /** evsiu Home's own update (HomeUpdate.kt): the row shows where it is; OK checks, or installs what was found */
    private fun update() {
        updateRow = row(R.drawable.g_update, "Software update", "${"evsiu Home ${AppUpdate.shownVersion(HomeUpdate.installedName(a))}".trim()}. New versions come from your own server.", HomeUpdate.label(HomeUpdate.state), below = true) {
            when (val s = HomeUpdate.state) {
                is HomeUpdate.State.Available, is HomeUpdate.State.NeedsPermission, is HomeUpdate.State.Installing -> HomeUpdate.install(a)
                is HomeUpdate.State.Checking, is HomeUpdate.State.Downloading -> Unit
                is HomeUpdate.State.Failed -> if (s.info != null) HomeUpdate.install(a) else checkNow()
                else -> checkNow()
            }
        }
        HomeUpdate.unlisten(updates)
        HomeUpdate.listen(updates)
    }

    private fun checkNow() {
        io.execute {
            val server = media.config()?.server
            main.post { if (server != null) HomeUpdate.check(a, server, force = true) else updateRow?.value("Open evsiu Media once first") }
        }
    }

    private fun saver() {
        title.text = "Screen saver"
        row(R.drawable.g_timer, "Start after", "How long the remote rests before the screen saver starts.", Aerials.label(prefs.saverMin)) {
            val c = Aerials.CHOICES
            prefs.saverMin = c[(c.indexOf(prefs.saverMin) + 1).mod(c.size)]
            it.value(Aerials.label(prefs.saverMin))
        }
        row(R.drawable.g_play, "Start now", "Any key on the remote ends it.") { saverNow() }
        row(R.drawable.g_apps, "In every app", "Pick evsiu Home as the box's own screen saver to see it in other apps too.", arrow = true) {
            ControlPanel.start(a, Intent(Settings.ACTION_DREAM_SETTINGS), Intent(Settings.ACTION_DISPLAY_SETTINGS), Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun deviceInfo() {
        title.text = "What this setup supports"
        val here = stack.last()
        val wait = row(R.drawable.g_info, "Measuring", "evsiu Media is asking the box, the TV and the soundbar.")
        io.execute {
            val lines = media.deviceInfo()
            main.post {
                if (stack.lastOrNull() !== here || !isAttachedToWindow) return@post
                if (lines.isEmpty()) { wait.value("Open evsiu Media once first"); return@post }
                list.removeAllViews(); rows.clear()
                for ((k, v) in lines) row(R.drawable.g_info, k, "Measured on this box.", v, below = true)
                focusRow(0)
            }
        }
    }

    /** apps hidden from Home; OK brings one back */
    private fun hidden() {
        title.text = "Hidden apps"
        val pm = a.packageManager
        for (p in prefs.hidden.sorted()) {
            val label = try { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() } catch (_: Exception) { p }
            row(R.drawable.g_apps, label, "Press OK to put it back on Home.", "Hidden") {
                if (p !in prefs.hidden) return@row
                prefs.hidden = prefs.hidden - p
                it.value("Back on Home")
                appsChanged()
            }
        }
        if (rows.isEmpty()) row(R.drawable.g_check, "Nothing is hidden", "Hold OK on an app on Home to hide it.")
    }

    private fun developer() {
        title.text = "Developer"
        val pm = a.packageManager
        val text = "A settings screen this box's firmware hides from its menus. Network debugging itself can only be switched on by the firmware."
        for (s in DevShortcuts.usable { intentFor(it).resolveActivity(pm) != null }) row(R.drawable.g_code, s.label, text, arrow = true) { ControlPanel.start(a, intentFor(s)) }
        if (rows.isEmpty()) row(R.drawable.g_code, "None on this firmware", text)
    }

    private fun intentFor(s: DevShortcut): Intent =
        s.cls?.let { c -> Intent(Intent.ACTION_MAIN).setComponent(ComponentName(s.pkg, c)) } ?: Intent(s.action)
}
