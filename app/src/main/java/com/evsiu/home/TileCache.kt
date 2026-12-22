package com.evsiu.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import java.io.File

/**
 * Finished tile pictures of other apps, kept on the box: opening every app's resources to read its icon took 1.6 to 1.9 s on the
 * Zidoo each time evsiu Home started. A tile is drawn again when its app was updated, its size changed or evsiu Home itself was
 * updated (the name says all of that); the older files of that app then go.
 */
object TileCache {
    private fun dir(c: Context) = File(c.cacheDir, "tiles").apply { mkdirs() }

    fun name(c: Context, pkg: String, w: Int, h: Int): String {
        val at = try { c.packageManager.getPackageInfo(pkg, 0).lastUpdateTime } catch (_: Exception) { 0L }
        return "$pkg-$at-${w}x$h-${HomeUpdate.installedCode(c)}"
    }

    fun load(c: Context, name: String): Pair<Bitmap, Bitmap?>? {
        val back = File(dir(c), "$name.b"); val front = File(dir(c), "$name.f")
        if (!back.exists()) return null
        return try {
            val b = BitmapFactory.decodeFile(back.path) ?: return null
            b to (if (front.exists()) BitmapFactory.decodeFile(front.path) ?: return null else null)
        } catch (_: OutOfMemoryError) { null }
    }

    fun save(c: Context, name: String, back: Bitmap, front: Bitmap?) {
        val d = dir(c)
        val pkg = name.substringBefore('-')
        d.listFiles()?.forEach { if (it.name.startsWith("$pkg-")) it.delete() }
        try {
            // the ground last: load() looks for it, so a half-written pair is never used
            front?.let { write(File(d, "$name.f"), it) }
            write(File(d, "$name.b"), back)
        } catch (_: Exception) { File(d, "$name.b").delete() }
    }

    private fun write(f: File, b: Bitmap) {
        val tmp = File(f.path + ".tmp")
        @Suppress("DEPRECATION")
        tmp.outputStream().use { b.compress(if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.PNG, 20, it) }
        tmp.renameTo(f)
    }
}
