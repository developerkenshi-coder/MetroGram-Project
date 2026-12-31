package com.metrowin.metrogram.call

import org.telegram.messenger.voip.PlaybackTap
import org.telegram.messenger.voip.FrameEffects
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** The calls of the process: one [CallController] for the account that is open, and what the phone does around it. */
object Calls {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: Job? = null

    /** The person to tell about as soon as they are online (0: nobody); only while the app runs. */
    @Volatile
    var waitingFor = 0L

    /** Null when this build has no call library (scripts/calls/build.sh was not run): nothing of calls is offered. */
    @Volatile
    var engine: () -> CallEngine? = { null }

    // The views it holds are taken back when the call screen goes (CallController.views(null, null)).
    @Volatile
    @android.annotation.SuppressLint("StaticFieldLeak")
    var controller: CallController? = null
        private set

    val available get() = controller?.available == true

    /** The call on the line, for screens that may be drawn before there is any account. */
    val current = MutableStateFlow<CallUi?>(null)

    /** The account the calls belong to, for the screens of the calls. */
    @Volatile
    @android.annotation.SuppressLint("StaticFieldLeak")
    var session: TgSession? = null
        private set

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
                options = { CallPrefs.load(app) },
                info = { id, outgoing -> CallExtras.info(s, id, outgoing) },
                ended = { call ->
                    CallPrefs.report(app, "${call.link.ifEmpty { "-" }}: ${call.end}")
                    // A talk took place: the "we have not talked" reminder starts again from today.
                    if (call.since > 0) CallExtras.nudge(app, s, call.userId, call.person?.name.orEmpty())
                    PlaybackTap.reset()
                    FrameEffects.reset()
                    if (!call.outgoing && call.end == CallEnd.Missed) CallExtras.missed(app, call.userId, call.person?.name.orEmpty(), call.video)
                },
            ),
            camera = { e, front -> e.camera(app, front) },
        )
        controller = c
        session = s
        s.observe(c::onUpdate)
        GroupCalls.attach(app, s)
        s.observe { u ->
            // "Tell me when they are online": asked for one person at a time, answered once.
            if (u is TdApi.UpdateUserStatus && u.userId == waitingFor && u.status is TdApi.UserStatusOnline) {
                val id = u.userId
                waitingFor = 0
                scope.launch {
                    val who = s.store.callTd(TdApi.GetUser(id)) as? TdApi.User
                    CallExtras.online(app, id, listOfNotNull(who?.firstName, who?.lastName).filter { it.isNotBlank() }.joinToString(" "))
                }
            }
        }
        watching = scope.launch {
            launch { c.state.collect { current.value = it } }
            // The service shows the call (ringing included) and holds what a running call needs; it ends itself when the call is over.
            c.state.map { it != null && it.phase != CallPhase.Ended }.distinctUntilChanged().collect { on ->
                // With the app in front the page of the call opens by itself; behind, the full screen notification does it.
                if (on && Telegram.foreground && c.state.value?.phase == CallPhase.Incoming) app.startActivity(CallActivity.intent(app))
                if (on) runCatching { ContextCompat.startForegroundService(app, Intent(app, CallService::class.java)) }
                    // Android refuses a service started from the background: the notification alone still rings.
                    .onFailure { CallNotice.show(app, c.state.value ?: return@collect) }
                // A ring shown without the service (refused from the background) has nobody else to take it away.
                else app.getSystemService(android.app.NotificationManager::class.java).cancel(CallNotice.ID)
            }
        }
    }

    private var retrying: Job? = null
    /** Who is being called again until free (0: nobody). */
    val retryingFor = MutableStateFlow(0L)

    /** Calls [userId] again every minute while the answer is "busy", five times at most. */
    fun keepTrying(userId: Long, video: Boolean) {
        stopTrying()
        retryingFor.value = userId
        retrying = scope.launch {
            repeat(5) {
                delay(60_000)
                val c = controller ?: return@repeat
                if (c.busy) return@repeat
                c.dismiss()
                c.start(userId, video)
                val last = c.state.first { it == null || it.phase == CallPhase.Ended }
                if (last?.end != CallEnd.Busy) return@launch stopTrying()
            }
            stopTrying()
        }
    }

    fun stopTrying() {
        retryingFor.value = 0
        retrying?.cancel()
        retrying = null
    }

    /** Work for a screen of the calls that must outlive it. */
    fun run(work: suspend () -> Unit) { scope.launch { work() } }

    /** Places a call from a chat: the screen asks for the microphone (and the camera) and then starts it. */
    fun place(context: Context, userId: Long, video: Boolean) {
        context.startActivity(CallActivity.intent(context).putExtra(CallActivity.USER, userId).putExtra(CallActivity.VIDEO, video))
    }
}
