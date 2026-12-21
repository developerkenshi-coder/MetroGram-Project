package com.metrowin.metrogram.call

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.metrowin.metrogram.telegram.Telegram
import com.metrowin.metrogram.telegram.TgSession
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** The calls of the process: one [CallController] for the account that is open, and what the phone does around it. */
object Calls {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: Job? = null

    /** Null when this build has no call library (scripts/calls/build.sh was not run): nothing of calls is offered. */
    @Volatile
    var engine: () -> CallEngine? = { null }

    // The views it holds are taken back when the call screen goes (CallController.views(null, null)).
    @Volatile
    @android.annotation.SuppressLint("StaticFieldLeak")
    var controller: CallController? = null
        private set

    val available get() = controller?.available == true

    @Synchronized
    fun attach(context: Context, s: TgSession) {
        val app = context.applicationContext
        // The demo sets an engine of its own before this.
        if (engine() == null) TgCallsEngine.load(app)?.let { e -> engine = { e } }
        watching?.cancel()
        val c = CallController(
            scope,
            td = s.store::callTd,
            person = { id ->
                val u = s.store.callTd(TdApi.GetUser(id)) as? TdApi.User
                CallPerson(listOfNotNull(u?.firstName, u?.lastName).filter { it.isNotBlank() }.joinToString(" "), s.store.faceOf(u))
            },
            engine = { engine() },
            env = CallEnv(
                SystemClock::elapsedRealtime,
                { id -> File(app.cacheDir, "call-$id.log") },
                File(app.noBackupFilesDir, "call-state.json"),
                { CallAudio.networkType(app) },
            ),
            camera = { e, front -> e.camera(app, front) },
        )
        controller = c
        s.observe(c::onUpdate)
        watching = scope.launch {
            // The service shows the call (ringing included) and holds what a running call needs; it ends itself when the call is over.
            c.state.map { it != null && it.phase != CallPhase.Ended }.distinctUntilChanged().collect { on ->
                // With the app in front the page of the call opens by itself; behind, the full screen notification does it.
                if (on && Telegram.foreground && c.state.value?.phase == CallPhase.Incoming) app.startActivity(CallActivity.intent(app))
                if (on) runCatching { ContextCompat.startForegroundService(app, Intent(app, CallService::class.java)) }
                    // Android refuses a service started from the background: the notification alone still rings.
                    .onFailure { CallNotice.show(app, c.state.value ?: return@collect) }
            }
        }
    }

    /** Places a call from a chat: the screen asks for the microphone (and the camera) and then starts it. */
    fun place(context: Context, userId: Long, video: Boolean) {
        context.startActivity(CallActivity.intent(context).putExtra(CallActivity.USER, userId).putExtra(CallActivity.VIDEO, video))
    }
}
