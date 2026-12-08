package com.metrowin.metrogram.notify

import android.content.Context
import android.net.Uri
import android.os.Bundle
import com.metrowin.metrogram.telegram.TgSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/**
 * The number of unread messages for the tile of MetroWin Launcher, through its provider for tiles of other apps (see `docs/notifiche.md`): the method `publish` with
 * `count` and nothing else (no title, no text: nothing of a message leaves the app), or `clear` for 0. It counts the messages of the main list that are not muted, plus the chats
 * marked as unread, like the badge of Telegram. Changes are sent at most every [gap] ms (the launcher refuses a change sooner than 250 ms after the last one) and the
 * newest wins. A launcher that is not installed or does not accept is no error: nothing happens.
 */
class TileUnread(
    scope: CoroutineScope,
    s: TgSession,
    private val call: (method: String, extras: Bundle?) -> Bundle?,
    private val gap: Long = 350,
) {
    private val out = Channel<Int>(Channel.CONFLATED)
    private var unread = 0
    private var marked = 0

    init {
        scope.launch {
            var last = -1
            for (n in out) {
                if (n != last && send(n)) last = n
                delay(gap)
            }
        }
        s.observe(::onUpdate)
    }

    private fun onUpdate(u: TdApi.Object) {
        when (u) {
            is TdApi.UpdateUnreadMessageCount -> if (u.chatList is TdApi.ChatListMain) { unread = u.unreadUnmutedCount; push() }
            is TdApi.UpdateUnreadChatCount -> if (u.chatList is TdApi.ChatListMain) { marked = u.markedAsUnreadUnmutedCount; push() }
            is TdApi.UpdateAuthorizationState -> if (u.authorizationState is TdApi.AuthorizationStateLoggingOut) { unread = 0; marked = 0; push() }
        }
    }

    private fun push() { out.trySend(NotifyRules.tile(unread, marked).count) }

    private fun send(n: Int): Boolean = try {
        val r = if (n == 0) call(METHOD_CLEAR, null) else call(METHOD_PUBLISH, Bundle().apply { putInt(KEY_COUNT, n) })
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
        const val KEY_ACCEPTED = "accepted"
        const val KEY_REASON = "reason"
        const val REASON_TOO_FAST = "too fast"

        fun real(context: Context): (String, Bundle?) -> Bundle? {
            val app = context.applicationContext
            return { method, extras -> app.contentResolver.call(Uri.parse("content://$AUTHORITY"), method, null, extras) }
        }
    }
}
