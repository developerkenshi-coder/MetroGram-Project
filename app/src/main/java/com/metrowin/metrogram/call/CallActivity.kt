package com.metrowin.metrogram.call

import android.Manifest
import android.view.KeyEvent
import android.util.Rational
import android.media.projection.MediaProjectionManager
import android.content.res.Configuration
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.lock.ScreenGuard
import com.metrowin.metrogram.telegram.LocalTgStore
import com.metrowin.metrogram.telegram.Telegram
import com.metrowin.metrogram.ui.MetroActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The screen of a call, over the lock screen of the phone. It shows no chat and leads to none: with the lock of the app closed it does not even say who
 * calls. The microphone and the camera are asked here, the first time they are needed.
 */
class CallActivity : MetroActivity() {
    private var pending: (() -> Unit)? = null
    private var needCamera = false

    override fun finish() {
        super.finish()
        // Back to the chats: the call shrinks towards the bottom, where its banner is.
        @Suppress("DEPRECATION")
        overridePendingTransition(0, R.anim.call_shrink)
    }

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val then = pending
        pending = null
        if (!granted(Manifest.permission.RECORD_AUDIO)) {
            com.metrowin.metrogram.ui.MetroToast.show(this, R.string.tg_call_need_mic)
            if (Calls.controller?.state?.value == null) finish()
        } else if (needCamera && !granted(Manifest.permission.CAMERA)) {
            com.metrowin.metrogram.ui.MetroToast.show(this, R.string.tg_call_need_camera)
        } else then?.invoke()
    }

    private val pip = MutableStateFlow(false)

    private val screenPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        if (r.resultCode == RESULT_OK && data != null) CallService.project { Calls.controller?.shareScreen(this, data) }
    }

    /** Leaving the page of a video call keeps the video in a small window. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val call = Calls.controller?.state?.value ?: return
        if (call.phase == CallPhase.Active && (call.remoteVideo || call.camera)) runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(9, 16)).build()) }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pip.value = isInPictureInPictureMode
    }

    /** The volume keys stop the ringing, as for a phone call. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) && Calls.controller?.state?.value?.phase == CallPhase.Incoming) {
            CallService.silence()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onResume() {
        super.onResume()
        CallService.ensure(this)
    }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun withPermissions(video: Boolean, then: () -> Unit) {
        needCamera = video
        val wanted = listOfNotNull(
            Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA.takeIf { video },
        ).filterNot(::granted)
        if (wanted.isEmpty()) then() else { pending = then; permissions.launch(wanted.toTypedArray()) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppLock.start(this)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (ScreenGuard.shouldSecure(this, AppLock.locked.value, false, false)) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) act(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        act(intent)
    }

    private fun act(intent: Intent) {
        val c = Calls.controller ?: return finish()
        val user = intent.getLongExtra(USER, 0)
        if (user != 0L) {
            intent.removeExtra(USER)
            val video = intent.getBooleanExtra(VIDEO, false)
            withPermissions(video) { c.dismiss(); c.start(user, video) }
        } else if (intent.action == ANSWER) {
            answer()
        } else if (c.state.value == null) finish()
    }

    private fun answer() {
        val c = Calls.controller ?: return
        withPermissions(c.state.value?.video == true) { c.accept() }
    }

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val controller = Calls.controller ?: return
        val state by controller.state.collectAsState()
        val locked by AppLock.locked.collectAsState()
        val audio = CallService.current
        val route by (audio?.route ?: remember { MutableStateFlow(AudioRoute.Earpiece) }).collectAsState()
        // The two video surfaces live as long as the page: made once the engine is there.
        val views = remember { Calls.engine()?.let { e -> e.videoView(context) to e.videoView(context) } }
        androidx.compose.runtime.DisposableEffect(views) {
            controller.views(views?.first, views?.second)
            onDispose {
                controller.views(null, null)
                views?.toList()?.forEach { v: View -> Calls.engine()?.releaseView(v) }
            }
        }
        val captions by CallCaptions.text.collectAsState()
        val small by pip.collectAsState()
        val call = state
        LaunchedEffect(call?.phase, call?.rate) {
            // The ended call stays a moment, then the screen goes; the question about the quality waits for the person.
            if (call?.phase == CallPhase.Ended && !call.rate) { delay(2_500); controller.dismiss() }
            // Permissions are asked before the call exists: an empty page is left only when a call was shown and is gone.
            if (call == null && pending == null) finish()
        }
        if (call == null) return
        val store = remember { Telegram.session(context).store }
        CompositionLocalProvider(LocalTgStore provides store) {
            CallScreen(
                call, locked, route, SystemClock::elapsedRealtime, views,
                CallActions(
                    answer = ::answer, hangUp = { controller.hangUp() }, mic = controller::toggleMic,
                    camera = { if (call.camera) controller.toggleCamera() else withPermissions(true) { controller.toggleCamera() } },
                    flip = controller::flipCamera, route = { CallService.current?.next() },
                    rate = controller::rate, close = { controller.dismiss(); finish() },
                    routes = { CallService.current?.routes().orEmpty() }, pick = { CallService.current?.pick(it) },
                    retry = { Calls.keepTrying(call.userId, call.video); controller.dismiss(); finish() },
                    show = controller::show, hideIp = controller::hideIp,
                    screen = { screenPermission.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent()) },
                    note = { text -> Calls.session?.let { CallExtras.note(it, call.userId, text) } }, noteAfter = { CallExtras.after = call.userId to it },
                    message = { text ->
                        val to = call.userId
                        controller.hangUp()
                        Calls.session?.let { s -> Calls.run { CallExtras.message(s, to, text) } }
                    },
                ),
                captions = captions, small = small, simple = remember { CallPrefs.load(context).simple },
                tools = { close -> Calls.session?.let { CallToolsPanel(it, call, close) } },
            )
        }
    }

    companion object {
        const val ANSWER = "com.metrowin.metrogram.call.ANSWER"
        const val USER = "user"
        const val VIDEO = "video"

        fun intent(context: Context) = Intent(context, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
