package com.metrowin.metrogram.notify

import androidx.core.content.edit
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Direct Share (idea 47): whether the latest chats show in the share sheet of the system (off at first, chat names only), and how many ([max], 1 to 4). */
data class ShareOptions(val direct: Boolean = false, val max: Int = 4)

object SharePrefs {
    const val FILE = "tgshare"
    private val state = MutableStateFlow(ShareOptions())
    @Volatile private var loaded = false

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(context: Context): ShareOptions = prefs(context).let { ShareOptions(it.getBoolean("direct", false), it.getInt("max", 4).coerceIn(1, 4)) }

    fun flow(context: Context): StateFlow<ShareOptions> {
        if (!loaded) synchronized(this) { if (!loaded) { state.value = load(context); loaded = true } }
        return state.asStateFlow()
    }

    fun save(context: Context, o: ShareOptions) {
        val clean = o.copy(max = o.max.coerceIn(1, 4))
        prefs(context).edit { putBoolean("direct", clean.direct); putInt("max", clean.max) }
        loaded = true
        state.value = clean
    }

    fun reload(context: Context) { loaded = false; flow(context) }
}
