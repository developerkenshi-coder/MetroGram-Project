package com.metrowin.metrogram.telegram

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** What the network and the connection did, kept on the phone across restarts so that a drop can be explained afterwards. States and times only: no name, address or word of anyone. */
object ConnLog {
    const val FILE = "connection.log"
    const val KEEP = 300
    private var file: File? = null

    @Synchronized
    fun open(f: File) {
        if (file == f) return
        file = f
        add("app started")
    }

    @Synchronized
    fun add(text: String, at: Long = System.currentTimeMillis()) {
        val f = file ?: return
        runCatching {
            val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(at))
            f.appendText("$stamp $text\n")
            // Cut back now and then, not at every line.
            if (f.length() > KEEP * 80L) f.writeText(f.readLines().takeLast(KEEP).joinToString("") { "$it\n" })
        }
    }

    @Synchronized
    fun lines(): List<String> = runCatching { file!!.readLines().takeLast(KEEP) }.getOrDefault(emptyList())

    @Synchronized
    fun clear() { runCatching { file?.delete() } }
}
