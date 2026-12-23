package com.evsiu.home

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import com.evsiu.home.core.home.BoxPower
import java.util.concurrent.ExecutorService

/**
 * The Control Center (Menu on the remote opens it, or OK on the capsule with the time; Back or Menu closes it), drawn as tvOS 27 does: no panel and nothing dimmed, only
 * separate glass tiles at the top right: the time, what is playing, a large Sleep tile beside Network and Bluetooth, the sleep timer
 * and the screen saver, then four round buttons. Everything longer lives on the Settings page (SettingsPage.kt).
 */
class ControlPanel(
    private val a: Activity,
    private val backdrop: Backdrop,
    private val u: Float,
    private val io: ExecutorService,
    private val close: () -> Unit,
    private val saverNow: () -> Unit,
    private val whoNow: () -> Unit,
    private val settings: () -> Unit,
    /** opens the box's own home screen; null when it has none */
    private val boxHome: (() -> Unit)?,
) {
    val view = FrameLayout(a)
    private val ui = Ui(a, u)
    private val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
    private val prefs = HomePrefs(a)
    private var first: View? = null

    /** the focused round button's name (they carry only a picture) */
    private val hint = ui.text(22f).apply { gravity = Gravity.CENTER; setShadowLayer(8f * u, 0f, u, 0x80000000.toInt()) }

    init {
        view.clipChildren = false
        view.addView(list, FrameLayout.LayoutParams(-1, -2))
        clock()
        nowPlaying()
        grid()
    }

    fun show() {
        view.pivotX = WIDTH * u; view.pivotY = 0f
        view.alpha = 0f; view.scaleX = 0.9f; view.scaleY = 0.9f
        view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(ui.spring).start()
        first?.requestFocus()
    }

    fun hide(done: () -> Unit) {
        view.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        view.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).setDuration(200).withEndAction(done).start()
    }

    /** true when the panel used the key */
    fun key(e: KeyEvent): Boolean = when (e.keyCode) {
        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS -> { close(); true }
        else -> false
    }

    private fun clock() {
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun face(size: Float, h12: String, h24: String) = TextClock(a).apply {
            format12Hour = h12; format24Hour = h24
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * u)
            setTextColor(Ui.WHITE)
            typeface = Fonts.medium(a)
            includeFontPadding = false
            setShadowLayer(8f * u, 0f, u, 0x80000000.toInt())
        }
        row.addView(face(31f, "h:mm a", "HH:mm"), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = ui.px(10f) })
        row.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f))
        row.addView(face(23f, "EEE, MMM d", "EEE, d MMM"), LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.px(10f) })
        list.addView(row, LinearLayout.LayoutParams(-1, ui.px(50f)).apply { bottomMargin = ui.px(GAP) })
    }

    /** a piece of glass holding [inside]; with [act] it takes focus: opaque white, dark ink, a little larger */
    private fun glass(inside: View, radius: Float, name: String, ink: ((Int, Int) -> Unit)? = null, act: (() -> Unit)? = null) = FrameLayout(a).apply {
        clipChildren = false
        addView(GlassView(a, backdrop, radius * u, strong = true), FrameLayout.LayoutParams(-1, -1))
        val lit = View(a).apply { background = ui.plate(Ui.WHITE, radius); alpha = 0f }
        addView(lit, FrameLayout.LayoutParams(-1, -1))
        addView(inside, FrameLayout.LayoutParams(-1, -1))
        if (act == null) return@apply
        contentDescription = name
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightOff(this)
        setOnClickListener { act() }
        setOnFocusChangeListener { v, has ->
            lit.animate().alpha(if (has) 1f else 0f).setDuration(120).start()
            if (has) ink?.invoke(Ui.BLACK, 0x99000000.toInt()) else ink?.invoke(Ui.WHITE, Ui.SOFT)
            v.animate().scaleX(if (has) 1.06f else 1f).scaleY(if (has) 1.06f else 1f).setDuration(200).setInterpolator(ui.spring).start()
            hint.text = if (has && v.tag == ROUND) name else ""
        }
    }

    /** what is playing in any app, with play / pause and next (NowPlayingAccess.kt); nothing when nothing plays */
    private fun nowPlaying() {
        if (!NowPlayingAccess.allowed(a)) return // the Settings page offers the one-time access
        val n = NowPlayingAccess.current(a) ?: return
        val card = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            setPadding(ui.px(28f), 0, ui.px(18f), 0)
        }
        val words = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        fun line(size: Float, color: Int, t: String) = ui.text(size, color).apply { text = t; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        words.addView(line(25f, Ui.WHITE, n.title))
        words.addView(line(21f, Ui.SOFT, n.sub.ifEmpty { "Now Playing" }), LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.px(8f) })
        card.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        var playing = n.playing
        val toggle = round(if (playing) R.drawable.g_pause else R.drawable.g_play, if (playing) "Pause" else "Play") { v ->
            val t = n.controller.transportControls
            if (playing) t.pause() else t.play()
            playing = !playing
            v.setImageResource(if (playing) R.drawable.g_pause else R.drawable.g_play)
            v.contentDescription = if (playing) "Pause" else "Play"
        }
        card.addView(toggle, LinearLayout.LayoutParams(ui.px(66f), ui.px(66f)).apply { leftMargin = ui.px(16f) })
        card.addView(round(R.drawable.g_next, "Next") { n.controller.transportControls.skipToNext() }, LinearLayout.LayoutParams(ui.px(66f), ui.px(66f)).apply { leftMargin = ui.px(14f) })
        list.addView(glass(card, 40f, "Now Playing"), LinearLayout.LayoutParams(-1, ui.px(112f)).apply { bottomMargin = ui.px(GAP) })
        first = toggle
    }

    private fun round(res: Int, name: String, act: (ImageView) -> Unit): ImageView = ui.icon(res).apply {
        contentDescription = name
        val p = ui.px(19f); setPadding(p, p, p, p)
        ui.focusable(this, 33f, 0x33FFFFFF, 1.1f) { ink, _ -> imageTintList = ColorStateList.valueOf(ink) }
        setOnClickListener { act(this) }
    }

    /** one capsule: its picture, its name, and its state under it */
    private inner class Capsule(res: Int, name: String, sub: String, act: (Capsule) -> Unit) {
        val icon = ui.icon(res)
        val state = ui.text(18f, Ui.SOFT).apply { text = sub; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        private val label = ui.text(21f).apply { text = name; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        private val inside = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.px(20f), 0, ui.px(14f), 0)
            addView(icon, LinearLayout.LayoutParams(ui.px(36f), ui.px(36f)))
            val words = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            words.addView(label)
            words.addView(state, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.px(5f) })
            addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = ui.px(12f) })
        }
        val box = glass(inside, 48f, name, { ink, soft -> label.setTextColor(ink); state.setTextColor(soft); icon.imageTintList = ColorStateList.valueOf(ink) }) { act(this) }
    }

    private fun circle(res: Int, name: String, act: (ImageView) -> Unit): View {
        val i = ui.icon(res).apply { val p = ui.px(27f); setPadding(p, p, p, p) }
        return glass(i, 47f, name, { ink, _ -> i.imageTintList = ColorStateList.valueOf(ink) }) { act(i) }.apply { tag = ROUND }
    }

    private fun grid() {
        val sleepIcon = ui.icon(R.drawable.g_moon)
        val sleepName = ui.text(25f).apply { text = "Sleep" }
        val inside = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            addView(sleepIcon, LinearLayout.LayoutParams(ui.px(84f), ui.px(84f)))
            addView(sleepName, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.px(18f) })
        }
        val sleep = glass(inside, 40f, "Sleep", { ink, _ -> sleepIcon.imageTintList = ColorStateList.valueOf(ink); sleepName.setTextColor(ink) }) {
            io.execute { if (!Box.sleepNow()) a.runOnUiThread { sleepName.text = "Use the power key"; sleepName.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 20f * u) } }
        }
        val network = Capsule(R.drawable.g_network, "Network", connection(a) ?: "Not connected") { start(a, Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
        val bluetooth = Capsule(R.drawable.g_bluetooth, "Bluetooth", "Remotes") { start(a, Intent(Settings.ACTION_BLUETOOTH_SETTINGS), Intent(Settings.ACTION_SETTINGS)) }
        // a timer already running: the first press turns it off; then 15, 30, 60, 90, 120 min
        var min = if (prefs.sleepAt > System.currentTimeMillis()) BoxPower.TIMER.last() else 0
        val timer = Capsule(R.drawable.g_timer, "Sleep timer", BoxPower.label(prefs.sleepAt, System.currentTimeMillis())) { c ->
            min = BoxPower.next(min)
            SleepTimer.set(a, min)
            c.state.text = BoxPower.label(prefs.sleepAt, System.currentTimeMillis())
        }
        val saver = Capsule(R.drawable.g_saver, "Screen saver", "Start now") { close(); saverNow() }

        fun line(height: Float, vararg views: View) = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; clipChildren = false
            views.forEachIndexed { i, v -> addView(v, LinearLayout.LayoutParams(0, -1, 1f).apply { if (i > 0) leftMargin = ui.px(GAP) }) }
            list.addView(this, LinearLayout.LayoutParams(-1, ui.px(height)).apply { bottomMargin = ui.px(GAP) })
        }
        val side = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; clipChildren = false
            addView(network.box, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(bluetooth.box, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = ui.px(14f) })
        }
        line(210f, sleep, side)
        line(98f, timer.box, saver.box)
        val who = circle(R.drawable.g_person, "Who's watching") { close(); whoNow() }
        val round = arrayListOf(who)
        round += circle(if (prefs.clicks) R.drawable.g_sound else R.drawable.g_mute, "Click sounds") {
            prefs.clicks = !prefs.clicks
            it.setImageResource(if (prefs.clicks) R.drawable.g_sound else R.drawable.g_mute)
            hint.text = if (prefs.clicks) "Click sounds on" else "Click sounds off"
        }
        boxHome?.let { go -> round += circle(R.drawable.g_home, "Zidoo Home") { go() } }
        round += circle(R.drawable.g_settings, "Settings") { settings() }
        val circles = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }
        round.forEachIndexed { i, v ->
            if (i > 0) circles.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f))
            circles.addView(v, LinearLayout.LayoutParams(ui.px(94f), ui.px(94f)))
        }
        list.addView(circles, LinearLayout.LayoutParams(-1, ui.px(94f)))
        list.addView(hint, LinearLayout.LayoutParams(-1, ui.px(34f)).apply { topMargin = ui.px(16f) })
        if (first == null) first = who
    }

    companion object {
        const val WIDTH = 433f
        private const val GAP = 20f
        private const val ROUND = "round"

        /** "Wired", "Wi-Fi", or null when the box has no network */
        fun connection(c: Context): String? {
            val cm = c.getSystemService(ConnectivityManager::class.java) ?: return null
            val n = try { cm.getNetworkCapabilities(cm.activeNetwork) } catch (_: Exception) { null } ?: return null
            return if (n.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) "Wired" else if (n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) "Wi-Fi" else "Connected"
        }

        /** opens the first of [tries] this box has; false when it has none of them */
        fun start(a: Activity, vararg tries: Intent): Boolean = tries.any { i ->
            try { a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: Exception) { false }
        }
    }
}
