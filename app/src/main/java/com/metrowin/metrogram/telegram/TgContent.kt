package com.metrowin.metrogram.telegram

import java.util.Locale
import org.drinkless.tdlib.TdApi

// ---- bots: the buttons of a message

enum class TgBtnKind { Callback, Url, WebApp, Login, Text, Ask, Copy, Buy, Game, SwitchHere, SwitchPick, Other }

/** One button of a bot: [payload] is the data of a callback button (hex) or the address of a link or mini app. A kind this app cannot do ([Other]) is shown but does nothing. */
data class TgButton(val text: String, val kind: TgBtnKind, val payload: String = "", /** For [TgBtnKind.Ask]: what the bot asks to be shared. */ val ask: TgAsk? = null)

/** The buttons a bot put under a message ([inline]) or in place of the keyboard of the phone; [oneTime] hides the keyboard after one touch. */
data class TgMarkup(val inline: Boolean, val rows: List<List<TgButton>>, val oneTime: Boolean = false, val placeholder: String = "", /** The message that holds the keyboard (what a share with the bot names). */ val source: Long = 0)

fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }
fun unhex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

/** The markup of Telegram as the screens use it; null when the message has none (or asks to remove the keyboard, or to force a reply). */
fun markupOf(m: TdApi.ReplyMarkup?): TgMarkup? = when (m) {
    is TdApi.ReplyMarkupInlineKeyboard -> TgMarkup(true, m.rows.orEmpty().map { row -> row.orEmpty().mapNotNull { b -> b?.let(::inlineButton) } }.filter { it.isNotEmpty() })
    is TdApi.ReplyMarkupShowKeyboard -> TgMarkup(
        false,
        m.rows.orEmpty().map { row -> row.orEmpty().mapNotNull { b -> b?.let(::keyButton) } }.filter { it.isNotEmpty() },
        m.oneTime, m.inputFieldPlaceholder.orEmpty(),
    )
    else -> null
}?.takeIf { it.rows.isNotEmpty() }

private fun keyButton(b: TdApi.KeyboardButton): TgButton {
    val text = b.text.orEmpty()
    return when (val t = b.type) {
        is TdApi.KeyboardButtonTypeText -> TgButton(text, TgBtnKind.Text)
        is TdApi.KeyboardButtonTypeRequestUsers -> TgButton(text, TgBtnKind.Ask, ask = TgAsk(t.id, false, t.maxQuantity.coerceAtLeast(1), if (t.restrictUserIsBot) t.userIsBot else null))
        is TdApi.KeyboardButtonTypeRequestChat -> TgButton(text, TgBtnKind.Ask, ask = TgAsk(t.id, true, 1, null, t.chatIsChannel, t.chatIsCreated))
        is TdApi.KeyboardButtonTypeWebApp -> TgButton(text, TgBtnKind.WebApp, t.url.orEmpty())
        else -> TgButton(text, TgBtnKind.Other)
    }
}

private fun inlineButton(b: TdApi.InlineKeyboardButton): TgButton {
    val text = b.text.orEmpty()
    return when (val t = b.type) {
        is TdApi.InlineKeyboardButtonTypeBuy -> TgButton(text, TgBtnKind.Buy)
        is TdApi.InlineKeyboardButtonTypeCopyText -> TgButton(text, TgBtnKind.Copy, t.text.orEmpty())
        is TdApi.InlineKeyboardButtonTypeCallback -> TgButton(text, TgBtnKind.Callback, hex(t.data ?: ByteArray(0)))
        is TdApi.InlineKeyboardButtonTypeUrl -> TgButton(text, TgBtnKind.Url, t.url.orEmpty())
        is TdApi.InlineKeyboardButtonTypeWebApp -> TgButton(text, TgBtnKind.WebApp, t.url.orEmpty())
        is TdApi.InlineKeyboardButtonTypeCallbackGame -> TgButton(text, TgBtnKind.Game)
        is TdApi.InlineKeyboardButtonTypeSwitchInline -> TgButton(text, if (t.targetChat is TdApi.TargetChatCurrent) TgBtnKind.SwitchHere else TgBtnKind.SwitchPick, t.query.orEmpty())
        is TdApi.InlineKeyboardButtonTypeLoginUrl -> TgButton(text, TgBtnKind.Login, t.id.toString())
        else -> TgButton(text, TgBtnKind.Other)
    }
}

/** What a bot answered to a callback button: a short [text] (a sheet when [alert]) or an address to open. */
data class TgCallbackAnswer(val text: String, val alert: Boolean, val url: String)

// ---- inline queries: `@bot something`

/** One line of the results of an inline bot. */
data class TgInlineHit(val id: String, val kind: String, val title: String, val text: String)

data class TgInlineList(val queryId: Long, val hits: List<TgInlineHit>, val button: String = "")

object TgInline {
    private val form = Regex("^@([A-Za-z][A-Za-z0-9_]{1,30}[Bb][Oo][Tt]) (.*)$", RegexOption.DOT_MATCHES_ALL)

    /** The bot and the question when the box holds `@somebot words`; null for anything else (a mention without a space is a mention). */
    fun parse(text: String): Pair<String, String>? = form.matchEntire(text)?.let { it.groupValues[1] to it.groupValues[2] }

    fun hit(r: TdApi.InlineQueryResult): TgInlineHit? = when (r) {
        is TdApi.InlineQueryResultArticle -> TgInlineHit(r.id, "article", r.title.orEmpty(), r.description.orEmpty())
        is TdApi.InlineQueryResultPhoto -> TgInlineHit(r.id, "photo", r.title.orEmpty(), r.description.orEmpty())
        is TdApi.InlineQueryResultAnimation -> TgInlineHit(r.id, "gif", r.title.orEmpty(), "")
        is TdApi.InlineQueryResultSticker -> TgInlineHit(r.id, "sticker", r.sticker?.emoji.orEmpty(), "")
        is TdApi.InlineQueryResultVideo -> TgInlineHit(r.id, "video", r.title.orEmpty(), r.description.orEmpty())
        is TdApi.InlineQueryResultAudio -> TgInlineHit(r.id, "audio", listOfNotNull(r.audio?.performer, r.audio?.title).filter { it.isNotBlank() }.joinToString(" - "), "")
        is TdApi.InlineQueryResultDocument -> TgInlineHit(r.id, "file", r.title.orEmpty(), r.description.orEmpty())
        is TdApi.InlineQueryResultVoiceNote -> TgInlineHit(r.id, "voice", r.title.orEmpty(), "")
        is TdApi.InlineQueryResultVenue -> TgInlineHit(r.id, "place", r.venue?.title.orEmpty(), r.venue?.address.orEmpty())
        is TdApi.InlineQueryResultLocation -> TgInlineHit(r.id, "place", r.title.orEmpty(), "")
        is TdApi.InlineQueryResultContact -> TgInlineHit(r.id, "contact", listOfNotNull(r.contact?.firstName, r.contact?.lastName).filter { it.isNotBlank() }.joinToString(" "), "")
        is TdApi.InlineQueryResultGame -> TgInlineHit(r.id, "game", r.game?.title.orEmpty(), "")
        else -> null
    }
}

// ---- polls

/** A poll as the person made it. A quiz has one right answer ([correct] is the place in [options]) and an [explanation] that Telegram shows after the answer. */
data class TgPollDraft(
    val question: String, val options: List<String>, val anonymous: Boolean = true, val multiple: Boolean = false, val quiz: Boolean = false,
    val correct: Int = -1, val explanation: String = "",
    /** Seconds the poll stays open after it is sent (0: until it is closed by hand; Telegram takes 5 to 600). Whether a vote can be taken back (not for a quiz). Whether the options come in another order for each person. */
    val timer: Int = 0, val revoting: Boolean = true, val shuffle: Boolean = false,
)

/** A list of tasks as the person made it: a title and the tasks (blank ones are dropped); others may add tasks and tick them. */
data class TgChecklistDraft(val title: String, val tasks: List<String>, val othersAdd: Boolean = false, val othersMark: Boolean = true)

object TgChecklists {
    const val MAX_TASKS = 30
    const val MAX_TITLE = 255
    const val MAX_TASK = 100

    /** The draft cleaned, or null when it has no title or no task. */
    fun check(d: TgChecklistDraft): TgChecklistDraft? {
        val t = d.title.trim().take(MAX_TITLE)
        val tasks = d.tasks.map { it.trim().take(MAX_TASK) }.filter { it.isNotEmpty() }.take(MAX_TASKS)
        return if (t.isEmpty() || tasks.isEmpty()) null else d.copy(title = t, tasks = tasks)
    }

    private fun ft(t: String) = TdApi.FormattedText(t, emptyArray())

    fun input(d: TgChecklistDraft) = TdApi.InputMessageChecklist(TdApi.InputChecklist(ft(d.title), d.tasks.mapIndexed { i, t -> TdApi.InputChecklistTask(i + 1, ft(t)) }.toTypedArray(), d.othersAdd, d.othersMark))
}

enum class TgPollProblem { Question, Options, Correct }

object TgPolls {
    const val MAX_OPTIONS = 10
    const val MAX_QUESTION = 255
    const val MAX_OPTION = 100
    const val MAX_EXPLANATION = 200

    /** The draft cleaned (blank options dropped, long words cut, a quiz cannot take several answers) or the first thing that is wrong. */
    fun check(d: TgPollDraft): Pair<TgPollDraft?, TgPollProblem?> {
        val q = d.question.trim().take(MAX_QUESTION)
        if (q.isEmpty()) return null to TgPollProblem.Question
        val kept = d.options.mapIndexed { i, o -> i to o.trim().take(MAX_OPTION) }.filter { it.second.isNotEmpty() }.take(MAX_OPTIONS)
        if (kept.size < 2) return null to TgPollProblem.Options
        val correct = kept.indexOfFirst { it.first == d.correct }
        if (d.quiz && correct < 0) return null to TgPollProblem.Correct
        return TgPollDraft(q, kept.map { it.second }, d.anonymous, d.multiple && !d.quiz, d.quiz, if (d.quiz) correct else -1, d.explanation.trim().take(MAX_EXPLANATION), d.timer.takeIf { it in 5..600 } ?: 0, d.revoting && !d.quiz, d.shuffle) to null
    }

    private fun ft(t: String) = TdApi.FormattedText(t, emptyArray())

    /** The content to send for a draft already checked. */
    fun input(d: TgPollDraft): TdApi.InputMessagePoll = TdApi.InputMessagePoll(
        ft(d.question), d.options.map { TdApi.InputPollOption(ft(it), null) }.toTypedArray(), null, null, d.anonymous, d.multiple, d.revoting && !d.quiz, false, emptyArray(), d.shuffle, false,
        if (d.quiz) TdApi.InputPollTypeQuiz(intArrayOf(d.correct), d.explanation.takeIf { it.isNotEmpty() }?.let(::ft), null) else TdApi.InputPollTypeRegular(false),
        d.timer, 0, false,
    )
}

// ---- stickers and GIFs

class TgSticker(val id: Int, val setId: Long, val emoji: String, val file: TgFile, val thumb: TgFile?, val animated: Boolean, val w: Int, val h: Int, val tgs: Boolean = false, /** The id to write it in a text, for a custom emoji. */ val customId: Long = 0)

data class TgStickerSet(val id: Long, val title: String, val count: Int, val installed: Boolean, val cover: TgSticker?, val official: Boolean, /** The short name of the set, the one in its link. */ val name: String = "")

/** A GIF of Telegram: [fileId] is what saving and sending ask for; a hit of a search also has the [queryId] and [resultId] of the bot that found it. */
class TgGif(val fileId: Int, val file: TgFile, val thumb: TgFile?, val w: Int, val h: Int, val duration: Int, val queryId: Long = 0, val resultId: String = "")

// ---- the calls

/**
 * What the rich contents ask of Telegram: translation, polls, stickers, GIFs, emoji names, bots, live locations, the posts to read offline. Nothing is kept here except what the
 * person made ([TgRich], sealed on the phone); every call goes through [store] and a refusal shows as its notice. Nothing is logged and no text of a message leaves the screen except
 * to Telegram itself: even a translation is made by Telegram (`TranslateMessageText`), not by a service of a third party.
 */
class TgContent(private val store: TgStore, val rich: TgRich = store.rich, private val now: () -> Long = System::currentTimeMillis) {
    private suspend fun call(f: TdApi.Function<*>) = store.callTd(f)
    private val translations = HashMap<Triple<Long, Long, String>, String>()

    // ---- translation

    /** The code of the language of the translations: the one the person chose, else the language of the phone. */
    fun language(): String = rich.data.value.translateTo.ifEmpty { Locale.getDefault().language.ifEmpty { "en" } }

    /** The message in the language of [language] (null when Telegram cannot: not translatable, same language, secret chat). A secret chat is never sent to the servers. */
    suspend fun translate(chatId: Long, messageId: Long): String? {
        if (store.chatOf(chatId)?.type is TdApi.ChatTypeSecret) return null
        val key = Triple(chatId, messageId, language())
        translations[key]?.let { return it }
        val r = call(TdApi.TranslateMessageText(chatId, messageId, language(), "")).also(store::failed) as? TdApi.FormattedText ?: return null
        return r.text?.takeIf { it.isNotBlank() }?.also { translations[key] = it }
    }

    // ---- games of bots

    /** The address of a game for the open chat, or null when Telegram refuses. The game runs on its own page, which keeps the score. */
    suspend fun gameUrl(messageId: Long, short: String): String? =
        (call(TdApi.GetCallbackQueryAnswer(store.openChatId(), messageId, TdApi.CallbackQueryPayloadGame(short))).also(store::failed) as? TdApi.CallbackQueryAnswer)?.url?.takeIf { it.startsWith("https://") }

    /** The mini app of a button of the keyboard: it opens without the person being named, and may send one answer back ([sendWebAppData]). */
    suspend fun keyboardApp(botUserId: Long, url: String): String? =
        (call(TdApi.GetWebAppUrl(botUserId, url, TdApi.WebAppOpenParameters(null, "MetroGram", TdApi.WebAppOpenModeFullSize()))).also(store::failed) as? TdApi.HttpUrl)?.url

    suspend fun sendWebAppData(botUserId: Long, button: String, data: String) { store.failed(call(TdApi.SendWebAppData(botUserId, button, data))) }

    /** Sends the game of a message on to [to] with the score of this account, as "share" in the game asks. */
    suspend fun shareGame(messageId: Long, to: Long) {
        store.failed(call(TdApi.SendMessage(to, null, null, null, null, TdApi.InputMessageForwarded(store.openChatId(), messageId, true, false, 0, null))))
    }

    // ---- lists of tasks

    /** Sends a list of tasks to the open chat; false when the draft has no title or no task. */
    fun sendChecklist(d: TgChecklistDraft, replyTo: Long = 0): Boolean {
        val clean = TgChecklists.check(d) ?: return false
        store.sendContent(TgChecklists.input(clean), replyTo)
        return true
    }

    /** Throws a die (🎲 🎯 🏀 ⚽ 🎳 🎰) into the open chat; Telegram picks the number. */
    fun throwDie(emoji: String, replyTo: Long = 0) = store.sendContent(TdApi.InputMessageDice(emoji, false), replyTo)

    suspend fun tick(messageId: Long, taskId: Int, done: Boolean) {
        val chat = store.openChatId()
        store.failed(call(TdApi.MarkChecklistTasksAsDone(chat, messageId, if (done) intArrayOf(taskId) else IntArray(0), if (done) IntArray(0) else intArrayOf(taskId))))
    }

    suspend fun addTask(messageId: Long, text: String) {
        val t = text.trim().take(TgChecklists.MAX_TASK)
        if (t.isEmpty()) return
        // Telegram wants an id for the new task that no task has; the clock is one.
        store.failed(call(TdApi.AddChecklistTasks(store.openChatId(), messageId, arrayOf(TdApi.InputChecklistTask((System.currentTimeMillis() / 1000).toInt(), TdApi.FormattedText(t, emptyArray()))))))
    }

    // ---- voice into words

    /** Asks Telegram for the words of a voice message; they come back as a change of the message. Not in a secret chat (it would leave the chat). */
    suspend fun recognize(chatId: Long, messageId: Long) {
        if (store.chatOf(chatId)?.type is TdApi.ChatTypeSecret) return
        store.failed(call(TdApi.RecognizeSpeech(chatId, messageId)))
    }

    /** Tells Telegram whether the words were right. */
    suspend fun rateSpeech(chatId: Long, messageId: Long, good: Boolean) { call(TdApi.RateSpeechRecognition(chatId, messageId, good)) }

    // ---- polls

    /** Sends the poll to the open chat; the problem when the draft is not good, else null. */
    fun sendPoll(d: TgPollDraft, replyTo: Long = 0): TgPollProblem? {
        val (clean, problem) = TgPolls.check(d)
        if (clean == null) return problem
        store.sendContent(TgPolls.input(clean), replyTo)
        return null
    }

    /** Closes a poll of this account: nobody can vote after. */
    suspend fun stopPoll(messageId: Long): Boolean = !store.failed(call(TdApi.StopPoll(store.openChatId(), messageId, null)))

    /** The names of who chose option number [option] of a poll that shows its voters (its first [limit]). */
    suspend fun voters(messageId: Long, option: Int, limit: Int = 50): List<String> {
        val r = call(TdApi.GetPollVoters(store.openChatId(), messageId, option, 0, limit)).also(store::failed) as? TdApi.PollVoters ?: return emptyList()
        return r.voters.orEmpty().mapNotNull { v ->
            when (val s = v?.voterId) {
                is TdApi.MessageSenderUser -> store.nameOf(s.userId).ifBlank { (call(TdApi.GetUser(s.userId)) as? TdApi.User)?.also(store::knowUser)?.let { listOfNotNull(it.firstName, it.lastName).joinToString(" ") } }
                is TdApi.MessageSenderChat -> store.chatOf(s.chatId)?.title
                else -> null
            }?.trim()?.takeIf { it.isNotEmpty() }
        }
    }

    // ---- stickers

    private fun sticker(s: TdApi.Sticker?): TgSticker? = s?.let { x ->
        store.fileOfTd(x.sticker)?.let { f -> TgSticker(x.sticker.id, x.setId, x.emoji.orEmpty(), f, store.fileOfTd(x.thumbnail?.file), x.format !is TdApi.StickerFormatWebp, x.width, x.height, x.format is TdApi.StickerFormatTgs, (x.fullType as? TdApi.StickerFullTypeCustomEmoji)?.customEmojiId ?: 0) }
    }

    private val custom = java.util.concurrent.ConcurrentHashMap<Long, TgSticker>()

    /** The picture of one custom emoji, asked once. */
    suspend fun customEmoji(id: Long): TgSticker? = custom[id] ?: stickers(call(TdApi.GetCustomEmojiStickers(longArrayOf(id)))).firstOrNull()?.also { custom[id] = it }

    /** The effect of a touch on an animated emoji of a message, or null when it has none. */
    suspend fun clickEmoji(chatId: Long, messageId: Long): TgSticker? = sticker(call(TdApi.ClickAnimatedEmojiMessage(chatId, messageId)) as? TdApi.Sticker)

    /** The stickers Telegram offers to say hello in an empty chat. */
    suspend fun greetingStickers(): List<TgSticker> = stickers(call(TdApi.GetGreetingStickers())).take(5)

    private fun stickers(r: TdApi.Object?): List<TgSticker> = (r as? TdApi.Stickers)?.stickers.orEmpty().mapNotNull(::sticker)

    private fun info(it: TdApi.StickerSetInfo) = TgStickerSet(it.id, it.title.orEmpty(), it.size, it.isInstalled, it.covers?.firstOrNull()?.let(::sticker), it.isOfficial, it.name.orEmpty())

    private fun sets(r: TdApi.Object?): List<TgStickerSet> = (r as? TdApi.StickerSets)?.sets.orEmpty().mapNotNull { s -> s?.let(::info) }

    suspend fun emojiSets(): List<TgStickerSet> = sets(call(TdApi.GetInstalledStickerSets(TdApi.StickerTypeCustomEmoji())).also(store::failed))
    suspend fun installedSets(): List<TgStickerSet> = sets(call(TdApi.GetInstalledStickerSets(TdApi.StickerTypeRegular())).also(store::failed))

    /** The sets whose name holds [query]: the ones of the person first, then the public ones (asked of Telegram). */
    suspend fun searchSets(query: String): List<TgStickerSet> {
        val own = sets(call(TdApi.SearchInstalledStickerSets(TdApi.StickerTypeRegular(), query, 20)).also(store::failed))
        val all = sets(call(TdApi.SearchStickerSets(TdApi.StickerTypeRegular(), query)).also(store::failed))
        return (own + all).distinctBy { it.id }
    }

    /** The sets Telegram features, [offset] sets in; the people's choice of the moment. */
    suspend fun trending(offset: Int = 0): List<TgStickerSet> =
        (call(TdApi.GetTrendingStickerSets(TdApi.StickerTypeRegular(), offset, 20)).also(store::failed) as? TdApi.TrendingStickerSets)?.sets.orEmpty().map(::info)

    /** The installed sets in the order [ids] (all of them, the first one shows first in the panel); Telegram keeps it for every device. */
    suspend fun reorderSets(ids: List<Long>): Boolean = !store.failed(call(TdApi.ReorderInstalledStickerSets(TdApi.StickerTypeRegular(), ids.toLongArray())))

    /** The set with the short name [name] (the one of a link), with how many stickers it holds; null when there is none. */
    suspend fun setByName(name: String): TgStickerSet? =
        (call(TdApi.SearchStickerSet(name, false)).also(store::failed) as? TdApi.StickerSet)?.let { TgStickerSet(it.id, it.title.orEmpty(), it.stickers.orEmpty().size, it.isInstalled, it.stickers?.firstOrNull()?.let(::sticker), it.isOfficial, it.name.orEmpty()) }

    /** The stickers Telegram suggests for [emoji] (what the person typed alone in the box), for the chat [chatId] (which may not take every kind). */
    suspend fun suggested(emoji: String, chatId: Long): List<TgSticker> = stickers(call(TdApi.GetStickers(TdApi.StickerTypeRegular(), emoji, 20, chatId)).also(store::failed))

    suspend fun setStickers(setId: Long): List<TgSticker> = ((call(TdApi.GetStickerSet(setId)).also(store::failed)) as? TdApi.StickerSet)?.stickers.orEmpty().mapNotNull(::sticker)
    suspend fun recentStickers(): List<TgSticker> = stickers(call(TdApi.GetRecentStickers(false)).also(store::failed))
    suspend fun favoriteStickers(): List<TgSticker> = stickers(call(TdApi.GetFavoriteStickers()).also(store::failed))

    /** The stickers for a word or an emoji. */
    suspend fun searchStickers(query: String): List<TgSticker> =
        stickers(call(TdApi.SearchStickers(TdApi.StickerTypeRegular(), if (TgContentText.isEmoji(query)) query else "", if (TgContentText.isEmoji(query)) "" else query, arrayOf(language()), 0, 40)).also(store::failed))

    suspend fun favorite(s: TgSticker, on: Boolean): Boolean = !store.failed(call(if (on) TdApi.AddFavoriteSticker(TdApi.InputFileId(s.id)) else TdApi.RemoveFavoriteSticker(TdApi.InputFileId(s.id))))
    suspend fun install(setId: Long, on: Boolean): Boolean = !store.failed(call(TdApi.ChangeStickerSet(setId, on, false)))
    suspend fun clearRecentStickers(): Boolean = !store.failed(call(TdApi.ClearRecentStickers(false)))

    fun sendSticker(s: TgSticker, replyTo: Long = 0) = store.sendContent(TdApi.InputMessageSticker(TdApi.InputSticker(TdApi.InputFileId(s.id), null, s.w, s.h), s.emoji), replyTo)

    // ---- GIFs

    private fun gif(a: TdApi.Animation?, queryId: Long = 0, resultId: String = ""): TgGif? = a?.let { x ->
        store.fileOfTd(x.animation)?.let { f -> TgGif(x.animation.id, f, store.fileOfTd(x.thumbnail?.file), x.width, x.height, x.duration, queryId, resultId) }
    }

    suspend fun savedGifs(): List<TgGif> = ((call(TdApi.GetSavedAnimations()).also(store::failed)) as? TdApi.Animations)?.animations.orEmpty().mapNotNull { gif(it) }

    /** GIFs found by the search bot of Telegram (its name comes from the option `animation_search_bot_username`): the search goes to Telegram and through its bot only. */
    suspend fun searchGifs(query: String): List<TgGif> {
        val bot = (call(TdApi.GetOption("animation_search_bot_username")) as? TdApi.OptionValueString)?.value?.takeIf { it.isNotBlank() } ?: return emptyList()
        val list = inline(bot, query) ?: return emptyList()
        return list.second.mapNotNull { r -> (r as? TdApi.InlineQueryResultAnimation)?.let { gif(it.animation, list.first, it.id) } }
    }

    suspend fun saveGif(fileId: Int): Boolean = !store.failed(call(TdApi.AddSavedAnimation(TdApi.InputFileId(fileId))))
    suspend fun removeGif(fileId: Int): Boolean = !store.failed(call(TdApi.RemoveSavedAnimation(TdApi.InputFileId(fileId))))

    /** A GIF of the person goes as it is; one of a search goes through the query that found it. */
    fun sendGif(g: TgGif, replyTo: Long = 0) {
        if (g.queryId != 0L) store.sendInline(g.queryId, g.resultId, replyTo)
        else store.sendContent(TdApi.InputMessageAnimation(TdApi.InputAnimation(TdApi.InputFileId(g.fileId), null, IntArray(0), g.duration, g.w, g.h), TdApi.FormattedText("", emptyArray()), false, false), replyTo)
    }

    // ---- emoji

    /** The emoji for [query] in the language of the person: what Telegram knows first, then the names of the table of the app. */
    suspend fun searchEmoji(query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val td = (call(TdApi.SearchEmojis(q, arrayOf(language()))) as? TdApi.EmojiKeywords)?.emojiKeywords.orEmpty().mapNotNull { it?.emoji }
        return (td + TgEmojiSet.search(q)).distinct().take(60)
    }

    // ---- bots

    /** The answer of a bot to a button of a message; null when it gave none or refused. A bot that is slow to answer (502) still got the press: nothing is said. */
    suspend fun callback(messageId: Long, payload: String): TgCallbackAnswer? =
        (call(TdApi.GetCallbackQueryAnswer(store.openChatId(), messageId, TdApi.CallbackQueryPayloadData(unhex(payload)))).also { if ((it as? TdApi.Error)?.code != 502) store.failed(it) } as? TdApi.CallbackQueryAnswer)
            ?.let { TgCallbackAnswer(it.text.orEmpty(), it.showAlert, it.url.orEmpty()) }

    private suspend fun inline(botName: String, query: String): Pair<Long, List<TdApi.InlineQueryResult>>? {
        val chat = call(TdApi.SearchPublicChat(botName.removePrefix("@"))).also(store::failed) as? TdApi.Chat ?: return null
        val bot = (chat.type as? TdApi.ChatTypePrivate)?.userId ?: return null
        val r = call(TdApi.GetInlineQueryResults(bot, store.openChatId(), null, query, "")).also(store::failed) as? TdApi.InlineQueryResults ?: return null
        return r.inlineQueryId to r.results.orEmpty().filterNotNull()
    }

    /** What the bot `@[botName]` finds for [query]. */
    suspend fun inlineResults(botName: String, query: String): TgInlineList? {
        val chat = call(TdApi.SearchPublicChat(botName.removePrefix("@"))).also(store::failed) as? TdApi.Chat ?: return null
        val bot = (chat.type as? TdApi.ChatTypePrivate)?.userId ?: return null
        val r = call(TdApi.GetInlineQueryResults(bot, store.openChatId(), null, query, "")).also(store::failed) as? TdApi.InlineQueryResults ?: return null
        return TgInlineList(r.inlineQueryId, r.results.orEmpty().mapNotNull { it?.let(TgInline::hit) }, r.button?.text.orEmpty())
    }

    fun sendInlineResult(queryId: Long, resultId: String, replyTo: Long = 0) = store.sendInline(queryId, resultId, replyTo)

    /** The mini app of a bot, from the button of a message or the menu of the bot: Telegram gives the address to open, with the data that proves who the person is to that bot (see [TgWebApp]). */
    suspend fun openWebApp(botUserId: Long, url: String): Pair<Long, String>? {
        val r = call(TdApi.OpenWebApp(store.openChatId(), botUserId, url, null, null, TdApi.WebAppOpenParameters(null, "MetroGram", TdApi.WebAppOpenModeFullSize()))).also(store::failed) as? TdApi.WebAppInfo ?: return null
        return r.launchId to r.url?.url.orEmpty()
    }

    suspend fun closeWebApp(launchId: Long) { call(TdApi.CloseWebApp(launchId)) }

    /** The menu button of the bot of the open chat: its name and the address of its mini app, when it has one. */
    suspend fun menuApp(botUserId: Long): Pair<String, String>? {
        val b = ((call(TdApi.GetUserFullInfo(botUserId)) as? TdApi.UserFullInfo)?.botInfo?.menuButton) ?: return null
        return b.url?.takeIf { it.isNotBlank() }?.let { b.text.orEmpty() to it }
    }

    // ---- live location

    /** The live locations being shared that have not ended. */
    fun liveNow(): List<TgLiveShare> = rich.data.value.live.filter { it.until > now() / 1000 }

    /** Starts sharing in the open chat for [seconds] (Telegram takes 60 s to a day, and 0x7FFFFFFF for no end, never used here). False when the chat does not take it. */
    suspend fun startLive(seconds: Int, lat: Double, lon: Double, accuracy: Double): Boolean {
        val period = seconds.coerceIn(60, 86_400)
        val m = store.sendContentNow(TdApi.InputMessageLiveLocation(TdApi.LiveLocation(TdApi.Location(lat, lon, accuracy), period, 0, 0))) ?: return false
        store.expectLive(m.chatId, m.id, now() / 1000 + period)
        return true
    }

    /** Shares running, with those just sent that still wait for their own number. */
    fun liveCount(): Int = liveNow().size + store.livePending(now() / 1000)

    /** A new place for every share that is running; one that ended or that Telegram refuses (the message is gone) is dropped. Returns how many go on. */
    suspend fun updateLive(lat: Double, lon: Double, accuracy: Double, heading: Int = 0): Int {
        val t = now() / 1000
        rich.data.value.live.filter { it.until <= t }.forEach { rich.endLive(it.chatId, it.messageId) }
        liveNow().forEach { s ->
            val r = call(TdApi.EditMessageLiveLocation(s.chatId, s.messageId, null, TdApi.LiveLocation(TdApi.Location(lat, lon, accuracy), 0, heading.coerceIn(0, 360), 0)))
            // 0 keeps the chosen length. The same place again, no network or a flood wait are not the end of a share: only a refusal of the message is.
            if (r is TdApi.Error && r.code == 400 && "NOT_MODIFIED" !in r.message.orEmpty()) rich.endLive(s.chatId, s.messageId)
        }
        return liveCount()
    }

    /** Ends one share (the message stays, with the last place). */
    suspend fun stopLive(chatId: Long, messageId: Long): Boolean {
        val r = call(TdApi.EditMessageLiveLocation(chatId, messageId, null, null))
        rich.endLive(chatId, messageId)
        return r !is TdApi.Error
    }

    suspend fun stopAllLive() { rich.data.value.live.forEach { stopLive(it.chatId, it.messageId) } }

    // ---- posts to read offline

    /** Puts a post in the queue and asks for it at once. */
    fun queuePost(chatId: Long, messageId: Long, title: String): Boolean = rich.queue(chatId, messageId, title)

    /**
     * Makes the queue ready: each post not ready is asked for (Telegram's database keeps it, sealed, for the time offline) and its pictures, videos and files are downloaded;
     * a post is [TgRead.ready] when all its files are whole. Returns how many are ready. The text of a post is never copied out of the database of Telegram.
     */
    suspend fun prefetch(): Int {
        for (r in rich.data.value.offline) {
            val m = call(TdApi.GetMessage(r.chatId, r.messageId)) as? TdApi.Message
            if (m == null) { rich.ready(r.chatId, r.messageId, false); continue }
            val files = mediaOf(m.content, store::fileOfTd)?.let { filesOf(it) }.orEmpty()
            files.filter { !it.done && !it.loading }.forEach { store.download(it.id, 8) }
            rich.ready(r.chatId, r.messageId, files.all { store.fileNow(it.id)?.done == true || it.done })
        }
        return rich.data.value.offline.count { it.ready }
    }

    /** A queued post, read from the database of Telegram (offline too, when it was kept). */
    suspend fun post(chatId: Long, messageId: Long): TgBubble? = (call(TdApi.GetMessage(chatId, messageId)) as? TdApi.Message)?.let(store::bubbleOf)
}

/** The files a post needs to be whole: the picture of the size shown, the video, the document. */
fun filesOf(m: TgMedia): List<TgFile> = when (m) {
    is TgMedia.Photo -> listOfNotNull(m.shown()?.file)
    is TgMedia.Sticker -> listOf(m.file)
    is TgMedia.Voice -> listOf(m.file)
    is TgMedia.Clip -> listOf(m.file)
    is TgMedia.Audio -> listOf(m.file)
    is TgMedia.Doc -> listOf(m.file)
    else -> emptyList()
}

object TgContentText {
    /** True when [s] is one emoji or more and nothing else that is a letter or digit. */
    fun isEmoji(s: String): Boolean = s.isNotBlank() && s.none { it.isLetterOrDigit() || it.isWhitespace() } && s.any { it.code > 0x2000 }
}
