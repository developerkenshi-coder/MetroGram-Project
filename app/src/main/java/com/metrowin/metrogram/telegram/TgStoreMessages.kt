package com.metrowin.metrogram.telegram

import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** Pinned and scheduled messages, reactions, sponsored posts, topics and saved messages: part of [TgStore], in its own file. */

internal suspend fun TgStore.loadPinned() {
    val id = synchronized(lock) { openId }
    val topic = topicOf(id)
    val m = if (topic == null) call(TdApi.GetChatPinnedMessage(id)) as? TdApi.Message
        else (call(TdApi.SearchChatMessages(id, topic, "", null, 0, 0, 1, TdApi.SearchMessagesFilterPinned())) as? TdApi.FoundChatMessages)?.messages?.firstOrNull()
    synchronized(lock) { if (openId == id) { pinnedMessage = m; publishConv() } }
}

/** The pinned messages of the open chat, newest first. */
suspend fun TgStore.pinnedList(): List<TgBubble> {
    val id = synchronized(lock) { openId }
    if (id == 0L) return emptyList()
    val r = call(TdApi.SearchChatMessages(id, topicOf(id), "", null, 0, 0, 50, TdApi.SearchMessagesFilterPinned())) as? TdApi.FoundChatMessages ?: return emptyList()
    return TgPins.order(bubblesOf(r.messages.orEmpty().filterNotNull(), id), local.data.value.pinOrder[id].orEmpty())
}

/** Puts the pinned message [messageId] one place up or down in the list shown here (Telegram has one order for all; this one is kept on the phone). */
suspend fun TgStore.movePinned(messageId: Long, delta: Int) {
    val id = synchronized(lock) { openId }
    if (id == 0L) return
    val now = pinnedList().map { it.id }
    local.setPinOrder(id, TgPins.move(now, messageId, delta))
}

/** Pins or unpins a message of the open chat; the bar follows the update that Telegram sends. Only when the rights say so (Telegram checks as well). [onlySelf] pins it for this account only (a private chat). */
fun TgStore.pin(messageId: Long, on: Boolean, onlySelf: Boolean = false) {
    val id: Long
    synchronized(lock) { id = openId; if (id == 0L || !rightsIn(id).canPin) return }
    fire(if (on) TdApi.PinChatMessage(id, messageId, false, onlySelf) else TdApi.UnpinChatMessage(id, messageId))
}

/** Takes every pinned message of the open chat away (the person is asked first). */
fun TgStore.unpinAll() {
    val id: Long
    synchronized(lock) { id = openId; if (id == 0L || !rightsIn(id).canPin) return }
    fire(TdApi.UnpinAllChatMessages(id))
    local.setPinOrder(id, emptyList())
}

/** Telegram may send a long rich message in part: the whole is asked for once. */
internal fun TgStore.wantRich(chatId: Long, messageId: Long) {
    if (!richAsked.add(chatId to messageId)) return
    scope.launch {
        val whole = call(TdApi.GetFullRichMessage(chatId, messageId)) as? TdApi.RichMessage ?: return@launch
        synchronized(lock) { msgs[messageId]?.takeIf { it.chatId == chatId }?.content = TdApi.MessageRichMessage(whole); publishConv() }
    }
}

internal fun TgStore.wantCustom(id: Long) {
    if (!customAsked.add(id)) return
    scope.launch {
        val e = (call(TdApi.GetCustomEmojiStickers(longArrayOf(id))) as? TdApi.Stickers)?.stickers?.firstOrNull()?.emoji?.takeIf { it.isNotEmpty() } ?: return@launch
        synchronized(lock) { customEmojis[id] = e; publishConv() }
    }
}

fun TgStore.react(messageId: Long, emoji: String, mine: Boolean, custom: Long = 0) {
    val id = synchronized(lock) { openId }
    if (id == 0L) return
    val type = if (custom != 0L) TdApi.ReactionTypeCustomEmoji(custom) else TdApi.ReactionTypeEmoji(emoji)
    fire(if (mine) TdApi.RemoveMessageReaction(id, messageId, type) else TdApi.AddMessageReaction(id, messageId, type, false, true))
}

internal suspend fun TgStore.loadSponsored() {
    val id: Long
    synchronized(lock) { id = openId; if (id == 0L || chats[id]?.let(::kindOf) != TgChatKind.Channel) return }
    val r = call(TdApi.GetChatSponsoredMessages(id)) as? TdApi.SponsoredMessages ?: return
    synchronized(lock) { if (openId == id) { sponsored = r.messages.orEmpty().filterNotNull().toList(); publishConv() } }
}

/** The whole text of the sponsored message is on the screen: Telegram is told, once for each. */
fun TgStore.sponsoredShown(messageId: Long) {
    val id: Long
    synchronized(lock) { id = openId; if (id == 0L || !sponsoredSeen.add(messageId)) return }
    scope.launch { call(TdApi.ViewMessages(id, longArrayOf(messageId), TdApi.MessageSourceChatHistory(), false)) }
}

/** The person opened the sponsored message (confirmed the link): this, and only this, is a click. */
fun TgStore.sponsoredClicked(messageId: Long) {
    val id = synchronized(lock) { openId }
    if (id != 0L) scope.launch { call(TdApi.ClickChatSponsoredMessage(id, messageId, false, false)) }
}

/** The reasons Telegram offers to report a sponsored message (or what it answers when there are none). Reporting is the person's choice, offered by the API. */
suspend fun TgStore.sponsoredReasons(messageId: Long): TdApi.ReportSponsoredResult? {
    val id = synchronized(lock) { openId }
    return if (id == 0L) null else (call(TdApi.ReportChatSponsoredMessage(id, messageId, ByteArray(0))).also(::fail) as? TdApi.ReportSponsoredResult)
}

suspend fun TgStore.sponsoredReport(messageId: Long, option: ByteArray): TdApi.ReportSponsoredResult? {
    val id = synchronized(lock) { openId }
    val r = if (id == 0L) null else call(TdApi.ReportChatSponsoredMessage(id, messageId, option)).also(::fail) as? TdApi.ReportSponsoredResult
    // A report that Telegram took makes it go: the message is gone from the screen, not by a trick of the app.
    if (r is TdApi.ReportSponsoredResultOk || r is TdApi.ReportSponsoredResultAdsHidden) synchronized(lock) { sponsored = sponsored.filter { it.messageId != messageId }; publishConv() }
    return r
}

/** The thread of the replies of [messageId] in [chatId]: where it is (for a post of a channel, the group of the discussion) and its id; null when there is none. */
suspend fun TgStore.thread(chatId: Long, messageId: Long): Pair<Long, TgTopic.Thread>? {
    val r = call(TdApi.GetMessageThread(chatId, messageId)).also(::fail) as? TdApi.MessageThreadInfo ?: return null
    return r.chatId to TgTopic.Thread(r.messageThreadId)
}

/** The messages of the open chat that mention this account and are not read. */
suspend fun TgStore.unreadMentions(): List<TgBubble> {
    val id = synchronized(lock) { openId }
    if (id == 0L) return emptyList()
    val r = call(TdApi.SearchChatMessages(id, topicOf(id), "", null, 0, 0, 50, TdApi.SearchMessagesFilterUnreadMention())) as? TdApi.FoundChatMessages ?: return emptyList()
    return bubblesOf(r.messages.orEmpty().filterNotNull(), id)
}

internal fun TgStore.captionAboveOf(c: TdApi.MessageContent?): Boolean = (c as? TdApi.MessagePhoto)?.showCaptionAboveMedia == true || (c as? TdApi.MessageVideo)?.showCaptionAboveMedia == true || (c as? TdApi.MessageAnimation)?.showCaptionAboveMedia == true

internal fun TgStore.spoilerOf(c: TdApi.MessageContent?): Boolean = (c as? TdApi.MessagePhoto)?.hasSpoiler == true || (c as? TdApi.MessageVideo)?.hasSpoiler == true

/** The messages of the open chat that wait to be sent, the nearest time first (the ones that wait for the other side to be online last). */
suspend fun TgStore.scheduled(): List<TgBubble> {
    val id = synchronized(lock) { openId }
    if (id == 0L) return emptyList()
    val r = call(TdApi.GetChatScheduledMessages(id)).also(::fail) as? TdApi.Messages ?: return emptyList()
    return bubblesOf(r.messages.orEmpty().filterNotNull().filter(::inTopic), id).sortedBy { if (it.scheduled > 0) it.scheduled else Int.MAX_VALUE }
}

/** A new time for a message that waits (the same limits as for a new one); false when the time is not allowed or Telegram refused. */
suspend fun TgStore.reschedule(messageId: Long, at: Long): Boolean {
    val id = synchronized(lock) { openId }
    if (id == 0L || !TgWhen.valid(at, now() / 1000) || waiting()) return false
    return !fail(call(TdApi.EditMessageSchedulingState(id, messageId, TdApi.MessageSchedulingStateSendAtDate(at.toInt(), 0))))
}

/** A message that waits goes now. */
suspend fun TgStore.sendScheduledNow(messageId: Long): Boolean {
    val id = synchronized(lock) { openId }
    if (id == 0L || waiting()) return false
    return !fail(call(TdApi.EditMessageSchedulingState(id, messageId, null)))
}

/** A message that waits is taken back (it was never sent, so there is nobody to take it away from). */
suspend fun TgStore.cancelScheduled(messageId: Long): Boolean {
    val id = synchronized(lock) { openId }
    return id != 0L && !fail(call(TdApi.DeleteMessages(id, longArrayOf(messageId), false)))
}

/** [ids] of the open chat go to the Saved messages (as forwards, so they say where they come from). A chat that lets nothing out does not. */
suspend fun TgStore.saveToSaved(ids: List<Long>): Boolean {
    val to = saved() ?: return false
    forward(ids, listOf(to), false)
    return true
}
