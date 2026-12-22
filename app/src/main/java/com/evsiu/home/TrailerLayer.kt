package com.evsiu.home

import android.app.Activity
import android.media.MediaCodecList
import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.evsiu.home.core.home.Trailer

/**
 * The Top Shelf trailer (core/home/Trailer.kt has the rules): evsiu Media's preview clip on a SurfaceView under the artwork,
 * so it reaches the TV through the hardware video plane at full resolution (4K VP9 decoded in hardware, like evsiu Media's own
 * PreviewLayer). The artwork fades out on the first picture and back in when the clip ends or stops.
 */
@OptIn(UnstableApi::class)
class TrailerLayer(private val activity: Activity, private val host: FrameLayout, private val events: Events) {
    interface Events {
        fun onFirstFrame()
        fun onEnded()
        /** stopped for any reason (ended, error, a key, another title): the artwork comes back */
        fun onStopped(report: Map<String, Any?>)
    }

    private val ui = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var surface: SurfaceView? = null
    private var bars = floatArrayOf(0f, 0f, 0f, 0f)
    private var video = VideoSize.UNKNOWN
    private var endTimer: Runnable? = null
    private var dog: Runnable? = null
    private var ramp: Runnable? = null
    private var shownVolume = 0f
    private var report = LinkedHashMap<String, Any?>()
    private var t0 = 0L
    var playing = false
        private set

    companion object {
        const val FIRST_FRAME_MS = 12_000L
        const val VOLUME = 1f

        fun vp9Max(): Int = try {
            var best = 0
            for (info in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) {
                if (info.isEncoder || !info.supportedTypes.any { it.equals("video/x-vnd.on2.vp9", true) }) continue
                val name = info.name.lowercase()
                if (name.startsWith("omx.google") || name.startsWith("c2.android")) continue // software
                val caps = info.getCapabilitiesForType("video/x-vnd.on2.vp9").videoCapabilities ?: continue
                for ((w, h) in listOf(3840 to 2160, 2560 to 1440, 1920 to 1080)) if (h > best && caps.areSizeAndRateSupported(w, h, 30.0)) best = h
            }
            best
        } catch (_: RuntimeException) { 0 }

        /** the TV's output height (its HDMI mode, not the UI's size) */
        fun screenHeight(a: Activity): Int = try {
            @Suppress("DEPRECATION")
            val d = a.windowManager.defaultDisplay
            maxOf(0, minOf(d.mode.physicalHeight, d.mode.physicalWidth))
        } catch (_: RuntimeException) { 0 }
    }

    fun play(clip: Trailer.Status.Ready, title: String) {
        stop()
        bars = clip.bars
        report = linkedMapOf("title" to title, "video" to "", "audio" to "", "size" to "", "dropped" to 0, "firstFrameMs" to -1L)
        t0 = System.currentTimeMillis()
        val sv = SurfaceView(activity).apply { isFocusable = false }
        host.addView(sv, FrameLayout.LayoutParams(1, 1))
        surface = sv
        host.visibility = View.VISIBLE
        val p = ExoPlayer.Builder(activity)
            // a 60 s clip: a short buffer (a 4K clip at ~11 Mbit/s is ~20 MB for 15 s)
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 15_000, 700, 1_500).build())
            .build()
        player = p
        p.setVideoSurfaceView(sv)
        p.volume = 0f
        shownVolume = 0f
        p.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) { video = size; layout() }
            override fun onRenderedFirstFrame() {
                if (player !== p) return
                report["firstFrameMs"] = System.currentTimeMillis() - t0
                dog?.let { ui.removeCallbacks(it) }
                playing = true
                rampTo(VOLUME, 700)
                events.onFirstFrame()
                // leave before the trailer's closing card (measured on the server), as the web banner does
                clip.endSec?.let { end ->
                    val r = Runnable { if (player === p) finish(ended = true) }
                    endTimer = r
                    ui.postDelayed(r, ((end - clip.startSec).coerceAtLeast(5.0) * 1000).toLong())
                }
            }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED && player === p) finish(ended = true) }
            override fun onPlayerError(error: PlaybackException) {
                report["error"] = error.errorCodeName
                report["cause"] = generateSequence<Throwable>(error.cause) { it.cause }.take(4).joinToString(" < ") { "${it.javaClass.name}: ${it.message} @ ${it.stackTrace.firstOrNull()}" }
                if (player === p) finish(ended = false)
            }
        })
        p.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) { report["video"] = decoderName }
            override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) { report["audio"] = decoderName }
            override fun onVideoSizeChanged(eventTime: AnalyticsListener.EventTime, videoSize: VideoSize) { report["size"] = "${videoSize.width}x${videoSize.height}" }
            override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) { report["dropped"] = (report["dropped"] as Int) + droppedFrames }
        })
        val d = Runnable { if (player === p && !playing) { report["error"] = "NO_FIRST_FRAME"; finish(ended = false) } }
        dog = d
        ui.postDelayed(d, FIRST_FRAME_MS)
        p.setMediaItem(MediaItem.fromUri(clip.url), 0L)
        p.playWhenReady = true
        p.prepare()
    }

    /** stops at once (silently fading out the sound is not worth a frame of lag when a key was pressed) */
    fun stop() {
        if (player == null && surface == null) return
        finish(ended = false)
    }

    private fun finish(ended: Boolean) {
        endTimer?.let { ui.removeCallbacks(it) }; endTimer = null
        dog?.let { ui.removeCallbacks(it) }; dog = null
        ramp?.let { ui.removeCallbacks(it) }; ramp = null
        val p = player
        player = null
        val was = playing
        playing = false
        report["ms"] = System.currentTimeMillis() - t0
        report["ended"] = ended
        if (p != null) { p.volume = 0f; p.release() }
        surface?.let { host.removeView(it) }
        surface = null
        video = VideoSize.UNKNOWN
        host.visibility = View.GONE
        if (p != null) {
            if (ended && was) events.onEnded()
            events.onStopped(HashMap(report))
        }
    }

    private fun layout() {
        val sv = surface ?: return
        val W = host.width.toFloat().takeIf { it > 0 } ?: return
        val H = host.height.toFloat().takeIf { it > 0 } ?: return
        val vw = video.width * (if (video.pixelWidthHeightRatio > 0) video.pixelWidthHeightRatio else 1f)
        val c = Trailer.cover(W, H, vw, video.height.toFloat(), bars)
        sv.layoutParams = FrameLayout.LayoutParams(c[0].toInt(), c[1].toInt()).apply { leftMargin = c[2].toInt(); topMargin = c[3].toInt() }
    }

    private fun rampTo(target: Float, ms: Long) {
        ramp?.let { ui.removeCallbacks(it) }
        val p = player ?: return
        val from = shownVolume
        val start = System.currentTimeMillis()
        val r = object : Runnable {
            override fun run() {
                val k = ((System.currentTimeMillis() - start).toFloat() / ms).coerceIn(0f, 1f)
                shownVolume = from + (target - from) * k
                p.volume = shownVolume
                if (k < 1f && player === p) ui.postDelayed(this, 32)
            }
        }
        ramp = r
        ui.post(r)
    }
}
