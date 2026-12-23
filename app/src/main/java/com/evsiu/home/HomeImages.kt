package com.evsiu.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import com.evsiu.home.core.home.Shelf
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/** a full-screen picture ready to show (already in GPU memory) with its glass */
class Pic(val bitmap: Bitmap, val frost: Frost?)

/**
 * Artwork for the home screen: backdrops and title logos from the app's own server only (`/api/img`, no sign-in needed), decoded to
 * at most the screen's width (a 4K TV gets 4K art; nothing larger is kept in memory), two downloads at a time, newest request first
 * served from a small LRU. Backdrops are opaque (RGB_565 would band the dark gradients of film art, so ARGB_8888 is kept: quality first).
 */
class HomeImages(private val allowed: (String) -> Boolean, private val maxWidth: Int, private val disk: File? = null) {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newFixedThreadPool(2) { r -> Thread(r, "evsiu-home-img").also { it.isDaemon = true; it.priority = Thread.NORM_PRIORITY - 1 } }
    private val cache = object : LruCache<String, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val waiting = HashMap<String, MutableList<(Bitmap?) -> Unit>>()

    @Volatile
    private var closed = false

    // full-screen pictures: about four 4K ones
    private val art = object : LruCache<String, Pic>(140 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Pic): Int = value.bitmap.allocationByteCount + 3 * 1024 * 1024 // and its glass
    }
    private val artWaiting = HashMap<String, MutableList<(Pic?) -> Unit>>()

    /** a backdrop with its glass, decoded, blurred and moved to the GPU off the main thread; [done] runs on the main thread */
    fun loadArt(from: String, done: (Pic?) -> Unit) {
        val url = Shelf.sized(from, maxWidth)
        art.get(url)?.let { done(it); return }
        if (closed || !allowed(url)) { done(null); return }
        artWaiting[url]?.let { it += done; return }
        artWaiting[url] = mutableListOf(done)
        io.execute {
            val pic = try { download(url, maxWidth)?.let { b -> val f = Frost.of(b); Pic(TileArt.gpu(b), f) } } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
            main.post {
                if (pic != null && !closed) art.put(url, pic)
                artWaiting.remove(url)?.forEach { it(if (closed) null else pic) }
            }
        }
    }

    /** another app needs the memory (a film is about to play): keep only what is on screen */
    fun trim() { art.trimToSize(36 * 1024 * 1024); cache.trimToSize(8 * 1024 * 1024) }

    /** a smaller picture, shown up to [px] wide; [done] runs on the main thread with the picture, or null when it could not be loaded */
    fun load(from: String, px: Int, done: (Bitmap?) -> Unit) {
        val url = Shelf.sized(from, px)
        cache.get(url)?.let { done(it); return }
        if (closed || !allowed(url)) { done(null); return }
        val list = waiting[url]
        if (list != null) { list += done; return }
        waiting[url] = mutableListOf(done)
        io.execute {
            val bmp = try { download(url, px) } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
            main.post {
                if (bmp != null && !closed) cache.put(url, bmp)
                waiting.remove(url)?.forEach { it(if (closed) null else bmp) }
            }
        }
    }

    private fun download(url: String, px: Int): Bitmap? {
        val kept = disk?.let { File(it, name(url)) }
        // a picture seen in the last days comes from the box itself: Home is complete at once, also before the network is up
        if (kept != null && kept.exists() && System.currentTimeMillis() - kept.lastModified() < KEEP_MS) decode(kept.readBytes(), px)?.let { return it }
        val bytes = try { fetch(url) } catch (e: Exception) { null }
        val b = bytes?.let { decode(it, px) }
        if (b == null) return if (kept != null && kept.exists()) decode(kept.readBytes(), px) else null
        if (kept != null) try { save(kept, bytes) } catch (_: Exception) { kept.delete() }
        return b
    }

    private fun fetch(url: String): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 5000
            c.readTimeout = 10000
            c.instanceFollowRedirects = false
            return if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null
        } finally {
            c.disconnect()
        }
    }

    private fun decode(bytes: ByteArray, px: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var sample = 1
        while (o.outWidth / (sample * 2) >= px) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun save(f: File, bytes: ByteArray) {
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.writeBytes(bytes)
        tmp.renameTo(f)
        // the oldest go first once there are more than MAX_FILES (a shelf holds 8 titles: a picture and a logo each)
        f.parentFile?.listFiles()?.sortedByDescending { it.lastModified() }?.drop(MAX_FILES)?.forEach { it.delete() }
    }

    private fun name(url: String) = MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(java.util.Locale.US, it) }

    fun close() {
        closed = true
        io.shutdownNow()
        cache.evictAll()
        art.evictAll()
    }

    private companion object {
        const val KEEP_MS = 3 * 86_400_000L
        const val MAX_FILES = 40
    }
}
