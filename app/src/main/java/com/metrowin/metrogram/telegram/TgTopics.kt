package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi
import org.json.JSONArray
import org.json.JSONObject

/** What the person keeps on this phone about one topic of a forum (sealed with the rest of the local data, never sent). */
data class TgTopicPref(
    val name: String = "", val forum: String = "", val color: Int = 0,
    val note: String = "", val labels: List<String> = emptyList(), val favorite: Boolean = false, val hidden: Boolean = false,
    val vip: Boolean = false, val keywords: List<String> = emptyList(),
    /** 0 as the group, 1 on, 2 off. */
    val sound: Int = 0, val vibration: Int = 0,
    val bg: String = "", val accent: Int = 0, val silent: Boolean = false,
    val lastVisit: Long = 0,
    /** The message at the bottom edge when the topic was left (0: the last one). */
    val at: Long = 0,
) {
    /** Nothing chosen: the entry can go (name, forum and colour are only copies). */
    val plain get() = copy(name = "", forum = "", color = 0) == TgTopicPref()

    fun toJson(): JSONObject = JSONObject().put("n", name).put("f", forum).put("c", color).put("t", note).put("l", JSONArray(labels)).put("fav", favorite).put("h", hidden)
        .put("vip", vip).put("k", JSONArray(keywords)).put("s", sound).put("v", vibration).put("bg", bg).put("a", accent).put("q", silent).put("lv", lastVisit).put("at", at)

    companion object {
        private fun JSONArray?.words() = this?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        fun fromJson(j: JSONObject) = TgTopicPref(
            j.optString("n"), j.optString("f"), j.optInt("c"), j.optString("t"), j.optJSONArray("l").words(), j.optBoolean("fav"), j.optBoolean("h"),
            j.optBoolean("vip"), j.optJSONArray("k").words(), j.optInt("s"), j.optInt("v"), j.optString("bg"), j.optInt("a"), j.optBoolean("q"), j.optLong("lv"), j.optLong("at"),
        )
    }
}

/** How the lists of topics look, for all forums. */
data class TgTopicView(val sort: Int = 0, val tiles: Boolean = false, val badgeByTopics: Boolean = false, val lastUsed: Map<Long, Long> = emptyMap(), val closedFolded: Boolean = true) {
    fun toJson(): JSONObject = JSONObject().put("s", sort).put("t", tiles).put("b", badgeByTopics).put("c", closedFolded)
        .put("u", JSONObject().also { o -> lastUsed.forEach { (k, v) -> o.put(k.toString(), v) } })

    companion object {
        fun fromJson(j: JSONObject?) = if (j == null) TgTopicView() else TgTopicView(
            j.optInt("s"), j.optBoolean("t"), j.optBoolean("b"),
            j.optJSONObject("u")?.let { o -> o.keys().asSequence().associate { it.toLong() to o.getLong(it) } }.orEmpty(), j.optBoolean("c", true),
        )
    }
}

fun topicKey(chatId: Long, topic: Long) = "$chatId:$topic"

/** The chat and the topic of [key], or null for a key that is not one. */
fun topicOfKey(key: String): Pair<Long, Long>? = key.split(':').takeIf { it.size == 2 }?.let { (c, t) -> c.toLongOrNull()?.let { chat -> t.toLongOrNull()?.let { chat to it } } }

fun TgLocal.topicPref(chatId: Long, topic: Long): TgTopicPref = data.value.topics[topicKey(chatId, topic)] ?: TgTopicPref()

fun TgLocal.editTopic(chatId: Long, topic: Long, f: (TgTopicPref) -> TgTopicPref) = update { d ->
    val key = topicKey(chatId, topic)
    val next = f(d.topics[key] ?: TgTopicPref())
    d.copy(topics = if (next.plain) d.topics - key else d.topics + (key to next))
}

fun TgLocal.topicView(f: (TgTopicView) -> TgTopicView) = update { it.copy(topicView = f(it.topicView)) }

/** 0 by activity, 1 by name, 2 most unread first; the pinned ones stay on top in their own order. */
fun sortedTopics(rows: List<TgTopicRow>, sort: Int): List<TgTopicRow> {
    val (pinned, rest) = rows.partition { it.pinned }
    return pinned + when (sort) {
        1 -> rest.sortedBy { it.name.lowercase() }
        2 -> rest.sortedWith(compareByDescending<TgTopicRow> { it.unread }.thenByDescending { it.date })
        else -> rest.sortedByDescending { it.date }
    }
}

internal fun TgStore.topicRow(t: TdApi.ForumTopic): TgTopicRow {
    val m = t.lastMessage
    val n = t.notificationSettings
    val muted = n != null && !n.useDefaultMuteFor && n.muteFor > 0
    return TgTopicRow(
        // The count can come late: a message of another after the last one read is unread all the same.
        t.info.forumTopicId, t.info.name.orEmpty(), if (t.unreadCount == 0 && m != null && !m.isOutgoing && t.lastReadInboxMessageId > 0 && m.id > t.lastReadInboxMessageId) 1 else t.unreadCount, t.info.isClosed, t.isPinned, m?.let { previewOf(it.content) }, m?.date ?: 0, muted, t.info.isGeneral, t.info.isHidden,
        color = t.info.icon?.color ?: 0, iconId = t.info.icon?.customEmojiId ?: 0,
        mentions = t.unreadMentionCount, reactions = t.unreadReactionCount,
        sender = m?.let { if (it.isOutgoing) null else senderName(it.senderId) },
        mini = m?.let { miniOf(it.content) },
        draft = (t.draftMessage?.content as? TdApi.DraftMessageContentText)?.text?.text.orEmpty(),
        outgoing = m?.isOutgoing == true, read = m != null && m.id <= t.lastReadOutboxMessageId,
        lastId = m?.id ?: 0, mutedFor = if (muted) n!!.muteFor else 0,
        custom = n != null && !(n.useDefaultMuteFor && n.useDefaultSound && n.useDefaultShowPreview && n.useDefaultDisableMentionNotifications),
        mentionsOnly = muted && !n!!.useDefaultDisableMentionNotifications && !n.disableMentionNotifications,
    )
}

private fun miniOf(c: TdApi.MessageContent?): ByteArray? = when (c) {
    is TdApi.MessagePhoto -> c.photo?.minithumbnail?.data
    is TdApi.MessageVideo -> c.video?.minithumbnail?.data
    is TdApi.MessageAnimation -> c.animation?.minithumbnail?.data
    else -> null
}

/** A page of the topics of [chatId] after [after] (null: the first one). */
internal suspend fun TgStore.topicsPage(chatId: Long, query: String, after: TdApi.ForumTopics?): Pair<List<TgTopicRow>, TdApi.ForumTopics?> {
    val r = callTd(TdApi.GetForumTopics(chatId, query, 0, false, false, after?.nextOffsetDate ?: 0, after?.nextOffsetMessageId ?: 0, after?.nextOffsetForumTopicId ?: 0, 100)).also { failed(it) } as? TdApi.ForumTopics
        ?: return emptyList<TgTopicRow>() to null
    val rows = r.topics.orEmpty().filterNotNull().map { topicRow(it) }
    return rows to r.takeIf { rows.size >= 100 && (it.nextOffsetForumTopicId != 0 || it.nextOffsetMessageId != 0L) }
}

/** Marks everything of [rows] as read, one topic at a time. */
internal suspend fun TgStore.readTopics(chatId: Long, rows: List<TgTopicRow>) {
    rows.forEach { t ->
        if (t.unread > 0 && t.lastId != 0L) callTd(TdApi.ViewMessages(chatId, longArrayOf(t.lastId), TdApi.MessageSourceForumTopicHistory(), true))
        if (t.mentions > 0) callTd(TdApi.ReadAllForumTopicMentions(chatId, t.id))
        if (t.reactions > 0) callTd(TdApi.ReadAllForumTopicReactions(chatId, t.id))
    }
}

/** Silences a topic for [seconds] (0: it sounds again); [mentionsOnly] keeps the mentions coming. Null [seconds] gives it back to the choice of the group. */
internal suspend fun TgStore.topicNotify(chatId: Long, topic: Int, seconds: Int?, mentionsOnly: Boolean = false): Boolean {
    val n = TdApi.ChatNotificationSettings(true, 0, true, 0, true, false, true, false, true, 0, true, false, true, false, true, false)
    if (seconds != null) { n.useDefaultMuteFor = false; n.muteFor = seconds }
    if (mentionsOnly) { n.useDefaultDisableMentionNotifications = false; n.disableMentionNotifications = false }
    return !failed(callTd(TdApi.SetForumTopicNotificationSettings(chatId, topic, n)))
}

/** The unread of the row of a forum: the messages, or how many topics hold some. */
internal fun TgStore.countTopics(chatId: Long, rows: List<TgTopicRow>) =
    countForum(chatId, if (local.data.value.topicView.badgeByTopics) rows.count { it.unread > 0 } else rows.sumOf { it.unread })

/** The plain emoji of the icons of topics. */
internal suspend fun TgStore.topicEmojis(ids: List<Long>): Map<Long, String> =
    (callTd(TdApi.GetCustomEmojiStickers(ids.take(200).toLongArray())) as? TdApi.Stickers)?.stickers.orEmpty()
        .mapNotNull { s -> (s.fullType as? TdApi.StickerFullTypeCustomEmoji)?.let { it.customEmojiId to s.emoji.orEmpty() } }.toMap()

/** The icons any account may put on a topic, with their plain emoji. */
internal suspend fun TgStore.defaultTopicIcons(): List<Pair<Long, String>> =
    (callTd(TdApi.GetForumTopicDefaultIcons()) as? TdApi.Stickers)?.stickers.orEmpty()
        .mapNotNull { s -> (s.fullType as? TdApi.StickerFullTypeCustomEmoji)?.let { it.customEmojiId to s.emoji.orEmpty() } }.take(48)

internal suspend fun TgStore.saveTopic(chatId: Long, id: Int, name: String, color: Int, icon: Long?, first: String = ""): Boolean {
    val n = name.trim().take(128)
    if (n.isEmpty()) return false
    val r = if (id == 0) callTd(TdApi.CreateForumTopic(chatId, n, false, TdApi.ForumTopicIcon(color, icon ?: 0))) else callTd(TdApi.EditForumTopic(chatId, id, n, icon != null, icon ?: 0))
    if (failed(r)) return false
    val made = (r as? TdApi.ForumTopicInfo)?.forumTopicId
    if (made != null && first.isNotBlank()) failed(callTd(TdApi.SendMessage(chatId, TdApi.MessageTopicForum(made), null, null, null, TdApi.InputMessageText(TdApi.FormattedText(first.trim(), emptyArray()), null, true))))
    return true
}

/** Whether every member of the group may make topics; the other permissions stay as they are. */
internal suspend fun TgStore.setMembersCreateTopics(chatId: Long, on: Boolean): Boolean {
    val p = chatOf(chatId)?.permissions ?: return false
    val was = p.canCreateTopics
    p.canCreateTopics = on
    val ok = !failed(callTd(TdApi.SetChatPermissions(chatId, p)))
    if (!ok) p.canCreateTopics = was
    return ok
}

internal suspend fun TgStore.topicLink(chatId: Long, topic: Int): String? = (callTd(TdApi.GetForumTopicLink(chatId, topic)).also { failed(it) } as? TdApi.MessageLink)?.link

internal suspend fun TgStore.topicCount(chatId: Long, topic: Int): Int =
    (callTd(TdApi.SearchChatMessages(chatId, TdApi.MessageTopicForum(topic), "", null, 0, 0, 1, TdApi.SearchMessagesFilterEmpty())) as? TdApi.FoundChatMessages)?.totalCount?.coerceAtLeast(0) ?: 0
