package com.metrowin.metrogram.notify

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.metrowin.metrogram.R
import com.metrowin.metrogram.telegram.TelegramActivity
import com.metrowin.metrogram.telegram.TgSession
import com.metrowin.metrogram.telegram.plus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/**
 * Dynamic shortcuts to the latest chats, with the name of the chat and nothing else (no text of a message, no picture). Not made when the user wants no names
 * anywhere ([NotifyRules.shortcutsAllowed]); removed on log out. With Direct Share on (idea 47) the first chats also appear in the share sheet of the system, never while the app is locked. The static one, "new message", is in `res/xml/shortcuts.xml`.
 */
class TgShortcuts(
    private val context: Context, scope: CoroutineScope, s: TgSession, private val settle: Long = 3000,
    /** Direct Share (idea 47): off until the person turns it on; and whether the lock hides the names now (they are taken away at once, without waiting). */
    private val share: StateFlow<ShareOptions> = MutableStateFlow(ShareOptions()),
    private val hidden: () -> Boolean = { false },
    locked: Flow<Boolean> = flowOf(false),
) {
    init {
        scope.launch {
            combine(s.store.main.map { rows -> rows.filterNot { s.store.local.plus(it.id).hidden }.take(MAX).map { it.id to it.title } }.distinctUntilChanged(), share, locked.distinctUntilChanged()) { chats, o, _ -> chats to o }.collectLatest { (chats, o) ->
                // A moment to settle: the list changes a lot while chats load, and the system limits how often shortcuts may change. Not when the names must go: that is at once.
                if (!hidden()) delay(settle)
                publish(chats, o)
            }
        }
        s.observe { u -> if (u is TdApi.UpdateAuthorizationState && u.authorizationState is TdApi.AuthorizationStateLoggingOut) runCatching { ShortcutManagerCompat.removeAllDynamicShortcuts(context) } }
    }

    private fun publish(chats: List<Pair<Long, String>>, o: ShareOptions) = runCatching {
        if (chats.isEmpty() || !NotifyRules.shortcutsAllowed(NotifyPrefs.load(context))) {
            ShortcutManagerCompat.removeAllDynamicShortcuts(context)
        } else {
            val icon = IconCompat.createWithResource(context, R.mipmap.ic_launcher)
            val named = chats.filter { it.second.isNotBlank() }
            val max = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context)
            // Direct Share ones first (they are the choice of the person): by name only, at most [ShareOptions.max], none while the app is locked or the choice is off. They are not long lived,
            // so removing them (the lock, the choice, a log out) takes them out of the share sheet at once.
            val direct = if (o.direct && !hidden()) named.take(o.max.coerceIn(1, MAX)).map { (id, title) ->
                ShortcutInfoCompat.Builder(context, "share:$id").setShortLabel(title.take(10)).setLongLabel(title.take(40)).setIcon(icon).setCategories(setOf(CATEGORY))
                    .setIntent(Intent(context, TelegramActivity::class.java).setAction(Intent.ACTION_SEND)).build()
            } else emptyList()
            val plain = named.take(MAX).mapIndexed { rank, (id, title) ->
                ShortcutInfoCompat.Builder(context, "chat:$id").setShortLabel(title.take(10)).setLongLabel(title.take(40)).setIcon(icon).setRank(rank)
                    .setIntent(Intent(context, TelegramActivity::class.java).setAction(NotifyIds.ACTION_OPEN).putExtra(NotifyIds.EXTRA_CHAT, id)).build()
            }
            ShortcutManagerCompat.setDynamicShortcuts(context, (direct + plain).take(max))
        }
    }

    companion object {
        const val MAX = 4

        /** The category of the share target in `res/xml/shortcuts.xml`. */
        const val CATEGORY = "com.metrowin.metrogram.directshare"
    }
}
