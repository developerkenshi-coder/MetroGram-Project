package com.metrowin.metrogram.notify

import com.metrowin.metrogram.telegram.nextHour
import com.metrowin.metrogram.telegram.plus
import com.metrowin.metrogram.telegram.TgMute
import com.metrowin.metrogram.telegram.muted
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.lock.SecurityPrefs
import com.metrowin.metrogram.telegram.Telegram
import com.metrowin.metrogram.telegram.TgAuth
import com.metrowin.metrogram.telegram.TgSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi

/** Puts the background work in line with the mode the user chose: nothing, a job about every 15 minutes, or the listener. Safe to call as often as needed. */
object NotifyControl {
    const val JOB_ID = 4711
    private const val LOW = 20

    /** Battery saver on, or under [LOW] percent with no charger. */
    private fun saving(context: Context): Boolean {
        if (context.getSystemService(PowerManager::class.java).isPowerSaveMode) return true
        val battery = context.getSystemService(BatteryManager::class.java)
        return !battery.isCharging && battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) in 1 until LOW
    }

    fun apply(context: Context, o: NotifyOptions = NotifyPrefs.load(context)) {
        val app = context.applicationContext
        // With the battery rule on, the mode that runs may be lower than the one chosen (never higher).
        val plan = NotifyRules.plan(BatteryAuto.effective(app, o))
        BatteryAuto.schedule(app, CalmPrefs.load(app).batteryAuto)
        val jobs = app.getSystemService(JobScheduler::class.java)
        val live = plan.service && NotifyService.granted(app)
        // Against being stopped, or with real time chosen and no access yet: the foreground service, and the job too as the one that starts it again.
        // It rests while the phone saves energy; the job stays and starts it again afterwards.
        val watch = plan.service && (o.keep || !live)
        KeepService.set(app, watch && !saving(app))
        if (plan.job || watch) {
            // Persisted: the system brings the job back after a restart of the phone by itself (this is what RECEIVE_BOOT_COMPLETED is declared for).
            if (jobs.getPendingJob(JOB_ID) == null) {
                runCatching {
                    jobs.schedule(JobInfo.Builder(JOB_ID, ComponentName(app, PollJob::class.java)).setPeriodic(NotifyRules.PERIOD_MS).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
                }
            }
        } else {
            jobs.cancel(JOB_ID)
        }
        if (live) runCatching { NotificationListenerService.requestRebind(NotifyService.component(app)) } else NotifyService.instance?.release()
    }
}

/**
 * The real time mode, with no fixed notification: the system keeps a notification listener bound, so the process lives and TDLib stays connected. It never reads a notification: the
 * manifest filters out every type and nothing is overridden to receive one. It lets go when the mode is not real time or the account is no longer signed in.
 */
class NotifyService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var used: Job? = null

    override fun onListenerConnected() {
        instance = this
        if (!NotifyRules.plan(BatteryAuto.effective(this, NotifyPrefs.load(this))).service) return release()
        running = true
        if (used != null) return
        Telegram.use(OWNER)
        val s = Telegram.session(this)
        used = scope.launch {
            // Anything but "starting" and "ready" (signed out, closed, not signed in yet) ends it: the next sign in starts it again.
            s.state.first { it !is TgAuth.Starting && it !is TgAuth.Ready }
            release()
        }
    }

    fun release() {
        letGo()
        runCatching { requestUnbind() }
    }

    private fun letGo() {
        running = false
        used?.let { it.cancel(); used = null; Telegram.drop(OWNER) }
    }

    override fun onListenerDisconnected() = letGo()

    override fun onDestroy() {
        letGo()
        instance = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val OWNER = "service"

        @Volatile
        var running = false
            private set

        @SuppressLint("StaticFieldLeak") // cleared in onDestroy
        var instance: NotifyService? = null
            private set

        fun component(context: Context) = ComponentName(context, NotifyService::class.java)

        fun granted(context: Context) =
            if (Build.VERSION.SDK_INT >= 27) context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component(context))
            else context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

        /** The page of Android where the person gives (or takes back) the access. */
        fun accessScreen(context: Context): Intent =
            (if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())
            else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

/** The periodic mode: opens TDLib, lets what is waiting come (notifications are made as it comes), and lets go; the client closes if the screen is not open. */
class PollJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (NotifyPrefs.load(this).mode == RecvMode.Realtime) NotifyControl.apply(this)
        job = scope.launch {
            Telegram.withSession(this@PollJob, "job", 60_000) { s ->
                withTimeoutOrNull(20_000) { s.waitingForNetwork.first { !it }; s.connecting.first { !it } }
                delay(SETTLE_MS)
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        scope.cancel()
        return true
    }

    private companion object { const val SETTLE_MS = 8_000L }
}

/** After a restart of the phone or an update of the app: the real time mode starts again, if it is the one chosen (nothing else is started). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // The receiver is exported for the system: only the two broadcasts of the system start anything, a made-up intent from another app does not.
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (NotifyPrefs.load(context).mode != RecvMode.OpenOnly) NotifyControl.apply(context)
        runCatching { MorningAlarm.arm(context) }
        // The reminders of "read later" are set again.
        runCatching { TgReminders.rearm(context) }
        runCatching { TgBirthdayAlarm.arm(context) }
    }
}

/** The buttons of a notification: answer, mark as read, swiped away. Needs the account ready, so it opens TDLib for a moment when the app is closed. */
class NotifyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        // The yes to the reading aloud: not an action on the chat, so the notification stays.
        if (action == NotifyIds.ACTION_SPEAK) { CarVoice.yes(context.applicationContext); return }
        val chat = intent.getLongExtra(NotifyIds.EXTRA_CHAT, 0)
        val group = intent.getIntExtra(NotifyIds.EXTRA_GROUP, 0)
        val max = intent.getIntExtra(NotifyIds.EXTRA_MAX, 0)
        val messages = intent.getLongArrayExtra(NotifyIds.EXTRA_MESSAGES) ?: LongArray(0)
        val replyTo = intent.getLongExtra(NotifyIds.EXTRA_REPLY_TO, 0)
        val topic = intent.getLongExtra(NotifyIds.EXTRA_TOPIC, 0)
        val notifications = intent.getIntArrayExtra(NotifyIds.EXTRA_NOTIFICATIONS) ?: IntArray(0)
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(NotifyIds.KEY_REPLY)?.toString()?.trim()?.take(4096)
        if (chat == 0L && group == 0) return
        val app = context.applicationContext
        val slot = intent.getIntExtra(NotifyIds.EXTRA_SLOT, -1)
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try { NotifyActions.run(app, action, chat, group, max, messages, replyTo, text, topic, notifications, slot) } finally { pending.finish() }
        }
    }
}

internal object NotifyActions {
    suspend fun run(context: Context, action: String, chat: Long, group: Int, max: Int, messages: LongArray, replyTo: Long, text: String?, topic: Long = 0, notifications: IntArray = IntArray(0), slot: Int = -1) {
        // What the person did is shown at once: the notification goes; Telegram is told as soon as the client is up.
        if (action != NotifyIds.ACTION_DISMISS) NotificationManagerCompat.from(context).cancel((if (slot > 0) "acc$slot:" else "") + NotifyIds.tag(topic), group)
        if (action == NotifyIds.ACTION_REPLY && text.isNullOrBlank()) return
        // A notification made before the lock was set may still offer the answer: with the lock on it is refused unless the person allowed it.
        if (action == NotifyIds.ACTION_REPLY && AppLock.enabled(context) && !SecurityPrefs.quickReply(context)) return
        Telegram.withSession(context, "action", 25_000, slot) { act(it, action, chat, group, max, messages, replyTo, text, topic, notifications) }
        // "Tonight" and "in an hour" put a reminder in the list: its alarm is set here.
        if (action == NotifyIds.ACTION_TONIGHT || action == NotifyIds.ACTION_SNOOZE) TgReminders.rearm(context)
    }

    /** With the account ready: answers (and marks as read, as Telegram does), marks as read, or only tells TDLib that the notifications of the chat are gone. */
    suspend fun act(s: TgSession, action: String, chat: Long, group: Int, max: Int, messages: LongArray, replyTo: Long, text: String?, topic: Long = 0, notifications: IntArray = IntArray(0)) {
        val td = s.store
        if (action == NotifyIds.ACTION_REPLY && !text.isNullOrBlank()) {
            val reply = if (replyTo != 0L) TdApi.InputMessageReplyToMessage(replyTo, null, 0, null) else null
            val sent = td.callTd(TdApi.SendMessage(chat, if (topic != 0L) TdApi.MessageTopicForum(topic.toInt()) else null, reply, null, null, TdApi.InputMessageText(TdApi.FormattedText(text, emptyArray()), null, true))) as? TdApi.Message
            // The client must stay up until the message has gone out: look until it is no longer "sending" (its id changes when it is sent).
            if (sent != null) withTimeoutOrNull(15_000) {
                while ((td.callTd(TdApi.GetMessage(chat, sent.id)) as? TdApi.Message)?.sendingState is TdApi.MessageSendingStatePending) delay(500)
            }
        }
        if (action == NotifyIds.ACTION_MUTE) (td.callTd(TdApi.GetChat(chat)) as? TdApi.Chat)?.let {
            td.callTd(TdApi.SetChatNotificationSettings(chat, muted(it.notificationSettings, TgMute.FOREVER)))
        }
        val later = action == NotifyIds.ACTION_TONIGHT || action == NotifyIds.ACTION_SNOOZE
        if (later) {
            val now = System.currentTimeMillis() / 1000
            val title = td.local.plus(chat).alias.ifEmpty { (td.callTd(TdApi.GetChat(chat)) as? TdApi.Chat)?.title.orEmpty() }
            val at = if (action == NotifyIds.ACTION_TONIGHT) nextHour(now, 20) else now + 3600
            td.local.readLater(chat, messages.lastOrNull() ?: 0, at, title)
        }
        // Muting or putting off does not say the messages were read.
        if (!later && action != NotifyIds.ACTION_DISMISS && action != NotifyIds.ACTION_MUTE && messages.isNotEmpty()) td.callTd(TdApi.ViewMessages(chat, messages, TdApi.MessageSourceNotification(), true))
        // The group of the chat holds every topic: for one topic only its own notifications go.
        if (topic == 0L) td.callTd(TdApi.RemoveNotificationGroup(group, max)) else notifications.forEach { td.callTd(TdApi.RemoveNotification(group, it)) }
    }
}
