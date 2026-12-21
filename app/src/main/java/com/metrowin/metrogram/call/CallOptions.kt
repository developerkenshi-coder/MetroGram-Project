package com.metrowin.metrogram.call

import android.content.Context
import androidx.core.content.edit

/** The choices of the calls, only on this phone. */
data class CallOptions(
    /** Less data: 0 never, 1 on the mobile network, 2 always (the numbers of tgcalls::DataSaving). */
    val dataSaving: Int = 0,
    /** With people who are not contacts the call goes through the servers of Telegram: they do not learn the address of this phone. */
    val shieldStrangers: Boolean = true,
    /** In a video call the other side sees nothing until the person taps "show me". */
    val previewFirst: Boolean = false,
    /** In the quiet hours (and busy calendar events) a call does not ring, except from the VIP people. */
    val quietCalls: Boolean = true,
    /** A call that did not ring for the quiet hours is answered with a written message (off: nothing is ever sent by itself). */
    val quietReply: Boolean = false,
    /** Live captions of what the other side says, made on the phone (Android 13 and later). */
    val captions: Boolean = false,
    /** A buzz after this many minutes of talk (0: never). */
    val timer: Int = 0,
    /** Big buttons and little else, for who finds the page of a call crowded. */
    val simple: Boolean = false,
)

object CallPrefs {
    private fun prefs(context: Context) = context.getSharedPreferences("tgcalls", Context.MODE_PRIVATE)

    fun load(context: Context): CallOptions = prefs(context).let {
        CallOptions(
            it.getInt("saving", 0), it.getBoolean("shield", true), it.getBoolean("preview", false),
            it.getBoolean("quiet", true), it.getBoolean("reply", false), it.getBoolean("captions", false),
            it.getInt("timer", 0), it.getBoolean("simple", false),
        )
    }

    fun save(context: Context, o: CallOptions) = prefs(context).edit {
        putInt("saving", o.dataSaving); putBoolean("shield", o.shieldStrangers); putBoolean("preview", o.previewFirst)
        putBoolean("quiet", o.quietCalls); putBoolean("reply", o.quietReply); putBoolean("captions", o.captions)
        putInt("timer", o.timer); putBoolean("simple", o.simple)
    }

    /** What the last call ran on, for the diagnostics: never who was called. */
    fun report(context: Context, text: String) = prefs(context).edit { putString("last", text.take(400)) }
    fun lastReport(context: Context): String = prefs(context).getString("last", "").orEmpty()
}
