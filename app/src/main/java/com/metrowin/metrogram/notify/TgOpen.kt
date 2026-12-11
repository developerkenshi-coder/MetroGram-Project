package com.metrowin.metrogram.notify

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow

/** Where a notification or a shortcut wants the app to go: a chat (only its id) or the page that starts a new message. Kept until the account is ready and the page takes it. */
object TgOpen {
    val chat = MutableStateFlow(0L)
    val compose = MutableStateFlow(false)

    /** The quick settings tile "Saved messages" (idea 92) asked for the chat with oneself. */
    val saved = MutableStateFlow(false)

    /** The chat of a person whose birthday it is, opened with the greeting in the box (the id of the person, 0 for none); and a chat opened with the voice recorder ready. */
    val greet = MutableStateFlow(0L)
    val voice = MutableStateFlow(0L)

    fun offer(i: Intent?) {
        when (i?.action) {
            NotifyIds.ACTION_OPEN -> i.getLongExtra(NotifyIds.EXTRA_CHAT, 0).takeIf { it != 0L }?.let { if (i.getBooleanExtra(NotifyIds.EXTRA_GREET, false)) greet.value = it; chat.value = it }
            NotifyIds.ACTION_NEW -> compose.value = true
            NotifyIds.ACTION_SAVED -> saved.value = true
        }
    }
}
