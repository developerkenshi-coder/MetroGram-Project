package com.metrowin.metrogram.telegram

import androidx.core.content.edit
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.metrowin.metrogram.lock.LocalData
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The choices of the page of security and fraud (L8), in preferences: flags and numbers, the list of tracking parameters, nothing private. Each warning is on by default (it only says
 * something and never stops anything), the features that change what the person sees or that can erase things are off until they turn them on.
 */
object TgSafe {
    var privacy by mutableStateOf(false)
        private set
    var cleanLinks by mutableStateOf(true)
        private set
    var trackers by mutableStateOf(TgLinkClean.DEFAULT_PARAMS)
        private set
    var fileWarn by mutableStateOf(true)
        private set
    var scamAlarm by mutableStateOf(true)
        private set
    var requests by mutableStateOf(false)
        private set
    var sensitive by mutableStateOf(true)
        private set
    /** Seconds after which a copied code leaves the clipboard (0: never). */
    var clipSeconds by mutableIntStateOf(30)
        private set
    var panic by mutableStateOf(false)
        private set
    var panicConfirm by mutableStateOf(true)
        private set
    /** Ghost mode: messages are read and voice messages heard without the other side being told. Off until the person turns it on. */
    var ghost by mutableStateOf(false)
        private set

    val CLIP_CHOICES = listOf(0, 15, 30, 60)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context) {
        val p = prefs(context)
        privacy = p.getBoolean("privacy", false)
        cleanLinks = p.getBoolean("clean", true)
        trackers = p.getString("trackers", null)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: TgLinkClean.DEFAULT_PARAMS
        fileWarn = p.getBoolean("files", true)
        scamAlarm = p.getBoolean("scam", true)
        requests = p.getBoolean("requests", false)
        sensitive = p.getBoolean("sensitive", true)
        clipSeconds = p.getInt("clip", 30).takeIf { it in CLIP_CHOICES } ?: 30
        panic = p.getBoolean("panic", false)
        panicConfirm = p.getBoolean("panicConfirm", true)
        ghost = p.getBoolean("ghost", false)
    }

    private fun put(context: Context, f: android.content.SharedPreferences.Editor.() -> Unit) = prefs(context).edit { f() }

    fun choosePrivacy(context: Context, on: Boolean) { privacy = on; put(context) { putBoolean("privacy", on) } }
    fun chooseCleanLinks(context: Context, on: Boolean) { cleanLinks = on; put(context) { putBoolean("clean", on) } }
    fun chooseFileWarn(context: Context, on: Boolean) { fileWarn = on; put(context) { putBoolean("files", on) } }
    fun chooseScamAlarm(context: Context, on: Boolean) { scamAlarm = on; put(context) { putBoolean("scam", on) } }
    fun chooseRequests(context: Context, on: Boolean) { requests = on; put(context) { putBoolean("requests", on) } }
    fun chooseSensitive(context: Context, on: Boolean) { sensitive = on; put(context) { putBoolean("sensitive", on) } }
    fun chooseClip(context: Context, seconds: Int) { if (seconds in CLIP_CHOICES) { clipSeconds = seconds; put(context) { putInt("clip", seconds) } } }
    fun choosePanic(context: Context, on: Boolean) { panic = on; put(context) { putBoolean("panic", on) } }
    fun choosePanicConfirm(context: Context, on: Boolean) { panicConfirm = on; put(context) { putBoolean("panicConfirm", on) } }
    fun chooseGhost(context: Context, on: Boolean) { ghost = on; put(context) { putBoolean("ghost", on) } }

    private fun saveTrackers(context: Context, list: List<String>) { trackers = list; put(context) { putString("trackers", list.joinToString(",")) } }

    /** Adds a parameter to the list (letters, digits, `_` and `-`; a final `*` stands for "anything after"); false when it is not valid or already there. */
    fun addTracker(context: Context, raw: String): Boolean {
        val t = raw.trim().lowercase()
        if (t.isEmpty() || t.length > 40 || !Regex("^[a-z0-9_.-]+\\*?$").matches(t) || t in trackers) return false
        saveTrackers(context, trackers + t)
        return true
    }

    fun removeTracker(context: Context, name: String) = saveTrackers(context, trackers - name)
    fun resetTrackers(context: Context) = saveTrackers(context, TgLinkClean.DEFAULT_PARAMS)

    /** Takes every choice away (the data of the app are wiped). */
    fun wipe(context: Context) {
        prefs(context).edit { clear() }
        load(context)
        TgCover.hideAll()
    }

    const val PREFS = "tgsafe"
}

// ---- the privacy screen (69)

/** The messages the person uncovered with a touch while the privacy screen is on; they are covered again when the chat is left or the app is out of sight. */
object TgCover {
    private val uncovered = androidx.compose.runtime.mutableStateListOf<Long>()
    private fun key(chat: Long, id: Long) = (chat * 31) xor id
    fun isShown(chat: Long, id: Long) = uncovered.contains(key(chat, id))
    fun show(chat: Long, id: Long) { if (!isShown(chat, id)) uncovered.add(key(chat, id)) }
    fun hideAll() { uncovered.clear() }
}

// ---- the panic key (67)

/** Five presses of the volume-down key within three seconds. Pure, so that it is tried with a clock of its own. */
class TgPanicKeys(private val need: Int = 5, private val windowMs: Long = 3_000) {
    private val times = ArrayDeque<Long>()

    /** A press at [now]; true when it is the one that completes the gesture (then the count starts again). */
    fun press(now: Long): Boolean {
        times.addLast(now)
        while (times.isNotEmpty() && now - times.first() > windowMs) times.removeFirst()
        if (times.size < need) return false
        times.clear()
        return true
    }
}

/**
 * The panic key: the gesture asks (or, if the person chose so, does it at once) to leave the account and wipe what the app keeps on the phone, the same as the exit with the wipe
 * ([LocalData.wipe]). It works from any page of the app and from the lock screen, as long as the app is in front. The messages stay on Telegram: only this phone is emptied.
 */
object TgPanic {
    private val keys = TgPanicKeys()
    private val _asking = MutableStateFlow(false)
    val asking: StateFlow<Boolean> = _asking.asStateFlow()

    /** A volume-down key went down at [now]; the key itself goes on to the system and to the page as before. */
    fun onVolumeDown(context: Context, now: Long) { if (TgSafe.panic && keys.press(now)) trigger(context) }

    /** The gesture was made, or the button of the page was touched: asks, or wipes at once when the confirmation is off. */
    fun trigger(context: Context, force: Boolean = false) { if (TgSafe.panicConfirm || force) _asking.value = true else wipe(context) }

    fun cancel() { _asking.value = false }

    fun wipe(context: Context) { _asking.value = false; LocalData.wipe(context) }
}

// ---- the clipboard (78)

/**
 * A code copied from a message leaves the clipboard after the time the person chose. The copy is marked as sensitive (Android 13 hides it in its preview), the clipboard is emptied by a
 * timer while the app lives and, if the app was out of sight when the time came (Android lets only the app in front touch the clipboard), the first thing it does on return. Only what
 * this app copied is emptied: if something else is in the clipboard by then it stays.
 */
object TgClip {
    private val main = Handler(Looper.getMainLooper())
    private var pendingText: String? = null
    private var deadline = 0L
    private var timer: Runnable? = null

    /** The clock of the phone; the tests put their own. */
    internal var clock: () -> Long = System::currentTimeMillis

    /** Copies [text] for the person; when it is a code and the choice is on, it is also set to leave. */
    fun copy(context: Context, text: String) {
        val app = context.applicationContext
        val clip = ClipData.newPlainText("telegram", text)
        val code = TgSafe.clipSeconds > 0 && TgCodeText.isCode(text)
        if (code && Build.VERSION.SDK_INT >= 33) clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        app.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        timer?.let(main::removeCallbacks)
        if (!code) { pendingText = null; timer = null; return }
        pendingText = text
        deadline = clock() + TgSafe.clipSeconds * 1000L
        timer = Runnable { sweep(app) }.also { main.postDelayed(it, TgSafe.clipSeconds * 1000L) }
    }

    /** Empties the clipboard if the code is still there and its time has come. */
    fun sweep(context: Context) {
        val text = pendingText ?: return
        if (clock() < deadline) return
        pendingText = null
        timer?.let(main::removeCallbacks); timer = null
        val cm = context.applicationContext.getSystemService(ClipboardManager::class.java)
        val current = runCatching { cm.primaryClip?.getItemAt(0)?.text?.toString() }.getOrNull()
        if (current == null || current != text) return
        if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
    }

    /** Whether a code waits to be emptied (for the page and the tests). */
    fun waiting(): Boolean = pendingText != null

    internal fun reset() { timer?.let(main::removeCallbacks); timer = null; pendingText = null; deadline = 0 }
}

// ---- forgetting on this phone (66)

object TgForget {
    /** Deletes the copies this app made in its cache folder [dir] that are older than [days] days (0: everything but the last hour); returns how many went. */
    fun cleanCache(dir: File?, days: Int, nowMs: Long): Int {
        val limit = if (days <= 0) 3_600_000L else days * 86_400_000L
        var n = 0
        dir?.listFiles()?.forEach { f -> if (nowMs - f.lastModified() >= limit && f.deleteRecursively()) n++ }
        return n
    }
}
