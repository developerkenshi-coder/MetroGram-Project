package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi

/** What goes under the name at the head of a chat: the [presence] of a person, or the [members] and how many are [online] of a group or channel. Only what Telegram said. */
data class TgHead(val presence: TgPresence? = null, val members: Int = 0, val online: Int = 0, val channel: Boolean = false)

internal fun TgStore.headOf(chatId: Long): TgHead? = synchronized(lock) {
    when (val t = chats[chatId]?.type) {
        is TdApi.ChatTypePrivate -> users[t.userId]?.takeIf { t.userId != meId() && it.type !is TdApi.UserTypeBot }?.let { TgHead(presenceOf(it.status)) }
        is TdApi.ChatTypeBasicGroup -> basicGroups[t.basicGroupId]?.let { TgHead(members = it.memberCount, online = onlineCounts[chatId] ?: 0) }
        is TdApi.ChatTypeSupergroup -> supergroups[t.supergroupId]?.let { TgHead(members = it.memberCount, online = if (t.isChannel) 0 else onlineCounts[chatId] ?: 0, channel = t.isChannel) }
        else -> null
    }
}
