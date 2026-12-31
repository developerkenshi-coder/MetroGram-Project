package com.metrowin.metrogram.notify

import com.metrowin.metrogram.telegram.plus
import androidx.compose.ui.graphics.toArgb
import com.metrowin.metrogram.ui.underWhite
import com.metrowin.metrogram.ui.Look
import androidx.core.content.edit
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.security.AtomicEncryptedFile
import com.metrowin.metrogram.security.Crypt
import com.metrowin.metrogram.security.KeystoreCrypt
import com.metrowin.metrogram.telegram.TelegramActivity
import com.metrowin.metrogram.telegram.TgChatRow
import com.metrowin.metrogram.telegram.TgSession
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import org.json.JSONArray
import org.json.JSONObject

/** Whether the widget of unread chats shows the names (idea 92); off at first: then it only counts. */
data class WidgetOptions(val names: Boolean = false)

object WidgetPrefs {
    const val FILE = "tgwidget"
    private val state = MutableStateFlow(WidgetOptions())
    @Volatile private var loaded = false

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun flow(context: Context): StateFlow<WidgetOptions> {
        if (!loaded) synchronized(this) { if (!loaded) { state.value = WidgetOptions(prefs(context).getBoolean("names", false)); loaded = true } }
        return state.asStateFlow()
    }

    fun save(context: Context, o: WidgetOptions) { prefs(context).edit { putBoolean("names", o.names) }; loaded = true; state.value = o }
    fun reload(context: Context) { loaded = false; flow(context) }
}

/** What the widget last knew: the number of unread chats and messages, and (only when the person allowed names) the busiest few as id, title and unread. */
data class WidgetSnapshot(val chats: Int = 0, val messages: Int = 0, val top: List<Triple<Long, String, Int>> = emptyList(), /** The tiny pictures of the named chats, as Telegram sends them (base64). */ val faces: Map<Long, String> = emptyMap()) {
    fun toJson(): String = JSONObject().put("v", 1).put("c", chats).put("m", messages)
        .put("t", JSONArray(top.map { (id, title, n) -> JSONArray(listOf(id, title, n)) })).put("f", JSONObject(faces.mapKeys { it.key.toString() })).toString()

    companion object {
        fun fromJson(text: String): WidgetSnapshot = JSONObject(text).let { j ->
            require(j.optInt("v") == 1)
            val t = j.optJSONArray("t")
            WidgetSnapshot(j.optInt("c"), j.optInt("m"), (0 until (t?.length() ?: 0)).map { i -> t!!.getJSONArray(i).let { Triple(it.getLong(0), it.getString(1), it.getInt(2)) } }, j.optJSONObject("f")?.let { f -> f.keys().asSequence().associate { it.toLong() to f.getString(it) } }.orEmpty())
        }

        /** The counting of unread chats that are not muted and not a message request; [names] keeps the first [SHOWN] by their order in the list. */
        fun of(rows: List<TgChatRow>, names: Boolean): WidgetSnapshot {
            val unread = rows.filter { !it.muted && it.request == 0L && (it.unread > 0 || it.markedUnread) }
            val shown = if (names) unread.take(SHOWN) else emptyList()
            return WidgetSnapshot(unread.size, unread.sumOf { it.unread }, shown.map { Triple(it.id, it.title.take(40), it.unread) }, shown.mapNotNull { r -> r.face?.mini?.let { r.id to java.util.Base64.getEncoder().encodeToString(it) } }.toMap())
        }
    }
}

/** What the widget draws: locked (nothing else), nothing to read, only the numbers, or the chats by name. */
sealed interface WidgetRows {
    data object Locked : WidgetRows
    data object Empty : WidgetRows
    data class Count(val chats: Int, val messages: Int) : WidgetRows
    data class Names(val lines: List<Triple<Long, String, Int>>, val more: Int) : WidgetRows
}

const val SHOWN = 5

fun widgetRows(s: WidgetSnapshot, names: Boolean, hidden: Boolean): WidgetRows = when {
    hidden -> WidgetRows.Locked
    s.chats == 0 -> WidgetRows.Empty
    names && s.top.isNotEmpty() -> WidgetRows.Names(s.top.take(SHOWN), (s.chats - SHOWN).coerceAtLeast(0))
    else -> WidgetRows.Count(s.chats, s.messages)
}

/** The sealed snapshot, kept like the statistics (the keys of the keystore, no copy in a backup): the widget may be redrawn when the process is not alive. */
class TgWidgetStore(file: File, crypt: Crypt) {
    private val sealed = AtomicEncryptedFile(file, crypt)
    fun read(): WidgetSnapshot = runCatching { WidgetSnapshot.fromJson(sealed.read()!!) }.getOrDefault(WidgetSnapshot())
    fun write(s: WidgetSnapshot) { sealed.write(s.toJson()) }
}

object TgWidget {
    const val FILE = "widget.dat"
    private fun file(context: Context) = File(context.applicationContext.noBackupFilesDir, FILE)
    @Volatile internal var crypt: Crypt = KeystoreCrypt

    fun read(context: Context) = TgWidgetStore(file(context), crypt).read()
    fun write(context: Context, s: WidgetSnapshot) = TgWidgetStore(file(context), crypt).write(s)
    fun erase(context: Context) { file(context).delete(); refresh(context) }

    private fun open(context: Context, chat: Long, code: Int): PendingIntent {
        val i = Intent(context, TelegramActivity::class.java).setAction(if (chat == 0L) Intent.ACTION_MAIN else NotifyIds.ACTION_OPEN)
            .putExtra(NotifyIds.EXTRA_CHAT, chat).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(context, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private val LINES = intArrayOf(R.id.tg_widget_l1, R.id.tg_widget_l2, R.id.tg_widget_l3, R.id.tg_widget_l4, R.id.tg_widget_l5)

    private val FACES = intArrayOf(R.id.tg_widget_f1, R.id.tg_widget_f2, R.id.tg_widget_f3, R.id.tg_widget_f4, R.id.tg_widget_f5)

    /** The widget as it is now: the lock is looked at here too, so a widget redrawn after a cold start never names a chat. */
    fun views(context: Context, rows: WidgetRows, faces: Map<Long, String> = emptyMap()): RemoteViews = RemoteViews(context.packageName, R.layout.tg_widget).also { v ->
        // The colour of the app fills the tile, as on a start screen.
        Look.load(context)
        v.setInt(R.id.tg_widget_root, "setBackgroundColor", underWhite(Look.accentColor(context)).toArgb())
        v.setTextViewTextSize(R.id.tg_widget_head, android.util.TypedValue.COMPLEX_UNIT_SP, if (rows is WidgetRows.Count) 28f else 20f)
        FACES.forEach { v.setViewVisibility(it, android.view.View.GONE) }
        v.setOnClickPendingIntent(R.id.tg_widget_root, open(context, 0, 0))
        LINES.forEach { v.setViewVisibility(it, android.view.View.GONE) }
        when (rows) {
            WidgetRows.Locked -> v.setTextViewText(R.id.tg_widget_head, context.getString(R.string.tg_l10_widget_locked))
            WidgetRows.Empty -> v.setTextViewText(R.id.tg_widget_head, context.getString(R.string.tg_l10_widget_empty))
            is WidgetRows.Count -> v.setTextViewText(R.id.tg_widget_head, context.getString(R.string.tg_l10_widget_count, rows.messages, rows.chats))
            is WidgetRows.Names -> {
                v.setTextViewText(R.id.tg_widget_head, context.getString(R.string.tg_l10_widget_head))
                rows.lines.forEachIndexed { i, (id, title, n) ->
                    v.setViewVisibility(LINES[i], android.view.View.VISIBLE)
                    v.setTextViewText(LINES[i], if (n > 0) "$title  $n" else title)
                    faces[id]?.let { f -> runCatching { java.util.Base64.getDecoder().decode(f).let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull() }?.let { v.setImageViewBitmap(FACES[i], it); v.setViewVisibility(FACES[i], android.view.View.VISIBLE) }
                    v.setOnClickPendingIntent(LINES[i], open(context, id, i + 1))
                }
                if (rows.more > 0) v.setTextViewText(R.id.tg_widget_head, context.getString(R.string.tg_l10_widget_head_more, rows.more))
            }
        }
    }

    fun refresh(context: Context) {
        val app = context.applicationContext
        val manager = AppWidgetManager.getInstance(app)
        val ids = manager.getAppWidgetIds(ComponentName(app, TgWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val snapshot = read(app)
        val rows = widgetRows(snapshot, WidgetPrefs.flow(app).value.names, AppLock.namesHidden(app))
        val full = views(app, rows, snapshot.faces)
        // Three sizes of tile (Android 12 and later choose by the room): the small one only counts, the medium names two chats, the wide one all five.
        val shown = if (android.os.Build.VERSION.SDK_INT < 31) full else RemoteViews(
            mapOf(
                android.util.SizeF(40f, 40f) to views(app, smallRows(rows, snapshot)),
                android.util.SizeF(180f, 110f) to views(app, if (rows is WidgetRows.Names) rows.copy(lines = rows.lines.take(2), more = snapshot.chats - rows.lines.take(2).size) else rows, snapshot.faces),
                android.util.SizeF(180f, 200f) to full,
            ),
        )
        ids.forEach { manager.updateAppWidget(it, shown) }
    }
}

/** What the smallest tile says: never more than [rows] does, and only the number where the names would be. */
fun smallRows(rows: WidgetRows, s: WidgetSnapshot): WidgetRows = if (rows is WidgetRows.Names) WidgetRows.Count(s.chats, s.messages) else rows

class TgWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = TgWidget.refresh(context)
}

/** Keeps the snapshot and the widget up to date while the account is open: after a pause of a second, so a burst of messages is one write. The lock and the choice are watched too. */
@OptIn(FlowPreview::class)
class TgWidgetFeed(private val context: Context, scope: CoroutineScope, s: TgSession, options: StateFlow<WidgetOptions>, locked: StateFlow<Boolean>, private val settle: Long = 1_000) {
    init {
        scope.launch {
            combine(s.store.main.map { rows -> rows.map { listOf(it.id, it.title, it.unread, it.muted, it.markedUnread, it.request, it.preview.text) } }.distinctUntilChanged(), options, locked) { _, o, _ -> o }.collectLatest { o ->
                delay(settle)
                TgWidget.write(context, WidgetSnapshot.of(s.store.main.value.filterNot { s.store.local.plus(it.id).hidden }, o.names))
                TgWidget.refresh(context)
                TgContactWidget.update(context, s)
            }
        }
        // A log out: the snapshot goes and the widget shows nothing more than "nothing to read".
        s.observe { u -> if (u is TdApi.UpdateAuthorizationState && u.authorizationState is TdApi.AuthorizationStateLoggingOut) { TgWidget.erase(context); TgContactWidget.erase(context) } }
    }
}
