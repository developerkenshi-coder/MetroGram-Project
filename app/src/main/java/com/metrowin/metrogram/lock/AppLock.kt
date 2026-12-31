package com.metrowin.metrogram.lock

import androidx.core.content.edit
import android.content.Context
import android.os.SystemClock
import com.metrowin.metrogram.security.KeystoreCrypt
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the person chose about security, as flags and numbers in preferences (never a code, never a word of a chat). */
object SecurityPrefs {
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("tgsecurity", Context.MODE_PRIVATE)

    /** The window is kept out of screenshots and of the list of recent apps. On unless the person turns it off. */
    fun secure(context: Context) = prefs(context).getBoolean("secure", false)
    fun setSecure(context: Context, on: Boolean) { prefs(context).edit { putBoolean("secure", on) } }

    fun autoLock(context: Context): AutoLock = AutoLock.entries.getOrNull(prefs(context).getInt("autolock", AutoLock.Minute.ordinal)) ?: AutoLock.Minute
    fun setAutoLock(context: Context, a: AutoLock) { prefs(context).edit { putInt("autolock", a.ordinal) } }

    fun biometric(context: Context) = prefs(context).getBoolean("biometric", false)
    fun setBiometric(context: Context, on: Boolean) { prefs(context).edit { putBoolean("biometric", on) } }

    /** With the lock on, notifications show words only if the person allows it; off by default. */
    fun notifyContent(context: Context) = prefs(context).getBoolean("notify_content", false)
    fun setNotifyContent(context: Context, on: Boolean) { prefs(context).edit { putBoolean("notify_content", on) } }

    /** With the lock on, the answer from a notification is offered only if the person allows it; off by default. */
    fun quickReply(context: Context) = prefs(context).getBoolean("quick_reply", false)
    fun setQuickReply(context: Context, on: Boolean) { prefs(context).edit { putBoolean("quick_reply", on) } }
}

/**
 * The lock of the screens, for the whole process. [locked] is true from the start of the process when a code exists, and after the app was out of sight for the chosen time.
 * The lock protects the interface; the database of TDLib is encrypted by its own key in the Keystore, whatever the lock says.
 */
object AppLock {
    private var store: LockStore? = null
    private val _locked = MutableStateFlow(false)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()
    private var started = false
    private var leftAt = -1L

    /** The clock of "how long out of sight": it does not follow the date of the phone. */
    internal var clock: () -> Long = SystemClock::elapsedRealtime

    fun store(context: Context): LockStore = synchronized(this) { store ?: LockStore(File(context.applicationContext.noBackupFilesDir, "applock.key"), KeystoreCrypt).also { store = it } }

    fun enabled(context: Context) = store(context).exists()

    /** True when a code exists and the app is locked, or has not been opened yet in this process (which is a locked start): no name of a chat may be shown outside the app. */
    fun namesHidden(context: Context) = enabled(context) && (!started || _locked.value)

    /** Once per process: a cold start with a code is locked. */
    fun start(context: Context) {
        if (started) return
        started = true
        _locked.value = enabled(context)
    }

    /** How many screens of the app are in sight: opening one over another is not leaving the app. */
    private var visible = 0

    /** A screen left the foreground; [turning] when it is only made again (a turn of the phone). */
    fun leave(context: Context, turning: Boolean = false) {
        visible = (visible - 1).coerceAtLeast(0)
        if (visible > 0 || turning) return
        leftAt = clock()
        if (enabled(context) && SecurityPrefs.autoLock(context) == AutoLock.Now) _locked.value = true
    }

    /** The screen is back: locked if it stayed away for the chosen time. */
    fun enter(context: Context) {
        val left = leftAt
        visible++
        leftAt = -1
        if (left >= 0 && enabled(context) && LockRules.lockOnReturn(SecurityPrefs.autoLock(context), clock() - left)) _locked.value = true
    }

    fun lockNow(context: Context) { if (enabled(context)) _locked.value = true }
    fun unlock() { _locked.value = false }

    fun set(context: Context, kind: LockKind, secret: String): Boolean = store(context).set(kind, secret)

    fun disable(context: Context) {
        store(context).remove()
        SecurityPrefs.setBiometric(context, false)
        _locked.value = false
    }

    /** For the tests: a store of their own and a clean state. */
    internal fun reset(store: LockStore?, clock: () -> Long = SystemClock::elapsedRealtime) {
        this.store = store
        this.clock = clock
        started = false
        leftAt = -1
        visible = 0
        _locked.value = false
    }
}
