package com.evsiu.home

import android.service.dreams.DreamService

/**
 * The box's own screen saver (Settings > Screen saver > evsiu): Android starts it after the idle time set there, in every app,
 * as tvOS does. Shows ScreenSaverView; any key wakes the box back to where it was.
 */
class EvsiuDream : DreamService() {
    private var view: ScreenSaverView? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = true
        val v = ScreenSaverView(this, MediaLink(this))
        view = v
        setContentView(v)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        view?.start()
    }

    override fun onDreamingStopped() {
        view?.stop()
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        view?.stop()
        view = null
        super.onDetachedFromWindow()
    }
}
