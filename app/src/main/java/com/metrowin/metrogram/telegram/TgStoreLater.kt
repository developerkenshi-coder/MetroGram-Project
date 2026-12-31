package com.metrowin.metrogram.telegram

import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/**
 * What was put aside closes itself when it is dealt with: the message of the other side when this account writes, an own message when the other side does.
 * In a group only a reply to that very message counts (a whole chat: any message of this account).
 */
// shortcut: only messages that arrive while the app (or its notification service) runs; the rest is ticked off by hand.
internal fun TgStore.settleLater(m: TdApi.Message) {
    // Negative places are the reminders of other features (polls, birthdays): not touched.
    val open = local.data.value.later.filter { it.chatId == m.chatId && it.messageId >= 0 && it.messageId < m.id }
    if (open.isEmpty()) return
    val direct = chatOf(m.chatId)?.type.let { it is TdApi.ChatTypePrivate || it is TdApi.ChatTypeSecret }
    scope.launch {
        open.forEach { l ->
            val mine = l.messageId != 0L && (call(TdApi.GetMessage(l.chatId, l.messageId)) as? TdApi.Message)?.isOutgoing == true
            val answers = direct || (l.messageId == 0L && !mine) || (m.replyTo as? TdApi.MessageReplyToMessage)?.messageId == l.messageId
            if (answers && mine != m.isOutgoing) local.doneLater(l.id)
        }
    }
}
