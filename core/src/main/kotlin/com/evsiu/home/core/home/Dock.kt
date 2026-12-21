package com.evsiu.home.core.home

/**
 * Which apps sit on the glass app row (the first five), and the order of everything below it. The person's own order wins once
 * they have moved anything; until then a sensible first row for this setup: evsiu Media, YouTube, Qobuz / Zidoo Music, Settings.
 * Packages are plain strings so this stays testable without Android.
 */
data class AppEntry(val pkg: String, val label: String)

object Dock {
    const val SIZE = 5

    /** first-row preference before the person arranges anything (first match of each group wins) */
    val DEFAULT_FIRST: List<List<String>> = listOf(
        listOf("com.evsiu.cinema.tv", "com.evsiu.cinema.tv.debug"),
        listOf("com.google.android.youtube.tv", "com.google.android.youtube.tvunplugged", "com.google.android.youtube"),
        listOf("com.qobuz.music", "com.qobuz.androidtv", "com.zidoo.music"),
        listOf("com.zidoo.music", "com.zidoo.zidoomusic"),
        listOf("com.android.tv.settings", "com.android.settings"),
    )

    /** packages never shown (the launcher itself is evsiu Media's own Home screen, so it isn't listed twice) */
    private val HIDDEN = setOf("com.android.vending.leanback.ime", "com.google.android.tvlauncher", "com.google.android.apps.tv.launcherx")

    /**
     * The whole grid, row by row (the first [SIZE] entries are the glass row). [saved] is the person's own order (package names);
     * apps they haven't placed yet follow in label order; uninstalled ones drop out.
     */
    fun arrange(installed: List<AppEntry>, saved: List<String>, hidden: Set<String> = emptySet()): List<AppEntry> {
        val byPkg = LinkedHashMap<String, AppEntry>()
        for (a in installed) if (a.pkg !in HIDDEN && !(a.pkg in hidden && canHide(a.pkg)) && a.label.isNotBlank()) byPkg.putIfAbsent(a.pkg, a)
        val out = ArrayList<AppEntry>()
        val placed = HashSet<String>()
        if (saved.isNotEmpty()) {
            for (p in saved) byPkg[p]?.let { if (placed.add(p)) out += it }
        } else {
            for (group in DEFAULT_FIRST) {
                val hit = group.firstOrNull { it in byPkg && it !in placed } ?: continue
                placed += hit
                out += byPkg.getValue(hit)
            }
        }
        out += byPkg.values.filter { it.pkg !in placed }.sortedBy { it.label.lowercase() }
        return out
    }

    /**
     * Hide from Home (the hold-OK menu, like tvOS's). evsiu Media and Settings always stay, so there is always a way back to
     * everything; hidden apps are listed in Control Center to bring back.
     */
    fun canHide(pkg: String): Boolean = !pkg.startsWith("com.evsiu.") && pkg != "com.android.tv.settings" && pkg != "com.android.settings"

    /** the app switcher's list: most recent first, each app once, at most [max] */
    fun recent(list: List<String>, opened: String, max: Int = 8): List<String> = (listOf(opened) + list.filter { it != opened }).take(max)

    /** move the app at [from] to [to] (edit mode); returns the new package order to save */
    fun move(order: List<AppEntry>, from: Int, to: Int): List<String> {
        if (from !in order.indices) return order.map { it.pkg }
        val list = order.toMutableList()
        val a = list.removeAt(from)
        list.add(to.coerceIn(0, list.size), a)
        return list.map { it.pkg }
    }

    /** a D-pad step on the grid */
    enum class Dir { LEFT, RIGHT, UP, DOWN }

    /** [neighbour]'s answer for Up on the first row: the Top Shelf's buttons */
    const val SHELF = -1

    /**
     * Where the remote goes from tile [i] of [count] in rows of [cols]. The grid's own rule instead of Android's focus search, which
     * compares layout positions only and ignored where tiles were drawn, so every tile looked like the same spot and Left / Right /
     * Down did nothing (21 Dec 2026, "evsiu home is either frozen or i cant move around in it"). Edges stay put; Down onto a shorter
     * last row lands on its last tile.
     */
    fun neighbour(i: Int, dir: Dir, count: Int, cols: Int = SIZE): Int {
        if (count <= 0) return i
        val at = i.coerceIn(0, count - 1)
        val col = at % cols
        return when (dir) {
            Dir.LEFT -> if (col == 0) at else at - 1
            Dir.RIGHT -> if (col == cols - 1 || at == count - 1) at else at + 1
            Dir.UP -> if (at < cols) SHELF else at - cols
            Dir.DOWN -> if (at / cols == (count - 1) / cols) at else minOf(at + cols, count - 1)
        }
    }
}
