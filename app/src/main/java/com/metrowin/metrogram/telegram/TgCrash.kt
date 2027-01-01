package com.metrowin.metrogram.telegram

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import com.metrowin.metrogram.BuildConfig
import java.io.File
import java.time.Instant

/**
 * Why the app stopped the last times, for the diagnostics page and the bug ticket ([TgBugReport]). Only class names and places in the code: never the words of an error, which may hold a name or a message.
 */
object TgCrash {
    const val FILE = "crash.txt"
    private const val FRAMES = 8

    /** Longest text kept: a stack that deep is a loop, and the head of it says it all. */
    private const val MAX_CHARS = 20_000
    private var installed = false

    /** The class of the error and of its causes, with the places in the code of each. */
    fun trace(e: Throwable): String = generateSequence(e) { it.cause }.take(3).joinToString("\n") { t ->
        (listOf(t.javaClass.name) + t.stackTrace.map { "at ${it.className}.${it.methodName}:${it.lineNumber}" }).joinToString("\n")
    }

    @Synchronized
    fun install(context: Context) {
        if (installed) return
        installed = true
        val file = File(context.applicationContext.noBackupFilesDir, FILE)
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { file.writeText("MetroGram ${BuildConfig.VERSION_NAME}, thread ${thread.name}, ${Instant.now()}\n${trace(e)}".take(MAX_CHARS)) }
            next?.uncaughtException(thread, e)
        }
    }

    /** Puts the last crash and the last ways out of the process (Android 11 on: crashes, freezes, memory) into the log. */
    fun report(context: Context, diag: TgDiag) {
        runCatching {
            File(context.noBackupFilesDir, FILE).takeIf { it.exists() }?.readLines()?.take(FRAMES + 2)?.forEach { diag.log("crash: $it") }
            if (Build.VERSION.SDK_INT >= 30) {
                context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 5).forEach { diag.log("exit ${exitName(it.reason)} ${Instant.ofEpochMilli(it.timestamp)}") }
            }
        }
    }

    private fun exitName(reason: Int) = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> "crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
        ApplicationExitInfo.REASON_ANR -> "not responding"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "user"
        else -> "other $reason"
    }
}
