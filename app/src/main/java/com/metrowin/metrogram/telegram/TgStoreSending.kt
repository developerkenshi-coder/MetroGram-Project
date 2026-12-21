package com.metrowin.metrogram.telegram

import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** Sending messages, albums, forwards, edits and deletes: part of [TgStore], in its own file. */

internal fun TgStore.reply(to: Long) = if (to != 0L) TdApi.InputMessageReplyToMessage(to, null, 0, null) else null

internal fun TgStore.caption(t: String) = TgMarks.parse(t.trim().take(TgStore.MAX_CAPTION))

/** Keeps [v] as the draft of [chatId] (a draft that was there goes); null takes the draft away and deletes its file. */
fun TgStore.setVoiceDraft(chatId: Long, v: TgVoice?) {
    val old = _voiceDrafts.value[chatId]
    if (old != null && old.file != v?.file) TgOut.drop(old.file)
    _voiceDrafts.value = if (v == null) _voiceDrafts.value - chatId else _voiceDrafts.value + (chatId to v)
}

/** Sends the draft of the open chat and forgets it. */
fun TgStore.sendVoiceDraft() {
    val id = synchronized(lock) { openId }
    val v = _voiceDrafts.value[id] ?: return
    _voiceDrafts.value = _voiceDrafts.value - id
    sendVoice(v.file, v.seconds)
}

/** A voice message recorded in the private cache ([seconds] long, OGG with Opus). */
fun TgStore.sendVoice(file: java.io.File, seconds: Int) {
    val id = synchronized(lock) { openId }
    if (id == 0L) { TgOut.drop(file); return }
    scope.launch {
        val r = call(TdApi.SendMessage(id, topic(), null, null, null, TdApi.InputMessageVoiceNote(TdApi.InputVoiceNote(TdApi.InputFileLocal(file.path), seconds, ByteArray(0)), caption(""), null)))
        if (r is TdApi.Message) synchronized(lock) { temps[r.id] = file } else { fail(r); TgOut.drop(file) }
    }
}

/** Sends prepared content (a poll, a sticker, a GIF) to the open chat as a message, as an answer to [replyTo] when it is not 0. */
fun TgStore.sendContent(content: TdApi.InputMessageContent, replyTo: Long = 0, silent: Boolean = false) {
    val id = synchronized(lock) { openId }
    if (id != 0L) fire(TdApi.SendMessage(id, topic(), replyOf(replyTo, null, null), options(silent, null), null, content))
}

/** The same, but waits for the message that Telegram makes of it (still sending, with a temporary number); null when it was refused or the wait is on. */
suspend fun TgStore.sendContentNow(content: TdApi.InputMessageContent): TdApi.Message? {
    val id = synchronized(lock) { openId }
    if (id == 0L || waiting()) return null
    return call(TdApi.SendMessage(id, topic(), null, null, null, content)).also(::fail) as? TdApi.Message
}

/** The result of an inline query of a bot goes to the open chat (the name of the bot is shown with it: [hideViaBot] stays false). */
fun TgStore.sendInline(queryId: Long, resultId: String, replyTo: Long = 0) {
    val id = synchronized(lock) { openId }
    if (id != 0L) fire(TdApi.SendInlineQueryResultMessage(id, topic(), replyOf(replyTo, null, null), null, queryId, resultId, false))
}

/** A live location was sent as [messageId] (a temporary number): when Telegram gives it its own, the share is put on the list with its end ([until], seconds since 1970). */
internal fun TgStore.expectLive(chatId: Long, messageId: Long, until: Long) { synchronized(lock) { liveExpected[chatId to messageId] = until } }

/** The latest state of a file TDLib told of. */
internal fun TgStore.fileOfTd(f: TdApi.File?): TgFile? = synchronized(lock) { latest(f) }

internal fun TgStore.fileNow(id: Int): TgFile? = synchronized(lock) { files[id]?.let(::fileOf) }

fun TgStore.sendLocation(lat: Double, lon: Double) {
    val id = synchronized(lock) { openId }
    if (id != 0L) fire(TdApi.SendMessage(id, topic(), null, null, null, TdApi.InputMessageLocation(TdApi.Location(lat, lon, 0.0))))
}

/** One of the contacts of the account, with the number Telegram gave. */
fun TgStore.sendContact(userId: Long) {
    val id = synchronized(lock) { openId }
    val u = synchronized(lock) { users[userId] } ?: return
    if (id != 0L && !u.phoneNumber.isNullOrBlank()) fire(TdApi.SendMessage(id, topic(), null, null, null, TdApi.InputMessageContact(TdApi.Contact(u.phoneNumber, u.firstName.orEmpty(), u.lastName.orEmpty(), "", userId))))
}

/** Sends again a message that failed: its file is still in the cache. */
fun TgStore.retry(messageId: Long) {
    val id = synchronized(lock) { openId }
    if (id != 0L) fire(TdApi.ResendMessages(id, longArrayOf(messageId), null, 0))
}

internal fun TgStore.dropTemp(messageId: Long) { temps.remove(messageId)?.let(TgOut::drop) }

/** A vote on the poll of [messageId]: the numbers of the options (none takes the vote back). */
/** Adds an option to a poll that lets anybody do so. */
fun TgStore.addPollOption(messageId: Long, text: String) {
    val id = synchronized(lock) { openId }
    if (id != 0L && text.isNotBlank()) fire(TdApi.AddPollOption(id, messageId, TdApi.InputPollOption(TdApi.FormattedText(text.trim().take(TgPolls.MAX_OPTION), emptyArray()), null)))
}

fun TgStore.vote(messageId: Long, options: IntArray) {
    val id = synchronized(lock) { openId }
    if (id != 0L) fire(TdApi.SetPollAnswer(id, messageId, options))
}
