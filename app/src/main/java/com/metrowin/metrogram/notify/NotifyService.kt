package com.metrowin.metrogram.notify

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.lock.SecurityPrefs
import com.metrowin.metrogram.telegram.Telegram
import com.metrowin.metrogram.telegram.TelegramActivity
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

/** Puts the background work in line with the mode the user chose: nothing, a job about every 15 minutes, or the service. Safe to call as often as needed. */
object NotifyControl {
    const val JOB_ID = 4711

    fun apply(context: Context, o: NotifyOptions = NotifyPrefs.load(context)) {
        val app = context.applicationContext
        // With the battery rule on, the mode that runs may be lower than the one chosen (never higher).
        val plan = NotifyRules.plan(BatteryAuto.effective(app, o))
        BatteryAuto.schedule(app, CalmPrefs.load(app).batteryAuto)
        val jobs = app.getSystemService(JobScheduler::class.java)
        if (plan.job) {
            // Persisted: the system brings the job back after a restart of the phone by itself (this is what RECEIVE_BOOT_COMPLETED is declared for).
            if (jobs.getPendingJob(JOB_ID) == null) {
                runCatching {
                    jobs.schedule(JobInfo.Builder(JOB_ID, ComponentName(app, PollJob::class.java)).setPeriodic(NotifyRules.PERIOD_MS).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
                }
            }
        } else {
            jobs.cancel(JOB_ID)
        }
        val service = Intent(app, NotifyService::class.java)
        // Starting a foreground service can be refused when the app is in the background and was not started by the user or the boot: then it just waits for the next time.
        if (plan.service) runCatching { ContextCompat.startForegroundService(app, service) } else app.stopService(service)
    }
}

/**
 * The real time mode: a foreground service of the type `specialUse` (see the manifest and `docs/notifiche.md`) with a fixed, quiet notification, that keeps TDLib connected by being one of
 * its users. It stops by itself when the account is no longer signed in.
 */
class NotifyService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val open = PendingIntent.getActivity(this, 0, Intent(this, TelegramActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, NotifyChannels.service(this)).setSmallIcon(R.drawable.ic_notify).setContentTitle(getString(R.string.app_name)).setContentText(getString(R.string.tg_n_service_text))
            .setOngoing(true).setSilent(true).setPriority(NotificationCompat.PRIORITY_MIN).setVisibility(NotificationCompat.VISIBILITY_SECRET).setLocalOnly(true).setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).setCategory(Notification.CATEGORY_SERVICE).build()
        ServiceCompat.startForeground(this, ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        running = true
        if (!used) {
            used = true
            Telegram.use(OWNER)
            val s = Telegram.session(this)
            scope.launch {
                // Anything but "starting" and "ready" (signed out, closed, not signed in yet) ends it: the next sign in starts it again.
                s.state.first { it !is TgAuth.Starting && it !is TgAuth.Ready }
                stopSelf()
            }
        }
        return START_STICKY
    }

    private var used = false

    override fun onDestroy() {
        running = false
        scope.cancel()
        if (used) Telegram.drop(OWNER)
        super.onDestroy()
    }

    companion object {
        private const val ID = 1
        private const val OWNER = "service"

        @Volatile
        var running = false
            private set
    }
}

/** The periodic mode: opens TDLib, lets what is waiting come (notifications are made as it comes), and lets go; the client closes if the screen is not open. */
class PollJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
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
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(NotifyIds.KEY_REPLY)?.toString()?.trim()?.take(4096)
        if (chat == 0L && group == 0) return
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.Default).launch {
            try { NotifyActions.run(app, action, chat, group, max, messages, replyTo, text) } finally { pending.finish() }
        }
    }
}

internal object NotifyActions {
    suspend fun run(context: Context, action: String, chat: Long, group: Int, max: Int, messages: LongArray, replyTo: Long, text: String?) {
        // What the person did is shown at once: the notification goes; Telegram is told as soon as the client is up.
        if (action != NotifyIds.ACTION_DISMISS) NotificationManagerCompat.from(context).cancel(NotifyIds.TAG, group)
        if (action == NotifyIds.ACTION_REPLY && text.isNullOrBlank()) return
        // A notification made before the lock was set may still offer the answer: with the lock on it is refused unless the person allowed it.
        if (action == NotifyIds.ACTION_REPLY && AppLock.enabled(context) && !SecurityPrefs.quickReply(context)) return
        Telegram.withSession(context, "action", 25_000) { act(it, action, chat, group, max, messages, replyTo, text) }
    }

    /** With the account ready: answers (and marks as read, as Telegram does), marks as read, or only tells TDLib that the notifications of the chat are gone. */
    suspend fun act(s: TgSession, action: String, chat: Long, group: Int, max: Int, messages: LongArray, replyTo: Long, text: String?) {
        val td = s.store
        if (action == NotifyIds.ACTION_REPLY && !text.isNullOrBlank()) {
            val reply = if (replyTo != 0L) TdApi.InputMessageReplyToMessage(replyTo, null, 0, null) else null
            val sent = td.callTd(TdApi.SendMessage(chat, null, reply, null, null, TdApi.InputMessageText(TdApi.FormattedText(text, emptyArray()), null, true))) as? TdApi.Message
            // The client must stay up until the message has gone out: look until it is no longer "sending" (its id changes when it is sent).
            if (sent != null) withTimeoutOrNull(15_000) {
                while ((td.callTd(TdApi.GetMessage(chat, sent.id)) as? TdApi.Message)?.sendingState is TdApi.MessageSendingStatePending) delay(500)
            }
        }
        if (action != NotifyIds.ACTION_DISMISS && messages.isNotEmpty()) td.callTd(TdApi.ViewMessages(chat, messages, TdApi.MessageSourceNotification(), true))
        td.callTd(TdApi.RemoveNotificationGroup(group, max))
    }
}
