package com.evsiu.home.core.home

/** a folder on the home grid: its own place in the order (as "folder:<id>") and the apps inside, in their order */
data class Folder(val id: String, val name: String, val apps: List<String>)

/**
 * Folders (21 Dec 2026, Apple TV parity: hold Select > New Folder / Move to …). A folder sits in the grid like an app and opens to
 * its own grid. Stored in the home screen's settings as one line; these are the rules, HomeActivity / FolderView draw them.
 */
object Folders {
    const val PREFIX = "folder:"
    private const val F = '\u001e' // between folders
    private const val P = '\u001f' // between a folder's parts

    /** the box's helper apps: useful once in a while, so they start out together in one folder instead of filling the grid */
    private val TOOLS = listOf(
        "com.zidoo.control.center", "com.zidoo.shortcut.key", "com.zidoo.custom.power", "com.zidoo.usb.install", "com.zidoo.clear", "com.zidoo.ota.update",
        "com.zidoo.key.installation", "com.zidoo.rs232.control", "com.zidoo.setupwizard", "com.zidoo.cnc", "de.szalkowski.activitylauncher",
    )

    /** the folder a fresh evsiu Home starts with, or none when the box has only a few of [TOOLS] */
    fun starter(installed: List<AppEntry>): List<Folder> {
        val have = installed.map { it.pkg }.toSet()
        val inside = TOOLS.filter { it in have }
        return if (inside.size < 3) emptyList() else listOf(Folder("1", "Box tools", inside))
    }

    /** names offered for a folder (picked with the remote, no typing) */
    val NAMES = listOf("Movies and TV", "Music", "Games", "Sports", "Kids", "Photos", "Box tools", "More")

    fun rename(list: List<Folder>, id: String, name: String): List<Folder> = list.map { if (it.id == id) it.copy(name = name) else it }

    fun isFolder(pkg: String) = pkg.startsWith(PREFIX)
    fun idOf(pkg: String) = pkg.removePrefix(PREFIX)

    fun parse(s: String?): List<Folder> {
        if (s.isNullOrEmpty()) return emptyList()
        return s.split(F).mapNotNull { part ->
            val bits = part.split(P)
            if (bits.size != 3 || bits[0].isBlank() || bits[1].isBlank()) null
            else Folder(bits[0], bits[1], bits[2].split(',').filter { it.isNotBlank() }.distinct())
        }.distinctBy { it.id }
    }

    fun encode(list: List<Folder>): String = list.joinToString(F.toString()) { f -> f.id + P + f.name.replace(F, ' ').replace(P, ' ') + P + f.apps.joinToString(",") }

    /** a new folder holding [pkg]: "Folder", then "Folder 2", "Folder 3" … */
    fun create(list: List<Folder>, pkg: String): Pair<List<Folder>, Folder> {
        val names = list.map { it.name }.toSet()
        val name = generateSequence(1) { it + 1 }.map { if (it == 1) "Folder" else "Folder $it" }.first { it !in names }
        val id = generateSequence(1) { it + 1 }.map { it.toString() }.first { n -> list.none { it.id == n } }
        val f = Folder(id, name, listOf(pkg))
        return (remove(list, pkg) + f) to f
    }

    /** puts [pkg] at the end of folder [id] (out of any other folder) */
    fun add(list: List<Folder>, id: String, pkg: String): List<Folder> =
        remove(list, pkg).map { if (it.id == id) it.copy(apps = it.apps + pkg) else it }

    /** takes [pkg] out of whatever folder holds it; a folder left empty goes away */
    fun remove(list: List<Folder>, pkg: String): List<Folder> =
        list.map { it.copy(apps = it.apps - pkg) }.filter { it.apps.isNotEmpty() }

    fun dissolve(list: List<Folder>, id: String): List<Folder> = list.filter { it.id != id }

    /**
     * The grid's entries: installed apps that are in no folder, plus one entry per folder that still holds an installed app (its
     * label is the folder's name). The person's order then places them (Dock.arrange).
     */
    fun grid(installed: List<AppEntry>, folders: List<Folder>): List<AppEntry> {
        val have = installed.map { it.pkg }.toSet()
        val inside = folders.flatMap { it.apps }.toSet()
        return installed.filter { it.pkg !in inside } + folders.filter { f -> f.apps.any { it in have } }.map { AppEntry(PREFIX + it.id, it.name) }
    }

    /** a folder's apps that are installed, in the folder's order */
    fun contents(f: Folder, installed: List<AppEntry>): List<AppEntry> = f.apps.mapNotNull { p -> installed.firstOrNull { it.pkg == p } }
}
