package com.metrowin.metrogram.notify

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow

/** Where a notification or a shortcut wants the app to go: a chat (only its id) or the page that starts a new message. Kept until the account is ready and the page takes it. */
object TgOpen {
    val chat = MutableStateFlow(0L)
    val compose = MutableStateFlow(false)

    fun offer(i: Intent?) {
        when (i?.action) {
            NotifyIds.ACTION_OPEN -> i.getLongExtra(NotifyIds.EXTRA_CHAT, 0).takeIf { it != 0L }?.let { chat.value = it }
            NotifyIds.ACTION_NEW -> compose.value = true
        }
    }
}
