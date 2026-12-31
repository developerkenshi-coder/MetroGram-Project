package com.metrowin.metrogram.telegram

import android.content.Context
import android.os.Build
import androidx.core.content.pm.ShortcutManagerCompat
import com.metrowin.metrogram.notify.NotifyControl
import com.metrowin.metrogram.notify.NotifyAccount
import com.metrowin.metrogram.notify.TgBirthdayAlarm
import com.metrowin.metrogram.notify.TgReminders
import com.metrowin.metrogram.notify.TgWidget
import com.metrowin.metrogram.BuildConfig
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.security.KeystoreCrypt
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The one TDLib client of the process: [session] hands out the open one, or a new one after a log out or a close. The client lives as long as somebody uses it
 * ([use] and [drop]: the screen, the service of the real time mode, a periodic job, an action of a notification) and closes when the last one lets go.
 */
object Telegram {
    /** Under this much free space nothing comes down by itself. */
    private const val MIN_FREE = 500L shl 20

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

    /** The other signed in accounts, open only so that their notifications come (by slot), and the clients still letting go of a database. */
    private val sides = HashMap<Int, TgSession>()
    private val releasing = HashMap<Int, Job>()

    /** Opens a quiet client for every signed in account that is not the open one, while the open one is there. */
    @Synchronized
    private fun syncSides(app: Context) {
        if (current?.state?.value !is TgAuth.Ready) return
        val book = TgAccountBook.of(app)
        val wanted = book.slots().filter { it.signedIn && it.slot != book.active() }
        sides.keys.toList().filter { slot -> wanted.none { it.slot == slot } }.forEach(::closeSide)
        wanted.filter { it.slot !in sides }.forEach { openSide(app, it.slot) }
    }

    private fun openSide(app: Context, slot: Int) {
        val root = TgAccountBook.dir(app.noBackupFilesDir, slot)
        val params = params(app, root)
        if (params.apiId <= 0 || params.apiHash.isBlank() || !root.exists()) return
        val key = TgKeyStore(TgAccountBook.keyFile(app.noBackupFilesDir, slot)).peek() ?: return
        val local = TgLocal(File(app.noBackupFilesDir, TgAccountBook.dataName("local.dat", slot)), KeystoreCrypt)
        sides[slot] = TgSession(scope, params, key, {}, { gateway() }, releasing[slot], attach = { s -> attachSide(app, slot, s) }, local = local, quiet = true)
    }

    /** The name a notification of [slot] says, when there is more than one account to tell apart. */
    private fun label(app: Context, slot: Int): () -> String? = {
        val d = TgAccountBook.of(app).data.value
        d.of(slot)?.name?.takeIf { d.slots.count { it.signedIn } > 1 }
    }

    private fun attachSide(app: Context, slot: Int, s: TgSession) {
        val book = TgAccountBook.of(app)
        TgNotifier(app, scope, s, account = NotifyAccount(slot, open = false, label(app, slot)))
        TgNetwork.watch(app, scope, s, logged = false)
        scope.launch {
            // Signed out from another device: nothing more to listen to.
            s.state.first { it is TgAuth.Phone || it is TgAuth.Closed }.let { if (it is TgAuth.Phone) { book.setSignedIn(slot, false); syncSides(app) } }
        }
    }

    @Synchronized
    private fun closeSide(slot: Int) {
        val s = sides.remove(slot) ?: return
        releasing[slot] = s.closed
        s.close()
    }

    @Synchronized
    private fun closeSides() = sides.keys.toList().forEach(::closeSide)

    /** The quiet client of [slot], if it is open. */
    @Synchronized
    fun side(slot: Int): TgSession? = sides[slot]

    /** The open client is being closed: whoever opens its database next waits. */
    private fun retire(slot: Int, old: TgSession?) {
        old ?: return
        old.retired = true
        synchronized(this) { releasing[slot] = old.closed }
    }

    /** Notifications, the number for the tile and shortcuts follow every session, whoever opened it; the name of the account goes to the list of accounts, and the proxy is changed when it is blocked. */
    private fun attach(app: Context, slot: Int): (TgSession) -> Unit = { s ->
        notifier = TgNotifier(app, scope, s, { foreground }, account = NotifyAccount(slot, name = label(app, slot)))
        ConnLog.open(File(app.noBackupFilesDir, ConnLog.FILE))
        s.observe { u -> if (u is org.drinkless.tdlib.TdApi.UpdateConnectionState) ConnLog.add("telegram: ${u.state.javaClass.simpleName.removePrefix("ConnectionState")}") }
        TileUnread(scope, s, TileUnread.real(app), options = TilePrefs.flow(app))
        TgWidgetFeed(app, scope, s, WidgetPrefs.flow(app), AppLock.locked)
        TgShortcuts(app, scope, s, share = SharePrefs.flow(app), hidden = { AppLock.namesHidden(app) }, locked = AppLock.locked)
        com.metrowin.metrogram.call.Calls.attach(app, s)
        TgActivityBook.of(app).let { a ->
            a.archived = { id -> s.store.chatOf(id)?.let { s.store.position(it, org.drinkless.tdlib.TdApi.ChatListArchive()) } != null }
            s.observe(a::onUpdate)
        }
        scope.launch {
            var bound = false
            s.state.collect {
                val book = TgAccountBook.of(app)
                if (it is TgAuth.Ready) {
                    book.setSignedIn(slot, true)
                    if (!it.name.isNullOrBlank()) book.setName(slot, it.name)
                    // The service of the real time mode let go when the account before was closed: it starts again for this one.
                    if (!bound) { bound = true; runCatching { NotifyControl.apply(app) } }
                    syncSides(app)
                } else if (it is TgAuth.Phone) book.setSignedIn(slot, false)
            }
        }
        TgProxyRotation(scope, s, { TgPrefs.rotateProxy(app) })
        TgSmartWake(app, scope, s.closed) { s.store.tick() }
        TgNetwork.watch(app, scope, s)
        TgCrash.report(app, s.diag)
    }

    /**
     * The open account changes: [change] switches the list and closes or signs out the old client. What the phone shows and schedules for the old account goes (its notifications
     * would open in the wrong one), the stores of the app are read again from the files of the new one, and its reminders are set.
     */
    private fun handOver(app: Context, change: () -> Unit) {
        TgReminders.cancelAll(app)
        closeSides()
        // The notifications of messages stay: each account keeps its own tags, so nothing comes a second time.
        TgBirthdayAlarm.cancel(app, keepMessages = true)
        change()
        resetStores()
        runCatching { ShortcutManagerCompat.removeAllDynamicShortcuts(app) }
        runCatching { TgWidget.erase(app) }
        TgReminders.rearm(app)
        TgBirthdayAlarm.arm(app)
    }

    private fun resetStores() {
        TgLocalBook.reset()
        TgMediaBoxBook.reset()
        TgActivityBook.reset()
        TgRichBook.reset()
    }

    private fun open(): TgSession? = synchronized(this) { current }

    /** The session of the account open now is closed and the one of [slot] opens in its place (the screen asks for a session again by itself). False when there is no such account. */
    fun switchTo(context: Context, slot: Int): Boolean {
        val app = context.applicationContext
        val book = TgAccountBook.of(app)
        val before = book.active()
        if (before == slot || book.data.value.of(slot) == null) return false
        val old = open()
        // A place opened for a new account and left without signing in is not kept. A signed in one is never dropped here.
        val drop = book.data.value.of(before)?.signedIn != true && old?.state?.value !is TgAuth.Ready
        handOver(app) {
            book.activate(slot)
            if (drop) book.remove(before)
            retire(before, old)
            old?.close()
        }
        // Only once the client has let go of the database.
        if (drop) old?.closed?.invokeOnCompletion { TgAccountBook.erase(app.noBackupFilesDir, before) } ?: TgAccountBook.erase(app.noBackupFilesDir, before)
        return true
    }

    /** Gives up the sign in of a new account and goes back to the one before. False when there is nothing to go back to. */
    fun cancelSignIn(context: Context): Boolean = TgAccountBook.of(context.applicationContext).data.value.returnSlot()?.let { switchTo(context, it) } == true

    /** A place for a new account: it opens at once, at the sign in. False when the phone has all the accounts it may have; true too when the open one is itself still at the sign in. */
    fun addAccount(context: Context): Boolean {
        val app = context.applicationContext
        val book = TgAccountBook.of(app)
        val old = open()
        if (book.data.value.of(book.active())?.signedIn != true && old?.state?.value !is TgAuth.Ready) return true
        if (book.slots().size >= TgAccountBook.MAX) return false
        // Whoever is Ready is signed in, even if the list does not say it yet.
        val before = book.active()
        book.setSignedIn(before, true)
        handOver(app) {
            book.add()
            retire(before, old)
            old?.close()
        }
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
        if (book.slots().size <= 1) return s.logOut()
        handOver(app) {
            book.remove(slot)
            retire(slot, s)
            s.closed.invokeOnCompletion { TgAccountBook.erase(app.noBackupFilesDir, slot) }
            s.logOut()
        }
    }

    /**
     * The deletion of the data (and the panic exit) for every account: the open one signs out as it always did; each other account is opened for a moment to sign out at Telegram, at most
     * five seconds, and its database and key are deleted in any case. The list of accounts is forgotten at once.
     */
    fun wipeAll(context: Context) {
        val app = context.applicationContext
        val book = TgAccountBook.of(app)
        val opened = book.active()
        val others = book.slots().map { it.slot }.filter { it != opened }
        val active = session(app)
        closeSides()
        TgReminders.cancelAll(app)
        ConnLog.clear()
        book.wipe()
        TgAccountBook.eraseData(app.noBackupFilesDir, opened)
        resetStores()
        active.logOut()
        others.forEach { slot ->
            scope.launch {
                runCatching {
                    withTimeoutOrNull(5_000) {
                        val key = TgKeyStore(TgAccountBook.keyFile(app.noBackupFilesDir, slot)).load()
                        val one = TgSession(scope, params(app, TgAccountBook.dir(app.noBackupFilesDir, slot)), key, {}, { gateway() }, synchronized(this@Telegram) { releasing[slot] }, quiet = true)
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
        if (last) synchronized(this) { closeSides(); current }?.close()
    }

    /**
     * Runs [block] with the account ready: opens the client if it is not open, waits up to [timeoutMs] for it, lets go afterwards (the client closes unless the screen or the service
     * still use it). Null when the account is not ready (not signed in, no keys, no network in time).
     */
    suspend fun <T> withSession(context: Context, owner: String, timeoutMs: Long = 30_000, block: suspend (TgSession) -> T): T? = withSession(context, owner, timeoutMs, -1, block)

    /** The same for the account in [slot] (-1: the open one): another account is reached through its quiet client. */
    suspend fun <T> withSession(context: Context, owner: String, timeoutMs: Long, slot: Int, block: suspend (TgSession) -> T): T? {
        use(owner)
        try {
            val s = session(context)
            val state = withTimeoutOrNull(timeoutMs) { s.state.first { it !is TgAuth.Starting } }
            if (state !is TgAuth.Ready) return null
            val app = context.applicationContext
            if (slot < 0 || slot == TgAccountBook.of(app).active()) return block(s)
            syncSides(app)
            val other = side(slot) ?: return null
            return if (withTimeoutOrNull(timeoutMs) { other.state.first { it !is TgAuth.Starting } } is TgAuth.Ready) block(other) else null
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
            return TgSession(scope, TgParams(1, "demo", "", "", "en", "demo", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { g }, current?.closed, { TgPrefs.auto(context) }, { TgPrefs.onWifi(context) }, attach(context.applicationContext, TgAccountBook.of(context).active()), TgLocalBook.of(context), TgMediaBoxBook.of(context), { TgPrefs.net(context) }, { TgPrefs.charging(context) }, TgRichBook.of(context)).also { current = it }
        }
        val app = context.applicationContext
        TgOut.sweep(app)
        // Each account has its own database and key, in noBackupFilesDir, so that neither goes to a backup or to another phone (the manifest excludes the rest as well). Slot 0 is the old place.
        val book = TgAccountBook.of(app)
        if (!book.unreadable) TgAccountBook.sweep(app.noBackupFilesDir, book.slots())
        val slot = book.active()
        val root = TgAccountBook.dir(app.noBackupFilesDir, slot)
        val params = params(app, root)
        val keyed = params.apiId > 0 && params.apiHash.isNotBlank()
        val key = if (keyed) TgKeyStore(TgAccountBook.keyFile(app.noBackupFilesDir, slot)).load() else null
        closeSide(slot)
        // The database is not opened while a client before still holds it (the one that was open, or the quiet one of this account).
        val waits = listOfNotNull(current?.closed, releasing[slot])
        val before = if (waits.size < 2) waits.firstOrNull() else scope.launch { waits.forEach { it.join() } }
        return TgSession(scope, params, key, { root.deleteRecursively() }, { gateway() }, before, { TgPrefs.auto(app) }, { TgPrefs.onWifi(app) }, attach(app, slot), TgLocalBook.of(app), TgMediaBoxBook.of(app), { TgPrefs.net(app) }, { TgPrefs.charging(app) }, TgRichBook.of(app)).also { sess ->
            current = sess
            sess.store.autoBlocked = { TgNetwork.dataSaver(app) || root.parentFile!!.usableSpace < MIN_FREE }
            sess.store.serviceText = { code, args -> TgServiceText.of(app, code, args) }
            // The pictures and videos the account wants in the gallery (its choice is kept by Telegram; off until the person turns it on).
            sess.store.saveGallery = { file, name, video -> TgOut.saveToGallery(app, file, name, if (video) "video/mp4" else "image/jpeg") }
            // What the person downloads is also copied into Downloads/Media MetroGram, with a line to say so.
            sess.store.saveDownload = { file, name ->
                if (TgOut.saveToDownloads(app, file, name, "")) android.os.Handler(android.os.Looper.getMainLooper()).post { android.widget.Toast.makeText(app, app.getString(R.string.tg_saved_downloads), android.widget.Toast.LENGTH_SHORT).show() }
            }
        }
    }
}
