package com.metrowin.metrogram.telegram

import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** What the person does to chats and messages (read, mute, pin, archive, delete…): part of [TgStore], in its own file. */

internal fun TgStore.fire(f: TdApi.Function<*>) { if (!waiting()) scope.launch { fail(call(f), f.javaClass.simpleName) } }

/** The words as Telegram takes them: the signs of the box ([TgMarks]) turned into styles. */
internal fun TgStore.body(t: String, link: TdApi.LinkPreviewOptions? = null) = TdApi.InputMessageText(TgMarks.parse(t), link, true)

internal fun TgStore.linkOptions(o: TgLinkOpt): TdApi.LinkPreviewOptions? = when (o) {
    TgLinkOpt.Normal -> null
    TgLinkOpt.Off -> TdApi.LinkPreviewOptions(true, "", false, false, false)
    TgLinkOpt.Above -> TdApi.LinkPreviewOptions(false, "", false, false, true)
    TgLinkOpt.Small -> TdApi.LinkPreviewOptions(false, "", true, false, false)
    TgLinkOpt.Large -> TdApi.LinkPreviewOptions(false, "", false, true, false)
}

internal fun TgStore.inputQuote(q: TgQuote) = TdApi.InputTextQuote(TdApi.FormattedText(q.text, emptyArray()), null, q.position)

internal fun TgStore.replyOf(to: Long, quote: TgQuote?, external: TgExternal?): TdApi.InputMessageReplyTo? = when {
    external != null -> TdApi.InputMessageReplyToExternalMessage(external.chatId, external.messageId, quote?.let(::inputQuote), 0, null)
    to != 0L -> TdApi.InputMessageReplyToMessage(to, quote?.let(::inputQuote), 0, null)
    else -> null
}

/** The options of a send that are not the plain ones (null when none is): no sound for the people who read it, and the time it waits for. */
internal fun TgStore.options(silent: Boolean, scheduling: TdApi.MessageSchedulingState?, effect: Long = 0): TdApi.MessageSendOptions? =
    if (!silent && scheduling == null && effect == 0L) null else TdApi.MessageSendOptions(null, silent, false, false, false, 0, false, scheduling, effect, 0, false)

fun TgStore.edit(messageId: Long, text: String) {
    val t = text.trim()
    val id = synchronized(lock) { openId }
    if (id == 0L) return
    // The words of a picture, video, music or file are its caption (they may be empty: that takes the caption away).
    if (synchronized(lock) { captionable(msgs[messageId]?.content) }) { fire(TdApi.EditMessageCaption(id, captionHolder(messageId), null, caption(t), false)); return }
    val w = t.take(TgStore.MAX_TEXT)
    if (w.isNotEmpty() && TgMarks.parse(w).text.isNotBlank()) fire(TdApi.EditMessageText(id, messageId, null, body(w)))
}

/** An album is one bubble with the id of its last message, but its words may belong to another of them: that one is edited. */
internal fun TgStore.captionHolder(messageId: Long): Long = synchronized(lock) {
    val album = msgs[messageId]?.mediaAlbumId ?: 0L
    if (album == 0L) messageId else msgs.values.firstOrNull { it.mediaAlbumId == album && captionOf(it.content).isNotEmpty() }?.id ?: messageId
}

private fun captionOf(c: TdApi.MessageContent?): String = when (c) {
    is TdApi.MessagePhoto -> c.caption?.text
    is TdApi.MessageVideo -> c.caption?.text
    is TdApi.MessageAnimation -> c.caption?.text
    is TdApi.MessageAudio -> c.caption?.text
    is TdApi.MessageDocument -> c.caption?.text
    else -> null
}.orEmpty()

internal fun TgStore.captionable(c: TdApi.MessageContent?) = c is TdApi.MessagePhoto || c is TdApi.MessageVideo || c is TdApi.MessageAnimation || c is TdApi.MessageAudio || c is TdApi.MessageDocument

/** True when the media of [messageId] can be put in place of another (Telegram allows it for pictures, videos, music and files, in a message of this account). */
fun TgStore.canReplace(messageId: Long): Boolean = synchronized(lock) { msgs[messageId]?.let { it.isOutgoing && captionable(it.content) && !oneViewOf(it.content) } == true }

/** The person looked at a one view picture or video: Telegram starts its self-destruction. */
fun TgStore.openContent(chatId: Long, messageId: Long) { fire(TdApi.OpenMessageContent(chatId, messageId)) }

/** A voice message started to play: the sender sees it as heard, and a mention in it is read. */
fun TgStore.heard(chatId: Long, messageId: Long) { openContent(chatId, messageId) }

/** Removes [ids] of the open chat: for the person only, or for everybody when [forAll] (the screen asks Telegram first whether it may). */
fun TgStore.delete(ids: List<Long>, forAll: Boolean) {
    val id = synchronized(lock) { openId }
    if (id != 0L && ids.isNotEmpty()) {
        synchronized(lock) { ids.forEach { dropTemp(it) } }
        fire(TdApi.DeleteMessages(id, ids.toLongArray(), forAll))
    }
}

/** True when every one of [ids] can be deleted for everybody (Telegram knows the rules and the time limits). */
suspend fun TgStore.canDeleteAll(ids: List<Long>): Boolean = ids.isNotEmpty() && ids.all { properties(it)?.canBeDeletedForAllUsers == true }

/** What the person may do to a message (delete it for everybody, edit it): asked of Telegram, which knows the rules and the time limits. */
suspend fun TgStore.properties(messageId: Long): TdApi.MessageProperties? {
    val id = synchronized(lock) { openId }
    return if (id == 0L) null else call(TdApi.GetMessageProperties(id, messageId)) as? TdApi.MessageProperties
}

fun TgStore.forward(messageId: Long, toChatId: Long) = forward(listOf(messageId), listOf(toChatId), false)

/** The text left in the box of [chatId] is kept by Telegram as its draft (empty: no draft). */
fun TgStore.saveDraft(chatId: Long, text: String, replyTo: Long = 0) {
    val t = text.take(TgStore.MAX_TEXT)
    val draft = if (t.isBlank()) null else TdApi.DraftMessage(
        if (replyTo != 0L) TdApi.InputMessageReplyToMessage(replyTo, null, 0, null) else null, (now() / 1000).toInt(), TdApi.DraftMessageContentText(TdApi.FormattedText(t, emptyArray()), null), 0, null,
    )
    scope.launch { call(TdApi.SetChatDraftMessage(chatId, if (chatId == synchronized(lock) { openId }) topic() else null, draft)) }
}

/** "Is writing" to the other side, as every Telegram app says it: at most once in 5 seconds, while the person types. */
fun TgStore.typing() {
    val id: Long
    synchronized(lock) {
        if (openId == 0L || now() - lastAction < TgStore.ACTION_EVERY_MS) return
        id = openId
        lastAction = now()
    }
    scope.launch { call(TdApi.SendChatAction(id, null, "", TdApi.ChatActionTyping())) }
}

/** A picture of the map around a place, drawn by Telegram (no other service learns the place), or null. */
suspend fun TgStore.mapPicture(lat: Double, lon: Double): String? {
    val f = call(TdApi.GetMapThumbnailFile(TdApi.Location(lat, lon, 0.0), 15, 480, 240, 2, openChatId)) as? TdApi.File ?: return null
    val down = call(TdApi.DownloadFile(f.id, 1, 0, 0, true)) as? TdApi.File ?: return null
    return down.local.path.takeIf { down.local.isDownloadingCompleted }
}
