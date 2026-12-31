package com.metrowin.metrogram.call

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.telegram.LocalTgStore
import com.metrowin.metrogram.telegram.Telegram
import com.metrowin.metrogram.ui.MetroActivity
import com.metrowin.metrogram.ui.MetroToast
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** The screen of a group call. It is not shown over the lock screen: who takes part is as private as a chat. */
class GroupCallActivity : MetroActivity() {
    private var pending: (() -> Unit)? = null
    private var needed = Manifest.permission.RECORD_AUDIO

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        val then = pending
        pending = null
        if (yes) then?.invoke()
        else {
            MetroToast.show(this, if (needed == Manifest.permission.CAMERA) R.string.tg_call_need_camera else R.string.tg_call_need_mic)
            if (GroupCalls.controller?.state?.value == null) finish()
        }
    }

    private val screenPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        if (r.resultCode == RESULT_OK && data != null) GroupCallService.project { GroupCalls.controller?.shareScreen(this, data) }
    }

    private fun with(wanted: String, then: () -> Unit) {
        if (checkSelfPermission(wanted) == PackageManager.PERMISSION_GRANTED) then()
        else { needed = wanted; pending = then; permission.launch(wanted) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppLock.start(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (com.metrowin.metrogram.lock.ScreenGuard.shouldSecure(this, AppLock.locked.value, false, false)) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) act(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        act(intent)
    }

    override fun onResume() {
        super.onResume()
        GroupCallService.ensure(this)
    }

    private fun act(intent: Intent) {
        val c = GroupCalls.controller ?: return finish()
        val id = intent.getIntExtra(CALL, 0)
        if (id == 0) { if (c.state.value == null) finish(); return }
        intent.removeExtra(CALL)
        val chat = intent.getLongExtra(CHAT, 0)
        if (Calls.controller?.busy == true) {
            MetroToast.show(this, R.string.tg_gc_busy)
            return finish()
        }
        with(Manifest.permission.RECORD_AUDIO) {
            if (!c.busy) c.dismiss()
            c.join(chat, id)
        }
    }

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val controller = GroupCalls.controller ?: return
        val state by controller.state.collectAsState()
        val names by controller.names.collectAsState()
        val locked by AppLock.locked.collectAsState()
        val ui = state
        val audio = GroupCallService.current
        val route by (audio?.route ?: remember { MutableStateFlow(AudioRoute.Speaker) }).collectAsState()
        LaunchedEffect(ui == null, locked) {
            if (ui == null && pending == null) finish()
            // The lock of the app closed over the call: the page goes, the call goes on and its notification stays.
            if (locked && ui?.phase == GroupPhase.Connected) finish()
        }
        if (ui == null) return
        val store = remember { Telegram.session(context).store }
        CompositionLocalProvider(LocalTgStore provides store) {
            GroupCallScreen(
                ui, names, route,
                GroupActions(
                    mic = controller::toggleMic,
                    camera = { if (ui.camera) controller.toggleCamera() else with(Manifest.permission.CAMERA) { controller.toggleCamera() } },
                    flip = controller::flipCamera,
                    screen = { if (ui.screen) controller.stopScreen() else screenPermission.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent()) },
                    route = { GroupCallService.current?.next() },
                    leave = { controller.leave(); controller.dismiss(); finish() },
                    endForAll = controller::endForAll,
                    startNow = { controller.startScheduled(ui.call.id) },
                    close = { controller.dismiss(); finish() },
                    invite = { speak ->
                        Calls.run {
                            val link = controller.inviteLink(speak) ?: return@run MetroToast.show(context, R.string.tg_gc_refused)
                            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), null))
                        }
                    },
                    pin = controller::pin, muteOther = controller::muteOther, lowerHand = controller::lowerHand, volume = controller::volume,
                    makeView = { Calls.engine()?.videoView(context) },
                    releaseView = { Calls.engine()?.releaseView(it) },
                    showView = controller::view,
                ),
            )
        }
    }

    companion object {
        private const val CHAT = "chat"
        private const val CALL = "call"

        fun intent(context: Context) = Intent(context, GroupCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun join(context: Context, chatId: Long, groupCallId: Int) = context.startActivity(intent(context).putExtra(CHAT, chatId).putExtra(CALL, groupCallId))
    }
}
