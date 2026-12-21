package com.metrowin.metrogram.telegram

import android.content.Context
import android.os.Build
import com.metrowin.metrogram.BuildConfig
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.security.TgKey
import com.metrowin.metrogram.security.TgKeyStore
import com.metrowin.metrogram.notify.TgNotifier
import com.metrowin.metrogram.notify.TgShortcuts
import com.metrowin.metrogram.notify.TgWidgetFeed
import com.metrowin.metrogram.notify.WidgetPrefs
import com.metrowin.metrogram.notify.SharePrefs
import com.metrowin.metrogram.notify.TileUnread
import com.metrowin.metrogram.notify.TilePrefs
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The one TDLib client of the process: [session] hands out the open one, or a new one after a log out or a close. The client lives as long as somebody uses it
 * ([use] and [drop]: the screen, the service of the real time mode, a periodic job, an action of a notification) and closes when the last one lets go.
 */
object Telegram {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var current: TgSession? = null

    /** What makes the client of TDLib; the tests put a made-up one in place. */
    @Volatile internal var gateway: () -> TdGateway = { RealTdGateway() }
    private val owners = HashSet<String>()

    /** The screen is in front: the notifications of the open chat are not made. */
    @Volatile
    var foreground = false

    /** The notifier of the open session (the settings ask it to draw again after a change). It holds the application context only, so nothing of a screen is kept alive. */
    @Volatile
    @android.annotation.SuppressLint("StaticFieldLeak")
    var notifier: TgNotifier? = null
        private set

    /** Notifications, the number for the tile and shortcuts follow every session, whoever opened it; the name of the account goes to the list of accounts, and the proxy is changed when it is blocked. */
    private fun attach(app: Context, slot: Int = 0): (TgSession) -> Unit = { s ->
        notifier = TgNotifier(app, scope, s, { foreground })
        TileUnread(scope, s, TileUnread.real(app), options = TilePrefs.flow(app))
        TgWidgetFeed(app, scope, s, WidgetPrefs.flow(app), AppLock.locked)
        TgShortcuts(app, scope, s, share = SharePrefs.flow(app), hidden = { AppLock.namesHidden(app) }, locked = AppLock.locked)
        com.metrowin.metrogram.call.Calls.attach(app, s)
        TgActivityBook.of(app).let { a -> s.observe(a::onUpdate) }
        scope.launch { s.state.collect { if (it is TgAuth.Ready && !it.name.isNullOrBlank()) TgAccountBook.of(app).setName(slot, it.name) } }
        TgProxyRotation(scope, s, { TgPrefs.rotateProxy(app) })
        TgSmartWake(app, scope, s.closed) { s.store.tick() }
    }

    /** The session of the account open now is closed and the one of [slot] opens in its place (the screen asks for a session again by itself). False when there is no such account. */
    fun switchTo(context: Context, slot: Int): Boolean {
        val app = context.applicationContext
        val book = TgAccountBook.of(app)
        val before = book.active()
        if (before == slot || !book.activate(slot)) return false
        // A place that was opened for a new account and left without signing in is not kept.
        if (book.slots().size > 1 && book.slots().first { it.slot == before }.name.isBlank()) {
            book.remove(before)
            TgAccountBook.erase(app.noBackupFilesDir, before)
        }
        synchronized(this) { current }?.close()
        return true
    }

    /** A place for a new account: it opens at once, at the sign in. False when the phone has all the accounts it may have; true too when the open one is itself still at the sign in. */
    fun addAccount(context: Context): Boolean {
        val book = TgAccountBook.of(context.applicationContext)
        if (book.slots().first { it.slot == book.active() }.name.isBlank()) return true
        if (book.add() == null) return false
        synchronized(this) { current }?.close()
        return true
    }

    /**
     * Leaves the open account at Telegram and deletes what this phone kept of it. With other accounts the next one opens in its place (its database and key are deleted when the client has
     * closed); with none the sign in comes, as before.
     */
    fun leave(context: Context, s: TgSession) {
        val app = context.applicationContext
        val book = TgAccountBook.of(app)
        val slot = book.active()
        if (book.slots().size > 1) {
            book.remove(slot)
            s.closed.invokeOnCompletion { TgAccountBook.erase(app.noBackupFilesDir, slot) }
        }
        s.logOut()
    }

    /**
     * The deletion of the data (and the panic exit) for every account: the open one signs out as it always did; each other account is opened for a moment to sign out at Telegram, at most
     * five seconds, and its database and key are deleted in any case. The list of accounts is forgotten at once.
     */
    fun wipeAll(context: Context) {
        val app = context.applicationContext
        val book = TgAccountBook.of(app)
        val others = book.slots().map { it.slot }.filter { it != book.active() }
        val active = session(app)
        book.wipe()
        active.logOut()
        others.forEach { slot ->
            scope.launch {
                runCatching {
                    withTimeoutOrNull(5_000) {
                        val key = TgKeyStore(TgAccountBook.keyFile(app.noBackupFilesDir, slot)).load()
                        val one = TgSession(scope, params(app, TgAccountBook.dir(app.noBackupFilesDir, slot)), key, {}, { gateway() })
                        withTimeoutOrNull(3_000) { one.state.first { it is TgAuth.Ready || it is TgAuth.Phone } }
                        one.logOut()
                        one.closed.join()
                    }
                }
                TgAccountBook.erase(app.noBackupFilesDir, slot)
            }
        }
    }

    private fun params(app: Context, root: File) = TgParams(
        TgPrefs.apiId(app), TgPrefs.apiHash(app), File(root, "db").path, File(root, "files").path,
        app.resources.configuration.locales[0].language, Build.MODEL, Build.VERSION.RELEASE, BuildConfig.VERSION_NAME,
    )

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
        // Each account has its own database and key, in noBackupFilesDir, so that neither goes to a backup or to another phone (the manifest excludes the rest as well). Slot 0 is the old place.
        val book = TgAccountBook.of(app)
        TgAccountBook.sweep(app.noBackupFilesDir, book.slots())
        val slot = book.active()
        val root = TgAccountBook.dir(app.noBackupFilesDir, slot)
        val params = params(app, root)
        val keyed = params.apiId > 0 && params.apiHash.isNotBlank()
        val key = if (keyed) TgKeyStore(TgAccountBook.keyFile(app.noBackupFilesDir, slot)).load() else null
        return TgSession(scope, params, key, { root.deleteRecursively() }, { gateway() }, current?.closed, { TgPrefs.auto(app) }, { TgPrefs.onWifi(app) }, attach(app, slot), TgLocalBook.of(app), TgMediaBoxBook.of(app), { TgPrefs.net(app) }, { TgPrefs.charging(app) }, TgRichBook.of(app)).also { sess ->
            current = sess
            sess.store.serviceText = { code, args -> TgServiceText.of(app, code, args) }
            sess.store.ghost = { TgSafe.ghost }
            // The pictures and videos the account wants in the gallery (its choice is kept by Telegram; off until the person turns it on).
            sess.store.saveGallery = { file, name, video -> TgOut.saveToGallery(app, file, name, if (video) "video/mp4" else "image/jpeg") }
            // What the person downloads is also copied into Downloads/Media MetroGram, with a line to say so.
            sess.store.saveDownload = { file, name ->
                if (TgOut.saveToDownloads(app, file, name, "")) android.os.Handler(android.os.Looper.getMainLooper()).post { android.widget.Toast.makeText(app, app.getString(R.string.tg_saved_downloads), android.widget.Toast.LENGTH_SHORT).show() }
            }
        }
    }
}
