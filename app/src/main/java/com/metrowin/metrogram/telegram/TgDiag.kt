package com.metrowin.metrogram.telegram

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.drinkless.tdlib.TdApi

/**
 * The diagnostic log (idea 96): a short list in memory of what the connection did and which calls to Telegram failed, ready to be pasted into a bug report. It holds only the NAME of a state
 * ("ConnectionStateReady"), the NAME of a function and the code and short message of an error (Telegram's own words, such as "FLOOD_WAIT_3"): never the text of a message, a name, a number, a
 * file, a link or an address. It is not written to disk and is gone when the process ends; the newest [cap] lines are kept.
 */
class TgDiag(private val clock: () -> Long = System::currentTimeMillis, private val cap: Int = 200) {
    data class Entry(val at: Long, val text: String)

    private val lines = ArrayDeque<Entry>()

    /** The state of the connection as TDLib last said it, by name; empty until it said anything. */
    @Volatile var connection = ""
        private set

    @Volatile var authorization = ""
        private set

    @Synchronized
    fun log(text: String) {
        // One line, printable characters only, short: whatever was passed in cannot carry a paragraph.
        lines.addLast(Entry(clock(), text.filter { it >= ' ' && it != '\u007f' }.take(MAX_LINE)))
        while (lines.size > cap) lines.removeFirst()
    }

    fun onUpdate(u: TdApi.Object) {
        when (u) {
            is TdApi.UpdateConnectionState -> { connection = u.state.javaClass.simpleName.removePrefix("ConnectionState"); log("connection: $connection") }
            is TdApi.UpdateAuthorizationState -> { authorization = u.authorizationState.javaClass.simpleName.removePrefix("AuthorizationState"); log("authorization: $authorization") }
        }
    }

    /** A call to Telegram that came back with an error: the function's name, the code and Telegram's short reason. */
    fun error(function: String, code: Int, message: String?) = log("error $code in $function: ${message.orEmpty().take(MAX_REASON)}")

    @Synchronized fun entries(): List<Entry> = lines.toList()
    @Synchronized fun clear() = lines.clear()

    companion object {
        const val MAX_LINE = 140
        const val MAX_REASON = 60
    }
}

/** What the page and the report say, in plain values: nothing that identifies a person, a chat or a server address. */
data class TgDiagInfo(
    val app: String, val android: String, val device: String, val tdlib: String, val connection: String, val authorization: String, val network: String, val proxy: String,
    val outbox: Int, val outboxFailed: Int, val downloadsRunning: Int, val downloadsWaiting: Int, val downloadsPaused: Int, val downloadsFailed: Int,
    val drafts: Int, val chats: Int, val unreadChats: Int, val log: List<TgDiag.Entry>,
    /** The last lines of [ConnLog]. */
    val net: List<String> = emptyList(),
)

object TgDiagReport {
    private fun stamp(at: Long) = SimpleDateFormat("HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(at))

    /** The report as text, to paste into a bug: it has the numbers above and the log (times in UTC), and says so at the top. */
    fun text(i: TgDiagInfo, last: Int = 60): String = buildString {
        append("MetroGram diagnostic report (no message, name, number or address in it)\n")
        append("app: ${i.app}\nandroid: ${i.android}\ndevice: ${i.device}\ntdlib: ${i.tdlib}\n")
        append("connection: ${i.connection}\nauthorization: ${i.authorization}\nnetwork: ${i.network}\nproxy: ${i.proxy}\n")
        append("outbox: ${i.outbox} (failed ${i.outboxFailed})\n")
        append("downloads: running ${i.downloadsRunning}, waiting ${i.downloadsWaiting}, paused ${i.downloadsPaused}, failed ${i.downloadsFailed}\n")
        append("drafts: ${i.drafts}\nchats: ${i.chats} (unread ${i.unreadChats})\n")
        append("log (UTC):\n")
        i.log.takeLast(last).forEach { append("  ${stamp(it.at)} ${it.text}\n") }
        if (i.net.isNotEmpty()) append("connection log (UTC):\n")
        i.net.takeLast(200).forEach { append("  $it\n") }
    }
}
