package com.metrowin.metrogram.notify

import androidx.core.net.toUri
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.lock.SecurityPrefs
import com.metrowin.metrogram.telegram.groupNotifies
import com.metrowin.metrogram.telegram.saysOne
import com.metrowin.metrogram.telegram.TelegramActivity
import com.metrowin.metrogram.telegram.TgPersonal
import com.metrowin.metrogram.telegram.TgSession
import com.metrowin.metrogram.telegram.inTopic
import com.metrowin.metrogram.telegram.TgTopicPref
import com.metrowin.metrogram.telegram.TgChatPlus
import com.metrowin.metrogram.telegram.ANSWER_PLACE
import com.metrowin.metrogram.telegram.KEEP_PLACE
import com.metrowin.metrogram.telegram.awayDue
import com.metrowin.metrogram.telegram.editPlus
import com.metrowin.metrogram.telegram.topicPref
import com.metrowin.metrogram.telegram.kindRes
import com.metrowin.metrogram.telegram.previewOf
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** The channels of Android. Their sound and vibration cannot change once made, so there is one per kind of chat and per choice (sound, vibration); nothing is deleted. */
internal object NotifyChannels {

    fun ensure(context: Context, kind: NKind, sound: Boolean, vibration: Boolean): String {
        val id = "tg_${kind.name.lowercase()}_${if (sound) 1 else 0}${if (vibration) 1 else 0}"
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(id) != null) return id
        val name = context.getString(when (kind) { NKind.Private -> R.string.tg_n_ch_private; NKind.Group -> R.string.tg_n_ch_group; NKind.Channel -> R.string.tg_n_ch_channel; NKind.Other -> R.string.tg_n_ch_other }) +
            " · " + context.getString(if (sound && vibration) R.string.tg_n_v_both else if (sound) R.string.tg_n_v_sound else if (vibration) R.string.tg_n_v_vib else R.string.tg_n_v_none)
        val c = NotificationChannel(id, name, if (sound || vibration) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_LOW)
        c.enableVibration(vibration)
        if (!sound) c.setSound(null, null)
        c.setShowBadge(true)
        c.lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
        nm.createNotificationChannel(c)
        return id
    }

    /** Mentions in groups have a channel of their own: its sound is chosen in the settings of Android; it buzzes twice. */
    fun mentions(context: Context): String {
        val id = "tg_mention"
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(id) != null) return id
        val c = NotificationChannel(id, context.getString(R.string.tg_gk_ch_mention), NotificationManager.IMPORTANCE_HIGH)
        c.enableVibration(true)
        c.vibrationPattern = longArrayOf(0, 120, 100, 120)
        c.setShowBadge(true)
        c.lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
        nm.createNotificationChannel(c)
        return id
    }

    /**
     * The channel of one person (idea 93): their sound and their pattern of vibration. Android fixes both when a channel is made, so each choice has its own id; when the choice changes the channels of
     * that person that are left over are deleted. The name of the channel is the name of the person: it shows in the notification settings of Android, and nowhere else.
     */
    fun person(context: Context, chat: Long, p: TgPersonal): String {
        val id = CalmRules.personalChannel(chat, p.sound, p.vib)
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(id) != null) return id
        nm.notificationChannels.filter { it.id.startsWith(CalmRules.personalPrefix(chat)) }.forEach { nm.deleteNotificationChannel(it.id) }
        val c = NotificationChannel(id, p.name.ifBlank { context.getString(R.string.tg_n_ch_private) }, NotificationManager.IMPORTANCE_HIGH)
        if (p.sound.isNotEmpty()) c.setSound((p.sound).toUri(), android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        val pattern = CalmRules.PATTERNS.getOrNull(p.vib)
        c.enableVibration(true)
        if (pattern != null && pattern.isNotEmpty()) c.vibrationPattern = pattern
        c.setShowBadge(true)
        c.lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
        nm.createNotificationChannel(c)
        return id
    }

    /** Deletes every channel of a person that the choices no longer ask for (a person was taken off, or the data were wiped). */
    fun prune(context: Context, personal: Map<Long, TgPersonal>) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val keep = personal.filterValues { !it.plain }.map { (k, v) -> CalmRules.personalChannel(k, v.sound, v.vib) }.toSet()
        nm.notificationChannels.filter { it.id.startsWith("tg_p_") && it.id !in keep }.forEach { nm.deleteNotificationChannel(it.id) }
    }
}

/**
 * The account a notifier speaks for. The tags come from the [slot], so they stay the same when the open account changes: nothing is shown twice. [name] is said on the notification
 * when there is more than one account (null otherwise). Watched words, reminders and reading aloud are for the [open] one only.
 */
class NotifyAccount(val slot: Int = 0, val open: Boolean = true, val name: () -> String? = { null })

/**
 * Android notifications from what TDLib says ([TdApi.UpdateNotificationGroup], [TdApi.UpdateNotification], [TdApi.UpdateActiveNotifications]), one per chat as a
 * conversation, with a summary. TDLib decides who is notified (mute, previews, sound of chat and of kind of chat); the user's choices of [NotifyOptions] only make it quieter
 * or more private. All the work runs in one queue, in order. The words of messages live in memory only: nothing is written anywhere and nothing is logged.
 */
// The permission POST_NOTIFICATIONS may be taken away at any time: every notify() is inside runCatching, a SecurityException only means no notification.
@SuppressLint("MissingPermission")
class TgNotifier(
    private val context: Context,
    scope: CoroutineScope,
    private val s: TgSession,
    /** The screen is in front: the notifications of the chat it shows are not made. */
    private val foreground: () -> Boolean = { false },
    private val now: () -> Long = System::currentTimeMillis,
    private val account: NotifyAccount = NotifyAccount(),
) {
    /** "tg" and "tg:topic" for the first account; the others have a mark in front, so that two never cancel each other. */
    private val mine = if (account.slot == 0) "" else "acc${account.slot}:"
    /** The date of the newest message each notification was shown with, so that one swiped away is not shown again when the client opens anew (ids of TDLib only, no chat). */
    private val seen = context.getSharedPreferences("notify_seen", Context.MODE_PRIVATE)
    /** The groups that were not shown again. */
    private val gone = HashSet<Int>()
    private fun tag(topic: Long) = mine + NotifyIds.tag(topic)

    private class Item(val id: Int, val date: Int, val silent: Boolean, val message: TdApi.Message?, val preview: Boolean, val secretStart: Boolean)
    private class Group(val id: Int, var type: TdApi.NotificationGroupType?, var chatId: Long, var soundId: Long) { val items = LinkedHashMap<Int, Item>() }

    private val nm = NotificationManagerCompat.from(context)
    private val groups = LinkedHashMap<Int, Group>()
    private val work = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val scopes = MutableStateFlow<Map<NKind, TdApi.ScopeNotificationSettings>>(emptyMap())
    private var burst = CalmRules.burst(CalmOptions())
    private var burstKey = Triple(0, 0, 0)
    private val keywordAt = HashMap<Long, Long>()

    /** What Telegram itself says of each kind of chat (muted, no preview, no sound): shown in the settings, and TDLib already applies it. */
    val telegramSays: StateFlow<Map<NKind, TdApi.ScopeNotificationSettings>> = scopes.asStateFlow()

    init {
        scope.launch { for (job in work) runCatching { job() } }
        s.observe(::onUpdate)
    }

    private fun later(job: suspend () -> Unit) { work.trySend(job) }

    private fun onUpdate(u: TdApi.Object) {
        when (u) {
            is TdApi.UpdateNotificationGroup -> later { change(u) }
            is TdApi.UpdateNotification -> later { replace(u) }
            is TdApi.UpdateActiveNotifications -> later { restore(u) }
            // Watched words, reminders and the automatic answer are for the open account only.
            is TdApi.UpdateNewMessage -> if (account.open) later { keyword(u.message); chatRules(u.message) }
            is TdApi.UpdateScopeNotificationSettings -> later { scopes.value = scopes.value + (scopeKind(u.scope) to u.notificationSettings) }
            is TdApi.UpdateAuthorizationState -> when (u.authorizationState) {
                is TdApi.AuthorizationStateReady -> later { setup() }
                is TdApi.AuthorizationStateLoggingOut -> later { wipe() }
                else -> {}
            }
        }
    }

    /** The reminders and the automatic answer a chat asked for, at each message of it. */
    private suspend fun chatRules(m: TdApi.Message) {
        val p = s.store.local.data.value.plus[m.chatId] ?: return
        val t = now()
        // History that comes in late asks for nothing.
        if (t / 1000 - m.date > 600) return
        fun remind(place: Long, at: Long) = TgReminders.schedule(context, s.store.local.readLater(m.chatId, place, at, s.store.chatOf(m.chatId)?.title.orEmpty()))
        fun forget(place: Long) = s.store.local.data.value.later.filter { it.chatId == m.chatId && it.messageId == place }.forEach { TgReminders.cancel(context, it.id); s.store.local.doneLater(it.id) }
        if (p.everyDays > 0) remind(KEEP_PLACE, t / 1000 + p.everyDays * 86_400L)
        if (m.isOutgoing) { forget(ANSWER_PLACE); return }
        if (p.replyHours > 0) remind(ANSWER_PLACE, t / 1000 + p.replyHours * 3600L)
        if (awayDue(p.away, p.awayAt, t) && s.store.chatOf(m.chatId)?.type is TdApi.ChatTypePrivate && m.content !is TdApi.MessageCall) {
            // Noted before it goes, so that two messages in a row are answered once.
            s.store.local.editPlus(m.chatId) { it.copy(awayAt = t) }
            s.store.callTd(TdApi.SendMessage(m.chatId, null, null, null, null, TdApi.InputMessageText(TdApi.FormattedText(p.away, emptyArray()), null, false)))
        }
    }

    private fun scopeKind(s: TdApi.NotificationSettingsScope) = when (s) {
        is TdApi.NotificationSettingsScopePrivateChats -> NKind.Private
        is TdApi.NotificationSettingsScopeGroupChats -> NKind.Group
        else -> NKind.Channel
    }

    private suspend fun setup() {
        // Without these two numbers TDLib sends no notification at all.
        s.store.callTd(TdApi.SetOption("notification_group_count_max", TdApi.OptionValueInteger(NotifyIds.GROUPS_MAX)))
        s.store.callTd(TdApi.SetOption("notification_group_size_max", TdApi.OptionValueInteger(NotifyIds.GROUP_SIZE_MAX)))
        if (account.open) NotifyChannels.prune(context, s.store.local.data.value.personal)
        listOf(TdApi.NotificationSettingsScopePrivateChats(), TdApi.NotificationSettingsScopeGroupChats(), TdApi.NotificationSettingsScopeChannelChats()).forEach { sc ->
            (s.store.callTd(TdApi.GetScopeNotificationSettings(sc)) as? TdApi.ScopeNotificationSettings)?.let { scopes.value = scopes.value + (scopeKind(sc) to it) }
        }
    }

    private fun item(n: TdApi.Notification): Item? = when (val t = n.type) {
        is TdApi.NotificationTypeNewMessage -> Item(n.id, n.date, n.isSilent, t.message, t.showPreview, false)
        is TdApi.NotificationTypeNewSecretChat -> Item(n.id, n.date, n.isSilent, null, false, true)
        is TdApi.NotificationTypeNewCall -> Item(n.id, n.date, n.isSilent, null, false, false)
        else -> null
    }

    private suspend fun change(u: TdApi.UpdateNotificationGroup) {
        val g = groups.getOrPut(u.notificationGroupId) { Group(u.notificationGroupId, u.type, u.chatId, u.notificationSoundId) }
        g.type = u.type; g.chatId = u.chatId; g.soundId = u.notificationSoundId
        u.removedNotificationIds?.forEach { g.items.remove(it) }
        var loud = false
        val calm = CalmPrefs.load(context)
        u.addedNotifications?.forEach { n ->
            item(n)?.let { g.items[n.id] = it; if (!n.isSilent) loud = true }
            if (calm.smart && n.type is TdApi.NotificationTypeNewMessage) burstFor(calm).add(u.chatId, now())
        }
        show(g.id, loud)
    }

    private suspend fun replace(u: TdApi.UpdateNotification) {
        val g = groups[u.notificationGroupId] ?: return
        item(u.notification)?.let { g.items[u.notification.id] = it }
        show(g.id, false)
    }

    private suspend fun restore(u: TdApi.UpdateActiveNotifications) {
        val keep = u.groups.map { it.id }.toSet()
        (groups.keys - keep).forEach { groups.remove(it); cancelAll(it) }
        // Left from a client before this one and read meanwhile.
        nm.activeNotifications.filter { it.notification.group == NotifyIds.BUNDLE + mine && it.tag != mine + NotifyIds.TAG_SUMMARY && it.id !in keep }.forEach { nm.cancel(it.tag, it.id) }
        u.groups.forEach { ng ->
            val g = Group(ng.id, ng.type, ng.chatId, 1).also { groups[ng.id] = it }
            ng.notifications.forEach { n -> item(n)?.let { g.items[n.id] = it } }
        }
        keep.forEach { show(it, false) }
    }

    /** Everything is shown again with the choices of now (the user changed one): quietly. */
    fun refresh() = later { groups.keys.toList().forEach { show(it, false) } }

    /** The account was left: no notification, no word of a chat remains. */
    private fun wipe() {
        groups.clear()
        gone.clear()
        burst.clear()
        if (account.open) CarVoice.stop()
        nm.activeNotifications.filter { it.tag?.startsWith(mine + NotifyIds.TAG) == true || (account.open && it.tag == KeywordAlert.TAG) }.forEach { nm.cancel(it.tag, it.id) }
    }

    private fun burstFor(c: CalmOptions): CalmRules.Burst {
        val key = Triple(c.smartCount, c.smartWindow, c.smartQuiet)
        if (key != burstKey) { burst = CalmRules.burst(c); burstKey = key }
        return burst
    }

    private fun quietNow(calm: CalmOptions, chat: Long, vip: Boolean, t: Long): Boolean {
        if (vip) return false
        val busy = calm.calendar && CalendarBusy.busy(context, t)
        val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(t), ZoneId.systemDefault())
        return CalmRules.hush(calm, false, at, busy) || (calm.smart && burstFor(calm).hushed(chat, t))
    }

    /** A message in a chat that is muted: when it holds a word the person watches, a local alert says so (never the message). TDLib makes no notification for a muted chat, so this is the only one. */
    private suspend fun keyword(m: TdApi.Message) {
        val topic = (m.topicId as? TdApi.MessageTopicForum)?.forumTopicId?.toLong() ?: 0L
        val words = s.store.local.data.value.keywords + if (topic == 0L) emptyList() else s.store.local.topicPref(m.chatId, topic).keywords
        if (words.isEmpty() || m.isOutgoing) return
        val chat = s.store.chatOf(m.chatId) ?: return
        if (chat.type is TdApi.ChatTypeSecret) return
        val n = chat.notificationSettings
        val scope = scopes.value[NotifyRules.kindOf(chat.type, null)]?.muteFor ?: 0
        if (n == null || !CalmRules.mutedChat(n.useDefaultMuteFor, n.muteFor, scope)) return
        if (foreground() && m.chatId == s.store.openChatId()) return
        if (!CalmRules.mentions(previewOf(m.content).text, words)) return
        val t = now()
        // One alert in half a minute for one chat: a muted chat that is busy does not fill the screen.
        if (t - (keywordAt[m.chatId] ?: 0) < 30_000) return
        keywordAt[m.chatId] = t
        val o = NotifyPrefs.load(context)
        val hides = AppLock.enabled(context) && !SecurityPrefs.notifyContent(context)
        val quiet = quietNow(CalmPrefs.load(context), m.chatId, m.chatId in s.store.local.data.value.vips, t)
        KeywordAlert.post(context, m.chatId, chat.title.takeIf { TgReminders.showsTitle(o, hides) }, quiet || NotifyRules.muted(o, t))
    }

    private suspend fun show(id: Int, alert: Boolean) {
        val g = groups[id]
        if (g == null || g.items.isEmpty()) {
            groups.remove(id); cancelAll(id); summary(); return
        }
        if (foreground() && g.chatId == s.store.openChatId() && g.items.values.all { it.message?.let(s.store::inTopic) != false }) {
            // Read on the screen: nothing to tell, and Telegram is told so that the other devices do not either.
            groups.remove(id); cancelAll(id)
            s.store.callTd(TdApi.RemoveNotificationGroup(id, g.items.keys.max()))
            summary(); return
        }
        // The choices of this phone for a group may keep some of the messages, or all, away.
        val items0 = allowed(g)
        if (items0.isEmpty()) { cancelAll(id); summary(); return }
        // A forum: each topic has its notification, with its name, and a tap opens it.
        val topics = items0.entries.groupBy { (it.value.message?.topicId as? TdApi.MessageTopicForum)?.forumTopicId?.toLong() ?: 0L }
        (posted[id].orEmpty() - topics.keys).forEach { nm.cancel(tag(it), id) }
        posted[id] = topics.keys.toSet()
        topics.forEach { (topic, items) ->
            val part = Group(g.id, g.type, g.chatId, g.soundId).also { p -> items.forEach { p.items[it.key] = it.value } }
            val key = "${account.slot}:$id:$topic"
            val date = part.items.values.maxOf { it.date }
            val old = seen.getInt(key, 0)
            val up = nm.activeNotifications.any { it.id == id && it.tag == tag(topic) }
            if (!up && (date < old || (date == old && !alert))) { gone.add(id); return@forEach }
            gone.remove(id)
            seen.edit().putInt(key, date).apply()
            post(part, alert && date >= old && (topics.size == 1 || part.items.keys.max() == items0.keys.max()), topic)
        }
        summary()
    }

    private val admins = HashMap<Long, Set<Long>>()

    private suspend fun allowed(g: Group): Map<Int, Item> {
        // A channel with words: a post that says a hidden one, or none of the wanted ones, is not told.
        val words = s.store.local.data.value.channel.prefs[g.chatId]
        val kept = if (words == null || (words.hide.isEmpty() && words.only.isEmpty())) g.items else g.items.filterValues { item ->
            val text = item.message?.let { previewOf(it.content).text } ?: return@filterValues true
            !saysOne(text, words.hide) && (words.only.isEmpty() || saysOne(text, words.only))
        }
        val p = s.store.local.data.value.groups[g.chatId] ?: return kept
        val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(now()), ZoneId.systemDefault())
        val boss = if (!p.adminMentionsOnly) emptySet() else admins.getOrPut(g.chatId) {
            (s.store.callTd(TdApi.GetChatAdministrators(g.chatId)) as? TdApi.ChatAdministrators)?.administrators?.map { it.userId }?.toSet().orEmpty()
        }
        val unread = s.store.chatOf(g.chatId)?.unreadCount ?: g.items.size
        return kept.filterValues { item ->
            val m = item.message ?: return@filterValues true
            val from = (m.senderId as? TdApi.MessageSenderUser)?.userId ?: 0L
            val joinOrPoll = m.content is TdApi.MessagePoll || m.content is TdApi.MessageChatAddMembers || m.content is TdApi.MessageChatJoinByLink || m.content is TdApi.MessageChatJoinByRequest || m.content is TdApi.MessageChatDeleteMember
            groupNotifies(p, at.hour * 60 + at.minute, unread, m.containsUnreadMention, from in boss, from in p.mutedIds, joinOrPoll)
        }
    }

    private val posted = HashMap<Int, Set<Long>>()
    private val topicNames = HashMap<String, String>()

    private fun cancelAll(id: Int) {
        nm.cancel(tag(0), id)
        posted.remove(id)?.forEach { nm.cancel(tag(it), id) }
    }

    private suspend fun topicName(chatId: Long, topic: Long): String? = topicNames["$chatId:$topic"]
        ?: (s.store.callTd(TdApi.GetForumTopic(chatId, topic.toInt())) as? TdApi.ForumTopic)?.info?.name?.also { topicNames["$chatId:$topic"] = it }

    private suspend fun userName(id: Long): String {
        s.store.nameOf(id).takeIf { it.isNotBlank() }?.let { return it }
        (s.store.callTd(TdApi.GetUser(id)) as? TdApi.User)?.let { s.store.knowUser(it) }
        return s.store.nameOf(id)
    }

    private suspend fun post(g: Group, alert: Boolean, topic: Long = 0) {
        val o = NotifyPrefs.load(context)
        val t = now()
        val chat = s.store.chatOf(g.chatId) ?: (s.store.callTd(TdApi.GetChat(g.chatId)) as? TdApi.Chat)?.also { s.store.knowChat(it) }
        val secret = chat?.type is TdApi.ChatTypeSecret || g.type is TdApi.NotificationGroupTypeSecretChat
        val kind = NotifyRules.kindOf(chat?.type, g.type)
        val named0 = if (topic == 0L) null else topicName(g.chatId, topic)
        val own1 = s.store.local.data.value.plus[g.chatId] ?: TgChatPlus()
        // A locked or hidden chat says no words; another name may stand for the real one.
        val secretive = own1.locked || own1.hidden
        val title = if (own1.alias.isNotEmpty()) own1.alias else if (own1.hidden) "" else chat?.title.orEmpty() + if (named0 == null) "" else " › $named0"
        val app = context.getString(R.string.app_name)
        // With an app lock set the words stay hidden unless the person allowed them, and the answer from the notification is offered only if allowed.
        val lockOn = AppLock.enabled(context)
        val lockHides = lockOn && !SecurityPrefs.notifyContent(context)
        // The exceptions the person made for this chat (sound, words, vibration), kept on the phone.
        val pref = s.store.local.pref(g.chatId)
        val details = g.items.values.map { if (secretive) Detail.Hidden else NotifyRules.detail(o, secret, it.preview || it.message == null, lockHides, pref.preview) }
        val overall = when { details.any { it == Detail.Hidden } -> Detail.Hidden; details.any { it == Detail.Private } -> Detail.Private; else -> Detail.Full }
        val named = NotifyRules.showName(o, overall)
        val shown = if (named && title.isNotBlank()) title else app
        val hiddenText = context.getString(R.string.tg_n_new)

        val me = Person.Builder().setName(context.getString(R.string.tg_n_you)).build()
        val style = NotificationCompat.MessagingStyle(me)
        if (kind == NKind.Group || kind == NKind.Channel) { style.conversationTitle = shown; style.isGroupConversation = kind == NKind.Group }
        var last = hiddenText
        g.items.values.forEachIndexed { i, it ->
            val m = it.message
            val text = when {
                m == null -> context.getString(if (it.secretStart) R.string.tg_n_secret_new else R.string.tg_k_call)
                details[i] == Detail.Hidden -> hiddenText
                else -> previewOf(m.content).let { p -> NotifyRules.line(p.kind, p.text, context.getString(kindRes(p.kind))) }
            }
            val who = if (details[i] == Detail.Hidden || m == null || kind != NKind.Group) shown else (m.senderId as? TdApi.MessageSenderUser)?.let { s -> userName(s.userId) }?.takeIf { n -> n.isNotBlank() } ?: shown
            style.addMessage(NotificationCompat.MessagingStyle.Message(text, it.date * 1000L, Person.Builder().setName(who).build()))
            last = text
        }

        // Focus, calendar and the chat that writes too much make the notification quiet (it still comes); a VIP chat passes all of them.
        val calm = CalmPrefs.load(context)
        val data = s.store.local.data.value
        val own0 = if (topic == 0L) TgTopicPref() else s.store.local.topicPref(g.chatId, topic)
        val quiet = quietNow(calm, g.chatId, g.chatId in data.vips || own0.vip, t)
        val snd = !quiet && NotifyRules.exception(own0.sound.takeIf { it != 0 } ?: pref.sound, NotifyRules.sound(o, kind, g.soundId, silent = false, t), o, t)
        val vib = !quiet && NotifyRules.exception(own0.vibration.takeIf { it != 0 } ?: pref.vibration, NotifyRules.vibration(o, kind, silent = false, t), o, t)
        // A channel of a person is named after the chat alone, so two accounts would delete each other's.
        val own = if (account.open) data.personal[g.chatId] else null
        val channel = if (own != null && !own.plain && !quiet && pref.sound != 2 && !NotifyRules.muted(o, t)) NotifyChannels.person(context, g.chatId, own) else if (kind == NKind.Group && snd && g.items.values.any { it.message?.containsUnreadMention == true }) NotifyChannels.mentions(context) else NotifyChannels.ensure(context, kind, snd, vib)
        val maxId = g.items.keys.max()
        val ids = g.items.values.mapNotNull { it.message?.id }.toLongArray()
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, TelegramActivity::class.java).setAction(NotifyIds.ACTION_OPEN).setData("metrogram-open://$mine${g.id}/$topic".toUri()).putExtra(NotifyIds.EXTRA_CHAT, g.chatId).putExtra(NotifyIds.EXTRA_TOPIC, topic).putExtra(NotifyIds.EXTRA_SLOT, account.slot),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun receiver(action: String, mutable: Boolean = false) = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, NotifyReceiver::class.java).setAction(action).setData("metrogram-notify://$action/$mine${g.id}/$topic".toUri())
                .putExtra(NotifyIds.EXTRA_SLOT, account.slot)
                .putExtra(NotifyIds.EXTRA_TOPIC, topic).putExtra(NotifyIds.EXTRA_NOTIFICATIONS, g.items.keys.toIntArray())
                .putExtra(NotifyIds.EXTRA_CHAT, g.chatId).putExtra(NotifyIds.EXTRA_GROUP, g.id).putExtra(NotifyIds.EXTRA_MAX, maxId)
                .putExtra(NotifyIds.EXTRA_MESSAGES, ids).putExtra(NotifyIds.EXTRA_REPLY_TO, if (kind == NKind.Private) 0L else ids.lastOrNull() ?: 0L),
            PendingIntent.FLAG_UPDATE_CURRENT or if (mutable && Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notify).setCategory(NotificationCompat.CATEGORY_MESSAGE).setStyle(style)
            .setContentTitle(shown).setContentText(last)
            .setWhen(g.items.values.last().date * 1000L).setShowWhen(true).setAutoCancel(true)
            // Not mirrored to a watch or another device; no suggested answers made by another service from the words of the message.
            .setLocalOnly(true).setGroup(NotifyIds.BUNDLE + mine).setSubText(account.name()?.takeIf { it.isNotBlank() }).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setSilent(!alert || quiet).setContentIntent(open).setDeleteIntent(receiver(NotifyIds.ACTION_DISMISS))
            .setVisibility(if (overall == Detail.Full) NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
        if (overall != Detail.Full) {
            // On the lock screen: no words, and the name only when the user said so.
            builder.setPublicVersion(
                NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_notify).setContentTitle(if (o.names && title.isNotBlank()) title else app).setContentText(hiddenText).setLocalOnly(true).build(),
            )
        }
        // A large picture in place of the lines, only when the words may be seen.
        if (own1.bigPhoto && overall == Detail.Full) {
            val picture = (g.items.values.last().message?.content as? TdApi.MessagePhoto)?.photo?.sizes?.lastOrNull { it.photo.local.isDownloadingCompleted }?.photo?.local?.path
            picture?.let { runCatching { android.graphics.BitmapFactory.decodeFile(it, android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }) }.getOrNull() }
                ?.let { builder.setStyle(NotificationCompat.BigPictureStyle().bigPicture(it).setSummaryText(last)) }
        }
        if (kind != NKind.Other) {
            // "Tonight" and "in an hour" are reminders, which only the open account keeps.
            val putOff = own1.later && account.open
            if (!secret && (!lockOn || SecurityPrefs.quickReply(context)) && (kind != NKind.Channel || s.store.rightsIn(g.chatId).canWrite)) {
                val label = context.getString(R.string.tg_n_reply)
                builder.addAction(
                    NotificationCompat.Action.Builder(0, label, receiver(NotifyIds.ACTION_REPLY, mutable = true))
                        .addRemoteInput(RemoteInput.Builder(NotifyIds.KEY_REPLY).setLabel(label).setChoices(replies(lockOn)).build())
                        .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).setShowsUserInterface(false).setAllowGeneratedReplies(false).setAuthenticationRequired(true).build(),
                )
            }
            if (putOff) listOf(NotifyIds.ACTION_TONIGHT to R.string.tg_cp_tonight, NotifyIds.ACTION_SNOOZE to R.string.tg_cp_snooze).forEach { (action, label) ->
                builder.addAction(NotificationCompat.Action.Builder(0, context.getString(label), receiver(action)).setShowsUserInterface(false).setAuthenticationRequired(true).build())
            }
            if (!putOff) builder.addAction(
                NotificationCompat.Action.Builder(0, context.getString(R.string.tg_n_read), receiver(NotifyIds.ACTION_READ))
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ).setShowsUserInterface(false).setAuthenticationRequired(true).build(),
            )
            if (!putOff) builder.addAction(
                NotificationCompat.Action.Builder(0, context.getString(R.string.tg_g_silence), receiver(NotifyIds.ACTION_MUTE))
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MUTE).setShowsUserInterface(false).setAuthenticationRequired(true).build(),
            )
        }
        // Reading aloud (idea 89): only offered, and only when the person turned it on; the words are spoken after a yes from the headset or from the button.
        if (account.open && calm.voice && alert && !foreground() && CalmRules.voiceAllowed(calm, secret, overall, kind, quiet || NotifyRules.muted(o, t), CarVoice.route(context))) {
            builder.addAction(NotificationCompat.Action.Builder(0, context.getString(R.string.tg_l9_voice_btn), receiver(NotifyIds.ACTION_SPEAK)).setShowsUserInterface(false).setAuthenticationRequired(true).build())
            val who = shown.takeIf { named && title.isNotBlank() }
            CarVoice.offer(context, if (who != null && kind == NKind.Group) "$who: $last" else last, if (who != null) context.getString(R.string.tg_l9_voice_from, who) else context.getString(R.string.tg_l9_voice_plain))
        }
        runCatching { nm.notify(tag(topic), g.id, builder.build()) }
    }

    /** The first quick answers of the person, offered under the field of the reply; none with a lock on the app (they are the person's words). */
    private fun replies(lockOn: Boolean): Array<CharSequence> =
        if (lockOn) emptyArray() else runCatching { com.metrowin.metrogram.telegram.TgBook.of(context).all().take(3).map { it.text as CharSequence }.toTypedArray() }.getOrDefault(emptyArray())

    private fun summary() {
        val count = groups.keys.count { it !in gone }
        if (count == 0) { nm.cancel(mine + NotifyIds.TAG_SUMMARY, 0); return }
        val channel = NotifyChannels.ensure(context, NKind.Other, sound = false, vibration = false)
        val text = if (count == 1) context.getString(R.string.tg_n_new) else context.getString(R.string.tg_n_summary, count)
        runCatching {
            nm.notify(
                mine + NotifyIds.TAG_SUMMARY, 0,
                NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_notify).setContentTitle(context.getString(R.string.app_name)).setContentText(text).setSubText(account.name()?.takeIf { it.isNotBlank() })
                    .setGroup(NotifyIds.BUNDLE + mine).setGroupSummary(true).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN).setLocalOnly(true).setSilent(true)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true).build(),
            )
        }
    }
}
