package com.metrowin.metrogram.telegram

import android.content.Context
import android.os.Build
import com.metrowin.metrogram.BuildConfig
import com.metrowin.metrogram.security.TgKey
import com.metrowin.metrogram.security.TgKeyStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** The one TDLib client of the process: [session] hands out the open one, or a new one after a log out or a close. */
object Telegram {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var current: TgSession? = null

    /** The made-up Telegram of the debug build (class `TgDemo`, which the release build does not have), for looking at the screens. */
    private fun demo(): TdGateway? = if (BuildConfig.DEBUG) runCatching { Class.forName("com.metrowin.metrogram.telegram.TgDemo").getDeclaredConstructor().newInstance() as TdGateway }.getOrNull() else null

    @Synchronized
    fun session(context: Context): TgSession {
        current?.takeIf { it.state.value != TgAuth.Closed }?.let { return it }
        // Debug build only: a file `tgdemo` in the files folder of the app (adb run-as) switches the made-up Telegram on.
        if (BuildConfig.DEBUG && File(context.applicationContext.filesDir, "tgdemo").exists()) demo()?.let { g ->
            return TgSession(scope, TgParams(1, "demo", "", "", "en", "demo", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { g }, current?.closed, { TgPrefs.auto(context) }, { TgPrefs.onWifi(context) }).also { current = it }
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
        return TgSession(scope, params, key, { root.deleteRecursively() }, { RealTdGateway() }, current?.closed, { TgPrefs.auto(app) }, { TgPrefs.onWifi(app) }).also { current = it }
    }

    /** The screen is gone for good: the client closes and frees the database. */
    @Synchronized
    fun release() {
        current?.close()
    }
}
