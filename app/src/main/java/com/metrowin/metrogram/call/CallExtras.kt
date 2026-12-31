package com.metrowin.metrogram.call

import kotlinx.coroutines.launch
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.notify.CalendarBusy
import com.metrowin.metrogram.notify.CalmPrefs
import com.metrowin.metrogram.notify.CalmRules
import com.metrowin.metrogram.notify.TgReminders
import com.metrowin.metrogram.telegram.TgSession
import java.time.LocalDateTime
import org.drinkless.tdlib.TdApi

/** What surrounds a call with what the app already keeps and does: the card of a stranger, the secret question, the quiet hours, notes, reminders, the missed call. */
object CallExtras {
    /** A line written by the caller this long before the ring counts as the reason of the call. */
    const val REASON_SECONDS = 120

    private const val MISSED = "call_missed"
    private const val MISSED_TAG = "call-missed"

    suspend fun info(s: TgSession, userId: Long, outgoing: Boolean): CallInfo {
        val u = s.store.callTd(TdApi.GetUser(userId)) as? TdApi.User ?: return CallInfo()
        val secret = s.store.local.data.value.secrets[userId].orEmpty()
        if (outgoing) return CallInfo(u.isContact, secret = secret)
        val risk = if (u.isContact) null else s.info.riskOf(userId, u, s.store.callTd(TdApi.GetUserFullInfo(userId)) as? TdApi.UserFullInfo)
        // The chat with a person has the id of the person.
        val history = s.store.callTd(TdApi.GetChatHistory(userId, 0, 0, 5, false)) as? TdApi.Messages
        val now = System.currentTimeMillis() / 1000
        val reason = history?.messages?.firstOrNull { it?.isOutgoing == false && it.content is TdApi.MessageText && now - it.date <= REASON_SECONDS }
            ?.let { (it.content as TdApi.MessageText).text.text.take(200) }.orEmpty()
        return CallInfo(u.isContact, risk, secret, reason)
    }

    private const val NUDGE = -1L

    /** "I promised": a line among the things of this person, and a reminder tomorrow. */
    fun promise(context: Context, s: TgSession, userId: Long, text: String) {
        val line = context.getString(R.string.tg_call_promised, text.trim())
        s.store.local.addTodo(userId, line)
        // Each promise has a place of its own, or it would take the one of the last.
        schedule(context, s, userId, -System.currentTimeMillis(), 86_400, line)
    }

    /** The reminder that there has been no call with [userId] for a while: set again at every talk. */
    fun nudge(context: Context, s: TgSession, userId: Long, name: String) {
        val days = s.store.local.data.value.calls[userId]?.nudgeDays ?: 0
        if (days > 0) schedule(context, s, userId, NUDGE, days * 86_400L, context.getString(R.string.tg_call_nudge_title, name))
    }

    private fun schedule(context: Context, s: TgSession, userId: Long, place: Long, seconds: Long, title: String) {
        TgReminders.schedule(context, s.store.local.readLater(userId, place, System.currentTimeMillis() / 1000 + seconds, title))
    }

    fun emergency(userId: Long) = Calls.session?.store?.local?.data?.value?.calls?.get(userId)?.emergency == true

    /** True when this call must not ring: the hours of focus or a busy calendar, unless the person is a VIP. */
    fun quiet(context: Context, s: TgSession?, userId: Long): Boolean {
        if (s == null || !CallPrefs.load(context).quietCalls || emergency(userId)) return false
        val calm = CalmPrefs.load(context)
        val busy = calm.calendar && CalendarBusy.busy(context, System.currentTimeMillis())
        return CalmRules.hush(calm, userId in s.store.local.data.value.vips, LocalDateTime.now(), busy)
    }

    /** Sends [text] to the person as an ordinary message: only ever what the person of this phone asked to send. */
    suspend fun message(s: TgSession, userId: Long, text: String) = send(s, userId, TdApi.InputMessageText(TdApi.FormattedText(text, emptyArray()), null, false))

    suspend fun send(s: TgSession, userId: Long, content: TdApi.InputMessageContent) {
        val chat = s.store.callTd(TdApi.CreatePrivateChat(userId, false)) as? TdApi.Chat ?: return
        s.store.callTd(TdApi.SendMessage(chat.id, null, null, null, null, content))
    }

    /** A note to send to the person as a message once the call is over. */
    @Volatile var after: Pair<Long, String>? = null

    fun sendAfter() {
        val (userId, text) = after ?: return
        after = null
        val s = Calls.session ?: return
        s.store.scope.launch { message(s, userId, text) }
    }

    /** Adds a line to the private note of the person, which stays on this phone. */
    fun note(s: TgSession, userId: Long, line: String) {
        val before = s.store.local.note(userId)
        s.store.local.setNote(userId, if (before.isEmpty()) line else "$before\n$line")
    }

    /** A reminder to call [userId] back: the "read later" reminder of their chat. */
    fun remind(context: Context, s: TgSession, userId: Long, name: String, seconds: Long) {
        val entry = s.store.local.readLater(userId, 0, System.currentTimeMillis() / 1000 + seconds, context.getString(R.string.tg_call_back_title, name))
        TgReminders.schedule(context, entry)
    }

    fun missed(context: Context, userId: Long, name: String, video: Boolean) = notice(context, R.string.tg_call_missed_title, userId, name, video)

    fun online(context: Context, userId: Long, name: String) = notice(context, R.string.tg_call_online_title, userId, name, false)

    /** A notification about one person with the button to call them. */
    @SuppressLint("MissingPermission")
    private fun notice(context: Context, title: Int, userId: Long, name: String, video: Boolean) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(MISSED) == null) nm.createNotificationChannel(NotificationChannel(MISSED, context.getString(R.string.tg_call_channel_missed), NotificationManager.IMPORTANCE_DEFAULT))
        val who = if (AppLock.namesHidden(context)) context.getString(R.string.tg_call_hidden) else name
        val back = PendingIntent.getActivity(
            context, userId.hashCode(), CallActivity.intent(context).putExtra(CallActivity.USER, userId).putExtra(CallActivity.VIDEO, video),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(context, MISSED).setSmallIcon(R.drawable.ic_notify).setCategory(Notification.CATEGORY_MISSED_CALL)
            .setContentTitle(context.getString(title)).setContentText(who).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null, context.getString(R.string.tg_call_back), back).build()).setContentIntent(back).build()
        runCatching { nm.notify(MISSED_TAG, userId.hashCode(), n) }
    }
}
