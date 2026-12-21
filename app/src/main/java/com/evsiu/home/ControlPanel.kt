package com.evsiu.home

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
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
import android.widget.TextView
import com.evsiu.home.core.home.BoxPower
import java.util.concurrent.ExecutorService

/**
 * The Control Center: a compact clear-glass panel in the top right corner (Menu on the remote opens it, Back or Menu closes it),
 * like tvOS's: the time, what is playing, and a grid of round-icon controls. Everything longer lives on the Settings page
 * (SettingsPage.kt), one press away.
 */
class ControlPanel(
    private val a: Activity,
    backdrop: Backdrop,
    private val u: Float,
    private val io: ExecutorService,
    private val close: () -> Unit,
    private val saverNow: () -> Unit,
    private val whoNow: () -> Unit,
    private val settings: () -> Unit,
) {
    val view = FrameLayout(a)
    private val ui = Ui(a, u)
    private val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
    private val prefs = HomePrefs(a)
    private var first: View? = null

    init {
        view.clipChildren = false
        view.addView(GlassView(a, backdrop, 48f * u, strong = true), FrameLayout.LayoutParams(-1, -1))
        val m = ui.px(36f)
        view.addView(list, FrameLayout.LayoutParams(-1, -2).apply { setMargins(m, m, m, m) })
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
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        fun face(size: Float, color: Int, h12: String, h24: String) = TextClock(a).apply {
            format12Hour = h12; format24Hour = h24
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * u)
            setTextColor(color)
            typeface = Fonts.medium(a)
            includeFontPadding = false
        }
        row.addView(face(66f, Ui.WHITE, "h:mm", "HH:mm"), LinearLayout.LayoutParams(-2, -2))
        row.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f))
        row.addView(face(26f, Ui.SOFT, "EEEE, MMMM d", "EEEE, d MMMM"), LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = ui.px(8f) })
        list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.px(28f) })
    }

    /** what is playing in any app, with play / pause and next (NowPlayingAccess.kt); nothing when nothing plays */
    private fun nowPlaying() {
        if (!NowPlayingAccess.allowed(a)) return // the Settings page offers the one-time access
        val n = NowPlayingAccess.current(a) ?: return
        val card = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = ui.plate(Ui.PLATE, 30f)
            clipChildren = false
            setPadding(ui.px(26f), ui.px(22f), ui.px(22f), ui.px(22f))
        }
        val words = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        fun line(size: Float, color: Int, t: String) = ui.text(size, color).apply { text = t; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        words.addView(line(28f, Ui.WHITE, n.title))
        words.addView(line(22f, Ui.SOFT, n.sub.ifEmpty { "Now Playing" }), LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.px(8f) })
        card.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        var playing = n.playing
        val toggle = round(if (playing) R.drawable.g_pause else R.drawable.g_play, if (playing) "Pause" else "Play") { v ->
            val t = n.controller.transportControls
            if (playing) t.pause() else t.play()
            playing = !playing
            v.setImageResource(if (playing) R.drawable.g_pause else R.drawable.g_play)
            v.contentDescription = if (playing) "Pause" else "Play"
        }
        card.addView(toggle, LinearLayout.LayoutParams(ui.px(76f), ui.px(76f)).apply { leftMargin = ui.px(16f) })
        card.addView(round(R.drawable.g_next, "Next") { n.controller.transportControls.skipToNext() }, LinearLayout.LayoutParams(ui.px(76f), ui.px(76f)).apply { leftMargin = ui.px(14f) })
        list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.px(16f) })
        first = toggle
    }

    private fun round(res: Int, name: String, act: (ImageView) -> Unit): ImageView = ui.icon(res).apply {
        contentDescription = name
        val p = ui.px(22f); setPadding(p, p, p, p)
        ui.focusable(this, 38f, 0x33FFFFFF, 1.1f) { ink, _ -> imageTintList = ColorStateList.valueOf(ink) }
        setOnClickListener { act(this) }
    }

    /** one control: a round icon, its name, and its state under it */
    private inner class Control(res: Int, name: String, sub: String, act: (Control) -> Unit) {
        val icon = ui.icon(res)
        val state = ui.text(21f, Ui.SOFT).apply { text = sub; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.px(20f), 0, ui.px(16f), 0)
            contentDescription = name
        }
        init {
            val label = ui.text(25f).apply { text = name; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            icon.background = ui.plate(0x2EFFFFFF, 32f)
            val p = ui.px(16f); icon.setPadding(p, p, p, p)
            box.addView(icon, LinearLayout.LayoutParams(ui.px(64f), ui.px(64f)))
            val words = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            words.addView(label)
            words.addView(state, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.px(6f) })
            box.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = ui.px(16f) })
            ui.focusable(box, 30f, Ui.PLATE, 1.05f) { ink, soft ->
                label.setTextColor(ink); state.setTextColor(soft)
                icon.imageTintList = ColorStateList.valueOf(ink)
                icon.background = ui.plate(if (ink == Ui.BLACK) 0x1F000000 else 0x2EFFFFFF, 32f)
            }
            box.setOnClickListener { act(this) }
        }
    }

    private fun grid() {
        val all = ArrayList<Control>()
        all += Control(R.drawable.g_person, "Who's watching", "Switch profile") { close(); whoNow() }
        all += Control(R.drawable.g_moon, "Sleep", "Box and TV") { c ->
            io.execute { if (!Box.sleepNow()) a.runOnUiThread { c.state.text = "Use the power key" } }
        }
        // a timer already running: the first press turns it off; then 15, 30, 60, 90, 120 min
        var min = if (prefs.sleepAt > System.currentTimeMillis()) BoxPower.TIMER.last() else 0
        all += Control(R.drawable.g_timer, "Sleep timer", BoxPower.label(prefs.sleepAt, System.currentTimeMillis())) { c ->
            min = BoxPower.next(min)
            SleepTimer.set(a, min)
            c.state.text = BoxPower.label(prefs.sleepAt, System.currentTimeMillis())
        }
        all += Control(if (prefs.clicks) R.drawable.g_sound else R.drawable.g_mute, "Click sounds", if (prefs.clicks) "On" else "Off") { c ->
            prefs.clicks = !prefs.clicks
            c.icon.setImageResource(if (prefs.clicks) R.drawable.g_sound else R.drawable.g_mute)
            c.state.text = if (prefs.clicks) "On" else "Off"
        }
        all += Control(R.drawable.g_network, "Network", "Wi-Fi and wired") { start(a, Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
        all += Control(R.drawable.g_bluetooth, "Bluetooth", "Remotes, headphones") { start(a, Intent(Settings.ACTION_BLUETOOTH_SETTINGS), Intent(Settings.ACTION_SETTINGS)) }
        all += Control(R.drawable.g_saver, "Screen saver", "Start now") { close(); saverNow() }
        all += Control(R.drawable.g_settings, "Settings", if (HomeUpdate.state is HomeUpdate.State.Available) "Update ready" else "All settings") { settings() }
        for (pair in all.chunked(2)) {
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }
            pair.forEachIndexed { i, c -> row.addView(c.box, LinearLayout.LayoutParams(0, ui.px(112f), 1f).apply { if (i > 0) leftMargin = ui.px(16f) }) }
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = if (pair.last() === all.last()) 0 else ui.px(16f) })
        }
        if (first == null) first = all.first().box
    }

    companion object {
        const val WIDTH = 660f

        /** opens the first of [tries] this box has; false when it has none of them */
        fun start(a: Activity, vararg tries: Intent): Boolean = tries.any { i ->
            try { a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: Exception) { false }
        }
    }
}
