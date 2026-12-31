package com.metrowin.metrogram.telegram

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.lifecycleScope
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.lock.LocalData
import com.metrowin.metrogram.lock.LockGate
import com.metrowin.metrogram.lock.ScreenGuard
import com.metrowin.metrogram.notify.LocalAskNotifications
import com.metrowin.metrogram.notify.NotifyIds
import com.metrowin.metrogram.notify.TgOpen
import com.metrowin.metrogram.ui.MetroActivity
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * MetroGram: a Telegram client on the API of Telegram (an unofficial one). The window is kept out of screenshots and of the list of recent apps by choice (on by default),
 * and always while the lock is closed or a secret chat is shown ([ScreenGuard]); the lock of the app covers the pages ([LockGate]). The client closes with the screen
 * unless the service of the real time mode (or a job) still uses it, see [Telegram].
 */
class TelegramActivity : MetroActivity() {
    private var resumed = false

    /** The window is secure or not, by the rules of [ScreenGuard]; looked at again whenever one of them changes. */
    private fun applySecure() {
        if (ScreenGuard.shouldSecure(this, AppLock.locked.value, ScreenGuard.forced.value, resumed)) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        TgCrash.install(this)
        // Debug build only: disk and network work on the thread of the screen is written to the log.
        if (com.metrowin.metrogram.BuildConfig.DEBUG) android.os.StrictMode.setThreadPolicy(android.os.StrictMode.ThreadPolicy.Builder().detectDiskWrites().detectNetwork().penaltyLog().build())
        AppLock.start(this)
        // Secure from the first frame when the choice or the lock asks for it: the window is made before the choice is read from the compositions.
        if (ScreenGuard.shouldSecure(this, AppLock.locked.value, false, false)) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        TgLook.load(this)
        TgSafe.load(this)
        // An icon of the disguise is always on (a change that was cut short is mended).
        TgDisguises.repair(this)
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 31) splashScreen.setOnExitAnimationListener { splash ->
            splash.pivotX = 0f
            splash.cameraDistance = splash.width * 8f
            splash.animate().rotationY(-80f).alpha(0f).setDuration(280).withEndAction { splash.remove() }
        }
        Telegram.use("screen")
        // What started this window is taken once: a window made again (a turn of the screen, a process that died) must not open the chat or the link again.
        if (savedInstanceState == null) offer(intent)
        lifecycleScope.launch { combine(AppLock.locked, ScreenGuard.forced, ScreenGuard.changed) { _, _, _ -> }.collect { applySecure() } }
    }

    override fun onStart() {
        super.onStart()
        Telegram.foreground = true
        AppLock.enter(this)
        // A code copied while the app was out of sight leaves the clipboard now, if its time has come.
        TgClip.sweep(this)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        applySecure()
    }

    // Before the system takes the picture of the recent apps.
    override fun onPause() {
        resumed = false
        applySecure()
        super.onPause()
    }

    // The keys of a hardware keyboard and the volume keys as scroll keys, if chosen (see [TgKeys]); anything unused goes on to the system as before.
    // Lint false positive: the method is a plain Activity one, androidx only restricts its own override hook.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // The panic key looks first, so that it works on every page and on the lock screen; the key goes on to the page and the system as before.
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) TgPanic.onVolumeDown(this, event.eventTime)
        return TgKeys.dispatch(event) { onBackPressedDispatcher.onBackPressed() } || super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        offer(intent)
    }

    /** A `t.me` link that the person chose to open with this app: only kept; the page asks before anything is opened or joined. */
    private fun offer(i: Intent?) {
        if (i?.action == Intent.ACTION_VIEW) TgIncoming.offer(i.data?.toString())
        // A notification or a shortcut: only an id (or "new message") is kept until the account is ready.
        // A notification of another account opens that account first.
        val slot = i?.takeIf { it.action == NotifyIds.ACTION_OPEN }?.getIntExtra(NotifyIds.EXTRA_SLOT, -1) ?: -1
        if (slot >= 0) Telegram.switchTo(this, slot)
        TgOpen.offer(i)
        // Something another app shared: only kept in memory until the account is ready and the person has opened the app (behind the lock).
        TgShare.offer(this, i)
    }

    // The small window of a playing video (the button of the viewer, or the home key while a video plays). The app does not lock while it is shown: it is not stopped.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (TgPip.playing) TgPip.enter(this)
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        TgPip.setActive(isInPictureInPictureMode)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Not at every trip to the background: only when the system is after memory.
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) TgBitmaps.clear()
    }

    override fun onStop() {
        super.onStop()
        AppLock.leave(this, isChangingConfigurations)
        TgCover.hideAll()
        Telegram.foreground = false
        // A sound that plays (the queue, one voice message or a song) goes on with the screen off or the app behind: its notification has the buttons. A sound that is not playing, and the preview of a draft, stop.
        val p = TgPlayer.state.value
        if (!TgVoiceQueue.active && !(p.playing && p.fileId != DRAFT_PLAY)) TgPlayer.stop()
        TgPip.setActive(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) Telegram.drop("screen")
    }

    @Composable
    override fun Content() {
        val context = LocalContext.current
        // A voice message or a song that starts (not a draft's preview): the service takes it, so that it goes on when the app is left. It starts here because the app is in front.
        val play by TgPlayer.state.collectAsState()
        androidx.compose.runtime.LaunchedEffect(play.playing, play.fileId) {
            if (play.playing && play.fileId != DRAFT_PLAY && !TgVoiceService.on) runCatching { androidx.core.content.ContextCompat.startForegroundService(context, android.content.Intent(context, TgVoiceService::class.java)) }
        }
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
            LockGate(onForgot = { LocalData.wipe(it) }) {
                CompositionLocalProvider(LocalAskNotifications provides true) {
                    val call = com.metrowin.metrogram.call.Calls.current.collectAsState().value
                    androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize()) {
                        // The banner takes the place of the navigation bar's inset: the page above must not leave room for it too.
                        val calling = call != null && call.phase != com.metrowin.metrogram.call.CallPhase.Ended
                        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.weight(1f).then(if (calling) androidx.compose.ui.Modifier.consumeWindowInsets(androidx.compose.foundation.layout.WindowInsets.navigationBars) else androidx.compose.ui.Modifier)) { TelegramScreen { Telegram.session(context) } }
                        com.metrowin.metrogram.call.CallBanner(call)
                    }
                    ThemeAsk()
                }
            }
            // The question of the panic key lies over the lock as well.
            TgPanicHost()
            com.metrowin.metrogram.ui.AccentWave.Host()
        }
    }
}
