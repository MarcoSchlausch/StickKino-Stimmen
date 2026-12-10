package de.stickkino.voice

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder

/**
 * Does nothing – an app that reads aloud with this voice (StickKino) binds to it with
 * BIND_IMPORTANT while reading. Android then counts this app as important as the one in front, so
 * on devices with little memory (Android Go) it is no longer ended in the middle of a film.
 */
class KeepAlive : Service() {
    private val binder = Binder()
    override fun onBind(intent: Intent?): IBinder = binder
}
