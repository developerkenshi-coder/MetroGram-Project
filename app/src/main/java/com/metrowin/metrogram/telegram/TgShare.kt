package com.metrowin.metrogram.telegram

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What another app shared with MetroGram (idea 47): some text and/or up to [TgShare.MAX_FILES] files, and the chat the person picked in the share sheet of the system (Direct Share), if any. */
data class TgShareItem(val text: String, val files: List<Uri>, val chat: Long = 0)

/**
 * Sharing into the app. The intent of another app is read once, here, into a [TgShareItem] that lives in memory until the person picks a chat or leaves the page: it is never written to disk and
 * never logged. Only `content://` files are taken (a `file://` address, or a file of this app's own provider, could point at what the app keeps private), at most [MAX_FILES]; the text is cut at
 * [MAX_TEXT]. The page that asks "to which chat" sits behind the lock of the app, so a locked app shows no name of a chat.
 */
object TgShare {
    const val MAX_FILES = 10
    const val MAX_TEXT = 4096
    private val _pending = MutableStateFlow<TgShareItem?>(null)
    val pending: StateFlow<TgShareItem?> = _pending.asStateFlow()

    /** The share of an intent, or null when it is not one or has nothing to take. [own] is the authority of the app's own provider, refused. */
    fun parse(i: Intent?, own: String = ""): TgShareItem? {
        if (i == null || (i.action != Intent.ACTION_SEND && i.action != Intent.ACTION_SEND_MULTIPLE)) return null
        val body = i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty().trim()
        val subject = i.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().trim()
        val head = if (subject.isNotEmpty() && !body.contains(subject)) subject else ""
        val text = listOf(head, body).filter { it.isNotEmpty() }.joinToString("\n").take(MAX_TEXT)
        val streams = if (i.action == Intent.ACTION_SEND_MULTIPLE) IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
        val files = streams.filter { it.scheme == "content" && it.authority != own }.take(MAX_FILES)
        if (text.isEmpty() && files.isEmpty()) return null
        // "share:<chat id>" is the shortcut of Direct Share (see TgShortcuts); anything else is ignored.
        val chat = i.getStringExtra(Intent.EXTRA_SHORTCUT_ID)?.takeIf { it.startsWith("share:") }?.removePrefix("share:")?.toLongOrNull() ?: 0L
        return TgShareItem(text, files, chat)
    }

    fun offer(context: Context, i: Intent?) { parse(i, "${context.packageName}.files")?.let { _pending.value = it } }
    fun clear() { _pending.value = null }
}
