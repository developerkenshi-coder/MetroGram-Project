package com.metrowin.metrogram.telegram

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.drinkless.tdlib.TdApi

private const val DAY = 24 * 60

/** Opening hours as Telegram wants them: minutes from Monday 00:00. [days] 0 is Monday; a closing not after the opening is on the next day. Null when a time cannot be read. */
internal fun hoursOf(days: Set<Int>, open: String, close: String): List<Pair<Int, Int>>? {
    fun minutes(s: String): Int? {
        val h = s.substringBefore(':').trim().toIntOrNull() ?: return null
        val m = if (':' in s) s.substringAfter(':').trim().toIntOrNull() ?: return null else 0
        return if (h in 0..24 && m in 0..59 && h * 60 + m <= DAY) h * 60 + m else null
    }
    val a = minutes(open) ?: return null
    var b = minutes(close) ?: return null
    if (b <= a) b += DAY
    return days.filter { it in 0..6 }.sorted().map { it * DAY + a to it * DAY + b }
}

/** For each of the seven days the times "09:00–18:00" (empty: closed). An interval longer than a day goes on the following days. */
internal fun dayHours(intervals: List<Pair<Int, Int>>): List<String> {
    fun t(m: Int) = "%02d:%02d".format(java.util.Locale.ROOT, m / 60, m % 60)
    val out = List(7) { ArrayList<String>() }
    intervals.sortedBy { it.first }.forEach { (start, end) ->
        var a = start
        while (a < end) {
            val day = a / DAY
            // A night that ends the morning after stays on the day it began.
            val stop = if (end - a <= DAY) end else (day + 1) * DAY
            out[day % 7].add(t(a - day * DAY) + "–" + t((stop - day * DAY).let { if (it > DAY) it - DAY else it }))
            a = stop
        }
    }
    return out.map { it.joinToString(", ") }
}

/** True when [detected] (a code like "en" or "pt-BR") is one of the languages the person left out of the translation. */
internal fun leftOut(detected: String?, left: Set<String>): Boolean = detected != null && detected.substringBefore('-').lowercase() in left

/** The language Android reads in [text], or null when it cannot say (before Android 10, or not sure). Not on the screen's thread. */
internal suspend fun languageOf(context: android.content.Context, text: String): String? =
    if (android.os.Build.VERSION.SDK_INT < 29) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        runCatching {
            val found = context.getSystemService(android.view.textclassifier.TextClassificationManager::class.java)
                .textClassifier.detectLanguage(android.view.textclassifier.TextLanguage.Request.Builder(text).build())
            if (found.localeHypothesisCount > 0) found.getLocale(0).let { l -> l.language.takeIf { found.getConfidenceScore(l) > 0.6f } } else null
        }.getOrNull()
    }

/** Whether a message with this effect may carry it: Telegram takes effects only in a chat with a person. */
internal fun effectFor(effect: Long, kind: TgChatKind?): Long = if (kind == TgChatKind.Private || kind == TgChatKind.Bot) effect else 0

/** A tag or some words to look for among the public posts. */
internal fun isTag(query: String): Boolean = query.length > 1 && (query[0] == '#' || query[0] == '$') && query.none { it.isWhitespace() }

/**
 * The larger things of Telegram: effects, chat themes and backgrounds, Business, quick replies, direct messages of channels, bots in the attach menu, colours and emoji status,
 * public posts. What Telegram says on its own is kept here ([onUpdate]); every other call asks and returns. [rev] changes when one of the kept things does.
 */
class TgBig(private val store: TgStore) {
    private suspend fun call(f: TdApi.Function<*>) = store.callTd(f)
    private suspend fun done(f: TdApi.Function<*>): TgError? = (call(f) as? TdApi.Error)?.let(TgErrors::of)

    private val _rev = MutableStateFlow(0)
    val rev: StateFlow<Int> = _rev
    private fun changed() = _rev.update { it + 1 }

    @Volatile private var effectIds = LongArray(0)
    @Volatile var themes: List<TdApi.EmojiChatTheme> = emptyList()
        private set
    @Volatile var accents: List<TdApi.AccentColor> = emptyList()
        private set
    @Volatile private var accentChoices = IntArray(0)
    @Volatile var profileAccents: List<TdApi.ProfileAccentColor> = emptyList()
        private set
    @Volatile var attachBots: List<TdApi.AttachmentMenuBot> = emptyList()
        private set
    private val shortcuts = java.util.concurrent.ConcurrentHashMap<Int, TdApi.QuickReplyShortcut>()
    @Volatile private var order = IntArray(0)
    private val shortcutMessages = java.util.concurrent.ConcurrentHashMap<Int, List<TdApi.QuickReplyMessage>>()
    private val topics = java.util.concurrent.ConcurrentHashMap<Pair<Long, Long>, TdApi.DirectMessagesChatTopic>()
    private val defaults = java.util.concurrent.ConcurrentHashMap<Boolean, TdApi.Background>()

    fun onUpdate(u: TdApi.Object) {
        when (u) {
            is TdApi.UpdateAvailableMessageEffects -> effectIds = u.reactionEffectIds + u.stickerEffectIds
            is TdApi.UpdateEmojiChatThemes -> themes = u.chatThemes.orEmpty().toList()
            is TdApi.UpdateAccentColors -> { accents = u.colors.orEmpty().toList(); accentChoices = u.availableAccentColorIds ?: IntArray(0) }
            is TdApi.UpdateProfileAccentColors -> profileAccents = u.colors.orEmpty().toList()
            is TdApi.UpdateAttachmentMenuBots -> attachBots = u.bots.orEmpty().toList()
            is TdApi.UpdateQuickReplyShortcut -> shortcuts[u.shortcut.id] = u.shortcut
            is TdApi.UpdateQuickReplyShortcuts -> { order = u.shortcutIds; shortcuts.keys.retainAll(u.shortcutIds.toSet()) }
            is TdApi.UpdateQuickReplyShortcutDeleted -> { shortcuts.remove(u.shortcutId); shortcutMessages.remove(u.shortcutId) }
            is TdApi.UpdateQuickReplyShortcutMessages -> shortcutMessages[u.shortcutId] = u.messages.orEmpty().toList()
            is TdApi.UpdateDirectMessagesChatTopic -> topics[u.topic.chatId to u.topic.id] = u.topic
            is TdApi.UpdateDefaultBackground -> u.background.let { if (it == null) defaults.remove(u.forDarkTheme) else defaults[u.forDarkTheme] = it }
            is TdApi.UpdateChatTheme -> store.chatOf(u.chatId)?.theme = u.theme
            is TdApi.UpdateChatBackground -> store.chatOf(u.chatId)?.background = u.background
            is TdApi.UpdateChatEmojiStatus -> store.chatOf(u.chatId)?.emojiStatus = u.emojiStatus
            else -> return
        }
        changed()
    }

    // ---- effects

    private val effectCache = java.util.concurrent.ConcurrentHashMap<Long, TdApi.MessageEffect>()
    suspend fun effect(id: Long): TdApi.MessageEffect? = effectCache[id] ?: (call(TdApi.GetMessageEffect(id)) as? TdApi.MessageEffect)?.also { effectCache[id] = it }
    /** The effects offered to send, the ones that need Premium left out unless the account has it. */
    suspend fun effects(): List<TdApi.MessageEffect> {
        val premium = me()?.isPremium == true
        return effectIds.asSequence().take(40).toList().mapNotNull { effect(it) }.filter { premium || !it.isPremium }
    }

    /** The animation an effect plays. */
    fun animationOf(e: TdApi.MessageEffect): TgSticker? = when (val t = e.type) {
        is TdApi.MessageEffectTypeEmojiReaction -> sticker(t.effectAnimation)
        is TdApi.MessageEffectTypePremiumSticker -> sticker(t.sticker)
        else -> null
    }

    fun sticker(x: TdApi.Sticker?): TgSticker? = x?.let { s ->
        store.fileOfTd(s.sticker)?.let { f -> TgSticker(s.sticker.id, s.setId, s.emoji.orEmpty(), f, store.fileOfTd(s.thumbnail?.file), s.format !is TdApi.StickerFormatWebp, s.width, s.height, s.format is TdApi.StickerFormatTgs) }
    }

    private suspend fun me(): TdApi.User? = store.userOf(store.meId()) ?: call(TdApi.GetMe()) as? TdApi.User

    // ---- themes and backgrounds of a chat

    /** The settings of the theme of [chatId] for a dark or a light page, or null. */
    fun themeOf(chatId: Long, dark: Boolean): TdApi.ThemeSettings? {
        val name = (store.chatOf(chatId)?.theme as? TdApi.ChatThemeEmoji)?.name ?: return null
        return themes.firstOrNull { it.name == name }?.let { if (dark) it.darkSettings else it.lightSettings }
    }
    fun themeName(chatId: Long): String? = (store.chatOf(chatId)?.theme as? TdApi.ChatThemeEmoji)?.name
    suspend fun setTheme(chatId: Long, name: String?): TgError? = done(TdApi.SetChatTheme(chatId, name?.let(TdApi::InputChatThemeEmoji)))

    fun chatBackground(chatId: Long): TdApi.ChatBackground? = store.chatOf(chatId)?.background
    fun defaultBackground(dark: Boolean): TdApi.Background? = defaults[dark]
    suspend fun backgrounds(dark: Boolean): List<TdApi.Background> = (call(TdApi.GetInstalledBackgrounds(dark)) as? TdApi.Backgrounds)?.backgrounds?.toList().orEmpty()
    /** [forBoth] shows it to the other person of a private chat too: Premium. */
    suspend fun setBackground(chatId: Long, b: TdApi.Background, forBoth: Boolean = false): TgError? = done(TdApi.SetChatBackground(chatId, TdApi.InputBackgroundRemote(b.id), b.type, 0, !forBoth))
    suspend fun removeBackground(chatId: Long): TgError? = done(TdApi.DeleteChatBackground(chatId, false))
    /** The background of every chat that has none of its own (null takes it away). */
    suspend fun setDefault(b: TdApi.Background?, dark: Boolean): TgError? =
        done(if (b == null) TdApi.DeleteDefaultBackground(dark) else TdApi.SetDefaultBackground(TdApi.InputBackgroundRemote(b.id), b.type, dark))
    fun file(f: TdApi.File?): TgFile? = f?.let(store::fileOfTd)

    // ---- Business

    suspend fun business(userId: Long): TdApi.BusinessInfo? = (call(TdApi.GetUserFullInfo(userId)) as? TdApi.UserFullInfo)?.businessInfo
    suspend fun myBusiness(): TdApi.BusinessInfo? = me()?.let { business(it.id) }

    /** [intervals] as minutes of the week; empty takes the hours away. */
    suspend fun setHours(intervals: List<Pair<Int, Int>>, zone: String = java.util.TimeZone.getDefault().id): TgError? = done(
        TdApi.SetBusinessOpeningHours(if (intervals.isEmpty()) null else TdApi.BusinessOpeningHours(zone, intervals.map { TdApi.BusinessOpeningHoursInterval(it.first, it.second) }.toTypedArray())),
    )
    suspend fun setLocation(address: String): TgError? = done(TdApi.SetBusinessLocation(address.trim().takeIf { it.isNotEmpty() }?.let { TdApi.BusinessLocation(null, it.take(96)) }))
    suspend fun setStartPage(title: String, message: String): TgError? = done(
        TdApi.SetBusinessStartPage(if (title.isBlank() && message.isBlank()) null else TdApi.InputBusinessStartPage(title.trim().take(32), message.trim().take(70), null)),
    )
    private fun everyone() = TdApi.BusinessRecipients(LongArray(0), LongArray(0), true, true, true, true, false)
    /** The greeting is the quick reply [shortcutId]; 0 switches it off. */
    suspend fun setGreeting(shortcutId: Int, days: Int = 7): TgError? =
        done(TdApi.SetBusinessGreetingMessageSettings(if (shortcutId == 0) null else TdApi.BusinessGreetingMessageSettings(shortcutId, everyone(), days)))
    /** The away message: always, or only outside the opening hours. 0 switches it off. */
    suspend fun setAway(shortcutId: Int, outsideHours: Boolean): TgError? = done(
        TdApi.SetBusinessAwayMessageSettings(
            if (shortcutId == 0) null else TdApi.BusinessAwayMessageSettings(shortcutId, everyone(), if (outsideHours) TdApi.BusinessAwayMessageScheduleOutsideOfOpeningHours() else TdApi.BusinessAwayMessageScheduleAlways(), false),
        ),
    )

    suspend fun chatLinks(): TgAnswer<List<TdApi.BusinessChatLink>> = when (val r = call(TdApi.GetBusinessChatLinks())) {
        is TdApi.BusinessChatLinks -> TgAnswer(r.links.orEmpty().toList(), null)
        else -> TgAnswer(null, (r as? TdApi.Error)?.let(TgErrors::of))
    }
    suspend fun createLink(title: String, text: String): TgError? = done(TdApi.CreateBusinessChatLink(TdApi.InputBusinessChatLink(TdApi.FormattedText(text.trim(), emptyArray()), title.trim())))
    suspend fun deleteLink(link: String): TgError? = done(TdApi.DeleteBusinessChatLink(link))

    suspend fun connectedBot(): TdApi.BusinessConnectedBot? = (call(TdApi.GetBusinessConnectedBot()) as? TdApi.BusinessConnectedBotInfo)?.bot
    suspend fun nameOfBot(userId: Long): String = (store.userOf(userId) ?: call(TdApi.GetUser(userId)) as? TdApi.User)?.let { it.usernames?.editableUsername?.let { n -> "@$n" } ?: it.firstName }.orEmpty()
    /** Connects the bot named [username] to the account: it reads the new private chats and, with [reply], answers them. */
    suspend fun connectBot(username: String, reply: Boolean): TgError? {
        val found = call(TdApi.SearchPublicChat(username.trim().removePrefix("@")))
        val id = ((found as? TdApi.Chat)?.type as? TdApi.ChatTypePrivate)?.userId ?: return (found as? TdApi.Error)?.let(TgErrors::of) ?: TgError.BadLink
        val rights = TdApi.BusinessBotRights().apply { canReply = reply; canReadMessages = reply }
        return done(TdApi.SetBusinessConnectedBot(TdApi.BusinessConnectedBot(id, everyone(), rights)))
    }
    suspend fun disconnectBot(userId: Long): TgError? = done(TdApi.DeleteBusinessConnectedBot(userId))

    // ---- quick replies

    suspend fun loadQuickReplies(): TgError? = done(TdApi.LoadQuickReplyShortcuts()).takeIf { (it as? TgError.Rejected)?.code != 404 }
    fun quickReplies(): List<TdApi.QuickReplyShortcut> = order.toList().mapNotNull { shortcuts[it] } + shortcuts.values.filter { it.id !in order }.sortedBy { it.name }
    suspend fun loadReply(id: Int) { call(TdApi.LoadQuickReplyShortcutMessages(id)) }
    fun replyMessages(id: Int): List<TdApi.QuickReplyMessage> = shortcutMessages[id] ?: listOfNotNull(shortcuts[id]?.firstMessage)
    /** Adds a text to the quick reply [name], made when there is none. */
    suspend fun addReply(name: String, text: String): TgError? {
        val n = name.trim().removePrefix("/").take(32)
        val t = text.trim()
        if (n.isEmpty() || t.isEmpty()) return TgError.Other
        return done(TdApi.AddQuickReplyShortcutMessage(n, 0, TdApi.InputMessageText(TdApi.FormattedText(t, emptyArray()), null, false)))
    }
    suspend fun renameReply(id: Int, name: String): TgError? = done(TdApi.SetQuickReplyShortcutName(id, name.trim().removePrefix("/").take(32)))
    suspend fun deleteReply(id: Int): TgError? = done(TdApi.DeleteQuickReplyShortcut(id))
    suspend fun sendReply(chatId: Long, id: Int): TgError? = done(TdApi.SendQuickReplyShortcutMessages(chatId, id, 0))

    // ---- direct messages of channels

    /** The chat of direct messages of a channel (0 for none) and whether the person runs it. */
    suspend fun directChat(channelId: Long): Pair<Long, Boolean> {
        val type = store.chatOf(channelId)?.type as? TdApi.ChatTypeSupergroup ?: return 0L to false
        val id = (call(TdApi.GetSupergroupFullInfo(type.supergroupId)) as? TdApi.SupergroupFullInfo)?.directMessagesChatId ?: 0
        if (id == 0L) return 0L to false
        val chat = store.chatOf(id) ?: (call(TdApi.GetChat(id)) as? TdApi.Chat)?.also(store::knowChat)
        val group = (chat?.type as? TdApi.ChatTypeSupergroup)?.let { store.supergroupOf(it.supergroupId) ?: call(TdApi.GetSupergroup(it.supergroupId)) as? TdApi.Supergroup }
        return id to (group?.isAdministeredDirectMessagesGroup == true)
    }
    suspend fun setDirect(channelId: Long, on: Boolean): TgError? = done(TdApi.SetChatDirectMessagesGroup(channelId, on, 0))
    suspend fun loadTopics(chatId: Long) { call(TdApi.LoadDirectMessagesChatTopics(chatId, 50)) }
    fun topics(chatId: Long): List<TdApi.DirectMessagesChatTopic> = topics.values.filter { it.chatId == chatId && it.order != 0L }.sortedByDescending { it.order }
    suspend fun topicName(sender: TdApi.MessageSender): String = when (sender) {
        is TdApi.MessageSenderUser -> (store.userOf(sender.userId) ?: (call(TdApi.GetUser(sender.userId)) as? TdApi.User)?.also(store::knowUser))?.let { listOf(it.firstName, it.lastName).joinToString(" ").trim() }.orEmpty()
        is TdApi.MessageSenderChat -> store.chatOf(sender.chatId)?.title.orEmpty()
        else -> ""
    }
    suspend fun topicHistory(chatId: Long, topic: Long): List<TdApi.Message> =
        (call(TdApi.GetDirectMessagesChatTopicHistory(chatId, topic, 0, 0, 30)) as? TdApi.Messages)?.messages?.filterNotNull()?.reversed().orEmpty()
    suspend fun answer(chatId: Long, topic: Long, text: String): TgError? =
        done(TdApi.SendMessage(chatId, TdApi.MessageTopicDirectMessages(topic), null, null, null, TdApi.InputMessageText(TdApi.FormattedText(text.trim(), emptyArray()), null, true)))

    // ---- bots in the attach menu

    fun menuBots(): List<TdApi.AttachmentMenuBot> = attachBots.filter { it.isAdded && it.showInAttachmentMenu }
    /** The bot as one of the attach menu, or null when it is not one. */
    suspend fun menuBot(botId: Long): TdApi.AttachmentMenuBot? = attachBots.firstOrNull { it.botUserId == botId } ?: call(TdApi.GetAttachmentMenuBot(botId)) as? TdApi.AttachmentMenuBot
    suspend fun addMenuBot(botId: Long, on: Boolean): TgError? = done(TdApi.ToggleBotIsAddedToAttachmentMenu(botId, on, on))

    // ---- colours and emoji status

    /** The colour of a name for the id Telegram gives it: the seven built in, or one the server sent. */
    fun colorOf(id: Int, dark: Boolean): Int {
        val own = accents.firstOrNull { it.id == id }
        val server = own?.let { (if (dark) it.darkThemeColors else it.lightThemeColors)?.firstOrNull() }
        return server ?: BUILT_IN[(own?.builtInAccentColorId ?: id).mod(BUILT_IN.size)]
    }
    fun nameColors(): List<Int> = accentChoices.toList().ifEmpty { BUILT_IN.indices.toList() }
    suspend fun setNameColor(id: Int): TgError? = done(TdApi.SetAccentColor(id, me()?.backgroundCustomEmojiId ?: 0))
    suspend fun setProfileColor(id: Int): TgError? = done(TdApi.SetProfileAccentColor(id, if (id < 0) 0 else me()?.profileBackgroundCustomEmojiId ?: 0))

    suspend fun colorEmojis(): List<Long> = (call(TdApi.GetDefaultBackgroundCustomEmojiStickers()) as? TdApi.Stickers)?.stickers.orEmpty()
        .mapNotNull { (it.fullType as? TdApi.StickerFullTypeCustomEmoji)?.customEmojiId }.take(48)
    /** The emoji drawn behind the colour of the name, or of the profile ([id] 0 takes it away). */
    suspend fun setColorEmoji(id: Long, profile: Boolean): TgError? {
        val me = me() ?: return TgError.Other
        return done(if (profile) TdApi.SetProfileAccentColor(me.profileAccentColorId, id) else TdApi.SetAccentColor(me.accentColorId, id))
    }
    suspend fun premiumUser(userId: Long): Boolean = (store.userOf(userId) ?: call(TdApi.GetUser(userId)) as? TdApi.User)?.isPremium == true
    suspend fun animatedPhoto(userId: Long): TgFile? = (call(TdApi.GetUserFullInfo(userId)) as? TdApi.UserFullInfo)?.photo?.animation?.file?.let(store::fileOfTd)
    suspend fun setAnimatedPhoto(path: String): TgError? = done(TdApi.SetProfilePhoto(TdApi.InputChatPhotoAnimation(TdApi.InputFileLocal(path), 0.0), false))
    fun statusOf(userId: Long): Long = (store.userOf(userId)?.emojiStatus?.type as? TdApi.EmojiStatusTypeCustomEmoji)?.customEmojiId ?: 0
    fun chatStatus(chatId: Long): Long = store.chatOf(chatId)?.let { c ->
        (c.type as? TdApi.ChatTypePrivate)?.let { statusOf(it.userId) } ?: (c.emojiStatus?.type as? TdApi.EmojiStatusTypeCustomEmoji)?.customEmojiId
    } ?: 0
    suspend fun statusChoices(): List<Long> {
        val recent = (call(TdApi.GetRecentEmojiStatuses()) as? TdApi.EmojiStatuses)?.emojiStatuses.orEmpty().mapNotNull { (it.type as? TdApi.EmojiStatusTypeCustomEmoji)?.customEmojiId }
        val themed = (call(TdApi.GetThemedEmojiStatuses()) as? TdApi.EmojiStatusCustomEmojis)?.customEmojiIds?.toList().orEmpty()
        val common = (call(TdApi.GetDefaultEmojiStatuses()) as? TdApi.EmojiStatusCustomEmojis)?.customEmojiIds?.toList().orEmpty()
        return (recent + themed + common).distinct().take(48)
    }
    /** 0 takes the status away. */
    suspend fun setStatus(id: Long): TgError? = done(TdApi.SetEmojiStatus(if (id == 0L) null else TdApi.EmojiStatus(TdApi.EmojiStatusTypeCustomEmoji(id), 0)))

    // ---- public posts

    /** Posts of public channels with these words, or this tag. Telegram may ask for Premium: the error says so. No stars are ever spent. */
    suspend fun publicPosts(query: String): TgAnswer<List<Pair<Long, TdApi.Message>>> {
        val q = query.trim()
        val r = call(if (isTag(q)) TdApi.SearchPublicMessagesByTag(q, "", 30) else TdApi.SearchPublicPosts(q, "", 30, 0))
        if (r is TdApi.Error) return TgAnswer(null, TgErrors.of(r))
        if ((r as? TdApi.FoundPublicPosts)?.areLimitsExceeded == true) return TgAnswer(null, TgError.NeedsPremium)
        val list = (r as? TdApi.FoundPublicPosts)?.messages ?: (r as? TdApi.FoundMessages)?.messages
        return TgAnswer(list?.filterNotNull().orEmpty().map { it.chatId to it }, null)
    }
    suspend fun titleOf(chatId: Long): String = (store.chatOf(chatId) ?: (call(TdApi.GetChat(chatId)) as? TdApi.Chat)?.also(store::knowChat))?.title.orEmpty()

    private companion object {
        val BUILT_IN = intArrayOf(0xFFCC5049.toInt(), 0xFFD67722.toInt(), 0xFF955CDB.toInt(), 0xFF40A920.toInt(), 0xFF309EBA.toInt(), 0xFF368AD1.toInt(), 0xFFC7508B.toInt())
    }
}
