package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi

/** The kinds of chat that Telegram keeps notification settings for. */
enum class TgNotifyScope {
    Private, Group, Channel;

    fun td(): TdApi.NotificationSettingsScope = when (this) {
        Private -> TdApi.NotificationSettingsScopePrivateChats()
        Group -> TdApi.NotificationSettingsScopeGroupChats()
        Channel -> TdApi.NotificationSettingsScopeChannelChats()
    }

    companion object {
        fun of(kind: TgChatKind) = when (kind) { TgChatKind.Group -> Group; TgChatKind.Channel -> Channel; else -> Private }
    }
}

/** A chat whose notifications differ from the default of its kind: [loud] when it is let through while the kind is silenced, [muted] when it is silenced; neither: only the sound or the preview differ. */
data class TgNotifyException(val id: Long, val title: String, val muted: Boolean, val loud: Boolean)

/** Who is told when somebody reacts to a message of the person. */
enum class TgReactionWho { Nobody, Contacts, Everybody }

/**
 * The notification settings of Telegram beyond the one chat (lot L14): per kind of chat (silence for some hours, mentions, pinned messages), the reactions, the chats that differ from the
 * default and an alert for pinned messages of one chat. It keeps nothing: each change reads what Telegram has and sends it back with one field changed.
 */
class TgNotifyTools(private val store: TgStore) {
    private suspend fun call(f: TdApi.Function<*>) = store.callTd(f)
    private suspend fun done(f: TdApi.Function<*>): TgError? = (call(f) as? TdApi.Error)?.let(TgErrors::of)

    suspend fun scope(s: TgNotifyScope): TdApi.ScopeNotificationSettings? = call(TdApi.GetScopeNotificationSettings(s.td())) as? TdApi.ScopeNotificationSettings

    /** Changes one thing of the settings of a kind of chat: [edit] gets what Telegram has now. */
    suspend fun change(s: TgNotifyScope, edit: (TdApi.ScopeNotificationSettings) -> Unit): TgError? {
        val now = scope(s) ?: return TgError.Other
        edit(now)
        return done(TdApi.SetScopeNotificationSettings(s.td(), now))
    }

    /** Silences a whole kind of chat for [hours] (0: sound again). */
    suspend fun muteScope(s: TgNotifyScope, hours: Int): TgError? = change(s) { it.muteFor = hours * 3600 }

    /** What is told of reactions, or null while Telegram did not say yet (it says it once the account is open). */
    fun reactions(): Pair<TgReactionWho, Boolean>? = store.reactionNotes?.let { r ->
        (when (r.messageReactionSource) { is TdApi.ReactionNotificationSourceAll -> TgReactionWho.Everybody; is TdApi.ReactionNotificationSourceContacts -> TgReactionWho.Contacts; else -> TgReactionWho.Nobody }) to r.showPreview
    }

    suspend fun setReactions(who: TgReactionWho, preview: Boolean): TgError? {
        val r = store.reactionNotes ?: return TgError.Other
        val source: TdApi.ReactionNotificationSource = when (who) { TgReactionWho.Nobody -> TdApi.ReactionNotificationSourceNone(); TgReactionWho.Contacts -> TdApi.ReactionNotificationSourceContacts(); TgReactionWho.Everybody -> TdApi.ReactionNotificationSourceAll() }
        return done(TdApi.SetReactionNotificationSettings(TdApi.ReactionNotificationSettings(source, r.storyReactionSource, r.pollVoteSource, r.soundId, preview)))
    }

    /** Every chat whose notifications are set apart from the default, as Telegram lists them. */
    suspend fun exceptions(): TgAnswer<List<TgNotifyException>> {
        val r = call(TdApi.GetChatNotificationSettingsExceptions(null, false))
        if (r is TdApi.Error) return TgAnswer(null, TgErrors.of(r))
        val rows = store.chatRows((r as? TdApi.Chats)?.chatIds)
        return TgAnswer(rows.map { row ->
            val n = store.chatOf(row.id)?.notificationSettings
            val own = n?.takeIf { !it.useDefaultMuteFor }
            TgNotifyException(row.id, row.title, own != null && own.muteFor > 0, own != null && own.muteFor == 0)
        }, null)
    }

    /** Puts one chat back to the default of its kind: sound, preview, silence, mentions and pinned messages. */
    suspend fun reset(chatId: Long): TgError? =
        done(TdApi.SetChatNotificationSettings(chatId, TdApi.ChatNotificationSettings(true, 0, true, 0, true, false, true, false, true, 0, true, false, true, false, true, false)))

    /** Whether a pinned message of this chat makes an alert: the choice of the chat, or the one of its kind. */
    suspend fun pinnedAlerts(chatId: Long): Boolean {
        val c = store.chatOf(chatId) ?: return true
        val n = c.notificationSettings
        if (n != null && !n.useDefaultDisablePinnedMessageNotifications) return !n.disablePinnedMessageNotifications
        val kind = store.chatRows(longArrayOf(chatId)).firstOrNull()?.kind ?: TgChatKind.Private
        return scope(TgNotifyScope.of(kind))?.disablePinnedMessageNotifications != true
    }

    suspend fun setPinnedAlerts(chatId: Long, on: Boolean): TgError? {
        val n = store.chatOf(chatId)?.notificationSettings ?: TdApi.ChatNotificationSettings(true, 0, true, 0, true, false, true, false, true, 0, true, false, true, false, true, false)
        return done(TdApi.SetChatNotificationSettings(chatId, TdApi.ChatNotificationSettings(
            n.useDefaultMuteFor, n.muteFor, n.useDefaultSound, n.soundId, n.useDefaultShowPreview, n.showPreview, n.useDefaultMuteStories, n.muteStories, n.useDefaultStorySound, n.storySoundId,
            n.useDefaultShowStoryPoster, n.showStoryPoster, false, !on, n.useDefaultDisableMentionNotifications, n.disableMentionNotifications,
        )))
    }
}
