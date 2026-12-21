package com.metrowin.metrogram.notify

import androidx.core.content.edit
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the tile of MetroGram on the Start screen of the launcher shows (idea 51). With [chatId] 0 it is the number of unread messages of all chats, as it always was; with a chat chosen it is
 * the number of that one chat (even a muted one: the person picked it). [title] is a name the person typed for the tile (empty: the launcher shows only the number). The launcher's contract
 * gives each app one tile, so this is "the tile of MetroGram, set to one chat", not one tile per chat (see docs/telegram.md for what the launcher would need).
 */
data class TileOptions(val chatId: Long = 0, val title: String = "", /** With no chat chosen: count the silenced chats too (off: only those that make a sound, as before). */ val withMuted: Boolean = false)

object TilePrefs {
    const val FILE = "tgtile"
    const val MAX_TITLE = 24
    private val state = MutableStateFlow(TileOptions())
    @Volatile private var loaded = false

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(context: Context): TileOptions = prefs(context).let { TileOptions(it.getLong("chat", 0), it.getString("title", "").orEmpty().take(MAX_TITLE), it.getBoolean("muted", false)) }

    /** The options as a flow that starts from what was saved; a change in the page reaches [TileUnread] through it. */
    fun flow(context: Context): StateFlow<TileOptions> {
        if (!loaded) synchronized(this) { if (!loaded) { state.value = load(context); loaded = true } }
        return state.asStateFlow()
    }

    fun save(context: Context, o: TileOptions) {
        val clean = o.copy(title = o.title.filter { it >= ' ' }.trim().take(MAX_TITLE))
        prefs(context).edit { putLong("chat", clean.chatId); putString("title", clean.title); putBoolean("muted", clean.withMuted) }
        loaded = true
        state.value = clean
    }

    /** A new reading from the preferences (after a backup is put back, or in a test). */
    fun reload(context: Context) { loaded = false; flow(context) }
}
