package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi

/** The people and groups let through ([allow]) or kept out ([deny]) of one privacy choice, whatever the base choice says. Chat ids: a person has the id of their private chat. */
data class TgExceptions(val allow: List<Long> = emptyList(), val deny: List<Long> = emptyList())

/** What an account does with the pictures and videos that come in: write them to the gallery (a video only up to [maxVideo] bytes). */
data class TgAutosave(val photos: Boolean, val videos: Boolean, val maxVideo: Long)

/** The choice of the account for each kind of chat. */
data class TgAutosaveAll(val private: TgAutosave, val group: TgAutosave, val channel: TgAutosave)

/** A sound of notification kept in the account. */
data class TgSound(val id: Long, val title: String, val seconds: Int)

/**
 * The account beyond the first pages (lot L22): who is let through or kept out of a privacy choice by name, changing the number, the saving of what comes in to the gallery, the sounds
 * of notification kept in the account, the private note and photo of a contact. Each call reads what Telegram has and writes it back with one thing changed.
 */
class TgAccountPlus(private val store: TgStore) {
    private suspend fun call(f: TdApi.Function<*>) = store.callTd(f)
    private suspend fun done(f: TdApi.Function<*>): TgError? = (call(f) as? TdApi.Error)?.let(TgErrors::of)
    private fun <T> reply(r: TdApi.Object, value: (TdApi.Object) -> T?): TgAnswer<T> = if (r is TdApi.Error) TgAnswer(null, TgErrors.of(r)) else TgAnswer(value(r), null)

    // ---- privacy: exceptions by name

    private fun isException(r: TdApi.UserPrivacySettingRule) = r is TdApi.UserPrivacySettingRuleAllowUsers || r is TdApi.UserPrivacySettingRuleAllowChatMembers ||
        r is TdApi.UserPrivacySettingRuleRestrictUsers || r is TdApi.UserPrivacySettingRuleRestrictChatMembers

    suspend fun exceptions(k: TgPrivacy): TgAnswer<TgExceptions> = reply(call(TdApi.GetUserPrivacySettingRules(k.setting()))) { o ->
        val rules = (o as? TdApi.UserPrivacySettingRules)?.rules.orEmpty()
        TgExceptions(
            rules.flatMap { (it as? TdApi.UserPrivacySettingRuleAllowUsers)?.userIds?.toList().orEmpty() + (it as? TdApi.UserPrivacySettingRuleAllowChatMembers)?.chatIds?.toList().orEmpty() }.distinct(),
            rules.flatMap { (it as? TdApi.UserPrivacySettingRuleRestrictUsers)?.userIds?.toList().orEmpty() + (it as? TdApi.UserPrivacySettingRuleRestrictChatMembers)?.chatIds?.toList().orEmpty() }.distinct(),
        )
    }

    /** Puts these exceptions in place of the old ones and keeps the base choice. The ones kept out come first, as Telegram reads them; a name on both lists stays only on the one asked last ([ex] is trusted to have none twice). */
    suspend fun setExceptions(k: TgPrivacy, ex: TgExceptions): TgError? {
        val old = (call(TdApi.GetUserPrivacySettingRules(k.setting())) as? TdApi.UserPrivacySettingRules)?.rules.orEmpty()
        fun users(l: List<Long>) = l.filter { it > 0 }.toLongArray()
        fun chats(l: List<Long>) = l.filter { it < 0 }.toLongArray()
        val rules = buildList<TdApi.UserPrivacySettingRule> {
            if (ex.deny.any { it > 0 }) add(TdApi.UserPrivacySettingRuleRestrictUsers(users(ex.deny)))
            if (ex.deny.any { it < 0 }) add(TdApi.UserPrivacySettingRuleRestrictChatMembers(chats(ex.deny)))
            if (ex.allow.any { it > 0 }) add(TdApi.UserPrivacySettingRuleAllowUsers(users(ex.allow)))
            if (ex.allow.any { it < 0 }) add(TdApi.UserPrivacySettingRuleAllowChatMembers(chats(ex.allow)))
            addAll(old.filterNot(::isException))
        }
        return done(TdApi.SetUserPrivacySettingRules(k.setting(), TdApi.UserPrivacySettingRules(rules.toTypedArray())))
    }

    /** The name to show for an id of [TgExceptions]: the chat, or the person. */
    fun label(id: Long): String = store.chatOf(id)?.title?.takeIf { it.isNotBlank() } ?: store.nameOf(id).takeIf { it.isNotBlank() } ?: id.toString()

    // ---- a new number

    private val settings get() = TdApi.PhoneNumberAuthenticationSettings(false, false, false, false, false, null, emptyArray())

    /** Asks Telegram to send a code to [number], the new number of the account. The answer says how long the code is and how it comes. */
    suspend fun sendPhoneCode(number: String): TgAnswer<TdApi.AuthenticationCodeInfo> =
        reply(call(TdApi.SendPhoneNumberCode(number.trim(), settings, TdApi.PhoneNumberCodeTypeChange()))) { it as? TdApi.AuthenticationCodeInfo }

    suspend fun resendPhoneCode(): TgError? = (call(TdApi.ResendPhoneNumberCode(TdApi.ResendCodeReasonUserRequest())) as? TdApi.Error)?.let(TgErrors::of)

    /** The code that came: the number of the account changes (the other side sees the new one only as the privacy of the number allows). */
    suspend fun checkPhoneCode(code: String): TgError? = done(TdApi.CheckPhoneNumberCode(code.filter { it.isDigit() }))

    // ---- what comes in goes to the gallery

    private fun scopeOf(s: TdApi.ScopeAutosaveSettings?) = TgAutosave(s?.autosavePhotos == true, s?.autosaveVideos == true, s?.maxVideoFileSize ?: DEFAULT_VIDEO)

    suspend fun autosave(): TgAnswer<TgAutosaveAll> = reply(call(TdApi.GetAutosaveSettings())) { o ->
        (o as? TdApi.AutosaveSettings)?.also { store.autosave = it }?.let { TgAutosaveAll(scopeOf(it.privateChatSettings), scopeOf(it.groupSettings), scopeOf(it.channelSettings)) }
    }

    suspend fun setAutosave(kind: TgChatKind, a: TgAutosave): TgError? {
        val scope: TdApi.AutosaveSettingsScope = when (kind) { TgChatKind.Group -> TdApi.AutosaveSettingsScopeGroupChats(); TgChatKind.Channel -> TdApi.AutosaveSettingsScopeChannelChats(); else -> TdApi.AutosaveSettingsScopePrivateChats() }
        val td = TdApi.ScopeAutosaveSettings(a.photos, a.videos, a.maxVideo)
        val e = done(TdApi.SetAutosaveSettings(scope, td))
        if (e == null) store.autosave?.let { s -> when (kind) { TgChatKind.Group -> s.groupSettings = td; TgChatKind.Channel -> s.channelSettings = td; else -> s.privateChatSettings = td } }
        return e
    }

    // ---- sounds of notification kept in the account

    suspend fun sounds(): TgAnswer<List<TgSound>> = reply(call(TdApi.GetSavedNotificationSounds())) { o ->
        (o as? TdApi.NotificationSounds)?.notificationSounds.orEmpty().filterNotNull().map { TgSound(it.id, it.title.orEmpty(), it.duration) }
    }

    suspend fun removeSound(id: Long): TgError? = done(TdApi.RemoveSavedNotificationSound(id))

    /** The sound of one chat: [id] of a kept sound, or 0 for the default of its kind. The rest of the notification settings of the chat stay as they are. */
    suspend fun chatSound(chatId: Long, id: Long): TgError? {
        val n = store.chatOf(chatId)?.notificationSettings ?: return TgError.Other
        return done(TdApi.SetChatNotificationSettings(chatId, TdApi.ChatNotificationSettings(
            n.useDefaultMuteFor, n.muteFor, id == 0L, id, n.useDefaultShowPreview, n.showPreview, n.useDefaultMuteStories, n.muteStories, n.useDefaultStorySound, n.storySoundId,
            n.useDefaultShowStoryPoster, n.showStoryPoster, n.useDefaultDisablePinnedMessageNotifications, n.disablePinnedMessageNotifications, n.useDefaultDisableMentionNotifications, n.disableMentionNotifications,
        )))
    }

    /** The sound set for this chat now, or 0 when it uses the default. */
    fun soundOf(chatId: Long): Long = store.chatOf(chatId)?.notificationSettings?.takeIf { !it.useDefaultSound }?.soundId ?: 0L

    // ---- suggestions of Telegram

    suspend fun hide(a: TdApi.SuggestedAction): TgError? = done(TdApi.HideSuggestedAction(a))

    // ---- a contact only for the person: a note and a photo

    /** The private note of a contact (empty when none). */
    suspend fun note(userId: Long): String = (call(TdApi.GetUserFullInfo(userId)) as? TdApi.UserFullInfo)?.note?.text.orEmpty()

    suspend fun setNote(userId: Long, text: String): TgError? = done(TdApi.SetUserNote(userId, TdApi.FormattedText(text.trim().take(NOTE_MAX), emptyArray())))

    /** A photo that only the person sees for this contact ([path] null takes it away). */
    suspend fun setPersonalPhoto(userId: Long, path: String?): TgError? = done(TdApi.SetUserPersonalProfilePhoto(userId, path?.let { TdApi.InputChatPhotoStatic(TdApi.InputFileLocal(it)) }))

    companion object {
        const val NOTE_MAX = 128
        const val DEFAULT_VIDEO = 50L shl 20
    }
}
