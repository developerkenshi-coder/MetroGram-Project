package com.metrowin.metrogram.telegram

import androidx.compose.runtime.Immutable
import java.time.ZoneId
import org.drinkless.tdlib.TdApi

/** The kind of a message, for the words that stand in for what the stage of the media does not show yet ("photo", "voice message"…). */
enum class TgKind { Text, Photo, Video, Voice, VideoNote, Audio, Sticker, Document, Animation, Location, Contact, Poll, Call, Service, Other }

/** A call as the chat keeps it: [seconds] of talk, 0 when nobody talked. */
data class TgCallInfo(val video: Boolean, val seconds: Int, val missed: Boolean, val declined: Boolean)

fun callInfoOf(c: TdApi.MessageContent?): TgCallInfo? = (c as? TdApi.MessageCall)?.let {
    TgCallInfo(it.isVideo, it.duration, it.discardReason is TdApi.CallDiscardReasonMissed, it.discardReason is TdApi.CallDiscardReasonDeclined)
}

/** A message as one line of a list: its [kind], and its [text] (the words, or the caption of a media; the emoji of a sticker). */
@Immutable
data class TgPreview(val kind: TgKind, val text: String)

private fun TdApi.FormattedText?.words() = this?.text.orEmpty()

fun previewOf(c: TdApi.MessageContent?): TgPreview = when (c) {
    is TdApi.MessageText -> TgPreview(TgKind.Text, c.text.words())
    is TdApi.MessagePhoto -> TgPreview(TgKind.Photo, c.caption.words())
    is TdApi.MessageVideo -> TgPreview(TgKind.Video, c.caption.words())
    is TdApi.MessageVoiceNote -> TgPreview(TgKind.Voice, c.caption.words())
    is TdApi.MessageVideoNote -> TgPreview(TgKind.VideoNote, "")
    is TdApi.MessageAudio -> TgPreview(TgKind.Audio, c.caption.words())
    is TdApi.MessageSticker -> TgPreview(TgKind.Sticker, c.sticker?.emoji.orEmpty())
    // A lone emoji that Telegram animates, and a die: shown as the emoji itself (big, by the bubble), since this app has no player for the animation.
    is TdApi.MessageAnimatedEmoji, is TdApi.MessageDice -> TgPreview(TgKind.Text, wordsOf(c)?.text.orEmpty())
    is TdApi.MessageDocument -> TgPreview(TgKind.Document, c.caption.words())
    is TdApi.MessageAnimation -> TgPreview(TgKind.Animation, c.caption.words())
    is TdApi.MessageLocation, is TdApi.MessageLiveLocation -> TgPreview(TgKind.Location, "")
    is TdApi.MessageVenue -> TgPreview(TgKind.Location, c.venue?.title.orEmpty())
    is TdApi.MessageChecklist -> TgPreview(TgKind.Text, c.list?.title?.text.orEmpty())
    is TdApi.MessageGame -> TgPreview(TgKind.Text, c.game?.title.orEmpty())
    is TdApi.MessageContact -> TgPreview(TgKind.Contact, listOf(c.contact?.firstName, c.contact?.lastName).filter { !it.isNullOrBlank() }.joinToString(" "))
    is TdApi.MessagePoll -> TgPreview(TgKind.Poll, c.poll?.question.words())
    is TdApi.MessageCall -> TgPreview(TgKind.Call, "")
    is TdApi.MessageBasicGroupChatCreate, is TdApi.MessageSupergroupChatCreate, is TdApi.MessageChatChangeTitle, is TdApi.MessageChatAddMembers,
    is TdApi.MessageChatJoinByLink, is TdApi.MessageChatDeleteMember, is TdApi.MessagePinMessage, is TdApi.MessageChatChangePhoto,
    is TdApi.MessageChatDeletePhoto, is TdApi.MessageContactRegistered, is TdApi.MessageChatJoinByRequest, is TdApi.MessageScreenshotTaken, is TdApi.MessageChatSetMessageAutoDeleteTime,
    is TdApi.MessageVideoChatStarted, is TdApi.MessageVideoChatEnded, is TdApi.MessageChatUpgradeTo, is TdApi.MessageChatUpgradeFrom -> TgPreview(TgKind.Service, "")
    is TdApi.MessageCustomServiceAction -> TgPreview(TgKind.Service, c.text.orEmpty())
    is TdApi.MessageRichMessage -> TgPreview(TgKind.Text, richText(richBlocks(c)).first)
    null -> TgPreview(TgKind.Other, "")
    // Whatever else Telegram sends (a game, an invoice, a story, a gift, a topic changed, a kind this app does not know) is a service line that says what it is, never a bare "Message".
    else -> TgPreview(TgKind.Service, "")
}

/** The words of a message that has words (a text, or the caption of a media). */
fun wordsOf(c: TdApi.MessageContent?): TdApi.FormattedText? = when (c) {
    is TdApi.MessageText -> c.text
    is TdApi.MessageRichMessage -> TdApi.FormattedText(richText(richBlocks(c)).first, emptyArray())
    is TdApi.MessageAnimatedEmoji -> TdApi.FormattedText(c.emoji.orEmpty(), emptyArray())
    // A list of tasks is read as lines: the title, then a box for every task, ticked when it is done.
    is TdApi.MessageChecklist -> c.list?.let { l -> TdApi.FormattedText((listOf(l.title?.text.orEmpty()) + l.tasks.orEmpty().filterNotNull().map { (if (it.completionDate > 0) "☑ " else "☐ ") + it.text?.text.orEmpty() }).filter { it.isNotEmpty() }.joinToString("\n"), emptyArray()) }
    is TdApi.MessageDice -> TdApi.FormattedText(c.emoji.orEmpty() + if (c.value > 0) " ${c.value}" else "", emptyArray())
    is TdApi.MessagePhoto -> c.caption
    is TdApi.MessageVideo -> c.caption
    is TdApi.MessageVoiceNote -> c.caption
    is TdApi.MessageAudio -> c.caption
    is TdApi.MessageDocument -> c.caption
    is TdApi.MessageAnimation -> c.caption
    else -> null
}

enum class TgStyle { Bold, Italic, Underline, Strike, Code, Pre, Spoiler, Link, Quote, Emoji }

/** What a tap on a link does: a web address (it asks first), a user name, a hashtag, a person. */
sealed interface TgTarget {
    data class Url(val url: String) : TgTarget
    data class Mention(val name: String) : TgTarget
    data class Hashtag(val tag: String) : TgTarget
    data class User(val id: Long) : TgTarget

    /** A phone number in the words: call, copy, or write on Telegram. */
    data class Phone(val number: String) : TgTarget

    /** A bank card number in the words: the bank and the network Telegram knows for it. */
    data class Card(val number: String) : TgTarget

    /** A time of the video or audio of this message ("1:23"): [seconds] from its start. */
    data class Time(val seconds: Int) : TgTarget

    /** A chat to open (the channel or group a message was forwarded from). */
    data class Chat(val id: Long) : TgTarget

    /** A date and time in the words: the calendar of the phone can take it. [at] is seconds since 1970. */
    data class When(val at: Int) : TgTarget

    /** A custom emoji: the picture that stands in place of its plain one. */
    data class Emoji(val id: Long) : TgTarget
}

/** [start] to [end] of the text (UTF-16 units, as TDLib counts) in a [style]; a [TgStyle.Link] has its [target]. */
data class TgSpan(val start: Int, val end: Int, val style: TgStyle, val target: TgTarget? = null, val expandable: Boolean = false)

private val SAFE_SCHEMES = setOf("http", "https", "mailto", "tel")

/**
 * The address a link may open, or null. Only web, mail and phone addresses open: whatever a message says, it cannot start an `intent:` or `file:` address.
 * One without a scheme ("www.example.org") is taken as a web address.
 */
fun safeUrl(raw: String): String? {
    val url = raw.trim()
    if (url.isEmpty() || url.any { it.isWhitespace() || it.isISOControl() }) return null
    val scheme = url.substringBefore(':', "").lowercase()
    return when {
        ':' !in url || (scheme.isEmpty()) -> if ('.' in url && !url.startsWith(".") && !url.startsWith("/")) "https://$url" else null
        scheme in SAFE_SCHEMES -> url
        else -> null
    }
}

/** The styles of the entities of [text]; entities outside the text are dropped, and those that mean nothing for a reader (commands, cashtags…) too. */
fun spansOf(text: TdApi.FormattedText?): List<TgSpan> {
    val t = text?.text.orEmpty()
    return text?.entities.orEmpty().mapNotNull { e ->
        val start = e.offset
        val end = e.offset + e.length
        if (start < 0 || end > t.length || end <= start) return@mapNotNull null
        val part = t.substring(start, end)
        when (val type = e.type) {
            is TdApi.TextEntityTypeCustomEmoji -> TgSpan(start, end, TgStyle.Emoji, TgTarget.Emoji(type.customEmojiId))
            is TdApi.TextEntityTypeBold -> TgSpan(start, end, TgStyle.Bold)
            is TdApi.TextEntityTypeItalic -> TgSpan(start, end, TgStyle.Italic)
            is TdApi.TextEntityTypeUnderline -> TgSpan(start, end, TgStyle.Underline)
            is TdApi.TextEntityTypeStrikethrough -> TgSpan(start, end, TgStyle.Strike)
            is TdApi.TextEntityTypeCode -> TgSpan(start, end, TgStyle.Code)
            is TdApi.TextEntityTypePre, is TdApi.TextEntityTypePreCode -> TgSpan(start, end, TgStyle.Pre)
            is TdApi.TextEntityTypeSpoiler -> TgSpan(start, end, TgStyle.Spoiler)
            is TdApi.TextEntityTypeBlockQuote -> TgSpan(start, end, TgStyle.Quote)
            is TdApi.TextEntityTypeExpandableBlockQuote -> TgSpan(start, end, TgStyle.Quote, expandable = true)
            is TdApi.TextEntityTypeUrl -> TgSpan(start, end, TgStyle.Link, TgTarget.Url(part))
            is TdApi.TextEntityTypeTextUrl -> TgSpan(start, end, TgStyle.Link, TgTarget.Url(type.url))
            is TdApi.TextEntityTypeEmailAddress -> TgSpan(start, end, TgStyle.Link, TgTarget.Url("mailto:$part"))
            is TdApi.TextEntityTypePhoneNumber -> TgSpan(start, end, TgStyle.Link, TgTarget.Phone(part.filter { it.isDigit() || it == '+' }))
            is TdApi.TextEntityTypeMention -> TgSpan(start, end, TgStyle.Link, TgTarget.Mention(part.removePrefix("@")))
            is TdApi.TextEntityTypeMentionName -> TgSpan(start, end, TgStyle.Link, TgTarget.User(type.userId))
            is TdApi.TextEntityTypeHashtag, is TdApi.TextEntityTypeCashtag -> TgSpan(start, end, TgStyle.Link, TgTarget.Hashtag(part))
            is TdApi.TextEntityTypeBankCardNumber -> TgSpan(start, end, TgStyle.Link, TgTarget.Card(part.filter { it.isDigit() }))
            is TdApi.TextEntityTypeMediaTimestamp -> TgSpan(start, end, TgStyle.Link, TgTarget.Time(type.mediaTimestamp))
            is TdApi.TextEntityTypeDateTime -> TgSpan(start, end, TgStyle.Link, TgTarget.When(type.unixTime))
            else -> null
        }
    }
}

/** The one or two letters in the circle of a chat that has no photo yet: the first letter of the first two words. */
fun initials(title: String): String {
    val letters = title.split(' ', ' ').mapNotNull { w -> w.firstOrNull { it.isLetterOrDigit() } }
    return if (letters.isEmpty()) "#" else letters.take(2).joinToString("").uppercase()
}

/** Messages of [bubbles] (ids ascending) that came in and are newer than [seen]: the number on the button that jumps to the last message. */
fun newSince(bubbles: List<TgBubble>, seen: Long): Int = bubbles.count { !it.outgoing && it.id > seen }

/** True when [older] and [newer] (seconds since 1970) are on two different days: a separator goes between them. */
fun dayChanged(older: Int?, newer: Int, zone: ZoneId = ZoneId.systemDefault()): Boolean =
    older == null || java.time.Instant.ofEpochSecond(older.toLong()).atZone(zone).toLocalDate() != java.time.Instant.ofEpochSecond(newer.toLong()).atZone(zone).toLocalDate()
