package com.metrowin.metrogram.lock

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.metrowin.metrogram.telegram.Telegram

/** Leaves the account and deletes what this app keeps on the phone, outside the database of TDLib (which Telegram's own log out wipes). */
object LocalData {
    private val prefs = listOf("tgnotify", "tgmedia", "tgsecurity", "tgproxy")

    /** Signs out at Telegram (TDLib then deletes its database and files), removes the code of the lock, the choices, the notifications and the temporary files. */
    fun wipe(context: Context, logOut: Boolean = true) {
        val app = context.applicationContext
        if (logOut) runCatching { Telegram.session(app).logOut() }
        AppLock.disable(app)
        prefs.forEach { app.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().apply() }
        runCatching { NotificationManagerCompat.from(app).cancelAll() }
        app.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        // The phrases kept for quick answers are the person's own words: they go with the rest.
        java.io.File(app.noBackupFilesDir, "templates.dat").delete()
        com.metrowin.metrogram.telegram.TgBook.reset()
    }
}
