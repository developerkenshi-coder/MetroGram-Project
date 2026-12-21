package com.metrowin.metrogram.notify

import androidx.core.net.toUri
import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.UiModeManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.lock.SecurityPrefs
import com.metrowin.metrogram.telegram.Telegram
import com.metrowin.metrogram.telegram.TelegramActivity
import com.metrowin.metrogram.telegram.TgChatRow
import com.metrowin.metrogram.telegram.TgPersonal
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi

// ---- idea 99: the calendar

/**
 * Whether the calendar of the phone says "busy" now. It reads only the times, the "busy" mark and the "all day" mark of the events under way: the columns asked for are those four and never the title, the
 * place or the guests. The permission (READ_CALENDAR) is optional and is asked only at the touch of the person in the page of focus; without it the answer is always "free".
 */
object CalendarBusy {
    fun granted(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    @Volatile private var cache = 0L to false

    fun busy(context: Context, now: Long = System.currentTimeMillis()): Boolean {
        if (!granted(context)) return false
        cache.let { if (now - it.first in 0..CACHE_MS) return it.second }
        val b = CalmRules.busyAt(slots(context, now), now)
        cache = now to b
        return b
    }

    internal fun forget() { cache = 0L to false }

    private fun slots(context: Context, now: Long): List<CalmRules.Slot> = runCatching {
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, now); ContentUris.appendId(it, now + 1) }.build()
        val out = ArrayList<CalmRules.Slot>()
        context.contentResolver.query(
            uri, arrayOf(CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.AVAILABILITY, CalendarContract.Instances.ALL_DAY), null, null, null,
        )?.use { c -> while (c.moveToNext()) out += CalmRules.Slot(c.getLong(0), c.getLong(1), c.getInt(2) == CalendarContract.Events.AVAILABILITY_BUSY, c.getInt(3) != 0) }
        out
    }.getOrDefault(emptyList())

    private const val CACHE_MS = 30_000L
}

// ---- idea 55: the morning summary

/**
 * The summary of the morning: an inexact alarm of the system at the hour the person chose (off until turned on). It opens the client for a moment like the periodic mode, reads the numbers of unread
 * messages of the chats that are not muted and shows one local notification: numbers per chat and never a word of a message. The names of the chats appear only when notifications may show names
 * (see [TgReminders.showsTitle]); on the lock screen there is only the total.
 */
object MorningAlarm {
    const val ACTION = "com.metrowin.metrogram.notify.MORNING"
    const val CHANNEL = "tg_morning"
    private const val TAG = "tgm"

    private fun intent(context: Context) = PendingIntent.getBroadcast(
        context, 0, Intent(context, MorningReceiver::class.java).setAction(ACTION).setData("metrogram-morning://daily".toUri()), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Sets the alarm of the next morning when the summary is on, and takes it away when it is off. */
    fun arm(context: Context, now: LocalDateTime = LocalDateTime.now()) {
        val app = context.applicationContext
        val am = app.getSystemService(AlarmManager::class.java)
        val o = CalmPrefs.load(app)
        if (!o.morning) { runCatching { am.cancel(intent(app)) }; return }
        val at = CalmRules.nextMorning(now, o.morningAt).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(app)) }
    }

    fun cancel(context: Context) {
        val app = context.applicationContext
        runCatching { app.getSystemService(AlarmManager::class.java).cancel(intent(app)) }
        runCatching { NotificationManagerCompat.from(app).cancel(TAG, 0) }
    }

    /** Opens the account for a moment, reads the numbers and shows the summary. */
    suspend fun run(context: Context) {
        val rows = Telegram.withSession(context, "morning", 30_000) { s ->
            s.store.callTd(TdApi.LoadChats(TdApi.ChatListMain(), 100))
            withTimeoutOrNull(5_000) { s.store.main.first { it.isNotEmpty() } }
            rowsOf(s.store.main.value)
        } ?: return
        show(context, rows)
    }

    /** The chats that count: not muted (like the badge), not the saved messages, not a stranger's request; a chat marked as unread by hand counts as one. */
    internal fun rowsOf(rows: List<TgChatRow>) = rows.filter { !it.muted && !it.saved && it.request == 0L && (it.unread > 0 || it.markedUnread) }.map { CalmRules.Unread(it.title, maxOf(it.unread, 1)) }

    @SuppressLint("MissingPermission")
    internal fun show(context: Context, rows: List<CalmRules.Unread>) {
        val sum = CalmRules.summary(rows)
        if (sum.total == 0) { runCatching { NotificationManagerCompat.from(context).cancel(TAG, 0) }; return }
        val app = context.getString(R.string.app_name)
        val named = TgReminders.showsTitle(NotifyPrefs.load(context), AppLock.enabled(context) && !SecurityPrefs.notifyContent(context))
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.tg_l9_morning_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val total = context.getString(R.string.tg_l9_morning_text, sum.total, sum.chats)
        val open = PendingIntent.getActivity(context, 0, Intent(context, TelegramActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notify).setContentTitle(app).setContentText(total)
            .setCategory(NotificationCompat.CATEGORY_REMINDER).setLocalOnly(true).setAutoCancel(true).setContentIntent(open).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notify).setContentTitle(app).setContentText(total).build())
        if (named) b.setStyle(NotificationCompat.InboxStyle().also { st -> sum.top.forEach { st.addLine("${it.name} · ${it.count}") } }.setSummaryText(total))
        runCatching { NotificationManagerCompat.from(context).notify(TAG, 0, b.build()) }
    }
}

/** The alarm of the summary: sets the alarm of the next day and makes the summary. Never from another app (not exported). */
class MorningReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != MorningAlarm.ACTION) return
        val app = context.applicationContext
        MorningAlarm.arm(app)
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch { try { MorningAlarm.run(app) } finally { pending.finish() } }
    }
}

// ---- idea 95: the mode follows the battery

/**
 * The mode of reception that runs now: the one the person chose, or (with the battery rule on) the one the level of charge allows, never above the one chosen. A job about every 15 minutes looks at the level
 * again while the rule is on; the rule is also read whenever the mode is applied (the screen opens, the settings change, the phone starts).
 */
object BatteryAuto {
    const val JOB_ID = 4712

    /** The level in percent and whether the phone is on a charger; a sticky broadcast (no permission, no receiver). Unknown counts as full. */
    fun reading(context: Context): Pair<Int, Boolean> = runCatching {
        val i = context.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else 100
        pct to ((i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0)
    }.getOrDefault(100 to false)

    fun effective(context: Context, o: NotifyOptions, c: CalmOptions = CalmPrefs.load(context)): RecvMode {
        if (!c.batteryAuto) { if (CalmPrefs.lastMode(context) != null) CalmPrefs.setLastMode(context, null); return o.mode }
        val (level, charging) = reading(context)
        val m = CalmRules.effectiveMode(o, c, level, charging, CalmPrefs.lastMode(context))
        if (CalmPrefs.lastMode(context) != m) CalmPrefs.setLastMode(context, m)
        return m
    }

    /** The job that looks at the level again is there only while the rule is on. */
    fun schedule(context: Context, on: Boolean) {
        val app = context.applicationContext
        val jobs = app.getSystemService(JobScheduler::class.java)
        if (!on) { jobs.cancel(JOB_ID); return }
        if (jobs.getPendingJob(JOB_ID) == null) runCatching {
            jobs.schedule(JobInfo.Builder(JOB_ID, ComponentName(app, BatteryJob::class.java)).setPeriodic(NotifyRules.PERIOD_MS).setPersisted(true).build())
        }
    }
}

/** The look at the battery: applies the mode again (which reads the level). */
class BatteryJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        NotifyControl.apply(this)
        return false
    }

    override fun onStopJob(params: JobParameters) = false
}

// ---- idea 57: a word in a muted chat

/** The alert for a watched word in a muted chat: one local notification that says only that a word came up and where (never the message). */
object KeywordAlert {
    const val CHANNEL = "tg_keyword"
    const val TAG = "tgk"

    @SuppressLint("MissingPermission")
    fun post(context: Context, chatId: Long, title: String?, quiet: Boolean) {
        val app = context.getString(R.string.app_name)
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.tg_l9_kw_channel), NotificationManager.IMPORTANCE_HIGH))
        val channel = if (quiet) NotifyChannels.ensure(context, NKind.Other, sound = false, vibration = false) else CHANNEL
        val text = context.getString(R.string.tg_l9_kw_notice)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, TelegramActivity::class.java).setAction(NotifyIds.ACTION_OPEN).setData("metrogram-open://keyword/$chatId".toUri()).putExtra(NotifyIds.EXTRA_CHAT, chatId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_notify).setContentTitle(title?.takeIf { it.isNotBlank() } ?: app).setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE).setLocalOnly(true).setAutoCancel(true).setContentIntent(open).setSilent(quiet).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_notify).setContentTitle(app).setContentText(text).build()).build()
        runCatching { NotificationManagerCompat.from(context).notify(TAG, chatId.hashCode(), n) }
    }
}

// ---- idea 89: reading aloud, with a yes

/** What speaks: the speech of the system. */
interface Speaker {
    fun speak(text: String, onDone: () -> Unit)
    fun stop()
}

/** What listens for the answer: the buttons of the headset or of the car. */
interface AnswerKeys {
    fun arm(onYes: () -> Unit, onNo: () -> Unit)
    fun release()
}

/**
 * The course of one reading aloud. A message is only offered ([offer]); the text is spoken only after a yes ([yes]): the play button of the headset or the car, or the button of the notification. "Next" or
 * stop says no. An offer that nobody answers within [ttl] ms is dropped, with the words it holds. One offer at a time; the words stay in memory and nowhere else.
 */
class VoiceFlow(private val speaker: Speaker, private val keys: AnswerKeys, private val now: () -> Long = System::currentTimeMillis, private val ttl: Long = 90_000) {
    private class Offer(val text: String, val at: Long)

    private var offer: Offer? = null
    var reading = false
        private set

    /** The announcement is spoken at once (who writes, or only that a message came); the words wait for the yes. */
    @Synchronized
    fun offer(text: String, announcement: String) {
        no()
        offer = Offer(text, now())
        keys.arm(::yes, ::no)
        speaker.speak(announcement) {}
    }

    /** True when there was a valid offer and its words are now spoken. */
    @Synchronized
    fun yes(): Boolean {
        val o = offer ?: return false
        offer = null
        keys.release()
        if (now() - o.at > ttl) return false
        reading = true
        speaker.speak(o.text) { reading = false }
        return true
    }

    @Synchronized
    fun no() {
        offer = null
        reading = false
        keys.release()
        speaker.stop()
    }

    val pending get() = offer != null
}

/** The speech of the system, made when needed and let go when it has finished. Never from anything but a reading the person said yes to (or the short announcement of an offer). */
class SystemSpeaker(context: Context) : Speaker {
    private val app = context.applicationContext
    private var tts: TextToSpeech? = null
    private var ready = false
    private var queued: Pair<String, () -> Unit>? = null
    private val audio get() = app.getSystemService(AudioManager::class.java)
    private var focus: AudioFocusRequest? = null

    override fun speak(text: String, onDone: () -> Unit) {
        val t = tts ?: TextToSpeech(app) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) tts?.language = Locale.getDefault()
            val q = queued; queued = null
            if (ready && q != null) say(q.first, q.second) else if (q != null) q.second()
        }.also { tts = it }
        if (!ready) { queued = text to onDone; return }
        say(text, onDone)
    }

    private fun say(text: String, onDone: () -> Unit) {
        val t = tts ?: return
        val id = "mg" + System.nanoTime()
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build().also { audio.requestAudioFocus(it) }
        t.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { if (utteranceId == id) { onDone(); finish() } }
            @Deprecated("The old callback", ReplaceWith("onError(utteranceId, 0)"))
            override fun onError(utteranceId: String?) { if (utteranceId == id) { onDone(); finish() } }
        })
        t.speak(text.take(MAX_SPOKEN), TextToSpeech.QUEUE_FLUSH, null, id)
    }

    private fun finish() { focus?.let { audio.abandonAudioFocusRequest(it) }; focus = null }

    override fun stop() { tts?.stop(); finish() }

    companion object { const val MAX_SPOKEN = 500 }
}

/** The buttons of the headset: a media session that exists only while an offer waits (at most [ttl] ms), so that the app never keeps the buttons. Play or pause is yes; next, previous or stop is no. */
class HeadsetKeys(context: Context, private val ttl: Long = 90_000) : AnswerKeys {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var session: MediaSession? = null

    override fun arm(onYes: () -> Unit, onNo: () -> Unit) {
        main.post {
            release()
            val s = MediaSession(app, "metrogram-voice")
            s.setCallback(object : MediaSession.Callback() {
                override fun onPlay() = onYes()
                override fun onPause() = onYes()
                override fun onSkipToNext() = onNo()
                override fun onSkipToPrevious() = onNo()
                override fun onStop() = onNo()
            }, main)
            s.setPlaybackState(
                PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                    .setState(PlaybackState.STATE_PAUSED, 0, 0f).build(),
            )
            s.isActive = true
            session = s
            main.postDelayed({ release() }, ttl)
        }
    }

    override fun release() {
        main.post {
            main.removeCallbacksAndMessages(null)
            session?.let { it.isActive = false; it.release() }
            session = null
        }
    }
}

/** The one reading aloud of the process. */
object CarVoice {
    @Volatile internal var make: (Context) -> VoiceFlow = { VoiceFlow(SystemSpeaker(it), HeadsetKeys(it)) }
    private var flow: VoiceFlow? = null

    @Synchronized
    private fun flow(context: Context): VoiceFlow = flow ?: make(context.applicationContext).also { flow = it }

    fun offer(context: Context, text: String, announcement: String) = flow(context).offer(text, announcement)

    /** The yes of the notification button. */
    fun yes(context: Context) = flow(context).yes()

    /** Everything stops and the words are forgotten (the account is left, the feature is turned off). */
    @Synchronized
    fun stop() { flow?.no() }

    @Synchronized
    internal fun reset() { flow = null }

    /** True when headphones, a Bluetooth audio device or a car are in use now. */
    fun route(context: Context): Boolean = runCatching {
        val am = context.getSystemService(AudioManager::class.java)
        val car = context.getSystemService(UiModeManager::class.java).currentModeType == Configuration.UI_MODE_TYPE_CAR
        CalmRules.routeOk(am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }, car)
    }.getOrDefault(false)
}
