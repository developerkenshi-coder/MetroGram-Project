package com.metrowin.metrogram.telegram

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.drinkless.tdlib.TdApi

/** One source chat inside the Saved messages; [chatId] 0 is for notes of the person or a hidden author ([mine] tells which). */
data class TgSavedTopic(val id: Long, val chatId: Long, val mine: Boolean, val pinned: Boolean, val order: Long, val last: TdApi.Message?)

/** A tag (a reaction) used in the Saved messages: [tag] is what a search asks for. */
data class TgSavedTag(val tag: TdApi.ReactionType, val emoji: String, val label: String, val count: Int)

/** The bar Telegram asks to show above a chat with a stranger. */
data class TgBar(val add: Boolean, val block: Boolean, val report: Boolean, val share: Boolean, val userId: Long)

/** One piece of an article: words of a [kind] (0 plain, 1 title, 2 heading, 3 quiet, 4 quoted) or a picture. */
data class TgBlock(val kind: Int, val text: String, val photo: TgMedia.Photo? = null, val spans: List<TgSpan> = emptyList())

/** The words of a rich text and its marks: the styles, the links and the custom emoji (their plain emoji stands in the words). */
internal fun styled(t: TdApi.RichText?): Pair<String, List<TgSpan>> {
    val out = StringBuilder()
    val spans = ArrayList<TgSpan>()
    fun walk(t: TdApi.RichText?) {
        val from = out.length
        var style: TgStyle? = null
        var target: TgTarget? = null
        fun link(url: String?) { url?.takeIf { it.isNotBlank() }?.let { style = TgStyle.Link; target = TgTarget.Url(it) } }
        when (t) {
            is TdApi.RichTextPlain -> out.append(t.text.orEmpty())
            is TdApi.RichTexts -> t.texts.orEmpty().forEach { walk(it) }
            null -> {}
            is TdApi.RichTextCustomEmoji -> { out.append(t.alternativeText.orEmpty()); style = TgStyle.Emoji; target = TgTarget.Emoji(t.customEmojiId) }
            is TdApi.RichTextMathematicalExpression -> out.append(t.expression.orEmpty())
            else -> {
                when (t) {
                    is TdApi.RichTextBold, is TdApi.RichTextMarked -> style = TgStyle.Bold
                    is TdApi.RichTextItalic -> style = TgStyle.Italic
                    is TdApi.RichTextUnderline -> style = TgStyle.Underline
                    is TdApi.RichTextStrikethrough -> style = TgStyle.Strike
                    is TdApi.RichTextFixed -> style = TgStyle.Code
                    is TdApi.RichTextUrl -> link(t.url)
                    is TdApi.RichTextAnchorLink -> link(t.url)
                    is TdApi.RichTextEmailAddress -> link("mailto:" + t.emailAddress)
                    is TdApi.RichTextMention -> link("https://t.me/" + t.username)
                }
                // Every other one wraps a text or carries none (icons, anchors).
                val inner = runCatching { t.javaClass.getField("text").get(t) }.getOrNull()
                if (inner is TdApi.RichText) walk(inner) else out.append(inner as? String ?: "")
            }
        }
        val s = style
        if (s != null && out.length > from) spans.add(TgSpan(from, out.length, s, target))
    }
    walk(t)
    return out.toString() to spans
}

/** The words of a rich text, without their marks. */
internal fun flat(t: TdApi.RichText?): String = styled(t).first

internal fun blocksOf(list: Array<TdApi.PageBlock>?, file: (TdApi.File?) -> TgFile?): List<TgBlock> {
    fun words(kind: Int, t: TdApi.RichText?) = styled(t).let { (text, spans) -> if (text.isBlank()) emptyList() else listOf(TgBlock(kind, text, spans = spans)) }
    return list.orEmpty().flatMap { b ->
        when (b) {
            is TdApi.PageBlockTitle -> words(1, b.title)
            is TdApi.PageBlockSubtitle -> words(3, b.subtitle)
            is TdApi.PageBlockHeader -> words(2, b.header)
            is TdApi.PageBlockSubheader -> words(2, b.subheader)
            is TdApi.PageBlockSectionHeading -> words(2, b.text)
            is TdApi.PageBlockKicker -> words(3, b.kicker)
            is TdApi.PageBlockParagraph -> words(0, b.text)
            is TdApi.PageBlockPreformatted -> words(4, b.text)
            is TdApi.PageBlockFooter -> words(3, b.footer)
            is TdApi.PageBlockPullQuote -> words(4, b.text)
            is TdApi.PageBlockBlockQuote -> blocksOf(b.blocks, file).map { it.copy(kind = 4) }
            is TdApi.PageBlockExpandableBlockQuote -> blocksOf(b.blocks, file).map { it.copy(kind = 4) }
            is TdApi.PageBlockThinking -> words(3, b.text)
            is TdApi.PageBlockMathematicalExpression -> words(4, TdApi.RichTextPlain(b.expression.orEmpty()))
            is TdApi.PageBlockTable -> words(3, b.caption) + words(0, TdApi.RichTextPlain(b.cells.orEmpty().joinToString("\n") { row -> row.joinToString(" | ") { flat(it.text) } }))
            is TdApi.PageBlockChatLink -> words(0, TdApi.RichTextUrl(TdApi.RichTextPlain(b.title.orEmpty()), "https://t.me/" + b.username, false))
            is TdApi.PageBlockEmbedded -> words(0, b.url?.takeIf { it.isNotBlank() }?.let { TdApi.RichTextUrl(TdApi.RichTextPlain(it), it, false) }) + words(3, b.caption?.text)
            is TdApi.PageBlockVideo -> words(3, b.caption?.text)
            is TdApi.PageBlockAnimation -> words(3, b.caption?.text)
            is TdApi.PageBlockDocument -> words(3, b.caption?.text)
            is TdApi.PageBlockAudio -> words(3, b.caption?.text)
            is TdApi.PageBlockList -> b.items.orEmpty().flatMap { i ->
                blocksOf(i.blocks, file).mapIndexed { n, x -> if (n == 0 && x.photo == null) {
                        val mark = i.label.orEmpty().ifBlank { "•" } + " "
                        x.copy(text = mark + x.text, spans = x.spans.map { it.copy(start = it.start + mark.length, end = it.end + mark.length) })
                    } else x }
            }
            is TdApi.PageBlockDetails -> words(2, b.header) + blocksOf(b.blocks, file)
            is TdApi.PageBlockCover -> blocksOf(arrayOf(b.cover), file)
            is TdApi.PageBlockCollage -> blocksOf(b.blocks, file)
            is TdApi.PageBlockSlideshow -> blocksOf(b.blocks, file)
            is TdApi.PageBlockPhoto -> listOfNotNull(photoOf(b.photo, file)?.let { TgBlock(0, "", it) }) + words(3, b.caption?.text)
            else -> emptyList()
        }
    }
}

/** Small things of Telegram that have no home of their own. Each call writes or reads what Telegram has; nothing is kept but the list of saved topics. */
class TgExtra(private val store: TgStore) {
    private suspend fun call(f: TdApi.Function<*>) = store.callTd(f)
    private suspend fun done(f: TdApi.Function<*>): TgError? = (call(f) as? TdApi.Error)?.let(TgErrors::of)
    private fun <T> reply(r: TdApi.Object, value: (TdApi.Object) -> T?): TgAnswer<T> = if (r is TdApi.Error) TgAnswer(null, TgErrors.of(r)) else TgAnswer(value(r), null)

    // ---- defaults and privacy of the account

    suspend fun defaultAutoDelete(): TgAnswer<Int> = reply(call(TdApi.GetDefaultMessageAutoDeleteTime())) { (it as? TdApi.MessageAutoDeleteTime)?.time }
    suspend fun setDefaultAutoDelete(seconds: Int): TgError? = done(TdApi.SetDefaultMessageAutoDeleteTime(TdApi.MessageAutoDeleteTime(seconds)))

    suspend fun showReadDate(): TgAnswer<Boolean> = reply(call(TdApi.GetReadDatePrivacySettings())) { (it as? TdApi.ReadDatePrivacySettings)?.showReadDate }
    suspend fun setShowReadDate(on: Boolean): TgError? = done(TdApi.SetReadDatePrivacySettings(TdApi.ReadDatePrivacySettings(on)))

    suspend fun newChats(): TgAnswer<TdApi.NewChatPrivacySettings> = reply(call(TdApi.GetNewChatPrivacySettings())) { it as? TdApi.NewChatPrivacySettings }

    /** Everybody may write, or only contacts and Premium users (Telegram may refuse without Premium). */
    suspend fun setUnknownMayWrite(on: Boolean, now: TdApi.NewChatPrivacySettings): TgError? =
        done(TdApi.SetNewChatPrivacySettings(TdApi.NewChatPrivacySettings(on, now.incomingPaidMessageStarCount)))

    /** What strangers pay in stars to write (0: free). Premium only; Telegram checks who may ask and how much. */
    suspend fun setMessagePrice(stars: Long, now: TdApi.NewChatPrivacySettings): TgError? =
        done(TdApi.SetNewChatPrivacySettings(TdApi.NewChatPrivacySettings(now.allowNewChatsFromUnknownUsers, stars.coerceAtLeast(0))))

    // ---- login e-mail and password recovery

    suspend fun setLoginEmail(email: String): TgError? = done(TdApi.SetLoginEmailAddress(email.trim()))
    suspend fun checkLoginEmail(code: String): TgError? = done(TdApi.CheckLoginEmailAddressCode(TdApi.EmailAddressAuthenticationCode(code.trim())))

    /** Sends a code to the recovery address; the answer is the address with stars. */
    suspend fun requestRecovery(): TgAnswer<String> = reply(call(TdApi.RequestPasswordRecovery())) { (it as? TdApi.EmailAddressAuthenticationCodeInfo)?.emailAddressPattern }
    suspend fun recover(code: String, new: String, hint: String): TgError? = done(TdApi.RecoverPassword(code.trim(), new, hint))

    /** Asks to drop a forgotten password: at once, or in some days (then the answer is the date). */
    suspend fun resetPassword(): TgAnswer<Int> = reply(call(TdApi.ResetPassword())) {
        when (it) { is TdApi.ResetPasswordResultPending -> it.pendingResetDate; is TdApi.ResetPasswordResultDeclined -> -it.retryDate; else -> 0 }
    }
    suspend fun cancelReset(): TgError? = done(TdApi.CancelPasswordReset())

    // ---- sounds, profile, support, contacts, members, forums

    suspend fun addSound(path: String): TgError? = done(TdApi.AddSavedNotificationSound(TdApi.InputFileLocal(path)))

    /** The chats (public channels of the person) that may stand on the profile. */
    suspend fun personalChats(): TgAnswer<List<Pair<Long, String>>> {
        val r = call(TdApi.GetSuitablePersonalChats())
        if (r is TdApi.Error) return TgAnswer(null, TgErrors.of(r))
        val ids = (r as? TdApi.Chats)?.chatIds ?: LongArray(0)
        return TgAnswer(ids.map { id -> id to (store.chatOf(id) ?: (call(TdApi.GetChat(id)) as? TdApi.Chat)?.also(store::knowChat))?.title.orEmpty() }, null)
    }
    /** 0 takes the channel off the profile. */
    suspend fun setPersonalChat(chatId: Long): TgError? = done(TdApi.SetPersonalChat(chatId))

    /** The chat with the support of Telegram, or null. */
    suspend fun supportChat(): Long? = (call(TdApi.GetSupportUser()).also(store::failed) as? TdApi.User)?.let { store.knowUser(it); store.privateChat(it.id) }

    suspend fun suggestBirthdate(userId: Long, day: Int, month: Int, year: Int): TgError? =
        if (day !in 1..31 || month !in 1..12 || (year != 0 && year !in 1900..2100)) TgError.Other else done(TdApi.SuggestUserBirthdate(userId, TdApi.Birthdate(day, month, year)))

    suspend fun suggestPhoto(userId: Long, path: String): TgError? = done(TdApi.SuggestUserProfilePhoto(userId, TdApi.InputChatPhotoStatic(TdApi.InputFileLocal(path))))

    /** The custom tag of a member (empty takes it away). */
    suspend fun setMemberTag(chatId: Long, userId: Long, tag: String): TgError? = done(TdApi.SetChatMemberTag(chatId, userId, tag.trim().take(TAG_MAX)))

    fun viewsAsTopics(chatId: Long): Boolean = store.chatOf(chatId)?.viewAsTopics == true
    suspend fun setViewAsTopics(chatId: Long, on: Boolean): TgError? = done(TdApi.ToggleChatViewAsTopics(chatId, on))

    // ---- music on the profile

    suspend fun addProfileMusic(fileId: Int, duration: Int, title: String, performer: String): TgError? =
        done(TdApi.AddProfileAudio(TdApi.InputAudio(TdApi.InputFileId(fileId), null, duration, title, performer)))
    suspend fun removeProfileMusic(fileId: Int): TgError? = done(TdApi.RemoveProfileAudio(fileId))
    suspend fun profileMusic(): TgAnswer<List<TdApi.Audio>> {
        val me = store.meId().takeIf { it != 0L } ?: (call(TdApi.GetMe()) as? TdApi.User)?.id ?: 0
        return reply(call(TdApi.GetUserProfileAudios(me, 0, PAGE))) { (it as? TdApi.Audios)?.audios?.toList() }
    }

    // ---- own sticker packs (static pictures)

    suspend fun ownPacks(): TgAnswer<List<TdApi.StickerSetInfo>> = reply(call(TdApi.GetOwnedStickerSets(0, PAGE))) { (it as? TdApi.StickerSets)?.sets?.toList() }
    suspend fun pack(id: Long): List<TdApi.Sticker> = (call(TdApi.GetStickerSet(id)) as? TdApi.StickerSet)?.stickers?.toList().orEmpty()

    private fun newSticker(path: String, emoji: String) = TdApi.NewSticker(TdApi.InputFileLocal(path), TdApi.StickerFormatWebp(), emoji.trim().ifEmpty { "🙂" }, null, emptyArray())
    private fun myId() = store.meId()

    /** A new public pack with its first picture; Telegram proposes the short name of its link. */
    suspend fun createPack(title: String, path: String, emoji: String): TgError? {
        val t = title.trim().take(64)
        if (t.isEmpty()) return TgError.Other
        val name = call(TdApi.GetSuggestedStickerSetName(t)).let { (it as? TdApi.Text)?.text ?: return (it as? TdApi.Error)?.let(TgErrors::of) ?: TgError.Other }
        return done(TdApi.CreateNewStickerSet(myId(), t, name, TdApi.StickerTypeRegular(), false, arrayOf(newSticker(path, emoji)), "MetroGram"))
    }
    suspend fun addToPack(name: String, path: String, emoji: String): TgError? = done(TdApi.AddStickerToSet(myId(), name, newSticker(path, emoji)))
    suspend fun removeFromPack(fileId: Int): TgError? = done(TdApi.RemoveStickerFromSet(TdApi.InputFileId(fileId)))

    // ---- instant view

    /** The article of a page as blocks of words and pictures, or null when Telegram has none. */
    suspend fun instantView(url: String): List<TgBlock>? = (call(TdApi.GetWebPageInstantView(url, false)).also(store::failed) as? TdApi.WebPageInstantView)
        ?.let { v -> blocksOf(v.blocks) { store.fileOfTd(it) } }

    // ---- the mini app of a bot

    fun hasApp(botUserId: Long): Boolean = (store.userOf(botUserId)?.type as? TdApi.UserTypeBot)?.hasMainWebApp == true

    /** The address of the main mini app of a bot (it carries the proof of who the person is to that bot), or null. */
    suspend fun mainApp(chatId: Long, botUserId: Long): String? =
        (call(TdApi.GetMainWebApp(chatId, botUserId, "", TdApi.WebAppOpenParameters(null, "MetroGram", TdApi.WebAppOpenModeFullSize()))).also(store::failed) as? TdApi.MainWebApp)?.url?.url

    // ---- the bar above a chat with a stranger

    fun bar(chatId: Long): TgBar? {
        val c = store.chatOf(chatId) ?: return null
        val user = (c.type as? TdApi.ChatTypePrivate)?.userId ?: return null
        return when (c.actionBar) {
            is TdApi.ChatActionBarReportSpam -> TgBar(add = false, block = true, report = true, share = false, userId = user)
            is TdApi.ChatActionBarReportAddBlock -> TgBar(add = true, block = true, report = true, share = false, userId = user)
            is TdApi.ChatActionBarAddContact -> TgBar(add = true, block = false, report = false, share = false, userId = user)
            is TdApi.ChatActionBarSharePhoneNumber -> TgBar(add = false, block = false, report = false, share = true, userId = user)
            else -> null
        }
    }

    suspend fun addContact(userId: Long): TgError? {
        val u = store.userOf(userId) ?: (call(TdApi.GetUser(userId)) as? TdApi.User) ?: return TgError.Other
        return done(TdApi.AddContact(userId, TdApi.ImportedContact(u.phoneNumber.orEmpty(), u.firstName.orEmpty(), u.lastName.orEmpty(), null), false))
    }
    suspend fun sharePhone(userId: Long): TgError? = done(TdApi.SharePhoneNumber(userId))
    suspend fun dismissBar(chatId: Long): TgError? = done(TdApi.RemoveChatActionBar(chatId))

    // ---- saved messages: by source, tags, search

    private val topics = HashMap<Long, TgSavedTopic>()
    private val _saved = MutableStateFlow(emptyList<TgSavedTopic>())
    /** The sources of the Saved messages: pinned first, then the newest. Fills as TDLib tells them, after [loadTopics]. */
    val saved: StateFlow<List<TgSavedTopic>> = _saved

    fun onUpdate(u: TdApi.Object) {
        val t = (u as? TdApi.UpdateSavedMessagesTopic)?.topic ?: return
        synchronized(topics) {
            val type = t.type
            if (t.order == 0L) topics.remove(t.id)
            else topics[t.id] = TgSavedTopic(t.id, (type as? TdApi.SavedMessagesTopicTypeSavedFromChat)?.chatId ?: 0, type is TdApi.SavedMessagesTopicTypeMyNotes, t.isPinned, t.order, t.lastMessage)
            _saved.value = topics.values.sortedWith(compareByDescending<TgSavedTopic> { it.pinned }.thenByDescending { it.order })
        }
    }

    /** Asks for the next sources; an error 404 only means there are no more. */
    suspend fun loadTopics() { call(TdApi.LoadSavedMessagesTopics(50)) }

    fun titleOf(chatId: Long): String = store.chatOf(chatId)?.title.orEmpty()

    suspend fun pinTopic(id: Long, on: Boolean): TgError? = done(TdApi.ToggleSavedMessagesTopicIsPinned(id, on))

    suspend fun tags(): List<TgSavedTag> = (call(TdApi.GetSavedMessagesTags(0)) as? TdApi.SavedMessagesTags)?.tags.orEmpty()
        .map { TgSavedTag(it.tag, (it.tag as? TdApi.ReactionTypeEmoji)?.emoji ?: "✦", it.label.orEmpty(), it.count) }

    suspend fun nameTag(tag: TdApi.ReactionType, label: String): TgError? = done(TdApi.SetSavedMessagesTagLabel(tag, label.trim().take(12)))

    /** The messages of one source ([topic] 0: all), of one tag, with the words of [query]; with none of these the newest of the source. */
    suspend fun savedSearch(topic: Long, tag: TdApi.ReactionType?, query: String): TgAnswer<List<TdApi.Message>> {
        val q = query.trim()
        // SearchSavedMessages is for Premium: only a tag (which only Premium has) needs it, words go through the plain search of the chat with oneself.
        val f: TdApi.Function<*> = when {
            tag != null -> TdApi.SearchSavedMessages(topic, tag, q, 0, 0, PAGE)
            q.isEmpty() -> TdApi.GetSavedMessagesTopicHistory(topic, 0, 0, PAGE)
            else -> {
                val me = store.meId()
                call(TdApi.CreatePrivateChat(me, false))
                TdApi.SearchChatMessages(me, if (topic == 0L) null else TdApi.MessageTopicSavedMessages(topic), q, null, 0, 0, PAGE, null)
            }
        }
        return reply(call(f)) { o -> ((o as? TdApi.FoundChatMessages)?.messages ?: (o as? TdApi.Messages)?.messages).orEmpty().filterNotNull() }
    }

    fun preview(m: TdApi.Message?): TgPreview = store.previewMsg(m)

    companion object {
        const val TAG_MAX = 16
        private const val PAGE = 50
    }
}
