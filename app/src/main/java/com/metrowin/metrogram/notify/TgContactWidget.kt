package com.metrowin.metrogram.notify

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.security.AtomicEncryptedFile
import com.metrowin.metrogram.telegram.TelegramActivity
import com.metrowin.metrogram.telegram.TgSession
import com.metrowin.metrogram.telegram.plus
import com.metrowin.metrogram.ui.Look
import com.metrowin.metrogram.ui.underWhite
import java.io.File
import org.json.JSONArray

/** A widget for one chat: its name and the last message. Sealed like the other widget; nothing is said of a locked, hidden or blurred chat, or while the app is locked. */
class TgContactWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PIN) return super.onReceive(context, intent)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        val chat = intent.getLongExtra(NotifyIds.EXTRA_CHAT, 0)
        if (id == 0 || chat == 0L) return
        prefs(context).edit { putLong(key(id), chat) }
        write(context, id, intent.getStringExtra(TITLE).orEmpty(), "")
        draw(context, id)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = ids.forEach { draw(context, it) }

    override fun onDeleted(context: Context, ids: IntArray) = ids.forEach { id -> prefs(context).edit { remove(key(id)) }; file(context, id).delete(); Unit }

    companion object {
        private const val PIN = "com.metrowin.metrogram.widget.PIN"
        private const val TITLE = "title"

        private fun prefs(context: Context) = context.getSharedPreferences(WidgetPrefs.FILE, Context.MODE_PRIVATE)
        private fun key(id: Int) = "w$id"
        private fun file(context: Context, id: Int) = File(context.noBackupFilesDir, "widget_chat_$id.dat")
        private fun ids(context: Context) = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, TgContactWidget::class.java))

        private fun write(context: Context, id: Int, title: String, text: String) =
            AtomicEncryptedFile(file(context, id), TgWidget.crypt).write(JSONArray(listOf(title, text)).toString())

        fun pin(context: Context, chat: Long, title: String): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            if (!manager.isRequestPinAppWidgetSupported) return false
            val done = Intent(context, TgContactWidget::class.java).setAction(PIN).putExtra(NotifyIds.EXTRA_CHAT, chat).putExtra(TITLE, title.take(40))
            // Mutable: the launcher adds the id of the new widget.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            return runCatching { manager.requestPinAppWidget(ComponentName(context, TgContactWidget::class.java), null, PendingIntent.getBroadcast(context, chat.hashCode(), done, flags)) }.getOrDefault(false)
        }

        fun update(context: Context, s: TgSession) = ids(context).forEach { id ->
            val chat = prefs(context).getLong(key(id), 0)
            val row = s.store.main.value.firstOrNull { it.id == chat } ?: return@forEach
            val p = s.store.local.plus(chat)
            val quiet = p.hidden || p.locked || p.blur
            write(context, id, p.alias.ifBlank { if (p.hidden) "" else row.title.take(40) }, if (quiet) "" else row.preview.text.take(160))
            draw(context, id)
        }

        fun erase(context: Context) = ids(context).forEach { file(context, it).delete(); draw(context, it) }

        private fun draw(context: Context, id: Int) {
            val chat = prefs(context).getLong(key(id), 0)
            val words = runCatching { JSONArray(AtomicEncryptedFile(file(context, id), TgWidget.crypt).read()!!).let { it.getString(0) to it.getString(1) } }.getOrNull()
            val v = RemoteViews(context.packageName, R.layout.tg_widget)
            Look.load(context)
            v.setInt(R.id.tg_widget_root, "setBackgroundColor", underWhite(Look.accentColor(context)).toArgb())
            val locked = AppLock.namesHidden(context)
            v.setTextViewText(R.id.tg_widget_head, if (locked) context.getString(R.string.tg_l10_widget_locked) else words?.first?.ifBlank { null } ?: context.getString(R.string.app_name))
            val text = if (locked) "" else words?.second.orEmpty()
            v.setViewVisibility(R.id.tg_widget_l1, if (text.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE)
            v.setTextViewText(R.id.tg_widget_l1, text)
            val open = Intent(context, TelegramActivity::class.java).setAction(NotifyIds.ACTION_OPEN).putExtra(NotifyIds.EXTRA_CHAT, chat).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val tap = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            v.setOnClickPendingIntent(R.id.tg_widget_root, tap)
            v.setOnClickPendingIntent(R.id.tg_widget_l1, tap)
            AppWidgetManager.getInstance(context).updateAppWidget(id, v)
        }
    }
}
