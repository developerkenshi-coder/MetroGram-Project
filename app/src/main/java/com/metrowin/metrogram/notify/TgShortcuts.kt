package com.metrowin.metrogram.notify

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.metrowin.metrogram.R
import com.metrowin.metrogram.telegram.TelegramActivity
import com.metrowin.metrogram.telegram.TgSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/**
 * Dynamic shortcuts to the latest chats, with the name of the chat and nothing else (no text of a message, no picture). Not made when the user wants no names
 * anywhere ([NotifyRules.shortcutsAllowed]); removed on log out. The static one, "new message", is in `res/xml/shortcuts.xml`.
 */
class TgShortcuts(private val context: Context, scope: CoroutineScope, s: TgSession, private val settle: Long = 3000) {
    init {
        scope.launch {
            s.store.main.map { rows -> rows.take(MAX).map { it.id to it.title } }.distinctUntilChanged().collectLatest { chats ->
                // A moment to settle: the list changes a lot while chats load, and the system limits how often shortcuts may change.
                delay(settle)
                publish(chats)
            }
        }
        s.observe { u -> if (u is TdApi.UpdateAuthorizationState && u.authorizationState is TdApi.AuthorizationStateLoggingOut) runCatching { ShortcutManagerCompat.removeAllDynamicShortcuts(context) } }
    }

    private fun publish(chats: List<Pair<Long, String>>) = runCatching {
        if (chats.isEmpty() || !NotifyRules.shortcutsAllowed(NotifyPrefs.load(context))) {
            ShortcutManagerCompat.removeAllDynamicShortcuts(context)
        } else {
            val icon = IconCompat.createWithResource(context, R.mipmap.ic_launcher)
            ShortcutManagerCompat.setDynamicShortcuts(
                context,
                chats.take(ShortcutManagerCompat.getMaxShortcutCountPerActivity(context).coerceAtMost(MAX)).filter { it.second.isNotBlank() }.mapIndexed { rank, (id, title) ->
                    ShortcutInfoCompat.Builder(context, "chat:$id").setShortLabel(title.take(10)).setLongLabel(title.take(40)).setIcon(icon).setRank(rank)
                        .setIntent(Intent(context, TelegramActivity::class.java).setAction(NotifyIds.ACTION_OPEN).putExtra(NotifyIds.EXTRA_CHAT, id)).build()
                },
            )
        }
    }

    companion object { const val MAX = 4 }
}
