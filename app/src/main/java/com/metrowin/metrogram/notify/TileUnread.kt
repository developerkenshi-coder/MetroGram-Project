package com.metrowin.metrogram.notify

import androidx.core.net.toUri
import android.content.Context
import android.net.Uri
import android.os.Bundle
import com.metrowin.metrogram.telegram.TgSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/**
 * The number of unread messages for the tile of MetroWin Launcher, through its provider for tiles of other apps (see `docs/notifiche.md`): the method `publish` with
 * `count` (no text: nothing of a message leaves the app), or `clear` for 0. With a chat chosen and a name typed by the person (see [TileOptions]) the name goes as `title`; without one nothing else goes. It counts the messages of the main list that are not muted, plus the chats
 * marked as unread, like the badge of Telegram. Changes are sent at most every [gap] ms (the launcher refuses a change sooner than 250 ms after the last one) and the
 * newest wins. A launcher that is not installed or does not accept is no error: nothing happens.
 */
class TileUnread(
    scope: CoroutineScope,
    s: TgSession,
    private val call: (method: String, extras: Bundle?) -> Bundle?,
    private val gap: Long = 350,
    /** What the tile shows (idea 51): all chats, or one chat, and a name for it; a change is sent at once. */
    private val options: StateFlow<TileOptions> = MutableStateFlow(TileOptions()),
) {
    /** What the tile says: the number and, when the person typed one, a name. */
    private data class Value(val count: Int, val title: String)

    private val out = Channel<Value>(Channel.CONFLATED)
    private var unread = 0
    private var marked = 0
    private var unreadAll = 0
    private var markedAll = 0
    // The chosen chat, when there is one: its unread messages and whether the person marked it as unread.
    private var chatUnread = 0
    private var chatMarked = false

    init {
        scope.launch {
            var last: Value? = null
            for (v in out) {
                if (v != last && send(v)) last = v
                delay(gap)
            }
        }
        // The first value is the one at the start: it is not a change, and the numbers are not known yet.
        scope.launch { options.drop(1).collect { o -> o.chatId.takeIf { it != 0L }?.let { id -> s.store.chatOf(id)?.let { c -> chatUnread = c.unreadCount; chatMarked = c.isMarkedAsUnread } ?: run { chatUnread = 0; chatMarked = false } }; push() } }
        s.observe(::onUpdate)
    }

    private fun onUpdate(u: TdApi.Object) {
        val id = options.value.chatId
        when (u) {
            is TdApi.UpdateUnreadMessageCount -> if (u.chatList is TdApi.ChatListMain) { unread = u.unreadUnmutedCount; unreadAll = u.unreadCount; push() }
            is TdApi.UpdateUnreadChatCount -> if (u.chatList is TdApi.ChatListMain) { marked = u.markedAsUnreadUnmutedCount; markedAll = u.markedAsUnreadCount; push() }
            is TdApi.UpdateNewChat -> if (id != 0L && u.chat.id == id) { chatUnread = u.chat.unreadCount; chatMarked = u.chat.isMarkedAsUnread; push() }
            is TdApi.UpdateChatReadInbox -> if (id != 0L && u.chatId == id) { chatUnread = u.unreadCount; push() }
            is TdApi.UpdateChatIsMarkedAsUnread -> if (id != 0L && u.chatId == id) { chatMarked = u.isMarkedAsUnread; push() }
            is TdApi.UpdateAuthorizationState -> if (u.authorizationState is TdApi.AuthorizationStateLoggingOut) { unread = 0; marked = 0; unreadAll = 0; markedAll = 0; chatUnread = 0; chatMarked = false; push() }
        }
    }

    private fun push() {
        val o = options.value
        val n = if (o.chatId != 0L) NotifyRules.tile(chatUnread, if (chatMarked) 1 else 0).count else if (o.withMuted) NotifyRules.tile(unreadAll, markedAll).count else NotifyRules.tile(unread, marked).count
        out.trySend(Value(n, o.title))
    }

    private fun send(v: Value): Boolean = try {
        val r = if (v.count == 0 && v.title.isEmpty()) call(METHOD_CLEAR, null)
        else call(METHOD_PUBLISH, Bundle().apply { if (v.title.isNotEmpty()) putString(KEY_TITLE, v.title); putInt(KEY_COUNT, v.count) })
        r == null || r.getBoolean(KEY_ACCEPTED, false) || r.getString(KEY_REASON) != REASON_TOO_FAST
    } catch (e: RuntimeException) {
        // No launcher (IllegalArgumentException "Unknown URI"), no permission (SecurityException): the number is just not shown.
        true
    }

    companion object {
        const val AUTHORITY = "com.metrowin.launcher.tiles"
        const val METHOD_PUBLISH = "publish"
        const val METHOD_CLEAR = "clear"
        const val KEY_COUNT = "count"
        const val KEY_TITLE = "title"
        const val KEY_ACCEPTED = "accepted"
        const val KEY_REASON = "reason"
        const val REASON_TOO_FAST = "too fast"

        fun real(context: Context): (String, Bundle?) -> Bundle? {
            val app = context.applicationContext
            return { method, extras -> app.contentResolver.call("content://$AUTHORITY".toUri(), method, null, extras) }
        }
    }
}
