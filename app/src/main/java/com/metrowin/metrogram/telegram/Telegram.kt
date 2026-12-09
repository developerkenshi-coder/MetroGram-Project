package com.metrowin.metrogram.telegram

import android.content.Context
import android.os.Build
import com.metrowin.metrogram.BuildConfig
import com.metrowin.metrogram.security.TgKey
import com.metrowin.metrogram.security.TgKeyStore
import com.metrowin.metrogram.notify.TgNotifier
import com.metrowin.metrogram.notify.TgShortcuts
import com.metrowin.metrogram.notify.TileUnread
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The one TDLib client of the process: [session] hands out the open one, or a new one after a log out or a close. The client lives as long as somebody uses it
 * ([use] and [drop]: the screen, the service of the real time mode, a periodic job, an action of a notification) and closes when the last one lets go.
 */
object Telegram {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var current: TgSession? = null
    private val owners = HashSet<String>()

    /** The screen is in front: the notifications of the open chat are not made. */
    @Volatile
    var foreground = false

    /** The notifier of the open session (the settings ask it to draw again after a change). */
    @Volatile
    var notifier: TgNotifier? = null
        private set

    /** Notifications, the number for the tile and shortcuts follow every session, whoever opened it. */
    private fun attach(app: Context): (TgSession) -> Unit = { s ->
        notifier = TgNotifier(app, scope, s, { foreground })
        TileUnread(scope, s, TileUnread.real(app))
        TgShortcuts(app, scope, s)
    }

    @Synchronized
    fun use(owner: String) { owners += owner }

    /** [owner] lets go; the client closes when nobody is left. */
    fun drop(owner: String) {
        val last = synchronized(this) { owners.remove(owner) && owners.isEmpty() }
        if (last) synchronized(this) { current }?.close()
    }

    /**
     * Runs [block] with the account ready: opens the client if it is not open, waits up to [timeoutMs] for it, lets go afterwards (the client closes unless the screen or the service
     * still use it). Null when the account is not ready (not signed in, no keys, no network in time).
     */
    suspend fun <T> withSession(context: Context, owner: String, timeoutMs: Long = 30_000, block: suspend (TgSession) -> T): T? {
        use(owner)
        try {
            val s = session(context)
            val state = withTimeoutOrNull(timeoutMs) { s.state.first { it !is TgAuth.Starting } }
            return if (state is TgAuth.Ready) block(s) else null
        } finally {
            drop(owner)
        }
    }

    /** The made-up Telegram of the debug build (class `TgDemo`, which the release build does not have), for looking at the screens. */
    private fun demo(): TdGateway? = if (BuildConfig.DEBUG) runCatching { Class.forName("com.metrowin.metrogram.telegram.TgDemo").getDeclaredConstructor().newInstance() as TdGateway }.getOrNull() else null

    @Synchronized
    fun session(context: Context): TgSession {
        current?.takeIf { it.state.value != TgAuth.Closed }?.let { return it }
        // Debug build only: a file `tgdemo` in the files folder of the app (adb run-as) switches the made-up Telegram on.
        if (BuildConfig.DEBUG && File(context.applicationContext.filesDir, "tgdemo").exists()) demo()?.let { g ->
            return TgSession(scope, TgParams(1, "demo", "", "", "en", "demo", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { g }, current?.closed, { TgPrefs.auto(context) }, { TgPrefs.onWifi(context) }, attach(context.applicationContext), TgLocalBook.of(context), TgMediaBoxBook.of(context), { TgPrefs.net(context) }, { TgPrefs.charging(context) }, TgRichBook.of(context)).also { current = it }
        }
        val app = context.applicationContext
        TgOut.sweep(app)
        // In noBackupFilesDir, so that neither the database nor its key goes to a backup or to another phone (the manifest excludes the rest as well).
        val root = File(app.noBackupFilesDir, "tdlib")
        val params = TgParams(
            BuildConfig.TELEGRAM_API_ID, BuildConfig.TELEGRAM_API_HASH, File(root, "db").path, File(root, "files").path,
            app.resources.configuration.locales[0].language, Build.MODEL, Build.VERSION.RELEASE, BuildConfig.VERSION_NAME,
        )
        val keyed = BuildConfig.TELEGRAM_API_ID > 0 && BuildConfig.TELEGRAM_API_HASH.isNotBlank()
        val key = if (keyed) TgKeyStore(File(app.noBackupFilesDir, "tdlib.key")).load() else null
        return TgSession(scope, params, key, { root.deleteRecursively() }, { RealTdGateway() }, current?.closed, { TgPrefs.auto(app) }, { TgPrefs.onWifi(app) }, attach(app), TgLocalBook.of(app), TgMediaBoxBook.of(app), { TgPrefs.net(app) }, { TgPrefs.charging(app) }, TgRichBook.of(app)).also { current = it }
    }
}
