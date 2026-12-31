package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.security.PassCrypt
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.drinkless.tdlib.TdApi
import org.json.JSONArray
import org.json.JSONObject

enum class TgExportFormat(val ext: String, val mime: String) { Text("txt", "text/plain"), Html("html", "text/html"), Json("json", "application/json") }

/** One message of an export: only what the message says and who wrote it, never a link to the file of a media (the files are not exported). */
data class TgExportLine(val id: Long, val date: Int, val from: String, val fromId: Long, val outgoing: Boolean, val kind: TgKind, val text: String, val edited: Boolean, val replyTo: Long)

/** What came of the reading of a chat: the lines oldest first, whether the chat was longer than [TgExport.MAX_MESSAGES], and whether Telegram forbids saving it (a protected or secret chat). */
data class TgExported(val lines: List<TgExportLine>, val truncated: Boolean, val refused: Boolean)

/**
 * The export of a chat to a file (idea 64): text, HTML or JSON, written to the place the person chooses and, if they want, sealed with a passphrase ([PassCrypt]; the file ends in `.mgenc`).
 * Only the words of the messages go in (a photo or a file shows as its kind and its caption: the files themselves are not copied). A chat that Telegram protects against saving, and every secret
 * chat, is not exported. Nothing is kept by the app: the lines are built, written, and let go.
 */
class TgExport(private val store: TgStore) {
    /** Reads the last [max] messages of [chatId] (newest first from Telegram, returned oldest first); [progress] hears how many have been read. */
    suspend fun read(chatId: Long, me: String, max: Int = MAX_MESSAGES, progress: (Int) -> Unit = {}, since: Int = 0): TgExported {
        val chat = store.chatOf(chatId)
        if (chat == null || chat.hasProtectedContent || chat.type is TdApi.ChatTypeSecret) return TgExported(emptyList(), false, true)
        val title = chat.title.orEmpty()
        val out = ArrayList<TgExportLine>()
        val seen = HashSet<Long>()
        var from = 0L
        // A page that starts at the id where the last one ended gives that message again, so only the ones not seen count; no new one is the start of the chat.
        while (out.size <= max) {
            // With a topic of this forum open, only its messages are written.
            val topic = store.topicOf(chatId)
            val found = if (topic == null) (store.callTd(TdApi.GetChatHistory(chatId, from, 0, PAGE, false)) as? TdApi.Messages)?.messages
                else (store.callTd(TdApi.SearchChatMessages(chatId, topic, "", null, from, 0, PAGE, TdApi.SearchMessagesFilterEmpty())) as? TdApi.FoundChatMessages)?.messages
            val page = found.orEmpty().filterNotNull().filter { seen.add(it.id) }
            if (page.isEmpty()) break
            from = page.minOf { it.id }
            store.bubblesOf(page.filter { it.date >= since }, chatId).forEach { b ->
                out += TgExportLine(b.id, b.date, b.sender ?: if (b.outgoing) me else title, b.senderId, b.outgoing, b.kind, b.text, b.edited, b.reply?.id ?: 0)
            }
            progress(minOf(out.size, max))
            // Newest first: a message older than the first day asked for means the rest is older too.
            if (page.any { it.date < since }) break
        }
        val sorted = out.sortedBy { it.id }
        return TgExported(if (sorted.size > max) sorted.takeLast(max) else sorted, sorted.size > max, false)
    }

    companion object {
        const val PAGE = 100
        const val MAX_MESSAGES = 20_000
        const val ENCRYPTED_EXTENSION = "mgenc"

        private fun stamp(date: Int, zone: ZoneId) = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone).format(Instant.ofEpochSecond(date.toLong()))

        private fun label(l: TgExportLine) = if (l.kind == TgKind.Text) "" else "[" + l.kind.name.lowercase() + "]"

        fun text(title: String, lines: List<TgExportLine>, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
            append(title).append('\n').append("=".repeat(title.length.coerceAtLeast(3))).append("\n\n")
            lines.forEach { l -> append(stamp(l.date, zone)).append("  ").append(l.from).append(": ").append(label(l)).append(if (label(l).isNotEmpty() && l.text.isNotEmpty()) " " else "").append(l.text).append(if (l.edited) " (edited)" else "").append('\n') }
        }

        fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

        fun html(title: String, lines: List<TgExportLine>, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
            append("<!DOCTYPE html>\n<html><head><meta charset=\"utf-8\"><title>").append(escape(title)).append("</title>")
            append("<style>body{font-family:sans-serif;max-width:46em;margin:2em auto}p{margin:.4em 0}.me{text-align:right}.t{color:#888;font-size:.8em}.k{color:#666}</style></head><body>\n")
            append("<h1>").append(escape(title)).append("</h1>\n")
            lines.forEach { l ->
                append("<p").append(if (l.outgoing) " class=\"me\"" else "").append("><span class=\"t\">").append(stamp(l.date, zone)).append("</span> <b>").append(escape(l.from)).append("</b>: ")
                if (label(l).isNotEmpty()) append("<span class=\"k\">").append(escape(label(l))).append("</span> ")
                append(escape(l.text).replace("\n", "<br>")).append(if (l.edited) " <i>(edited)</i>" else "").append("</p>\n")
            }
            append("</body></html>\n")
        }

        fun json(title: String, chatId: Long, lines: List<TgExportLine>): String = JSONObject().put("chat", title).put("chatId", chatId).put("count", lines.size).put(
            "messages",
            JSONArray().also { a ->
                lines.forEach { l ->
                    a.put(JSONObject().put("id", l.id).put("date", l.date).put("from", l.from).put("fromId", l.fromId).put("out", l.outgoing).put("kind", l.kind.name).put("text", l.text).put("edited", l.edited).put("replyTo", l.replyTo))
                }
            },
        ).toString(2)

        /** The file as bytes: the format asked for, sealed with [passphrase] when it is not null. */
        fun file(format: TgExportFormat, title: String, chatId: Long, lines: List<TgExportLine>, passphrase: String?, zone: ZoneId = ZoneId.systemDefault()): ByteArray {
            val plain = when (format) { TgExportFormat.Text -> text(title, lines, zone); TgExportFormat.Html -> html(title, lines, zone); TgExportFormat.Json -> json(title, chatId, lines) }.toByteArray()
            return if (passphrase == null) plain else PassCrypt.seal(plain, passphrase)
        }

        /** A name for the file that no file system minds: the letters and digits of the title, at most 40, then the format (and the mark of the sealed file). */
        fun fileName(title: String, format: TgExportFormat, sealed: Boolean): String {
            val base = title.filter { it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_' }.trim().replace(Regex(" +"), "_").take(40).ifEmpty { "chat" }
            return "$base.${format.ext}" + if (sealed) ".$ENCRYPTED_EXTENSION" else ""
        }
    }
}
