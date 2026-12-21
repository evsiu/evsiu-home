package com.evsiu.home

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import com.evsiu.home.core.home.NowPlaying

/** exists only so the person can give evsiu Home Notification access, which is what lets it read other apps' media sessions */
class NowPlayingListener : NotificationListenerService()

/** what is playing in any app (core/home/NowPlaying.kt); null fields when nothing plays or access is off */
object NowPlayingAccess {
    data class Item(val title: String, val sub: String, val playing: Boolean, val controller: MediaController)

    private fun component(ctx: Context) = ComponentName(ctx, NowPlayingListener::class.java)

    /** false until the person turns on Notification access for evsiu Home */
    fun allowed(ctx: Context): Boolean = try {
        ctx.getSystemService(MediaSessionManager::class.java)?.getActiveSessions(component(ctx)); true
    } catch (_: SecurityException) { false }

    fun current(ctx: Context): Item? {
        val list = try { ctx.getSystemService(MediaSessionManager::class.java)?.getActiveSessions(component(ctx)) } catch (_: SecurityException) { null } ?: return null
        val c = NowPlaying.pick(list) { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: return null
        val md = c.metadata
        val app = try { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(c.packageName, 0)).toString() } catch (_: Exception) { null }
        val (t, s) = NowPlaying.lines(md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
            md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST), app) ?: return null
        return Item(t, s, c.playbackState?.state == PlaybackState.STATE_PLAYING, c)
    }
}
