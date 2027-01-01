package com.metrowin.metrogram.telegram

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.metrowin.metrogram.BuildConfig
import java.io.File
import java.time.Instant

/**
 * The bug ticket: the mail the person sends to the author, with what they wrote and the log of the app attached. Android only lets an app read its own log, so the file holds
 * nothing of other apps. The mail is only prepared; the person sends it.
 */
internal object TgBugReport {
    const val TO = "developerkenshi@gmail.com"
    const val SUBJECT = "TICKET BUG REPORT METROGRAM"
    const val LOG_LINES = 8000
    const val LOG_NAME = "metrogram-log.txt"
    private const val ANR_CHARS = 20_000

    private val app = "MetroGram ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    private val device get() = "${Build.MANUFACTURER} ${Build.MODEL}"

    /** What goes in the body of the mail: the words of the person, then the facts about the app and the phone. */
    fun body(description: String): String = "${description.trim()}\n\n---\n$app\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n$device\n"

    /** Blocking. The file of the ticket behind an address the mail app can read, or null when it cannot be written. [diagnostics] is the report of [TgDiagReport]. */
    fun writeLog(context: Context, diagnostics: String): Uri? = runCatching {
        TgOut.sweep(context, maxAge = 3600 * 1000L, areas = listOf("open"))
        val crash = File(context.noBackupFilesDir, TgCrash.FILE).takeIf { it.isFile }?.readText()
        val file = TgOut.target(context, "open", LOG_NAME)
        file.writeText(
            listOfNotNull(
                "$app, Android ${Build.VERSION.RELEASE}, $device", logcat(), "--- diagnostics ---\n$diagnostics",
                crash?.let { "--- last crash ---\n$it" }, lastAnr(context)?.let { "--- last anr ---\n$it" },
            ).joinToString("\n", postfix = "\n"),
        )
        FileProvider.getUriForFile(context, TgOut.authority(context), file)
    }.getOrNull()

    /** The last lines of the log of the app, those before a crash included. The rest of the ticket is worth sending even when Android does not give them. */
    private fun logcat(): String = runCatching {
        val process = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-t", LOG_LINES.toString()).redirectErrorStream(true).start()
        // Reading to the end is the wait: logcat -d stops by itself.
        process.inputStream.bufferedReader().use { it.readLines() }.takeLast(LOG_LINES).joinToString("\n")
    }.getOrElse { "log not readable: ${it.javaClass.simpleName}" }

    /** Blocking. The last time Android ended the app because it did not answer (kept by Android since version 11): when, why, and where it was stuck. */
    private fun lastAnr(context: Context): String? = runCatching {
        if (Build.VERSION.SDK_INT < 30) return null
        val exit = context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 16).firstOrNull { it.reason == ApplicationExitInfo.REASON_ANR } ?: return null
        val trace = exit.traceInputStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        "${Instant.ofEpochMilli(exit.timestamp)} ${exit.description.orEmpty()}\n${stuckStacks(trace)}".take(ANR_CHARS)
    }.getOrNull()

    /** The stack of the main thread of an ANR [trace] and, when it waits for a lock, of the thread that holds it. */
    fun stuckStacks(trace: String): String {
        val threads = trace.split(Regex("\n\\s*\n")).map { it.trim() }
        val main = threads.firstOrNull { it.startsWith("\"main\" ") } ?: return ""
        val holder = Regex("held by thread (\\d+)").find(main)?.groupValues?.get(1)
        val other = holder?.let { id -> threads.firstOrNull { it.startsWith("\"") && Regex("\\btid=$id\\b").containsMatchIn(it.substringBefore('\n')) } }
        return listOfNotNull(main, other).joinToString("\n\n")
    }

    /** The mail, ready in the mail app; [log] null leaves it without attachment. */
    fun mail(description: String, log: Uri?): Intent = Intent(Intent.ACTION_SEND).setType("message/rfc822")
        .putExtra(Intent.EXTRA_EMAIL, arrayOf(TO)).putExtra(Intent.EXTRA_SUBJECT, SUBJECT).putExtra(Intent.EXTRA_TEXT, body(description))
        .apply {
            if (log == null) return@apply
            putExtra(Intent.EXTRA_STREAM, log).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri("", log)
        }
}
