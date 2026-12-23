package com.evsiu.home

import android.animation.ObjectAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.evsiu.home.core.home.AppEntry
import com.evsiu.home.core.home.Badges
import com.evsiu.home.core.home.Dock
import com.evsiu.home.core.home.Folders
import com.evsiu.home.core.home.Shelf
import com.evsiu.home.core.home.ShelfItem
import com.evsiu.home.core.home.SoundOutput
import com.evsiu.home.core.home.TileLooks
import com.evsiu.home.core.home.Trailer
import com.evsiu.home.core.home.Who
import com.evsiu.home.core.home.WhoIsWatching
import java.util.concurrent.Executors

/**
 * The box's home screen (Home app), built the tvOS way for Edison's Zidoo (thread "Set up the Zidoo Z9X 8K right", 20 Dec 2026):
 *
 * Sizes and states are measured from Apple's own tvOS 27 pictures of its home screen (22 Dec 2026):
 * - Full-bleed artwork fills the screen (the Top Shelf). With evsiu Media focused: Continue watching, then the Home page's featured
 *   titles, only the title's logo at the top left. Any other app focused: that app's own colours, very soft.
 * - Apps sit in rows of six 5:3 tiles (or five, Settings > App size). The first row rests on a clear glass bar (Glass.kt) and shows
 *   no names; below it only the focused app shows its name. Focus = grow 1.22x + lift + tilt + sheen, never a border.
 * - Up from the first row opens the Top Shelf full screen with its facts and buttons (the row slides away; Left / Right at the ends
 *   of the buttons change the title). Down scrolls the bar up with the grid; the artwork behind becomes a soft blur that ends dark.
 * - Time and profile stand in a small glass capsule at the top right.
 * - Hold OK on a tile for its menu (Move, folders, Hide). Menu, or OK on the capsule with the time (StatusPill.kt), opens the Control Center (ControlPanel.kt); Settings is its own page
 *   (SettingsPage.kt), also behind the Settings tile.
 * - The remote's arrows are answered here (Dock.neighbour), not by Android's focus search, and only the layer on top can hold focus
 *   ([locks]), so a press always moves something the person can see.
 *
 * Pictures come only from the app's own server; nothing else is fetched. Nothing animates while idle except the shelf's slow
 * change every [ADVANCE_MS], which pauses while the remote is in use.
 */
class HomeActivity : TvActivity() {
    private lateinit var prefs: HomePrefs
    private lateinit var media: MediaLink
    @Volatile private var server: String? = null
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "evsiu-home").also { it.isDaemon = true } }
    /** the server's answers for the Top Shelf; its own thread, so a slow network never holds the apps back */
    private val net = Executors.newSingleThreadExecutor { r -> Thread(r, "evsiu-home-net").also { it.isDaemon = true } }
    /** looks trailers up (it waits between tries) */
    private val clips = Executors.newSingleThreadExecutor { r -> Thread(r, "evsiu-home-clips").also { it.isDaemon = true } }
    private val painters = Executors.newFixedThreadPool(3) { r -> Thread(r, "evsiu-home-tiles").also { it.isDaemon = true; it.priority = Thread.NORM_PRIORITY - 1 } }
    private var images: HomeImages? = null
    private val backdrop = Backdrop()

    private var u = 1f // px per tvOS point (1920 wide)
    private lateinit var root: FrameLayout
    private lateinit var trailerHost: FrameLayout
    private lateinit var trailer: TrailerLayer
    private lateinit var artBox: FrameLayout
    private lateinit var artA: ImageView
    private lateinit var artB: ImageView
    private var artFront = true
    /** the artwork as a soft blur ending dark, behind the scrolled rows */
    private lateinit var wall: FrameLayout
    private lateinit var wallArt: ImageView
    private lateinit var shade: View
    /** the focused app's own mark, large, above the bar: the screen is never an empty colour */
    private lateinit var hero: ImageView
    private var heroPkg: String? = null
    private var heroLoose = true
    private lateinit var logoBox: LinearLayout
    private lateinit var logo: ImageView
    private lateinit var logoTitle: TextView
    private lateinit var logoNote: TextView
    private lateinit var hint: LinearLayout
    private lateinit var status: StatusPill
    private lateinit var shelfBox: LinearLayout
    private lateinit var caption: TextView
    private lateinit var shelfLogo: ImageView
    private lateinit var title: TextView
    private lateinit var meta: TextView
    private lateinit var badges: LinearLayout
    /** everything of the full-screen shelf that belongs to one title (not the buttons): fades as one when the title changes */
    private lateinit var about: LinearLayout
    private lateinit var primary: GlassLabel
    private lateinit var secondary: GlassLabel
    private lateinit var dots: LinearLayout
    private lateinit var grid: FrameLayout
    private lateinit var dockGlass: GlassView
    private lateinit var label: TextView
    private lateinit var updateNote: GlassLabel
    private val updateSeen: (HomeUpdate.State) -> Unit = { st -> updateWaits = st is HomeUpdate.State.Available; drawNote() }
    private var updateWaits = false
    private var soundWrong = false
    /** sound going to the optical or analog plug = silence on a TV setup: said here, above the update note (core/home/SoundOutput.kt) */
    private val soundCheck = Runnable {
        io.execute { val wrong = SoundOutput.silentOverHdmi(Box.soundOutput()); main.post { soundWrong = wrong; drawNote() } }
    }
    private var panel: ControlPanel? = null

    // the grid's measures, in points of the 1920-wide screen: six apps to a row, or five large ones (Settings > App size)
    private var cols = Dock.SIZE
    private var iconW = 0f
    private var iconH = 0f
    private var rowTop = 0f
    private fun measures() {
        cols = if (prefs.largeTiles) Dock.SIZE_LARGE else Dock.SIZE
        iconW = (1920f - 2 * SIDE - (cols - 1) * GAP) / cols
        iconH = iconW * 0.6f
        rowTop = ROW_BOTTOM - iconH
    }

    private var apps: List<AppEntry> = emptyList()
    private val tiles = ArrayList<AppTile>()
    private var items: List<ShelfItem> = emptyList()
    private var index = 0
    private var focusedApp: AppEntry? = null
    private var settings: SettingsPage? = null
    private var row = 0
    private var fullShelf = false
    private var moving: AppTile? = null
    private var wiggle: ObjectAnimator? = null
    private var lastKey = 0L
    private val spring = PathInterpolator(0.25f, 1.1f, 0.4f, 1f)

    private val advance = object : Runnable {
        override fun run() {
            val idle = System.currentTimeMillis() - lastKey > ADVANCE_MS
            // a trailer playing or about to start holds the slide (it moves on by itself when the trailer ends)
            val busy = trailer.playing || trailerFor != null
            val saverMs = prefs.saverMin * 60_000L
            if (saverMs > 0 && saver == null && !overlayUp() && System.currentTimeMillis() - lastKey > saverMs && hasWindowFocus()) { startSaver(); main.postDelayed(this, ADVANCE_MS); return }
            if (idle && !busy && !overlayUp() && !fullShelf && items.size > 1 && showingEvsiu() && row == 0 && moving == null && panel == null) show((index + 1) % items.size, 900)
            main.postDelayed(this, ADVANCE_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Demo.take(this, intent)
        prefs = HomePrefs(this)
        media = MediaLink(this)
        // diagnostics to evsiu Media's server (DiagSender.kt): crashes, freezes with the main thread's stack, frame times
        val link = MediaLink(applicationContext)
        DiagSender.start(applicationContext) { link.config()?.let { c -> c.server?.let { it to c.session } } }
        DefaultHome.guard(applicationContext)
        DiagSender.screen = "home"
        u = resources.displayMetrics.widthPixels / 1920f
        images = HomeImages({ url -> allowed(url) }, resources.displayMetrics.widthPixels.coerceAtMost(MAX_ART_W), java.io.File(cacheDir, "art"))
        measures()
        build()
        setContentView(root)
        // the apps and the shelf as they were last time, on the first frame; both are read again right after (onResume)
        if (Demo.apps(this) == null) prefs.known.takeIf { it.isNotEmpty() }?.let { installed = it; apps = arranged(); buildTiles(); paint() }
        net.execute { savedShelf() }
        clicks = Clicks(this)
        // one soft tick per focus move anywhere on Home (tiles, buttons, Control Center, menus)
        Demo.watchFocus(this, root)
        root.viewTreeObserver.addOnGlobalFocusChangeListener { old, new -> if (old != null && new != null && saver == null) clicks?.focus() }
        // Who's watching on wake: the screen coming on, or this process starting soon after the box booted (the Zidoo's power
        // key shuts it down fully, so a boot is its wake)
        val f = IntentFilter(Intent.ACTION_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(wake, f, RECEIVER_NOT_EXPORTED) else registerReceiver(wake, f)
        if (SystemClock.elapsedRealtime() < BOOT_WAKE_MS) { wokeAt = SystemClock.elapsedRealtime(); prefs.sleepAt = 0L } // a boot drops the sleep timer's alarm
    }

    override fun onResume() {
        super.onResume()
        if (wasAway) { wasAway = false; frontAt = SystemClock.uptimeMillis() }
        HomeUpdate.resumed(this)
        HomeUpdate.listen(updateSeen)
        // at once, and again when the box's own service has started (just after a boot it doesn't answer yet)
        main.post(soundCheck)
        main.postDelayed(soundCheck, 20_000)
        loadApps()
        shelfTry = 0
        loadShelf()
        main.removeCallbacks(advance)
        main.postDelayed(advance, ADVANCE_MS)
        maybeAskWho()
        main.postDelayed(defaultCheck, 1_500) // after the first frames
    }

    private val defaultCheck = Runnable { if (hasWindowFocus() && DefaultHome.check(this) && !overlayUp()) DefaultHome.ask(this) }

    private fun drawNote() {
        if (soundWrong) updateNote.text = "No sound over HDMI  ·  In the Zidoo's Settings > Audio, set the output to HDMI"
        else if (updateWaits) updateNote.text = "Update ready  ·  Settings > System"
        updateNote.animate().alpha(if (soundWrong || updateWaits) 1f else 0f).setDuration(400).start()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // never a screen the remote cannot move on: something is always focused
        if (hasFocus && !focusOk()) focusTop()
    }

    /** when Home came back from another app, and an OK press that began too soon after that to be meant for it */
    private var frontAt = 0L
    private var wasAway = true
    private var strayOk = false

    override fun onStop() {
        wasAway = true
        super.onStop()
    }

    /**
     * An app that closes by itself leaves the person's next OK to whatever stands here now: Frisco King started like that on 23 Dec 2026.
     * The press counts once Home has been on screen long enough to be seen; Back's release that belongs to the app before is TvActivity's.
     */
    private fun stray(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_DPAD_CENTER && event.keyCode != KeyEvent.KEYCODE_ENTER) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) strayOk = SystemClock.uptimeMillis() - frontAt < SETTLE_MS
        val s = strayOk
        if (event.action == KeyEvent.ACTION_UP) strayOk = false
        return s
    }

    override fun onPause() {
        pressed = null
        cancelTrailer()
        stopSaver()
        DiagSender.flushFrames()
        HomeUpdate.unlisten(updateSeen)
        main.removeCallbacks(soundCheck)
        main.removeCallbacks(defaultCheck)
        main.removeCallbacks(advance)
        main.removeCallbacks(shelfAgain)
        endMove()
        super.onPause()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) images?.trim()
    }

    override fun onDestroy() {
        try { unregisterReceiver(wake) } catch (_: Exception) { }
        clicks?.release()
        images?.close()
        for (e in listOf(io, net, clips, painters)) e.shutdownNow()
        super.onDestroy()
    }

    /** Home pressed while already home: back to the first app (tvOS does the same) */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (who != null) return
        // Home twice quickly: the app switcher (tvOS: the TV button twice)
        val now = SystemClock.uptimeMillis()
        val twice = now - lastHomeAt < DOUBLE_HOME_MS
        lastHomeAt = now
        if (switcher != null) { closeSwitcher(); return }
        closeTileMenu()
        closeFolder()
        closeSettings()
        if (twice) { closePanel(); endMove(); showSwitcher(); return }
        closePanel()
        endMove()
        tiles.firstOrNull()?.requestFocus()
    }

    // ---------------------------------------------------------------------------------------------------------------- who has the remote

    /** the layer on top of Home that owns the remote, or null for Home itself */
    private fun top(): android.view.ViewGroup? = who ?: tileMenu ?: switcher ?: folder ?: settings ?: panel?.view

    /** only the top layer can take focus; call after every layer change */
    private fun locks() {
        val t = top()
        fun lock(v: android.view.ViewGroup?, on: Boolean) {
            v?.descendantFocusability = if (on) android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS else android.view.ViewGroup.FOCUS_BEFORE_DESCENDANTS
        }
        lock(grid, t != null); lock(shelfBox, t != null || !fullShelf); lock(status, t != null || !onPill)
        for (l in listOf(who, tileMenu, switcher, folder, settings, panel?.view)) lock(l, l !== t)
    }

    /** focus is on something in the layer that owns the remote */
    private fun focusOk(): Boolean {
        val f = currentFocus ?: return false
        if (!f.isAttachedToWindow || !f.isShown) return false
        val t = top() ?: return f is AppTile && f in tiles || f == primary || f == secondary || onPill && f == status.button
        var v: Any? = f
        while (v is View) { if (v === t) return true; v = v.parent }
        return false
    }

    private fun focusTop() {
        val t = top()
        if (t != null) t.requestFocus()
        else if (onPill) status.button.requestFocus()
        else if (fullShelf) primary.requestFocus()
        else (tiles.getOrNull(lastFocusIndex) ?: tiles.firstOrNull())?.requestFocus()
    }

    /** a layer went away: the one under it (or Home) takes the remote at once, before the closing animation runs */
    private fun handBack() { locks(); if (!focusOk()) focusTop() }

    /** the remote is on the capsule at the top right (or was, when the Control Center opened from it) */
    private var onPill = false

    /** Up past the apps and the Top Shelf: the capsule with the time, which opens the Control Center */
    private fun toPill() {
        onPill = true
        locks()
        status.button.requestFocus()
        // its name shows where a waiting note sits: the note makes room
        updateNote.animate().translationY(pt(38f)).setDuration(200).start()
    }

    /** the remote leaves the capsule; [back] = to where it came from */
    private fun leavePill(back: Boolean) {
        if (!onPill) return
        onPill = false
        updateNote.animate().translationY(0f).setDuration(200).start()
        if (back) focusTop()
        locks()
    }

    /** one arrow press on Home itself; true when used */
    private fun arrow(k: Int): Boolean {
        val f = currentFocus
        if (onPill) { if (k == KeyEvent.KEYCODE_DPAD_DOWN) leavePill(true); return true }
        if (fullShelf) {
            val n = items.size
            pressed = null // moving on takes back an OK that has not opened anything yet
            when (k) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (f == secondary) primary.requestFocus() else if (n > 1) show((index - 1 + n) % n, 450)
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (f == primary) secondary.requestFocus() else if (n > 1) show((index + 1) % n, 450)
                KeyEvent.KEYCODE_DPAD_DOWN -> backToRow()
                KeyEvent.KEYCODE_DPAD_UP -> toPill()
            }
            return true
        }
        val i = (f as? AppTile)?.let { tiles.indexOf(it) } ?: -1
        if (i < 0) { focusTop(); return true }
        val dir = when (k) {
            KeyEvent.KEYCODE_DPAD_LEFT -> Dock.Dir.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> Dock.Dir.RIGHT
            KeyEvent.KEYCODE_DPAD_UP -> Dock.Dir.UP
            else -> Dock.Dir.DOWN
        }
        val to = Dock.neighbour(i, dir, tiles.size, cols)
        when {
            // evsiu Media has a shelf of its own to go up to; from there, and from any other app, Up is the capsule
            to == Dock.SHELF -> if (items.isNotEmpty() && showingEvsiu()) { enterFullShelf(); primary.requestFocus() } else toPill()
            to != i -> tiles[to].requestFocus()
        }
        return true
    }

    // ---------------------------------------------------------------------------------------------------------------- layout

    private fun pt(v: Float) = v * u
    private fun pti(v: Float) = (v * u).toInt()

    // Inter Medium everywhere (Fonts.kt): Apple's tvOS text styles are Medium from the big titles down to captions
    private fun medium(): Typeface = Fonts.medium(this)
    private fun display(): Typeface = Fonts.medium(this)

    private fun text(sizePt: Float, color: Int, face: Typeface = medium()) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, pt(sizePt))
        setTextColor(color)
        typeface = face
        includeFontPadding = false
    }

    private fun build() {
        root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        // the Top Shelf trailer plays under the artwork (TrailerLayer.kt); the artwork fades out over it on its first picture
        trailerHost = FrameLayout(this).apply { visibility = View.GONE; clipChildren = true }
        root.addView(trailerHost, FrameLayout.LayoutParams(-1, -1))
        trailer = TrailerLayer(this, trailerHost, trailerEvents)
        artBox = FrameLayout(this)
        artA = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        artB = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        artBox.addView(artA, FrameLayout.LayoutParams(-1, -1))
        artBox.addView(artB, FrameLayout.LayoutParams(-1, -1))
        root.addView(artBox, FrameLayout.LayoutParams(-1, -1))
        // the bottom a little darker, so the glass bar stands out on bright artwork
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0x66000000, 0x1F000000, 0x00000000))
        }, FrameLayout.LayoutParams(-1, pti(520f), Gravity.BOTTOM))
        // behind the full-screen shelf's text only: at rest the picture stays as it is
        shade = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xB3000000.toInt(), 0x59000000, 0x00000000))
            alpha = 0f
        }
        root.addView(shade, FrameLayout.LayoutParams(pti(1250f), -1))
        wallArt = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_XY }
        wall = object : FrameLayout(this) { override fun hasOverlappingRendering() = false }.apply { alpha = 0f; visibility = View.INVISIBLE; setBackgroundColor(0xFF05070C.toInt()) }
        wall.addView(wallArt, FrameLayout.LayoutParams(-1, -1))
        // dark mode's fall-off: the picture's colours at the top, a near-black that keeps a trace of them from about 60 % down
        wall.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x40000000, 0x73000000, 0xCC000000.toInt(), 0xE0000000.toInt(), 0xE0000000.toInt()))
        }, FrameLayout.LayoutParams(-1, -1))
        root.addView(wall, FrameLayout.LayoutParams(-1, -1))

        hero = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            alpha = 0f
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) {
                    val d = hero.drawable
                    val w = minOf(v.width, d?.intrinsicWidth ?: v.width); val h = minOf(v.height, d?.intrinsicHeight ?: v.height)
                    val x = (v.width - w) / 2; val y = (v.height - h) / 2
                    o.setRoundRect(x, y, x + w, y + h, if (heroLoose) 0f else w * 0.057f)
                }
            }
        }
        root.addView(hero, FrameLayout.LayoutParams(pti(HERO_W), pti(HERO_H), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = pti(HERO_Y) })

        // the shelf at rest: the title's logo at the top left, nothing else
        logoBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; alpha = 0f }
        logo = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_START; adjustViewBounds = true; maxHeight = pti(150f); maxWidth = pti(560f) }
        logoTitle = text(57f, 0xFFFFFFFF.toInt(), display()).apply { maxLines = 2; maxWidth = pti(900f); setShadowLayer(pt(14f), 0f, pt(2f), 0x80000000.toInt()) }
        logoNote = text(27f, 0xD9FFFFFF.toInt()).apply { maxWidth = pti(760f); visibility = View.GONE; setLineSpacing(pt(6f), 1f); setShadowLayer(pt(10f), 0f, pt(2f), 0x80000000.toInt()) }
        logoBox.addView(logo, LinearLayout.LayoutParams(-2, -2))
        logoBox.addView(logoTitle, LinearLayout.LayoutParams(-2, -2))
        logoBox.addView(logoNote, LinearLayout.LayoutParams(-2, -2).apply { topMargin = pti(18f) })
        root.addView(logoBox, FrameLayout.LayoutParams(-2, -2).apply { leftMargin = pti(SIDE); topMargin = pti(78f) })
        hint = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; alpha = 0f }
        hint.addView(ImageView(this).apply { setImageResource(R.drawable.g_chevron); rotation = -90f; imageTintList = android.content.res.ColorStateList.valueOf(0xF2FFFFFF.toInt()) }, LinearLayout.LayoutParams(pti(24f), pti(24f)))
        hint.addView(text(21f, 0xF2FFFFFF.toInt()).apply { text = "Press up for full screen"; halo(u) }, LinearLayout.LayoutParams(-2, -2))
        root.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        // the shelf full screen: caption, logo (or title), facts, badges, buttons, page dots
        shelfBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; alpha = 0f; visibility = View.INVISIBLE }
        caption = text(25f, 0xD9FFFFFF.toInt()).apply { halo(u) }
        shelfLogo = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_START; adjustViewBounds = true; maxHeight = pti(190f); maxWidth = pti(LOGO_W) }
        title = text(76f, 0xFFFFFFFF.toInt(), display()).apply { maxLines = 2; maxWidth = pti(900f); halo(u) }
        meta = text(27f, 0xF2FFFFFF.toInt()).apply { halo(u) }
        badges = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        primary = pill("Resume")
        secondary = pill("More info")
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false }
        buttons.addView(primary, LinearLayout.LayoutParams(-2, pti(66f)))
        buttons.addView(secondary, LinearLayout.LayoutParams(-2, pti(66f)).apply { leftMargin = pti(24f) })
        dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        about = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        shelfBox.addView(about, LinearLayout.LayoutParams(-2, -2))
        about.addView(caption, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = pti(16f) })
        about.addView(shelfLogo, LinearLayout.LayoutParams(-2, -2))
        about.addView(title, LinearLayout.LayoutParams(-2, -2))
        about.addView(meta, LinearLayout.LayoutParams(-2, -2).apply { topMargin = pti(22f) })
        about.addView(badges, LinearLayout.LayoutParams(-2, -2).apply { topMargin = pti(14f) })
        shelfBox.addView(buttons, LinearLayout.LayoutParams(-2, -2).apply { topMargin = pti(30f) })
        root.addView(shelfBox, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { leftMargin = pti(SIDE); bottomMargin = pti(110f) })
        // page dots: centred at the bottom of the screen
        dots.alpha = 0f
        root.addView(dots, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = pti(48f) })

        primary.id = View.generateViewId()
        secondary.id = View.generateViewId()
        primary.setOnClickListener { press(play = true) }
        secondary.setOnClickListener { press(play = false) }

        // the app grid; its first row sits on the glass shelf
        // fades as separate pieces: nothing in it overlaps, and a full-size layer per frame at 4K is what made it stutter
        grid = object : FrameLayout(this) { override fun hasOverlappingRendering() = false }.apply { clipChildren = false; clipToPadding = false }
        dockGlass = GlassView(this, backdrop, pt(59f))
        grid.addView(dockGlass, FrameLayout.LayoutParams(1, 1))
        root.addView(grid, FrameLayout.LayoutParams(-1, 1))
        placeGrid()
        root.clipChildren = false
        label = text(25f, 0xFFFFFFFF.toInt()).apply { alpha = 0f; setShadowLayer(pt(8f), 0f, pt(2f), 0x99000000.toInt()) }
        grid.addView(label, FrameLayout.LayoutParams(-2, -2))
        // a quiet note when evsiu Home has an update waiting (HomeUpdate.kt); Settings > System installs it
        updateNote = GlassLabel(this, backdrop, u, 23f, 22f, 48f, button = false).apply { text = "Update ready  ·  Settings > System"; alpha = 0f }
        root.addView(updateNote, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = pti(136f); rightMargin = pti(BAR_SIDE) })
        status = StatusPill(this, backdrop, u) { openPanel() }
        root.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = pti(54f); rightMargin = pti(BAR_SIDE) })
        showShelfText(null)
    }

    /** the bar's and the grid's places for the current app size */
    private fun placeGrid() {
        dockGlass.layoutParams = FrameLayout.LayoutParams(pti(1920f - 2 * BAR_SIDE), pti(iconH + 2 * BAR_PAD)).apply { leftMargin = pti(BAR_SIDE); topMargin = pti(-BAR_PAD) }
        grid.layoutParams = FrameLayout.LayoutParams(-1, pti(((apps.size + cols - 1) / cols).coerceAtLeast(1) * (iconH + ROW_GAP))).apply { topMargin = pti(rowTop) }
        (hint.layoutParams as FrameLayout.LayoutParams).topMargin = pti(rowTop - BAR_PAD - 62f)
        hint.requestLayout()
    }

    /** Settings > App size changed: the same screen with the other tiles */
    private fun resized() {
        measures()
        placeGrid()
        row = 0
        grid.translationY = 0f
        buildTiles()
        paint()
        chrome()
    }

    /**
     * Which of the pieces around the apps show right now: the one place that decides it, called after every change. What goes, goes at once
     * ([GONE_MS]); what comes takes [ms], so a logo never stays behind over the next picture.
     */
    private fun chrome(ms: Long = 260) {
        fun to(v: View, on: Boolean) { v.animate().alpha(if (on) 1f else 0f).setDuration(if (on) ms else minOf(ms, GONE_MS)).start() }
        val rest = row == 0 && !fullShelf
        val shelf = rest && showingEvsiu()
        to(logoBox, shelf && textReady)
        to(about, textReady)
        to(hero, rest && !showingEvsiu() && heroPkg == focusedApp?.pkg && panel == null)
        to(hint, shelf && items.isNotEmpty() && !dockAway && panel == null && tileMenu == null)
        to(status, row == 0 && !dockAway && panel == null) // over the full shelf too: Up leads to it
        to(shade, fullShelf)
        to(dots, fullShelf && items.size > 1)
        // a running preview shows through the glass by itself; the soft copy of the artwork would hide it
        status.glass.through(if (preview) 0f else 1f, 500)
        for (b in listOf(primary, secondary)) b.glass.through(if (preview) 0f else 1f, 500)
        dockGlass.through(if (row == 0 && !preview) 1f else 0f, 420)
    }

    /** the preview's picture is on the screen */
    private var preview = false

    private fun pill(t: String) = GlassLabel(this, backdrop, u, 29f, 40f, 66f, button = true).apply { text = t }

    // ---------------------------------------------------------------------------------------------------------------- apps

    @Volatile private var appsLoading = false

    /** the installed apps, read off the main thread; the tiles stand at once and their pictures come up as each is ready ([paint]) */
    private fun loadApps() {
        if (appsLoading) return
        appsLoading = true
        io.execute {
            val t0 = SystemClock.uptimeMillis()
            val found = try { readApps() } catch (e: Exception) { DiagSender.send(com.evsiu.home.core.Diag.KIND_NOTE, mapOf("where" to "loadApps", "error" to e.toString())); null }
            val ms = SystemClock.uptimeMillis() - t0
            main.post {
                appsLoading = false
                if (isFinishing || found == null) return@post
                if (ms > 1500) DiagSender.send(com.evsiu.home.core.Diag.KIND_NOTE, mapOf("where" to "loadApps", "ms" to ms, "apps" to found.size))
                installed = found
                if (Demo.apps(this) == null && prefs.known != found) prefs.known = found
                // once, on a box nobody has arranged yet: its helper apps start out in one folder
                if (!prefs.tidied) {
                    prefs.tidied = true
                    if (prefs.order.isEmpty() && prefs.folders == null) Folders.starter(found).takeIf { it.isNotEmpty() }?.let { prefs.folders = Folders.encode(it) }
                }
                val list = arranged()
                if (list != apps || tiles.isEmpty()) { apps = list; buildTiles() }
                paint()
            }
        }
    }

    /** the grid's entries: folders made, in the person's order, without the hidden ones */
    private fun arranged(): List<AppEntry> = Dock.arrange(Folders.grid(installed, Folders.parse(prefs.folders)), prefs.order, prefs.hidden)

    /** what each finished picture was made from: only a tile whose app, size or look changed is drawn again */
    private val painted = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** draws the tiles that have no (or an old) picture, first row first, off the main thread */
    private fun paint() {
        val inst = installed
        val folders = Folders.parse(prefs.folders)
        val glyphs = TileLooks.assign(inst)
        val w = pti(iconW); val h = pti(iconH)
        fun one(a: AppEntry): TileArt? {
            val sig = "${glyphs[a.pkg]} ${TileCache.name(this, a.pkg, w, h)}"
            tileArt[a.pkg]?.let { if (painted[a.pkg] == sig) return it }
            return try { TileArt.make(this, a.pkg, a.label, glyphs[a.pkg], w, h).also { tileArt[a.pkg] = it; painted[a.pkg] = sig } } catch (e: Exception) {
                DiagSender.send(com.evsiu.home.core.Diag.KIND_NOTE, mapOf("where" to "tileArt", "pkg" to a.pkg, "error" to e.toString())); null
            } catch (_: OutOfMemoryError) { null }
        }
        for (a in apps) painters.execute {
            val had = tileArt[a.pkg]
            val now = if (Folders.isFolder(a.pkg)) {
                val inside = folders.firstOrNull { Folders.PREFIX + it.id == a.pkg }?.let { Folders.contents(it, inst) }.orEmpty()
                val kids = inside.mapNotNull { one(it) }
                val sig = "$w " + inside.joinToString { painted[it.pkg].orEmpty() }
                if (had != null && painted[a.pkg] == sig) had
                else try { TileArt.folder(kids, w, h).also { tileArt[a.pkg] = it; painted[a.pkg] = sig } } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
            } else one(a)
            if (now != null && now !== had) main.post {
                if (isFinishing) return@post
                tiles.firstOrNull { it.app.pkg == a.pkg }?.setArt(now, fade = had == null)
                if (focusedApp?.pkg == a.pkg || (isEvsiu(a.pkg) && items.isEmpty() && showingEvsiu())) { main.removeCallbacks(appArt); main.post(appArt) }
            }
        }
    }

    private fun readApps(): List<AppEntry> {
        val pm = packageManager
        val found = LinkedHashMap<String, AppEntry>()
        Demo.apps(this)?.let { return it }
        for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val q = Intent(Intent.ACTION_MAIN).addCategory(cat)
            val list = try { pm.queryIntentActivities(q, 0) } catch (_: Exception) { emptyList() }
            for (ri in list) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg == packageName || found.containsKey(pkg)) continue
                found[pkg] = AppEntry(pkg, ri.loadLabel(pm).toString())
            }
        }
        // other home screens (the Zidoo's own) as tiles too, so the box's original home is always one press away
        val homes = try { pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0) } catch (_: Exception) { emptyList() }
        for (ri in homes) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (isEvsiu(pkg) || pkg == packageName || found.containsKey(pkg) || pkg in Dock.SETTINGS) continue
            found[pkg] = AppEntry(pkg, Dock.homeLabel(pkg, ri.loadLabel(pm).toString()))
        }
        return found.values.toList()
    }

    private val tileArt = java.util.concurrent.ConcurrentHashMap<String, TileArt>()
    /** every launchable app on the box, folders or not (readApps) */
    @Volatile private var installed: List<AppEntry> = emptyList()

    private fun buildTiles() {
        val had = (currentFocus as? AppTile)?.app?.pkg ?: tiles.getOrNull(lastFocusIndex)?.app?.pkg
        val onHome = top() == null && !fullShelf && !onPill
        val at = lastFocusIndex
        // nothing on Home may catch focus while its tiles are replaced (it hopped from tile to tile as they went, and ended on the last)
        grid.descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        shelfBox.descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        tiles.forEach { grid.removeView(it) }
        tiles.clear()
        for ((i, a) in apps.withIndex()) {
            val t = AppTile(this, a, tileArt[a.pkg], pt(iconW * 0.075f))
            t.setOnClickListener { if (moving == t) endMove() else if (moving == null) launch(a) }
            t.setOnLongClickListener { openTileMenu(t); true }
            t.onFocusChangeListener = View.OnFocusChangeListener { v, has -> tileFocus(v as AppTile, has) }
            grid.addView(t, cell(i))
            tiles += t
        }
        placeGrid()
        label.bringToFront()
        // its tile went (into a folder, hidden): the one that took its place
        lastFocusIndex = tiles.indexOfFirst { it.app.pkg == had }.takeIf { it >= 0 } ?: at.coerceIn(0, (tiles.size - 1).coerceAtLeast(0))
        locks()
        if (onHome) tiles.getOrNull(lastFocusIndex)?.requestFocus()
    }

    private fun cellX(i: Int) = pti(SIDE + (i % cols) * (iconW + GAP))
    private fun cellY(i: Int) = pti((i / cols) * (iconH + ROW_GAP))
    /** cell [i] of the grid, as a real layout place: focus search, touch and shadows all agree on where the tile is */
    private fun cell(i: Int) = FrameLayout.LayoutParams(pti(iconW), pti(iconH)).apply { leftMargin = cellX(i); topMargin = cellY(i) }

    /** after a move: every tile takes its new cell and slides there from the old one */
    private fun place() {
        for ((i, t) in tiles.withIndex()) {
            val p = t.layoutParams as FrameLayout.LayoutParams
            if (p.leftMargin == cellX(i) && p.topMargin == cellY(i)) continue
            val dx = p.leftMargin + t.translationX - cellX(i)
            val dy = p.topMargin + t.translationY - cellY(i)
            t.layoutParams = cell(i)
            t.slideFrom(dx, dy)
        }
    }

    private var lastFocusIndex = 0

    private fun tileFocus(t: AppTile, has: Boolean) {
        val i = tiles.indexOf(t)
        if (!has) { if (t !== menuFrom) t.focusChanged(false, 0); return } // the tile under its open menu stays lifted
        val dir = when {
            i == lastFocusIndex + 1 -> -1
            i == lastFocusIndex - 1 -> 1
            else -> 0
        }
        leavePill(false)
        lastFocusIndex = i
        t.focusChanged(true, dir)
        if (fullShelf) leaveFullShelf()
        val r = i / cols
        if (r != row) scrollTo(r)
        name(t, i)
        light(t, i)
        // the picture behind belongs to the bar's apps; in the rows below it stays the one they were opened from
        if (r == 0 && focusedApp?.pkg != t.app.pkg) {
            focusedApp = t.app
            if (isEvsiu(t.app.pkg)) show(index.coerceAtMost((items.size - 1).coerceAtLeast(0)), 500) else showApp(t)
        }
    }

    /** the focused app's colour falls on the bar it stands on, and glides along with the remote */
    private fun light(t: AppTile, i: Int) =
        dockGlass.glow(if (i < cols) pt(SIDE - BAR_SIDE + i * (iconW + GAP) + iconW / 2) else null, tileArt[t.app.pkg]?.frost?.tint ?: -1)

    /** the name under the focused tile; the apps on the glass bar show none */
    private fun name(t: AppTile, i: Int) {
        if (i < cols) { label.animate().alpha(0f).setDuration(120).start(); return }
        label.text = t.app.label
        label.measure(0, 0)
        label.translationX = cellX(i) + (pti(iconW) - label.measuredWidth) / 2f
        label.translationY = cellY(i) + pt(iconH * (1f + (TileArt.GROW - 1f) / 2) + 18f) // clear of the grown tile
        label.animate().alpha(1f).setDuration(180).start()
    }

    /** row [r] has the remote: the bar rests at the bottom for the first, and rides up with the grid for the others */
    private fun scrollTo(r: Int) {
        row = r
        if (r > 0) cancelTrailer()
        val rows = (tiles.size + cols - 1) / cols
        val fit = ((1080f - GRID_TOP) / (iconH + ROW_GAP)).toInt() // whole rows on the scrolled screen
        val head = (r - 1).coerceIn(0, (rows - fit).coerceAtLeast(0)) // the row above the focused one stays in sight
        val shift = if (r == 0) 0f else -pt(rowTop - GRID_TOP + head * (iconH + ROW_GAP))
        grid.animate().translationY(shift).setDuration(420).setInterpolator(spring).start()
        wall.visibility = View.VISIBLE
        wall.animate().alpha(if (r == 0) 0f else 1f).setDuration(420).withEndAction { if (row == 0) wall.visibility = View.INVISIBLE }.start()
        chrome()
    }

    private fun launch(a: AppEntry) {
        if (Folders.isFolder(a.pkg)) { openFolder(a); return }
        if (a.pkg in Dock.SETTINGS) { openSettings(); return } // our own page; the box's is its last row
        // a Who's watching pick evsiu Media hasn't had yet goes with this launch (it signs that profile in, then shows Home)
        prefs.recents = Dock.recent(prefs.recents, a.pkg)
        if (isEvsiu(a.pkg)) prefs.pendingWho?.let { pick ->
            cancelTrailer()
            if (media.open(WhoIsWatching.wrap(null, pick)!!)) { prefs.pendingWho = null; return }
        }
        val pm = packageManager
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(a.pkg)
        val i = home.takeIf { a.label == Dock.ZIDOO_HOME && it.resolveActivity(pm) != null } // the box's own home screen, not a settings page of its package
            ?: pm.getLeanbackLaunchIntentForPackage(a.pkg) ?: pm.getLaunchIntentForPackage(a.pkg)
            ?: home.takeIf { it.resolveActivity(pm) != null }
            ?: return
        cancelTrailer()
        try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
    }

    // ---------------------------------------------------------------------------------------------------------------- move mode

    private fun startMove(t: AppTile) {
        endMove()
        moving = t
        wiggle = ObjectAnimator.ofFloat(t, View.ROTATION, -1.2f, 1.2f).apply {
            duration = 140; repeatMode = android.animation.ValueAnimator.REVERSE; repeatCount = android.animation.ValueAnimator.INFINITE; start()
        }
    }

    private fun endMove() {
        wiggle?.cancel(); wiggle = null
        moving?.rotation = 0f
        if (moving != null) prefs.order = apps.map { it.pkg }
        moving?.let { name(it, tiles.indexOf(it)) }
        moving = null
    }

    private fun moveBy(step: Int): Boolean {
        val t = moving ?: return false
        val from = tiles.indexOf(t)
        val to = (from + step).coerceIn(0, tiles.size - 1)
        if (to == from) return true
        val order = Dock.move(apps, from, to)
        apps = order.mapNotNull { p -> apps.firstOrNull { it.pkg == p } }
        tiles.removeAt(from); tiles.add(to, t)
        lastFocusIndex = to
        place()
        val r = to / cols
        if (r != row) scrollTo(r)
        label.animate().alpha(0f).setDuration(120).start()
        return true
    }

    // ---------------------------------------------------------------------------------------------------------------- shelf

    private fun isEvsiu(pkg: String) = pkg.startsWith("com.evsiu.cinema")
    private fun showingEvsiu() = focusedApp?.let { isEvsiu(it.pkg) } ?: true

    private fun allowed(url: String): Boolean {
        val s = server ?: return false
        return url.startsWith("$s/")
    }

    /** how the shelf is doing when it has nothing to show */
    private enum class Lack { NONE, SIGNED_OUT, UNREACHABLE }
    private var lack = Lack.NONE
    private var shelfTry = 0
    private val shelfAgain = Runnable { loadShelf() }
    private val shelfFile by lazy { java.io.File(filesDir, "shelf") }

    /** the shelf as it was last time (net thread): there at once, also while the network is still coming up after a power-on */
    private fun savedShelf() {
        val text = try { shelfFile.takeIf { it.exists() }?.readText() } catch (_: Exception) { null } ?: return
        val (from, list) = Shelf.unpack(text) ?: return
        if (server == null) server = from
        main.post { if (!isFinishing && items.isEmpty() && lack != Lack.SIGNED_OUT) take(list) }
    }

    private fun take(list: List<ShelfItem>) {
        val at = Shelf.keep(items.getOrNull(index), index, list, hold = fullShelf)
        items = at.first
        index = at.second
        list.take(3).forEach { images?.loadArt(it.backdrop) { }; it.logo?.let { l -> images?.load(l, pti(LOGO_W)) { } } } // warm the next pictures
        if (showingEvsiu()) show(index, 500)
        chrome()
    }

    private fun loadShelf() {
        main.removeCallbacks(shelfAgain)
        net.execute {
            // evsiu Media's server and signed-in profile (MediaLink)
            val cfg = media.config()
            val at = cfg?.server
            var list: List<ShelfItem>? = null
            var why = if (cfg != null && at == null) Lack.SIGNED_OUT else Lack.UNREACHABLE
            if (at != null) {
                server = at
                main.post { if (!isFinishing) HomeUpdate.check(this, at, force = false) } // at most every ~6 h
                try {
                    val r = Http.home(at, cfg.session)
                    if (r.body != null) list = Shelf.parse(r.body, at)
                    else if (r.code == 401 || r.code == 403) why = Lack.SIGNED_OUT
                } catch (_: Exception) { }
            }
            val got = list
            try {
                if (got != null) shelfFile.writeText(Shelf.pack(at!!, got)) else if (why == Lack.SIGNED_OUT) shelfFile.delete()
            } catch (_: Exception) { }
            if (got != null && at != null) profile(at, cfg?.session)
            main.post {
                if (isFinishing) return@post
                if (got != null) { lack = Lack.NONE; shelfTry = 0; take(got); return@post }
                lack = why
                if (why == Lack.SIGNED_OUT && items.isNotEmpty()) items = emptyList()
                // the network after a power-on, or a server restart: again soon, then once a minute while Home is on screen
                val wait = RETRY_S[shelfTry.coerceAtMost(RETRY_S.size - 1)] * 1000L
                shelfTry++
                if (hasWindowFocus() || shelfTry < RETRY_S.size) main.postDelayed(shelfAgain, wait)
                if (items.isEmpty() && showingEvsiu()) show(0, 500)
            }
        }
    }

    /** who is watching, for the capsule at the top right (net thread) */
    private fun profile(at: String, session: String?) {
        val people = Http.people(at, session) ?: return
        val id = prefs.pendingWho ?: prefs.lastWho
        val p = people.firstOrNull { it.id == id } ?: people.singleOrNull()
        main.post { if (!isFinishing) status.person(p, images) }
    }

    /** the title whose logo and facts stand on the screen, and whether they may show (not while the picture changes) */
    private var textOf: ShelfItem? = null
    private var textReady = true
    private var turn = 0

    /** OK on Play (true) or More info (false) while the next title was still coming in: it opens once that title can be read */
    private var pressed: Boolean? = null

    /** the buttons open the title that stands on the screen, never one that has not appeared yet */
    private fun press(play: Boolean) {
        if (!textReady) { pressed = play; return }
        textOf?.let { open(it, play) }
    }

    /** shows shelf item [i]: its logo goes, the art cross-fades, the glass follows, and the new logo comes with the new picture */
    private fun show(i: Int, fadeMs: Long) {
        val it = items.getOrNull(i)
        index = i
        val n = ++turn
        cancelTrailer()
        if (it == null) {
            // nothing to show yet, signed out, or no answer: evsiu Media's own colours and a line that says why, never a black screen
            textOf = null
            textReady = true
            showShelfText(null)
            main.removeCallbacks(appArt)
            main.post(appArt)
            chrome()
            return
        }
        scheduleTrailer(it)
        main.removeCallbacks(appArt)
        val old = textOf
        textReady = old == it
        chrome()
        val since = SystemClock.uptimeMillis()
        fun words() {
            if (n != turn || textReady) return
            textOf = it
            textReady = true
            showShelfText(it)
            chrome(fadeMs.coerceAtMost(400))
            pressed?.let { play -> pressed = null; if (fullShelf && top() == null) open(it, play) }
        }
        // the last title's logo has left before this one takes its place
        fun wordsSoon() { val wait = if (old == null) 0L else GONE_MS - (SystemClock.uptimeMillis() - since); if (wait <= 0) words() else main.postDelayed({ words() }, wait) }
        images?.loadArt(it.backdrop) { p -> if (n == turn && showingEvsiu()) { setArt(p?.bitmap, p?.frost, fadeMs); wordsSoon() } }
        if (!textReady) main.postDelayed({ words() }, SLOW_ART_MS)
        // warm the next one
        items.getOrNull(i + 1)?.let { x -> images?.loadArt(x.backdrop) { }; x.logo?.let { l -> images?.load(l, pti(LOGO_W)) { } } }
    }

    private fun showApp(t: AppTile) {
        cancelTrailer()
        chrome()
        // the picture behind waits until the remote rests: running along a row changes only the tiles
        main.removeCallbacks(appArt)
        main.postDelayed(appArt, APP_ART_MS)
    }

    /** the focused app's own colours as a big soft picture (tvOS shows the app's shelf) */
    private val appArt = Runnable {
        val a = focusedApp ?: apps.firstOrNull { isEvsiu(it.pkg) } ?: return@Runnable
        if (!isEvsiu(a.pkg) || items.isEmpty()) tileArt[a.pkg]?.frost?.let { setArt(it.picture, it, 340) }
        if (!isEvsiu(a.pkg)) loadHero(a)
    }

    /** draws the app's mark for the screen above the bar, off the main thread; only the app the remote rests on */
    private fun loadHero(a: AppEntry) {
        if (heroPkg == a.pkg && !Folders.isFolder(a.pkg)) { chrome(); return } // a folder's picture follows what is in it
        val inst = installed
        val folders = prefs.folders
        io.execute {
            if (focusedApp?.pkg != a.pkg) return@execute
            val got = try {
                if (Folders.isFolder(a.pkg)) {
                    val inside = Folders.parse(folders).firstOrNull { Folders.PREFIX + it.id == a.pkg }?.let { Folders.contents(it, inst) }.orEmpty()
                    TileArt.folder(inside.mapNotNull { tileArt[it.pkg] }, pti(HERO_W / TileArt.GROW), pti(HERO_H / TileArt.GROW)).back to false
                } else TileArt.hero(this, a.pkg, a.label, TileLooks.assign(inst)[a.pkg], pti(HERO_W), pti(HERO_H))
            } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } ?: return@execute
            main.post {
                if (isFinishing || focusedApp?.pkg != a.pkg) return@post
                heroPkg = a.pkg
                heroLoose = got.second
                hero.setImageBitmap(got.first)
                // a loose mark has air around it in its picture; a whole picture fills it, so it stands a little smaller
                val s = if (heroLoose) 1f else 0.72f
                hero.animate().cancel()
                hero.invalidateOutline()
                hero.scaleX = s * 0.95f; hero.scaleY = s * 0.95f
                hero.alpha = 0f
                hero.animate().scaleX(s).scaleY(s).setDuration(420).setInterpolator(spring).start()
                chrome(300)
            }
        }
    }

    private var artFading = false
    private var artNext: Triple<Bitmap?, Frost?, Long>? = null

    /** cross-fades to [b]: the picture on top fades over a full one below, so the screen never dips darker in between */
    private fun setArt(b: Bitmap?, frost: Frost?, fadeMs: Long) {
        if (artFading) {
            // already out of date: the change under way finishes quickly and this one follows
            artNext = Triple(b, frost, fadeMs)
            artB.animate().alpha(if (artFront) 0f else 1f).setDuration(HURRY_MS).withEndAction(artDone).start()
            backdrop.hurry(HURRY_MS)
            return
        }
        backdrop.set(frost, fadeMs)
        wallArt.setImageBitmap(frost?.wall)
        val toB = artFront
        val into = if (toB) artB else artA
        val outOf = if (toB) artA else artB
        into.setImageDrawable(b?.let { BitmapDrawable(resources, it) })
        into.visibility = View.VISIBLE
        artFront = !artFront
        artFading = true
        // artB lies over artA: it fades in over it, or away from it
        if (toB) { artB.alpha = 0f; artB.animate().alpha(1f).setDuration(fadeMs).withEndAction(artDone).start() }
        else { artA.alpha = 1f; artB.animate().alpha(0f).setDuration(fadeMs).withEndAction(artDone).start() }
    }

    private val artDone = Runnable {
        artFading = false
        val outOf = if (artFront) artB else artA
        outOf.visibility = View.INVISIBLE
        outOf.setImageDrawable(null)
        artNext?.let { n -> artNext = null; setArt(n.first, n.second, n.third) }
    }

    private fun showShelfText(it: ShelfItem?) {
        logo.setImageDrawable(null); logo.visibility = View.GONE
        shelfLogo.setImageDrawable(null); shelfLogo.visibility = View.GONE
        val note = if (it != null) null else when (lack) {
            Lack.NONE -> null
            Lack.SIGNED_OUT -> "Open evsiu Media and sign in to see your films and shows here."
            Lack.UNREACHABLE -> "Your films and shows can't be reached right now. They come back here on their own."
        }
        logoNote.text = note
        logoNote.visibility = if (note == null) View.GONE else View.VISIBLE
        logoTitle.text = it?.title ?: if (note != null) "evsiu Media" else ""
        logoTitle.visibility = View.VISIBLE
        logoTitle.alpha = 1f; title.alpha = 1f
        if (it == null) return
        caption.text = it.caption
        title.text = it.title
        title.visibility = View.VISIBLE
        it.logo?.let { url ->
            // the typed title only shows when the logo cannot be had (or takes its time): no flash of one before the other
            var late = false
            val typed = Runnable { late = true; if (textOf == it) { logoTitle.alpha = 1f; title.alpha = 1f } }
            logoTitle.alpha = 0f; title.alpha = 0f
            main.postDelayed(typed, SLOW_LOGO_MS)
            images?.load(url, pti(LOGO_W)) { b ->
                main.removeCallbacks(typed)
                if (textOf != it) return@load
                if (b == null) { if (!late) typed.run(); return@load }
                logo.setImageBitmap(b); logo.visibility = View.VISIBLE; logoTitle.visibility = View.GONE
                shelfLogo.setImageBitmap(b); shelfLogo.visibility = View.VISIBLE; title.visibility = View.GONE
            }
        }
        val facts = ArrayList<String>()
        it.episodeLine?.let { e -> facts += e }
        it.year?.let { y -> if (it.episodeLine == null) facts += y.toString() }
        (Shelf.left(it.runtimeMin, it.progress) ?: it.runtimeMin?.let { m -> if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min" })?.let { s -> facts += s }
        meta.text = facts.joinToString("  ·  ")
        badges.removeAllViews()
        for (b in Badges.order(it.badges)) {
            badges.addView(text(19f, 0xE6FFFFFF.toInt()).apply {
                text = b
                setPadding(pti(10f), pti(5f), pti(10f), pti(5f))
                background = GradientDrawable().apply { cornerRadius = pt(6f); setColor(0x59000000); setStroke(maxOf(1, pti(1.5f)), 0x99FFFFFF.toInt()) }
            }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = pti(10f) })
        }
        primary.text = if ((it.progress ?: 0.0) > 0.0) "Resume" else "Play"
        primary.contentDescription = primary.text
        dots.removeAllViews()
        if (items.size > 1) for (k in items.indices) {
            dots.addView(View(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (k == index) 0xFFFFFFFF.toInt() else 0x66FFFFFF) }
            }, LinearLayout.LayoutParams(pti(10f), pti(10f)).apply { rightMargin = pti(12f) })
        }
    }

    private fun enterFullShelf() {
        if (fullShelf) return
        fullShelf = true
        if (focusedApp?.let { isEvsiu(it.pkg) } != true) {
            focusedApp = apps.firstOrNull { isEvsiu(it.pkg) }
            show(index, 400)
        }
        grid.animate().translationY(pt(420f)).alpha(0f).setDuration(420).setInterpolator(spring).start()
        shelfBox.visibility = View.VISIBLE
        shelfBox.translationY = pt(70f)
        shelfBox.animate().alpha(1f).translationY(0f).setDuration(420).setInterpolator(spring).withEndAction(null).start()
        locks()
        chrome()
    }

    private fun leaveFullShelf() {
        fullShelf = false
        grid.animate().translationY(0f).alpha(1f).setDuration(380).setInterpolator(spring).start()
        shelfBox.animate().alpha(0f).translationY(pt(70f)).setDuration(260).setInterpolator(spring).withEndAction { if (!fullShelf) shelfBox.visibility = View.INVISIBLE }.start()
        locks()
        chrome()
    }

    private fun open(it: ShelfItem, play: Boolean) {
        cancelTrailer()
        val uri = if (play) "evsiu://play/${it.id}" else "evsiu://title/${it.kind}/${it.id}"
        media.pkg?.let { p -> prefs.recents = Dock.recent(prefs.recents, p) }
        Demo.opened(this, uri)
        val pick = prefs.pendingWho
        if (media.open(WhoIsWatching.wrap(uri, pick)!!) && pick != null) prefs.pendingWho = null
    }

    // ---------------------------------------------------------------------------------------------------------------- keys

    @android.annotation.SuppressLint("GestureBackNavigation") // Back itself goes to TvActivity (OnBackInvokedCallback on API 33+)
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        lastKey = System.currentTimeMillis()
        // the screensaver: any key only wakes the screen (tvOS), it never also acts on what is underneath
        if (saver != null) { if (event.action == KeyEvent.ACTION_UP) stopSaver(); return true }
        if (stray(event)) return true
        // Who's watching takes the remote until a profile is picked (or Back keeps the current one)
        val arrow = event.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT
        if (event.action == KeyEvent.ACTION_DOWN && (arrow || event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER) && !focusOk() && moving == null) { focusTop(); return true }
        if (overlayUp() && event.keyCode != KeyEvent.KEYCODE_BACK) {
            if (event.keyCode == KeyEvent.KEYCODE_MENU || event.keyCode == KeyEvent.KEYCODE_SETTINGS) return true
            return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN) DiagSender.onKey(if (panel != null) "home-control" else if (fullShelf) "home-shelf" else "home")
        val k = event.keyCode
        if (k == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event) // TvActivity: onBack (predictive back on API 33+)
        if (event.action == KeyEvent.ACTION_DOWN) {
            // the trailer slid the app row away: the first press only brings it back (the trailer keeps playing)
            if (dockAway) { dockBack(); return true }
            panel?.let { p -> if (p.key(event)) return true }
            if (moving != null) {
                when (k) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> return moveBy(-1)
                    KeyEvent.KEYCODE_DPAD_RIGHT -> return moveBy(1)
                    KeyEvent.KEYCODE_DPAD_UP -> return moveBy(-cols)
                    KeyEvent.KEYCODE_DPAD_DOWN -> return moveBy(cols)
                }
            }
            if (k == KeyEvent.KEYCODE_MENU || k == KeyEvent.KEYCODE_SETTINGS) { openPanel(); return true }
            if (arrow && panel == null) return arrow(k)
        }
        return super.dispatchKeyEvent(event)
    }

    /** Back on Home never leaves the home screen: it closes what is open, else returns to the first row */
    override fun onBack() {
        lastKey = System.currentTimeMillis()
        val p = panel
        when {
            who != null -> closeWho()
            switcher != null -> closeSwitcher()
            tileMenu != null -> closeTileMenu()
            folder != null -> closeFolder()
            dockAway -> dockBack()
            settings != null -> if (settings?.back() == false) closeSettings()
            p != null -> closePanel()
            moving != null -> endMove()
            onPill -> leavePill(true)
            fullShelf -> backToRow()
            row > 0 -> tiles.firstOrNull()?.requestFocus()
        }
    }

    private fun backToRow() {
        if (fullShelf) leaveFullShelf()
        (tiles.firstOrNull { isEvsiu(it.app.pkg) } ?: tiles.firstOrNull())?.requestFocus()
    }

    // ---------------------------------------------------------------------------------------------------------------- screensaver

    /** evsiu Home's own screensaver (ScreenSaverView.kt), after HomePrefs.saverMin without a key, for firmware that never starts one */
    private var saver: ScreenSaverView? = null

    private fun startSaver() {
        if (saver != null || isFinishing) return
        cancelTrailer()
        val v = ScreenSaverView(this, media).apply { alpha = 0f }
        saver = v
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        v.animate().alpha(1f).setDuration(1500).start()
        v.start()
        DiagSender.screen = "home-saver"
    }

    private fun stopSaver() {
        val v = saver ?: return
        saver = null
        lastKey = System.currentTimeMillis()
        v.stop()
        v.animate().alpha(0f).setDuration(350).withEndAction { root.removeView(v) }.start()
        DiagSender.screen = "home"
        if (showingEvsiu() && row == 0) items.getOrNull(index)?.let { scheduleTrailer(it) }
    }

    // ---------------------------------------------------------------------------------------------------------------- Top Shelf trailer

    /** the title whose trailer is being looked up / waited for (null = none) */
    private var trailerFor: ShelfItem? = null
    private var trailerSeq = 0
    private var dockAway = false
    private val vp9 by lazy { TrailerLayer.vp9Max() }
    private val startTrailer = Runnable { trailerFor?.let { fetchTrailer(it, trailerSeq) } }
    private val dockAwayRun = Runnable {
        if (trailer.playing && !fullShelf && row == 0 && panel == null && moving == null && System.currentTimeMillis() - lastKey >= Trailer.DOCK_AWAY_MS) {
            dockAway = true
            chrome(520)
            grid.animate().translationY(pt(420f)).alpha(0f).setDuration(520).setInterpolator(spring).start()
        }
    }

    private fun trailerAllowed(): Boolean =
        !isFinishing && hasWindowFocus() && showingEvsiu() && row == 0 && panel == null && moving == null && !overlayUp() &&
            System.currentTimeMillis() - lastKey < Trailer.UNATTENDED_MS && server != null

    private fun scheduleTrailer(it: ShelfItem) {
        trailerFor = it
        trailerSeq++
        main.removeCallbacks(startTrailer)
        main.postDelayed(startTrailer, Trailer.DELAY_MS)
    }

    private fun cancelTrailer() {
        trailerSeq++
        trailerFor = null
        main.removeCallbacks(startTrailer)
        main.removeCallbacks(dockAwayRun)
        trailer.stop()
        if (dockAway) dockBack()
    }

    private fun fetchTrailer(it: ShelfItem, seq: Int) {
        if (!trailerAllowed()) { if (seq == trailerSeq) trailerFor = null; return }
        val h = TrailerLayer.screenHeight(this).takeIf { it > 0 } ?: 2160
        clips.execute {
            val cfg = media.config()
            val srv = cfg?.server ?: return@execute
            var st: Trailer.Status = Trailer.Status.None
            for (n in 0..Trailer.RETRIES) {
                if (seq != trailerSeq) return@execute
                st = try {
                    Http.get(srv + Trailer.statusPath(it.kind, it.id, h, vp9), cfg.session).body?.let { b -> Trailer.parse(b, srv) } ?: Trailer.Status.None
                } catch (_: Exception) { Trailer.Status.None }
                if (st !is Trailer.Status.Pending) break
                Thread.sleep(Trailer.RETRY_MS)
            }
            val ready = st as? Trailer.Status.Ready
            main.post {
                if (seq != trailerSeq) return@post
                if (ready == null || !trailerAllowed() || items.getOrNull(index)?.id != it.id) { trailerFor = null; return@post }
                trailer.play(ready, it.title)
            }
        }
    }

    private val trailerEvents = object : TrailerLayer.Events {
        override fun onFirstFrame() {
            artBox.animate().alpha(0f).setDuration(700).start()
            preview = true
            chrome()
            main.removeCallbacks(dockAwayRun)
            main.postDelayed(dockAwayRun, Trailer.DOCK_AWAY_MS)
        }

        override fun onEnded() {
            // tvOS moves on to the next preview; one title alone goes back to its picture. Never under the remote: with Play in focus the title
            // must not change by itself a moment before OK
            if (items.size > 1 && showingEvsiu() && row == 0 && panel == null && !fullShelf) main.postDelayed({ if (!trailer.playing && !fullShelf) show((index + 1) % items.size, 900) }, 600)
        }

        override fun onStopped(report: Map<String, Any?>) {
            trailerFor = null
            artBox.animate().alpha(1f).setDuration(350).start()
            if (preview) { preview = false; chrome() }
            main.removeCallbacks(dockAwayRun)
            if (dockAway) dockBack()
            DiagSender.send(com.evsiu.home.core.Diag.KIND_PLAY, report + mapOf("surface" to "home-trailer"))
        }
    }

    private fun dockBack() {
        dockAway = false
        chrome()
        lastKey = System.currentTimeMillis()
        if (!fullShelf) grid.animate().translationY(0f).alpha(1f).setDuration(380).setInterpolator(spring).start()
        if (trailer.playing) { main.removeCallbacks(dockAwayRun); main.postDelayed(dockAwayRun, Trailer.DOCK_AWAY_MS) }
    }

    // ---------------------------------------------------------------------------------------------------------------- hold-OK menu, app switcher

    private var clicks: Clicks? = null
    private var tileMenu: TileMenu? = null
    private var menuFrom: AppTile? = null
    private var switcher: AppSwitcher? = null
    private var lastHomeAt = 0L

    /** something laid over Home that owns the remote (no slide, trailer or screensaver under it) */
    private fun overlayUp() = who != null || switcher != null || tileMenu != null || folder != null || settings != null

    private var folder: FolderView? = null

    private fun openFolder(e: AppEntry) {
        val f = Folders.parse(prefs.folders).firstOrNull { Folders.PREFIX + it.id == e.pkg } ?: return
        val inside = Folders.contents(f, installed)
        if (inside.isEmpty()) return
        cancelTrailer()
        val v = FolderView(this, backdrop.scene(window), u, f.name, inside, tileArt, iconW, { a -> closeFolder(); launch(a) }) { t ->
            // hold OK inside a folder: Remove from folder (back on Home, at the end)
            val m = TileMenu(this, backdrop.scene(window), u, listOf("Remove from folder" to {
                prefs.folders = Folders.encode(Folders.remove(Folders.parse(prefs.folders), t.app.pkg))
                prefs.order = apps.map { it.pkg } + t.app.pkg
                closeTileMenu(); closeFolder(); loadApps()
            }, "App info" to {
                closeTileMenu()
                try { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + t.app.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
            }))
            tileMenu = m
            menuFrom = t
            placeMenu(m, t)
            quiet(t)
            locks()
            m.show()
        }
        folder = v
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        locks()
        v.show()
        DiagSender.screen = "home-folder"
    }

    private fun closeFolder() {
        val v = folder ?: return
        folder = null
        DiagSender.screen = "home"
        handBack()
        v.hide { root.removeView(v) }
    }

    /** hold OK on a tile (tvOS: hold Select): Move, Hide from Home, App info */
    private fun openTileMenu(t: AppTile) {
        if (tileMenu != null || moving != null) return
        cancelTrailer()
        val a = t.app
        val choices = ArrayList<Pair<String, () -> Unit>>()
        choices += "Move" to { closeTileMenu(); startMove(t) }
        val folders = Folders.parse(prefs.folders)
        if (Folders.isFolder(a.pkg)) {
            choices += "Rename folder" to { closeTileMenu(); renameFolder(t) }
            choices += "Remove folder" to {
                // its apps go back on Home, where the folder was
                val f = folders.firstOrNull { Folders.PREFIX + it.id == a.pkg }
                prefs.folders = Folders.encode(Folders.dissolve(folders, Folders.idOf(a.pkg)))
                prefs.order = apps.flatMap { e -> if (e.pkg == a.pkg) f?.apps.orEmpty() else listOf(e.pkg) }
                closeTileMenu(); loadApps()
            }
        } else {
            choices += "New folder" to {
                val (list, f) = Folders.create(folders, a.pkg)
                prefs.folders = Folders.encode(list)
                prefs.order = apps.map { e -> if (e.pkg == a.pkg) Folders.PREFIX + f.id else e.pkg }
                closeTileMenu(); loadApps()
            }
            for (f in folders.take(4)) choices += "Move to ${f.name}" to {
                prefs.folders = Folders.encode(Folders.add(folders, f.id, a.pkg))
                prefs.order = apps.map { it.pkg }.filter { it != a.pkg }
                closeTileMenu(); loadApps()
            }
        }
        if (!Folders.isFolder(a.pkg) && Dock.canHide(a.pkg)) choices += "Hide from Home" to {
            prefs.hidden = prefs.hidden + a.pkg
            closeTileMenu()
            apps = apps.filter { it.pkg != a.pkg }
            buildTiles()
            paint()
        }
        if (!Folders.isFolder(a.pkg)) choices += "App info" to {
            closeTileMenu()
            try { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + a.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
        }
        // tvOS' Delete App: the box asks to confirm, and only for apps somebody installed
        val own = try { packageManager.getApplicationInfo(a.pkg, 0).flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0 } catch (_: Exception) { false }
        if (own && !isEvsiu(a.pkg)) choices += "Delete app" to {
            closeTileMenu()
            try { startActivity(Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:" + a.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
        }
        val m = TileMenu(this, backdrop.scene(window), u, choices)
        tileMenu = m
        menuFrom = t
        placeMenu(m, t)
        quiet(t)
        locks()
        m.show()
    }

    /** names to pick with the remote, no typing */
    private fun renameFolder(t: AppTile) {
        val id = Folders.idOf(t.app.pkg)
        val m = TileMenu(this, backdrop.scene(window), u, Folders.NAMES.filter { it != t.app.label }.map { n ->
            n to { prefs.folders = Folders.encode(Folders.rename(Folders.parse(prefs.folders), id, n)); closeTileMenu(); loadApps() }
        })
        tileMenu = m
        menuFrom = t
        placeMenu(m, t)
        quiet(t)
        locks()
        m.show()
    }

    /** right beside its tile, level with it (tvOS): on the other side when there is no room, so the menu never covers the app it is about */
    private fun placeMenu(m: TileMenu, t: AppTile) {
        val loc = IntArray(2).also { t.getLocationInWindow(it) } // of the lifted tile
        val tw = (t.width * t.scaleX).toInt(); val th = (t.height * t.scaleY).toInt()
        val w = pti(TileMenu.WIDTH); val edge = pti(40f); val gap = pti(20f)
        m.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        val right = loc[0] + tw + gap
        val x = if (right + w <= root.width - edge) right else (loc[0] - gap - w).coerceAtLeast(edge)
        val y = (loc[1] + (th - m.measuredHeight) / 2).coerceIn(edge, (root.height - m.measuredHeight - edge).coerceAtLeast(edge))
        root.addView(m, FrameLayout.LayoutParams(w, -2).apply { leftMargin = x; topMargin = y })
    }

    /** while a menu is open everything but its tile steps back; null brings it all forward again */
    private fun quiet(t: AppTile?) {
        for (o in folder?.tiles ?: tiles) o.quiet(t != null && o !== t)
        folder?.held = t
        chrome()
        label.animate().alpha(if (t == null && row > 0) 1f else 0f).setDuration(200).start()
    }

    private fun closeTileMenu() {
        val m = tileMenu ?: return
        tileMenu = null
        val from = menuFrom
        menuFrom = null
        locks()
        quiet(null)
        // back to the tile it was opened on (Home's or an open folder's)
        if (from == null || !from.isAttachedToWindow || !from.requestFocus()) { from?.focusChanged(false, 0); focusTop() }
        m.hide { root.removeView(m) }
    }

    private fun showSwitcher() {
        if (switcher != null) return
        val list = prefs.recents.mapNotNull { p -> installed.firstOrNull { it.pkg == p } }.take(8)
        if (list.isEmpty()) return
        cancelTrailer()
        val v = AppSwitcher(this, backdrop.scene(window), u, list.map { a -> a to tileArt[a.pkg] }) { a -> closeSwitcher(); launch(a) }
        switcher = v
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        locks()
        v.show()
        DiagSender.screen = "home-switcher"
        // the cards are far larger than the tiles: each app's picture is drawn again at that size
        val glyphs = TileLooks.assign(installed)
        val w = pti(AppSwitcher.CARD_W * AppSwitcher.LIFT / TileArt.GROW)
        for (a in list) painters.execute {
            if (switcher !== v) return@execute
            val art = try { TileArt.make(this, a.pkg, a.label, glyphs[a.pkg], w, w * 3 / 5, keep = false) } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
            if (art != null) main.post { if (switcher === v) v.sharpen(a.pkg, art) }
        }
    }

    private fun closeSwitcher() {
        val v = switcher ?: return
        switcher = null
        DiagSender.screen = "home"
        handBack()
        v.hide { root.removeView(v) }
    }

    // ---------------------------------------------------------------------------------------------------------------- Who's watching

    private var who: WhoView? = null
    /** when the box last woke (elapsedRealtime), 0 = already asked; the question only counts for a short while after */
    private var wokeAt = 0L
    private var askingWho = false
    private val wake = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action != Intent.ACTION_SCREEN_ON) return
            wokeAt = SystemClock.elapsedRealtime()
            stopSaver()
            if (hasWindowFocus()) maybeAskWho()
        }
    }

    private fun maybeAskWho() {
        val at = wokeAt
        if (at == 0L) return
        if (SystemClock.elapsedRealtime() - at > WAKE_ASK_MS) { wokeAt = 0L; return }
        if (!prefs.whoOnWake) { wokeAt = 0L; return }
        wokeAt = 0L
        askWho(force = false)
    }

    /** reads evsiu Media's profiles and asks, when there is more than one (always when opened from Control Center) */
    private fun askWho(force: Boolean) {
        if (who != null || askingWho || isFinishing) return
        askingWho = true
        io.execute {
            val cfg = media.config()
            val people = cfg?.server?.let { Http.people(it, cfg.session) }.orEmpty()
            main.post {
                askingWho = false
                if (isFinishing || who != null) return@post
                if (people.isEmpty() || (!force && !WhoIsWatching.shouldAsk(people.size, prefs.whoOnWake))) return@post
                showWho(people)
            }
        }
    }

    private fun showWho(people: List<Who>) {
        cancelTrailer()
        stopSaver()
        closeSettings()
        closePanel()
        endMove()
        val v = WhoView(this, backdrop, u, images, people, prefs.pendingWho ?: prefs.lastWho) { p ->
            prefs.lastWho = p.id
            prefs.pendingWho = p.id
            closeWho()
        }
        who = v
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        locks()
        v.show()
        DiagSender.screen = "home-who"
    }

    private fun closeWho() {
        val v = who ?: return
        who = null
        lastKey = System.currentTimeMillis()
        DiagSender.screen = "home"
        handBack()
        v.hide { root.removeView(v) }
        if (showingEvsiu() && row == 0) items.getOrNull(index)?.let { scheduleTrailer(it) }
    }

    // ---------------------------------------------------------------------------------------------------------------- Control Center

    private fun openPanel() {
        if (panel != null) return
        cancelTrailer()
        endMove()
        val zidoo = installed.firstOrNull { it.label == Dock.ZIDOO_HOME }
        val p = ControlPanel(this, backdrop.scene(window), u, io, { closePanel() }, { main.postDelayed({ startSaver() }, 400) }, { main.postDelayed({ askWho(force = true) }, 300) },
            { closePanel(); openSettings() }, zidoo?.let { z -> { closePanel(); launch(z) } })
        panel = p
        root.addView(p.view, FrameLayout.LayoutParams(pti(ControlPanel.WIDTH), -2, Gravity.TOP or Gravity.END).apply { topMargin = pti(54f); rightMargin = pti(45f) })
        locks()
        chrome()
        p.show()
        // with a Now Playing card, or over a scrolled grid, it reaches the apps: they step back so the two never read as one
        p.view.measure(View.MeasureSpec.makeMeasureSpec(pti(ControlPanel.WIDTH), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        if (row > 0 || pti(54f) + p.view.measuredHeight > pti(rowTop - BAR_PAD - 10f)) appsBack(true)
        DiagSender.screen = "home-control"
    }

    private fun appsBack(on: Boolean) {
        for (t in tiles) t.quiet(on)
        dockGlass.animate().alpha(if (on) 0.3f else 1f).setDuration(200).start()
        label.animate().alpha(if (on || row == 0) 0f else 1f).setDuration(200).start()
    }

    private fun closePanel() {
        val p = panel ?: return
        panel = null
        DiagSender.screen = "home"
        if (!fullShelf) appsBack(false)
        chrome()
        handBack()
        p.hide { root.removeView(p.view) }
    }

    // ---------------------------------------------------------------------------------------------------------------- Settings

    private fun openSettings() {
        if (settings != null) return
        cancelTrailer()
        val v = SettingsPage(this, backdrop.scene(window), u, media, io, { startSaver() }, { loadApps() }, { resized() })
        settings = v
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        locks()
        v.show()
        DiagSender.screen = "home-settings"
    }

    private fun closeSettings() {
        val v = settings ?: return
        settings = null
        DiagSender.screen = "home"
        handBack()
        v.hide { root.removeView(v) }
    }

    companion object {
        const val ADVANCE_MS = 9000L
        const val SETTLE_MS = 600L
        /** two Home presses this close together open the app switcher */
        const val DOUBLE_HOME_MS = 600L
        /** a boot this recent counts as waking the box */
        const val BOOT_WAKE_MS = 5 * 60_000L
        /** Who's watching is only asked this soon after the wake (not hours later when Home is next opened) */
        const val WAKE_ASK_MS = 2 * 60_000L
        /** the remote rests this long on an app before its colours fill the screen */
        const val APP_ART_MS = 120L
        /** what leaves the screen is gone this fast */
        const val GONE_MS = 120L
        /** a picture change that is already out of date finishes this fast */
        const val HURRY_MS = 90L
        /** a title's words wait this long for its picture, and its typed name this long for its logo */
        const val SLOW_ART_MS = 1200L
        const val SLOW_LOGO_MS = 900L
        /** the big mark above the bar: a 5:3 picture centred in the free part of the screen */
        const val HERO_W = 700f
        /** a title's logo is never wider than this (full-screen shelf) */
        const val LOGO_W = 700f
        const val HERO_H = 420f
        const val HERO_Y = 190f
        // Apple's own measures on its 1920 x 1080 screen: tiles 248 x 149 with 50 between them, 92 from the edge, on a bar 41 from the
        // edge with 38 around the tiles; scrolled, the first row stands at 101
        const val SIDE = 92f
        const val GAP = 49.6f
        const val ROW_GAP = 90f // the name under a focused tile needs room; the next row shows its top edge below the bar
        const val ROW_BOTTOM = 973f
        const val BAR_SIDE = 41f
        const val BAR_PAD = 38f
        const val GRID_TOP = 101f
        /** a shelf that could not be loaded is asked for again after these many seconds, then every last one */
        val RETRY_S = intArrayOf(3, 6, 12, 30, 60)
        /** artwork is decoded at the screen's width (full quality on a 4K UI), never wider than 4K */
        const val MAX_ART_W = 3840
    }
}
