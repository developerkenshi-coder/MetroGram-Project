package com.metrowin.metrogram.telegram

import androidx.core.content.edit
import android.content.Context
import com.metrowin.metrogram.security.PassCrypt
import com.metrowin.metrogram.ui.Look
import org.json.JSONArray
import org.json.JSONObject

/** What came of reading a backup: [Restored], a passphrase that does not open it, or a file that is not a backup of this app (or of a newer one). */
enum class TgRestore { Restored, WrongPassphrase, NotABackup }

class TgBackupInfo(val at: Long, val local: TgLocalData, val templates: Int)

/**
 * The backup of the choices of the person (idea 65): the settings of the look, of the notifications, of focus and alerts and of the media, and everything [TgLocalData] keeps (labels, notes,
 * exceptions of notification, swipes, VIP chats, words to watch...). It goes into one file sealed by [PassCrypt] (PBKDF2 and AES-GCM): without the passphrase it is noise, and the passphrase is
 * not kept anywhere, so it cannot be recovered. Never in the backup: the lock and the biometric choice, the safety choices, the proxies and the keys (they are not to travel in a file), the
 * messages and the files of the chats (Telegram keeps them), and the things put aside to read later (their reminders are alarms of this phone; the list on the phone is kept as it is).
 * The chat ids in a backup belong to the account that made it: on another account the labels and notes of chats that account does not have stay unseen.
 */
object TgBackup {
    /** The preference files that are saved; the name of the file and its content as the app wrote it. */
    val PREFS = listOf("look", "tglook", "tgnotify", "tgcalm", "tgmedia", "tgtile", "tgshare", "tgwidget")
    private const val VERSION = 1
    private const val APP = "metrogram"

    /** The backup as readable text (never written as it is: [seal] seals it). */
    fun write(context: Context, local: TgLocal, now: Long): ByteArray {
        val prefs = JSONObject()
        PREFS.forEach { name ->
            val one = JSONObject()
            context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE).all.forEach { (k, v) ->
                when (v) {
                    is Boolean -> one.put(k, JSONArray().put("b").put(v))
                    is Int -> one.put(k, JSONArray().put("i").put(v))
                    is Long -> one.put(k, JSONArray().put("l").put(v))
                    is Float -> one.put(k, JSONArray().put("f").put(v.toDouble()))
                    is String -> one.put(k, JSONArray().put("s").put(v))
                    is Set<*> -> one.put(k, JSONArray().put("z").put(JSONArray(v.filterIsInstance<String>())))
                }
            }
            prefs.put(name, one)
        }
        val templates = JSONArray(runCatching { TgBook.of(context).all().map { it.text } }.getOrDefault(emptyList()))
        return JSONObject().put("v", VERSION).put("app", APP).put("templates", templates).put("at", now).put("local", local.data.value.toJson()).put("prefs", prefs).toString().toByteArray()
    }

    fun seal(context: Context, local: TgLocal, passphrase: String, now: Long): ByteArray = PassCrypt.seal(write(context, local, now), passphrase)

    /** Puts a backup back: the choices are replaced by the ones in the file (a file that does not open or does not read changes nothing). */
    fun restore(context: Context, local: TgLocal, file: ByteArray, passphrase: String): TgRestore {
        if (!PassCrypt.isSealed(file)) return TgRestore.NotABackup
        val plain = PassCrypt.open(file, passphrase) ?: return TgRestore.WrongPassphrase
        // Read everything first: a file that is half wrong must not leave half of it applied.
        var phrases = emptyList<String>()
        val read = runCatching {
            val j = JSONObject(String(plain))
            require(j.getInt("v") == VERSION && j.getString("app") == APP)
            val data = TgLocalData.fromJson(j.getString("local"))
            val prefs = j.getJSONObject("prefs")
            phrases = j.optJSONArray("templates")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
            data to PREFS.associateWith { name -> prefs.optJSONObject(name)?.let { o -> o.keys().asSequence().associateWith { k -> o.getJSONArray(k) } }.orEmpty() }
        }.getOrNull() ?: return TgRestore.NotABackup
        val (data, prefs) = read
        local.update { now -> data.copy(later = now.later) }
        // The quick answers are only added: none of those on the phone is taken away.
        runCatching { val book = TgBook.of(context); val have = book.all().map { it.text }.toSet(); phrases.filter { it !in have }.forEach { book.put(it) } }
        prefs.forEach { (name, values) ->
            context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE).edit {
                clear()
                values.forEach { (k, a) ->
                    when (a.getString(0)) {
                        "b" -> putBoolean(k, a.getBoolean(1))
                        "i" -> putInt(k, a.getInt(1))
                        "l" -> putLong(k, a.getLong(1))
                        "f" -> putFloat(k, a.getDouble(1).toFloat())
                        "s" -> putString(k, a.getString(1))
                        "z" -> putStringSet(k, a.getJSONArray(1).let { z -> (0 until z.length()).map { z.getString(it) }.toSet() })
                    }
                }
            }
        }
        // What the app read at the start is read again.
        Look.load(context)
        TgLook.load(context)
        com.metrowin.metrogram.notify.TilePrefs.reload(context)
        com.metrowin.metrogram.notify.SharePrefs.reload(context)
        com.metrowin.metrogram.notify.WidgetPrefs.reload(context)
        return TgRestore.Restored
    }

    /** What the file holds, to be read before it replaces the choices of now; null when it does not open or is not a backup. */
    fun preview(file: ByteArray, passphrase: String): TgBackupInfo? = runCatching {
        val j = JSONObject(String(PassCrypt.open(file, passphrase)!!))
        require(j.getInt("v") == VERSION && j.getString("app") == APP)
        TgBackupInfo(j.optLong("at"), TgLocalData.fromJson(j.getString("local")), j.optJSONArray("templates")?.length() ?: 0)
    }.getOrNull()

    /** When a backup was last saved (seconds), 0 for never. */
    fun lastSaved(context: Context): Long = context.applicationContext.getSharedPreferences("tgbackup", Context.MODE_PRIVATE).getLong("at", 0)
    fun saved(context: Context, at: Long) { context.applicationContext.getSharedPreferences("tgbackup", Context.MODE_PRIVATE).edit { putLong("at", at) } }

    const val MIME = "application/octet-stream"
    const val EXTENSION = "mgbackup"
}
