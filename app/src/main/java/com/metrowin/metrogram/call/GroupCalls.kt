package com.metrowin.metrogram.call

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.ContextCompat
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

/** The group calls of the process: one [GroupCallController] for the account that is open. Attached by [Calls.attach]. */
object GroupCalls {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: Job? = null

    // Its views are taken back when the screen goes (GroupCallController.view(key, null)).
    @Volatile
    @android.annotation.SuppressLint("StaticFieldLeak")
    var controller: GroupCallController? = null
        private set

    @Volatile
    @android.annotation.SuppressLint("StaticFieldLeak")
    private var session: TgSession? = null

    @Synchronized
    fun attach(context: Context, s: TgSession) {
        val app = context.applicationContext
        watching?.cancel()
        controller?.leave()
        val c = GroupCallController(
            scope,
            td = s.store::callTd,
            person = { sender ->
                if (sender is TdApi.MessageSenderUser) {
                    val u = s.store.callTd(TdApi.GetUser(sender.userId)) as? TdApi.User
                    CallPerson(listOfNotNull(u?.firstName, u?.lastName).filter { it.isNotBlank() }.joinToString(" "), s.store.faceOf(u))
                } else {
                    val chat = s.store.callTd(TdApi.GetChat(sender.key)) as? TdApi.Chat
                    CallPerson(chat?.title.orEmpty(), chat?.let { s.store.faceOfChat(it) })
                }
            },
            env = GroupEnv(
                { Calls.engine() }, { e, front -> e.camera(app, front) },
                { name -> File(app.cacheDir, "call-$name.log").path }, SystemClock::elapsedRealtime,
            ),
        )
        controller = c
        session = s
        s.observe(c::onUpdate)
        watching = scope.launch {
            // A call with one person takes the microphone: the group call is left once that one is answered or placed.
            launch { Calls.current.collect { if (it != null && it.phase != CallPhase.Incoming && it.phase != CallPhase.Ended) c.leave() } }
            // A scheduled call is only looked at: no service, no microphone.
            c.state.map { it != null && it.phase != GroupPhase.Ended && it.call.scheduledStartDate == 0 }.distinctUntilChanged().collect { on ->
                // From the background Android refuses it: the screen starts it again when it comes to the front.
                if (on) runCatching { ContextCompat.startForegroundService(app, Intent(app, GroupCallService::class.java)) }
            }
        }
    }

    /** Whether the account may start, schedule and end the video chat of [chatId]: its owner or an administrator with that right. */
    suspend fun canManage(chatId: Long): Boolean {
        val store = session?.store ?: return false
        val status = when (val type = (store.callTd(TdApi.GetChat(chatId)) as? TdApi.Chat)?.type) {
            is TdApi.ChatTypeSupergroup -> (store.callTd(TdApi.GetSupergroup(type.supergroupId)) as? TdApi.Supergroup)?.status
            is TdApi.ChatTypeBasicGroup -> (store.callTd(TdApi.GetBasicGroup(type.basicGroupId)) as? TdApi.BasicGroup)?.status
            else -> null
        }
        return status is TdApi.ChatMemberStatusCreator || (status as? TdApi.ChatMemberStatusAdministrator)?.rights?.canManageVideoChats == true
    }
}
