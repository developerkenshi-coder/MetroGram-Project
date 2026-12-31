package com.metrowin.metrogram.telegram

import android.content.Context
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.lock.FrameworkBiometrics
import com.metrowin.metrogram.lock.SecurityPrefs
import java.io.File
import java.time.LocalDate
import org.drinkless.tdlib.TdApi

/** The person's own data on this phone: the rules, without a screen. */

/** Under this much free space the page of storage says so. */
internal const val LOW_DISK = 1L shl 30

enum class TgSpaceKind(val label: Int) { Photos(R.string.tg_d_k_photos), Videos(R.string.tg_d_k_videos), Audio(R.string.tg_d_k_audio), Files(R.string.tg_d_k_files), Other(R.string.tg_d_k_other) }

internal fun kindsOf(s: TdApi.StorageStatistics): List<Pair<TgSpaceKind, Long>> = s.byChat.orEmpty().flatMap { it.byFileType.orEmpty().toList() }.groupBy {
    when (it.fileType) {
        is TdApi.FileTypePhoto, is TdApi.FileTypeProfilePhoto, is TdApi.FileTypeThumbnail, is TdApi.FileTypeWallpaper -> TgSpaceKind.Photos
        is TdApi.FileTypeVideo, is TdApi.FileTypeVideoNote, is TdApi.FileTypeAnimation -> TgSpaceKind.Videos
        is TdApi.FileTypeAudio, is TdApi.FileTypeVoiceNote -> TgSpaceKind.Audio
        is TdApi.FileTypeDocument -> TgSpaceKind.Files
        else -> TgSpaceKind.Other
    }
}.map { (k, v) -> k to v.sumOf { it.size } }.filter { it.second > 0 }.sortedByDescending { it.second }

/** What is typed in the search of all chats: the words, and the operators taken out of them (`from:ada before:2026-01-31 type:photo`, also in Italian: `da: prima: dopo: tipo:`). */
data class TgQuery(val words: String, val person: String? = null, val before: LocalDate? = null, val after: LocalDate? = null, val kind: TgFind? = null) {
    companion object {
        fun parse(text: String): TgQuery {
            var q = TgQuery("")
            val words = text.split(' ', '\n').filter { word ->
                val value = word.substringAfter(':', "")
                if (value.isEmpty()) return@filter word.isNotEmpty()
                val day = runCatching { LocalDate.parse(value) }.getOrNull()
                val kind = TgFind.entries.firstOrNull { it != TgFind.All && it.name.equals(value, ignoreCase = true) }
                // An operator with a value that does not read stays a word.
                when (word.substringBefore(':').lowercase()) {
                    "from", "da" -> { q = q.copy(person = value); false }
                    "before", "prima" -> day?.let { q = q.copy(before = it) } == null
                    "after", "dopo" -> day?.let { q = q.copy(after = it) } == null
                    "type", "tipo" -> kind?.let { q = q.copy(kind = it) } == null
                    else -> true
                }
            }
            return q.copy(words = words.joinToString(" "))
        }
    }
}

/** 0 weak, 1 fair, 2 strong: length and variety, for a passphrase that is already long enough. */
internal fun passStrength(p: String): Int {
    val variety = listOf(p.any(Char::isLowerCase), p.any(Char::isUpperCase), p.any(Char::isDigit), p.any { !it.isLetterOrDigit() }).count { it }
    return when {
        p.toSet().size < 6 -> 0
        p.length >= 20 || (p.length >= 14 && variety >= 3) -> 2
        p.length >= 12 || variety >= 3 -> 1
        else -> 0
    }
}

/** The statistics as a table: one line a day, numbers only (no chat, no name). */
internal fun activityCsv(d: TgActivityData): String =
    "date,received,sent\n" + d.days.entries.sortedBy { it.key }.joinToString("") { "${LocalDate.ofEpochDay(it.key.toLong())},${it.value[0]},${it.value[1]}\n" }

/** Before something leaves the phone: with a lock and the fingerprint on, the fingerprint first; else at once. */
internal fun askOwner(context: Context, title: String, cancel: String, onOk: () -> Unit) {
    val ask = runCatching { AppLock.enabled(context) && SecurityPrefs.biometric(context) && FrameworkBiometrics.available(context) }.getOrDefault(false)
    if (ask) FrameworkBiometrics.ask(context, title, cancel, onOk) else onOk()
}

/** Moves the database in [root] aside, never over an earlier copy and never deleting anything: TDLib then starts a new one. False when there was nothing to move. */
internal fun setAsideDatabase(root: File): Boolean {
    val db = File(root, "db")
    if (!db.exists()) return false
    val to = generateSequence(1) { it + 1 }.map { File(root, "db.broken-$it") }.first { !it.exists() }
    return db.renameTo(to)
}
