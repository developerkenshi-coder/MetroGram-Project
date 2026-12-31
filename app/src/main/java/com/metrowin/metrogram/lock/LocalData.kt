package com.metrowin.metrogram.lock

import androidx.core.content.edit
import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.metrowin.metrogram.telegram.Telegram

/** Leaves the account and deletes what this app keeps on the phone, outside the database of TDLib (which Telegram's own log out wipes). */
object LocalData {
    private val prefs = listOf("tgnotify", "tgmedia", "tgsecurity", "tgproxy", "tgsafe", "tgtile", "tgshare", "tgwidget", "tgcalm", "tgcalls", "tgbackup")

    /** Signs out every account at Telegram (TDLib then deletes its database and files), removes the code of the lock, the choices, the notifications and the temporary files. */
    fun wipe(context: Context, logOut: Boolean = true) {
        val app = context.applicationContext
        if (logOut) runCatching { Telegram.wipeAll(app) }
        AppLock.disable(app)
        prefs.forEach { app.getSharedPreferences(it, Context.MODE_PRIVATE).edit { clear() } }
        // The tile and Direct Share go back to their plain state, and what another app shared and was not sent is let go.
        com.metrowin.metrogram.notify.TilePrefs.reload(app)
        com.metrowin.metrogram.notify.SharePrefs.reload(app)
        com.metrowin.metrogram.telegram.TgShare.clear()
        com.metrowin.metrogram.notify.WidgetPrefs.reload(app)
        com.metrowin.metrogram.notify.TgWidget.erase(app)
        com.metrowin.metrogram.notify.TgContactWidget.erase(app)
        runCatching { NotificationManagerCompat.from(app).cancelAll() }
        app.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        // The copies of sealed files that could not be read, and the trace of the last crash.
        listOf(app.noBackupFilesDir, app.filesDir).forEach { dir -> dir.walk().filter { it.name.endsWith(".bad") || it.name.endsWith(".prev") || it.name == com.metrowin.metrogram.telegram.TgCrash.FILE }.forEach { it.delete() } }
        // The phrases kept for quick answers are the person's own words: they go with the rest.
        java.io.File(app.noBackupFilesDir, "templates.dat").delete()
        com.metrowin.metrogram.telegram.TgBook.reset()
        // The notes, labels, things to read later and exceptions of notification, the same way; the reminders that were set are cancelled.
        com.metrowin.metrogram.notify.TgReminders.cancelAll(app)
        com.metrowin.metrogram.notify.TgBirthdayAlarm.cancel(app)
        com.metrowin.metrogram.telegram.TgLocalBook.of(app).wipe()
        com.metrowin.metrogram.telegram.TgLocalBook.reset()
        // The rules of download, favorite chats, the data counter and the place of the videos, the same way.
        // The statistics of messages (counters only) go too.
        com.metrowin.metrogram.telegram.TgActivityBook.of(app).wipe()
        com.metrowin.metrogram.telegram.TgActivityBook.reset()
        com.metrowin.metrogram.telegram.TgMediaBoxBook.of(app).wipe()
        com.metrowin.metrogram.telegram.TgMediaBoxBook.reset()
        // The language of translations, the reading mode, the queue to read offline and the live locations, the same way; a share still running is told to stop first.
        com.metrowin.metrogram.telegram.TgLiveService.stop(app)
        com.metrowin.metrogram.telegram.TgRichBook.of(app).wipe()
        com.metrowin.metrogram.telegram.TgRichBook.reset()
        // The look of the chats and the picture of the background go too (the icon of the disguise is the person's choice in the system and stays).
        com.metrowin.metrogram.telegram.TgLook.wipe(app)
        // The choices of safety and fraud, the messages uncovered by the privacy screen, and the code that waited in the clipboard.
        com.metrowin.metrogram.telegram.TgSafe.wipe(app)
        com.metrowin.metrogram.telegram.TgClip.reset()
    }
}
