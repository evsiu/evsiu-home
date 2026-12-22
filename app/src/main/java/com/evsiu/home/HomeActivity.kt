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
import com.evsiu.home.core.home.Trailer
import com.evsiu.home.core.home.Who
import com.evsiu.home.core.home.WhoIsWatching
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * The box's home screen (Home app), built the tvOS way for Edison's Zidoo (thread "Set up the Zidoo Z9X 8K right", 20 Dec 2026):
 *
 * - Full-bleed artwork fills the screen behind everything (the Top Shelf). With evsiu Media focused it shows Continue watching,
 *   then the Home page's featured titles, with Resume / More info; any other app focused shows that app's own banner, frosted.
 * - Apps sit in rows of five wide rounded tiles (320×192 on a 1920×1080 grid, 40 apart, 80 from the edges). The first row rests
 *   on a clear glass shelf (Glass.kt). Focus = grow + lift + tilt + sheen, never a border; only the focused app shows its name.
 * - Up from the first row opens the Top Shelf full screen (the row slides away; Left / Right at the ends of the buttons change
 *   the title). Down past the first row scrolls the grid up over dimmed art.
 * - Hold OK on a tile for its menu (Move, folders, Hide). Menu opens the Control Center (ControlPanel.kt); Settings is its own page
 *   (SettingsPage.kt), also behind the Settings tile.
 * - The remote's arrows are answered here (Dock.neighbour), not by Android's focus search, and only the layer on top can hold focus
 *   ([locks]), so a press always moves something the person can see.
 * - No clock on the home screen itself (tvOS has none); the time is in the Control Center.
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
    private lateinit var dim: View
    private lateinit var shelfBox: LinearLayout
    private lateinit var caption: TextView
    private lateinit var logo: ImageView
    private lateinit var title: TextView
    private lateinit var meta: TextView
    private lateinit var badges: LinearLayout
    private lateinit var primary: TextView
    private lateinit var secondary: TextView
    private lateinit var dots: LinearLayout
    private lateinit var grid: FrameLayout
    private lateinit var dockGlass: GlassView
    private lateinit var label: TextView
    private lateinit var updateNote: TextView
    private val updateSeen: (HomeUpdate.State) -> Unit = { st -> updateWaits = st is HomeUpdate.State.Available; drawNote() }
    private var updateWaits = false
    private var soundWrong = false
    /** sound going to the optical or analog plug = silence on a TV setup: said here, above the update note (core/home/SoundOutput.kt) */
    private val soundCheck = Runnable {
        io.execute { val wrong = SoundOutput.silentOverHdmi(Box.soundOutput()); main.post { soundWrong = wrong; drawNote() } }
    }
    private var panel: ControlPanel? = null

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
            if (idle && !busy && !overlayUp() && items.size > 1 && showingEvsiu() && row == 0 && moving == null && panel == null) show((index + 1) % items.size, 900)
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
        DiagSender.screen = "home"
        u = resources.displayMetrics.widthPixels / 1920f
        images = HomeImages({ url -> allowed(url) }, resources.displayMetrics.widthPixels.coerceAtMost(MAX_ART_W))
        build()
        setContentView(root)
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
        HomeUpdate.resumed(this)
        HomeUpdate.listen(updateSeen)
        // at once, and again when the box's own service has started (just after a boot it doesn't answer yet)
        main.post(soundCheck)
        main.postDelayed(soundCheck, 20_000)
        loadApps()
        loadShelf()
        main.removeCallbacks(advance)
        main.postDelayed(advance, ADVANCE_MS)
        maybeAskWho()
    }

    private fun drawNote() {
        if (soundWrong) updateNote.text = "No sound over HDMI  ·  In the Zidoo's Settings > Audio, set the output to HDMI"
        else if (updateWaits) updateNote.text = "Update ready  ·  press Menu"
        updateNote.animate().alpha(if (soundWrong || updateWaits) 1f else 0f).setDuration(400).start()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // never a screen the remote cannot move on: something is always focused
        if (hasFocus && !focusOk()) focusTop()
    }

    override fun onPause() {
        cancelTrailer()
        stopSaver()
        DiagSender.flushFrames()
        HomeUpdate.unlisten(updateSeen)
        main.removeCallbacks(soundCheck)
        main.removeCallbacks(advance)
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
        io.shutdownNow()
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
        lock(grid, t != null); lock(shelfBox, t != null)
        for (l in listOf(who, tileMenu, switcher, folder, settings, panel?.view)) lock(l, l !== t)
    }

    /** focus is on something in the layer that owns the remote */
    private fun focusOk(): Boolean {
        val f = currentFocus ?: return false
        if (!f.isAttachedToWindow || !f.isShown) return false
        val t = top() ?: return f is AppTile && f in tiles || f == primary || f == secondary
        var v: Any? = f
        while (v is View) { if (v === t) return true; v = v.parent }
        return false
    }

    private fun focusTop() {
        val t = top()
        if (t != null) t.requestFocus() else (tiles.getOrNull(lastFocusIndex) ?: tiles.firstOrNull())?.requestFocus()
    }

    /** a layer went away: the one under it (or Home) takes the remote at once, before the closing animation runs */
    private fun handBack() { locks(); if (!focusOk()) focusTop() }

    /** one arrow press on Home itself; true when used */
    private fun arrow(k: Int): Boolean {
        val f = currentFocus
        if (fullShelf) {
            val n = items.size
            when (k) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (f == secondary) primary.requestFocus() else if (n > 1) show((index - 1 + n) % n, 450)
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (f == primary) secondary.requestFocus() else if (n > 1) show((index + 1) % n, 450)
                KeyEvent.KEYCODE_DPAD_DOWN -> backToRow()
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
        val to = Dock.neighbour(i, dir, tiles.size)
        when {
            to == Dock.SHELF -> if (items.isNotEmpty()) { enterFullShelf(); primary.requestFocus() }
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
        // scrims: a soft dark from the left (for the shelf text) and from the bottom (for the app row)
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xB3000000.toInt(), 0x4D000000, 0x00000000))
        }, FrameLayout.LayoutParams(pti(1150f), -1))
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xCC000000.toInt(), 0x59000000, 0x00000000))
        }, FrameLayout.LayoutParams(-1, pti(620f), Gravity.BOTTOM))
        dim = View(this).apply { setBackgroundColor(0xFF000000.toInt()); alpha = 0f }
        root.addView(dim, FrameLayout.LayoutParams(-1, -1))

        // the Top Shelf text: caption, logo (or title), facts, badges, buttons, page dots
        shelfBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        caption = text(25f, 0xB3FFFFFF.toInt())
        logo = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_START; adjustViewBounds = true; maxHeight = pti(170f); maxWidth = pti(640f) }
        title = text(76f, 0xFFFFFFFF.toInt(), display()).apply { maxLines = 2; maxWidth = pti(900f) }
        meta = text(27f, 0xD9FFFFFF.toInt())
        badges = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        primary = pill("Resume")
        secondary = pill("More info")
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false }
        buttons.addView(primary, LinearLayout.LayoutParams(-2, pti(66f)))
        buttons.addView(secondary, LinearLayout.LayoutParams(-2, pti(66f)).apply { leftMargin = pti(24f) })
        dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        shelfBox.addView(caption, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = pti(16f) })
        shelfBox.addView(logo, LinearLayout.LayoutParams(-2, -2))
        shelfBox.addView(title, LinearLayout.LayoutParams(-2, -2))
        shelfBox.addView(meta, LinearLayout.LayoutParams(-2, -2).apply { topMargin = pti(22f) })
        shelfBox.addView(badges, LinearLayout.LayoutParams(-2, -2).apply { topMargin = pti(14f) })
        shelfBox.addView(buttons, LinearLayout.LayoutParams(-2, -2).apply { topMargin = pti(30f) })
        shelfBox.addView(dots, LinearLayout.LayoutParams(-2, -2).apply { topMargin = pti(26f) })
        root.addView(shelfBox, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply {
            leftMargin = pti(80f); bottomMargin = pti(1080f - ROW_TOP + 56f)
        })

        primary.id = View.generateViewId()
        secondary.id = View.generateViewId()
        primary.setOnClickListener { items.getOrNull(index)?.let { open(it, play = true) } }
        secondary.setOnClickListener { items.getOrNull(index)?.let { open(it, play = false) } }

        // the app grid; its first row sits on the glass shelf
        // fades as separate pieces: nothing in it overlaps, and a full-size layer per frame at 4K is what made it stutter
        grid = object : FrameLayout(this) { override fun hasOverlappingRendering() = false }.apply { clipChildren = false; clipToPadding = false }
        dockGlass = GlassView(this, backdrop, pt(44f))
        grid.addView(dockGlass, FrameLayout.LayoutParams(pti(1820f), pti(ICON_H + 64f)).apply { leftMargin = pti(50f); topMargin = pti(-32f) })
        root.addView(grid, FrameLayout.LayoutParams(-1, pti(ICON_H + ROW_GAP)).apply { topMargin = pti(ROW_TOP) })
        root.clipChildren = false
        label = text(27f, 0xFFFFFFFF.toInt()).apply { alpha = 0f; setShadowLayer(pt(8f), 0f, pt(2f), 0x99000000.toInt()) }
        grid.addView(label, FrameLayout.LayoutParams(-2, -2))
        // a quiet note when evsiu Home has an update waiting (HomeUpdate.kt); the Control Center installs it
        updateNote = text(23f, 0xFFFFFFFF.toInt()).apply {
            text = "Update ready  ·  press Menu"
            setPadding(pti(22f), pti(10f), pti(22f), pti(10f))
            background = GradientDrawable().apply { cornerRadius = pt(24f); setColor(0x40FFFFFF); setStroke(maxOf(1, pti(1.5f)), 0x4DFFFFFF) }
            alpha = 0f
        }
        root.addView(updateNote, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = pti(50f); rightMargin = pti(80f) })
        showShelfText(null)
    }

    private fun pill(t: String) = text(29f, 0xFFFFFFFF.toInt()).apply {
        text = t
        gravity = Gravity.CENTER
        setPadding(pti(40f), 0, pti(40f), 0)
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightOff(this)
        contentDescription = t
        val idle = GradientDrawable().apply { cornerRadius = pt(33f); setColor(0x33FFFFFF); setStroke(maxOf(1, pti(1.5f)), 0x33FFFFFF) }
        val lit = GradientDrawable().apply { cornerRadius = pt(33f); setColor(0xFFFFFFFF.toInt()) }
        background = idle
        // tvOS: the focused button turns opaque white with black text and grows a little
        setOnFocusChangeListener { _, f ->
            background = if (f) lit else idle
            setTextColor(if (f) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
            animate().scaleX(if (f) 1.08f else 1f).scaleY(if (f) 1.08f else 1f).setDuration(220).setInterpolator(spring).start()
        }
    }

    // ---------------------------------------------------------------------------------------------------------------- apps

    @Volatile private var appsLoading = false

    /** the installed apps and their banners, read off the main thread (a box with many apps took long enough to freeze the screen) */
    private fun loadApps() {
        if (appsLoading) return
        appsLoading = true
        io.execute {
            val t0 = android.os.SystemClock.uptimeMillis()
            val list = try { readApps() } catch (e: Exception) { DiagSender.send(com.evsiu.home.core.Diag.KIND_NOTE, mapOf("where" to "loadApps", "error" to e.toString())); null }
            // folders: their apps' own art (for the open folder), and a 2 x 2 of the first four as the folder's tile
            val folders = Folders.parse(prefs.folders)
            val inst = installed
            val w = pti(ICON_W); val h = pti(ICON_H)
            fun one(a: AppEntry): TileArt? = try { tileArt[a.pkg] ?: TileArt.make(this, a.pkg, a.label, w, h) } catch (e: Exception) {
                DiagSender.send(com.evsiu.home.core.Diag.KIND_NOTE, mapOf("where" to "tileArt", "pkg" to a.pkg, "error" to e.toString())); null
            } catch (_: OutOfMemoryError) { null }
            val art = HashMap<String, TileArt>()
            if (list != null) {
                for (a in folders.flatMap { Folders.contents(it, inst) }) one(a)?.let { art[a.pkg] = it }
                for (a in list) {
                    if (Folders.isFolder(a.pkg)) {
                        val f = folders.firstOrNull { Folders.PREFIX + it.id == a.pkg }
                        art[a.pkg] = TileArt.folder(f?.let { Folders.contents(it, inst) }.orEmpty().mapNotNull { art[it.pkg] }, w, h)
                    } else one(a)?.let { art[a.pkg] = it }
                }
            }
            val ms = android.os.SystemClock.uptimeMillis() - t0
            main.post {
                appsLoading = false
                if (isFinishing || list == null) return@post
                if (ms > 1500) DiagSender.send(com.evsiu.home.core.Diag.KIND_NOTE, mapOf("where" to "loadApps", "ms" to ms, "apps" to list.size))
                if (list == apps && tiles.isNotEmpty()) { tileArt = art; return@post }
                apps = list
                buildTiles(art)
            }
        }
    }

    private fun readApps(): List<AppEntry> {
        val pm = packageManager
        val found = LinkedHashMap<String, AppEntry>()
        Demo.apps(this)?.let { demo -> installed = demo; return Dock.arrange(Folders.grid(demo, Folders.parse(prefs.folders)), prefs.order, prefs.hidden) }
        for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val q = Intent(Intent.ACTION_MAIN).addCategory(cat)
            val list = try { pm.queryIntentActivities(q, 0) } catch (_: Exception) { emptyList() }
            for (ri in list) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (found.containsKey(pkg)) continue
                found[pkg] = AppEntry(pkg, ri.loadLabel(pm).toString())
            }
        }
        // other home screens (the Zidoo's own) as tiles too, so the box's original home is always one press away
        val homes = try { pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0) } catch (_: Exception) { emptyList() }
        for (ri in homes) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (isEvsiu(pkg) || pkg == packageName || found.containsKey(pkg) || pkg == "com.android.settings" || pkg == "com.android.tv.settings") continue
            found[pkg] = AppEntry(pkg, ri.loadLabel(pm).toString())
        }
        installed = found.values.toList()
        return Dock.arrange(Folders.grid(installed, Folders.parse(prefs.folders)), prefs.order, prefs.hidden)
    }

    @Volatile private var tileArt: Map<String, TileArt> = emptyMap()
    /** every launchable app on the box, folders or not (readApps, io thread) */
    @Volatile private var installed: List<AppEntry> = emptyList()

    private fun buildTiles(art: Map<String, TileArt>) {
        tileArt = art
        val had = (currentFocus as? AppTile)?.app?.pkg ?: tiles.getOrNull(lastFocusIndex)?.app?.pkg
        val onHome = top() == null && !fullShelf
        val at = lastFocusIndex
        // nothing on Home may catch focus while its tiles are replaced (it hopped from tile to tile as they went, and ended on the last)
        grid.descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        shelfBox.descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        tiles.forEach { grid.removeView(it) }
        tiles.clear()
        for ((i, a) in apps.withIndex()) {
            val t = AppTile(this, a, art[a.pkg], pt(22f))
            t.setOnClickListener { if (moving == t) endMove() else if (moving == null) launch(a) }
            t.setOnLongClickListener { openTileMenu(t); true }
            t.onFocusChangeListener = View.OnFocusChangeListener { v, has -> tileFocus(v as AppTile, has) }
            grid.addView(t, cell(i))
            tiles += t
        }
        grid.layoutParams = grid.layoutParams.apply { height = pti(((apps.size + Dock.SIZE - 1) / Dock.SIZE).coerceAtLeast(1) * (ICON_H + ROW_GAP)) }
        label.bringToFront()
        // its tile went (into a folder, hidden): the one that took its place
        lastFocusIndex = tiles.indexOfFirst { it.app.pkg == had }.takeIf { it >= 0 } ?: at.coerceIn(0, (tiles.size - 1).coerceAtLeast(0))
        locks()
        if (onHome) tiles.getOrNull(lastFocusIndex)?.requestFocus()
    }

    private fun cellX(i: Int) = pti(80f + (i % Dock.SIZE) * (ICON_W + GAP))
    private fun cellY(i: Int) = pti((i / Dock.SIZE) * (ICON_H + ROW_GAP))
    /** cell [i] of the grid (5 per row), as a real layout place: focus search, touch and shadows all agree on where the tile is */
    private fun cell(i: Int) = FrameLayout.LayoutParams(pti(ICON_W), pti(ICON_H)).apply { leftMargin = cellX(i); topMargin = cellY(i) }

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
        lastFocusIndex = i
        t.focusChanged(true, dir)
        if (fullShelf) leaveFullShelf()
        val r = i / Dock.SIZE
        if (r != row) scrollTo(r)
        name(t, i)
        if (focusedApp?.pkg != t.app.pkg) {
            focusedApp = t.app
            if (isEvsiu(t.app.pkg)) show(index.coerceAtMost((items.size - 1).coerceAtLeast(0)), 500) else showApp(t)
        }
    }

    /** the name under the focused tile only */
    private fun name(t: AppTile, i: Int) {
        label.text = t.app.label
        label.measure(0, 0)
        label.translationX = cellX(i) + (pti(ICON_W) - label.measuredWidth) / 2f
        // clear of the grown tile, and in the first row of the glass shelf it stands on
        label.translationY = cellY(i) + pt(ICON_H + if (i < Dock.SIZE) 46f else 30f)
        label.animate().alpha(1f).setDuration(180).start()
    }

    private fun scrollTo(r: Int) {
        row = r
        if (r > 0) cancelTrailer()
        // three rows fit: near the end the last ones stay where they are instead of leaving the screen empty
        val rows = (tiles.size + Dock.SIZE - 1) / Dock.SIZE
        val head = if (r == 0) 0 else r.coerceAtMost((rows - 3).coerceAtLeast(1))
        val shift = -pt(head * (ICON_H + ROW_GAP)) - (if (r > 0) pt(ROW_TOP - GRID_TOP) else 0f)
        grid.animate().translationY(shift).setDuration(380).setInterpolator(spring).start()
        shelfBox.animate().alpha(if (r == 0) 1f else 0f).setDuration(260).start()
        dim.animate().alpha(if (r == 0) 0f else 0.55f).setDuration(380).start()
        dockGlass.animate().alpha(if (r == 0) 1f else 0f).setDuration(260).start()
    }

    private fun launch(a: AppEntry) {
        if (Folders.isFolder(a.pkg)) { openFolder(a); return }
        if (a.pkg == "com.android.tv.settings" || a.pkg == "com.android.settings") { openSettings(); return } // our own page; the box's is its last row
        // a Who's watching pick evsiu Media hasn't had yet goes with this launch (it signs that profile in, then shows Home)
        prefs.recents = Dock.recent(prefs.recents, a.pkg)
        if (isEvsiu(a.pkg)) prefs.pendingWho?.let { pick ->
            cancelTrailer()
            if (media.open(WhoIsWatching.wrap(null, pick)!!)) { prefs.pendingWho = null; return }
        }
        val pm = packageManager
        val i = pm.getLeanbackLaunchIntentForPackage(a.pkg) ?: pm.getLaunchIntentForPackage(a.pkg)
            ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(a.pkg).takeIf { it.resolveActivity(pm) != null }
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
        val r = to / Dock.SIZE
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

    private fun loadShelf() {
        io.execute {
            // evsiu Media's server and signed-in profile (MediaLink); nothing to show until it has been set up
            val cfg = media.config()
            val server = cfg?.server ?: return@execute
            this.server = server
            main.post { if (!isFinishing) HomeUpdate.check(this, server, force = false) } // at most every ~6 h
            val session = cfg.session
            val list = try {
                val c = URL("$server/api/home").openConnection() as HttpURLConnection
                c.connectTimeout = 6000; c.readTimeout = 12000
                c.setRequestProperty("Accept", "application/json")
                if (session != null) c.setRequestProperty("x-evsiu-session", session)
                try {
                    if (c.responseCode != 200) null else Shelf.parse(c.inputStream.bufferedReader().use { it.readText() }, server)
                } finally { c.disconnect() }
            } catch (_: Exception) { null }
            if (list != null) main.post {
                if (isFinishing) return@post
                val keep = items.getOrNull(index)?.id
                items = list
                index = list.indexOfFirst { it.id == keep }.coerceAtLeast(0)
                list.take(3).forEach { images?.loadArt(it.backdrop) { } } // warm the next pictures
                if (showingEvsiu()) show(index, 500)
            }
        }
    }

    /** shows shelf item [i]: the art cross-fades, the glass follows, the text changes */
    private fun show(i: Int, fadeMs: Long) {
        val it = items.getOrNull(i)
        index = i
        cancelTrailer()
        if (it == null) { showShelfText(null); return }
        scheduleTrailer(it)
        showShelfText(it)
        main.removeCallbacks(appArt)
        images?.loadArt(it.backdrop) { p -> if (items.getOrNull(index) == it && showingEvsiu()) setArt(p?.bitmap, p?.frost, fadeMs) }
        items.getOrNull(i + 1)?.let { n -> images?.loadArt(n.backdrop) { } }
    }

    private fun showApp(t: AppTile) {
        cancelTrailer()
        showShelfText(null)
        // the picture behind waits until the remote rests: running along a row changes only the tiles
        main.removeCallbacks(appArt)
        main.postDelayed(appArt, APP_ART_MS)
    }

    /** the focused app's own colours as a big soft picture (tvOS shows the app's shelf) */
    private val appArt = Runnable {
        val a = focusedApp ?: return@Runnable
        if (!isEvsiu(a.pkg)) tileArt[a.pkg]?.frost.let { setArt(it?.picture, it, 450) }
    }

    private var artFading = false
    private var artNext: Triple<Bitmap?, Frost?, Long>? = null

    /** cross-fades to [b]: the picture on top fades over a full one below, so the screen never dips darker in between */
    private fun setArt(b: Bitmap?, frost: Frost?, fadeMs: Long) {
        if (artFading) { artNext = Triple(b, frost, fadeMs); return }
        backdrop.set(frost, fadeMs)
        val toB = artFront
        val into = if (toB) artB else artA
        val outOf = if (toB) artA else artB
        into.setImageDrawable(b?.let { BitmapDrawable(resources, it) })
        into.visibility = View.VISIBLE
        artFront = !artFront
        artFading = true
        val done = Runnable {
            artFading = false
            outOf.visibility = View.INVISIBLE
            outOf.setImageDrawable(null)
            artNext?.let { n -> artNext = null; setArt(n.first, n.second, n.third) }
        }
        // artB lies over artA: it fades in over it, or away from it
        if (toB) { artB.alpha = 0f; artB.animate().alpha(1f).setDuration(fadeMs).withEndAction(done).start() }
        else { artA.alpha = 1f; artB.animate().alpha(0f).setDuration(fadeMs).withEndAction(done).start() }
    }

    private fun showShelfText(it: ShelfItem?) {
        if (it == null) {
            shelfBox.visibility = View.INVISIBLE
            return
        }
        shelfBox.visibility = View.VISIBLE
        caption.text = it.caption
        title.text = it.title
        title.visibility = View.VISIBLE
        logo.visibility = View.GONE
        logo.setImageDrawable(null)
        it.logo?.let { url ->
            images?.load(url) { b ->
                if (b != null && items.getOrNull(index) == it) {
                    logo.setImageBitmap(b); logo.visibility = View.VISIBLE; title.visibility = View.GONE
                }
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
                background = GradientDrawable().apply { cornerRadius = pt(6f); setStroke(maxOf(1, pti(1.5f)), 0x99FFFFFF.toInt()) }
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
        shelfBox.animate().translationY(pt(1080f - ROW_TOP - 40f)).setDuration(420).setInterpolator(spring).start()
    }

    private fun leaveFullShelf() {
        fullShelf = false
        grid.animate().translationY(0f).alpha(1f).setDuration(380).setInterpolator(spring).start()
        shelfBox.animate().translationY(0f).setDuration(380).setInterpolator(spring).start()
    }

    private fun open(it: ShelfItem, play: Boolean) {
        cancelTrailer()
        val uri = if (play) "evsiu://play/${it.id}" else "evsiu://title/${it.kind}/${it.id}"
        media.pkg?.let { p -> prefs.recents = Dock.recent(prefs.recents, p) }
        val pick = prefs.pendingWho
        if (media.open(WhoIsWatching.wrap(uri, pick)!!) && pick != null) prefs.pendingWho = null
    }

    // ---------------------------------------------------------------------------------------------------------------- keys

    @android.annotation.SuppressLint("GestureBackNavigation") // Back itself goes to TvActivity (OnBackInvokedCallback on API 33+)
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        lastKey = System.currentTimeMillis()
        // the screensaver: any key only wakes the screen (tvOS), it never also acts on what is underneath
        if (saver != null) { if (event.action == KeyEvent.ACTION_UP) stopSaver(); return true }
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
            if (dockAway && k != KeyEvent.KEYCODE_BACK) { dockBack(); return true }
            panel?.let { p -> if (p.key(event)) return true }
            if (moving != null) {
                when (k) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> return moveBy(-1)
                    KeyEvent.KEYCODE_DPAD_RIGHT -> return moveBy(1)
                    KeyEvent.KEYCODE_DPAD_UP -> return moveBy(-Dock.SIZE)
                    KeyEvent.KEYCODE_DPAD_DOWN -> return moveBy(Dock.SIZE)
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
            grid.animate().translationY(pt(420f)).alpha(0f).setDuration(520).setInterpolator(spring).start()
        }
    }

    private fun trailerAllowed(): Boolean =
        !isFinishing && hasWindowFocus() && showingEvsiu() && row == 0 && panel == null && moving == null && !overlayUp() &&
            System.currentTimeMillis() - lastKey < Trailer.UNATTENDED_MS && server != null

    private fun scheduleTrailer(it: ShelfItem) {
        trailerFor = it
        val seq = ++trailerSeq
        main.removeCallbacks(startTrailer)
        main.postDelayed({ if (seq == trailerSeq) startTrailer.run() }, Trailer.DELAY_MS)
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
        io.execute {
            val cfg = media.config()
            val srv = cfg?.server ?: return@execute
            var st: Trailer.Status = Trailer.Status.None
            for (n in 0..Trailer.RETRIES) {
                if (seq != trailerSeq) return@execute
                st = try {
                    val c = URL(srv + Trailer.statusPath(it.kind, it.id, h, vp9)).openConnection() as HttpURLConnection
                    c.connectTimeout = 5000; c.readTimeout = 10000
                    c.setRequestProperty("Accept", "application/json")
                    cfg.session?.let { s -> c.setRequestProperty("x-evsiu-session", s) }
                    try { if (c.responseCode == 200) Trailer.parse(c.inputStream.bufferedReader().use { r -> r.readText() }, srv) else Trailer.Status.None } finally { c.disconnect() }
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
            main.removeCallbacks(dockAwayRun)
            main.postDelayed(dockAwayRun, Trailer.DOCK_AWAY_MS)
        }

        override fun onEnded() {
            // tvOS moves on to the next preview; one title alone goes back to its picture
            if (items.size > 1 && showingEvsiu() && row == 0 && panel == null) main.postDelayed({ if (!trailer.playing) show((index + 1) % items.size, 900) }, 600)
        }

        override fun onStopped(report: Map<String, Any?>) {
            trailerFor = null
            artBox.animate().alpha(1f).setDuration(350).start()
            main.removeCallbacks(dockAwayRun)
            if (dockAway) dockBack()
            DiagSender.send(com.evsiu.home.core.Diag.KIND_PLAY, report + mapOf("surface" to "home-trailer"))
        }
    }

    private fun dockBack() {
        dockAway = false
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
        val v = FolderView(this, backdrop, u, f.name, inside, tileArt, { a -> closeFolder(); launch(a) }) { t ->
            // hold OK inside a folder: Remove from folder (back on Home, at the end)
            val m = TileMenu(this, backdrop, u, listOf("Remove from folder" to {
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
            buildTiles(tileArt)
        }
        if (!Folders.isFolder(a.pkg)) choices += "App info" to {
            closeTileMenu()
            try { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + a.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
        }
        val m = TileMenu(this, backdrop, u, choices)
        tileMenu = m
        menuFrom = t
        placeMenu(m, t)
        quiet(t)
        locks()
        m.show()
    }

    /** centred over its tile, or under it when there is no room above, so the menu never covers the app it is about */
    private fun placeMenu(m: TileMenu, t: AppTile) {
        val loc = IntArray(2).also { t.getLocationInWindow(it) } // of the lifted tile
        val tw = (t.width * t.scaleX).toInt(); val th = (t.height * t.scaleY).toInt()
        val w = pti(TileMenu.WIDTH); val edge = pti(40f); val gap = pti(28f)
        m.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        val x = (loc[0] + (tw - w) / 2).coerceIn(edge, (root.width - w - edge).coerceAtLeast(edge))
        val above = loc[1] - gap - m.measuredHeight
        val y = if (above >= edge) above else (loc[1] + th + gap).coerceAtMost((root.height - m.measuredHeight - edge).coerceAtLeast(edge))
        root.addView(m, FrameLayout.LayoutParams(w, -2).apply { leftMargin = x; topMargin = y })
    }

    /** while a menu is open everything but its tile steps back; null brings it all forward again */
    private fun quiet(t: AppTile?) {
        for (o in folder?.tiles ?: tiles) o.quiet(t != null && o !== t)
        folder?.held = t
        label.animate().alpha(if (t == null) 1f else 0f).setDuration(200).start()
        if (folder == null) shelfBox.animate().alpha(if (row > 0) 0f else if (t == null) 1f else 0.15f).setDuration(200).start()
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
        val v = AppSwitcher(this, backdrop, u, list.map { a -> a to tileArt[a.pkg] }) { a -> closeSwitcher(); launch(a) }
        switcher = v
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        locks()
        v.show()
        DiagSender.screen = "home-switcher"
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
            val srv = cfg?.server
            val people = if (srv == null) emptyList() else try {
                val c = URL(srv + WhoIsWatching.PATH).openConnection() as HttpURLConnection
                c.connectTimeout = 5000; c.readTimeout = 8000
                c.setRequestProperty("Accept", "application/json")
                cfg.session?.let { s -> c.setRequestProperty("x-evsiu-session", s) }
                try { if (c.responseCode == 200) WhoIsWatching.parse(c.inputStream.bufferedReader().use { it.readText() }, srv) else emptyList() } finally { c.disconnect() }
            } catch (_: Exception) { emptyList() }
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
        val p = ControlPanel(this, backdrop, u, io, { closePanel() }, { main.postDelayed({ startSaver() }, 400) }, { main.postDelayed({ askWho(force = true) }, 300) }, { closePanel(); openSettings() })
        panel = p
        root.addView(p.view, FrameLayout.LayoutParams(pti(ControlPanel.WIDTH), -2, Gravity.TOP or Gravity.END).apply { topMargin = pti(50f); rightMargin = pti(50f) })
        locks()
        p.show()
        // with a Now Playing card, or over a scrolled grid, it reaches the apps: they step back so the two never read as one
        p.view.measure(View.MeasureSpec.makeMeasureSpec(pti(ControlPanel.WIDTH), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        if (row > 0 || pti(50f) + p.view.measuredHeight > pti(ROW_TOP - 44f)) appsBack(true)
        DiagSender.screen = "home-control"
    }

    private fun appsBack(on: Boolean) {
        for (t in tiles) t.quiet(on)
        dockGlass.animate().alpha(if (row > 0) 0f else if (on) 0.3f else 1f).setDuration(200).start()
        label.animate().alpha(if (on) 0f else 1f).setDuration(200).start()
    }

    private fun closePanel() {
        val p = panel ?: return
        panel = null
        DiagSender.screen = "home"
        if (!fullShelf) appsBack(false)
        handBack()
        p.hide { root.removeView(p.view) }
    }

    // ---------------------------------------------------------------------------------------------------------------- Settings

    private fun openSettings() {
        if (settings != null) return
        cancelTrailer()
        val v = SettingsPage(this, backdrop, u, media, io, { startSaver() }, { loadApps() })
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
        /** two Home presses this close together open the app switcher */
        const val DOUBLE_HOME_MS = 600L
        /** a boot this recent counts as waking the box */
        const val BOOT_WAKE_MS = 5 * 60_000L
        /** Who's watching is only asked this soon after the wake (not hours later when Home is next opened) */
        const val WAKE_ASK_MS = 2 * 60_000L
        /** the remote rests this long on an app before its colours fill the screen */
        const val APP_ART_MS = 180L
        const val ICON_W = 320f
        const val ICON_H = 192f
        const val GAP = 40f
        const val ROW_GAP = 90f // the name under a focused tile needs room
        const val ROW_TOP = 752f // the next row shows its top edge below
        /** where the first full row stands once the grid is scrolled: the row above it is then just off the screen */
        const val GRID_TOP = 84f
        /** artwork is decoded at the screen's width (full quality on a 4K UI), never wider than 4K */
        const val MAX_ART_W = 3840

    }
}
