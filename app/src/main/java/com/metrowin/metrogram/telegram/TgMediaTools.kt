package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi

/**
 * Small tools for the files of messages (lot L15): which file a media stands for, an album fetched whole, a downloaded file taken off this phone, a voice message marked as heard without
 * playing it. Nothing is kept here; the files are TDLib's, and what is taken off comes back with a tap.
 */
class TgMediaTools(private val store: TgStore) {
    /** The file that matters of a media (the biggest picture of a photo), or null for a media with none. */
    fun fileOf(m: TgMedia?): TgFile? = when (m) {
        is TgMedia.Photo -> m.full()?.file
        is TgMedia.Clip -> m.file
        is TgMedia.Voice -> m.file
        is TgMedia.Audio -> m.file
        is TgMedia.Doc -> m.file
        is TgMedia.Sticker -> m.file
        else -> null
    }

    /** The parts of a message: its pieces for an album, itself for a single one. */
    private fun partsOf(b: TgBubble) = b.parts.ifEmpty { listOf(b) }

    /** The files of an album (or the one of a message) that are not on this phone and not coming yet. */
    fun pending(b: TgBubble): List<Int> = partsOf(b).mapNotNull { fileOf(it.media) }.filter { !it.done && !it.loading }.map { it.id }

    /** Starts the download of every missing file of an album; how many were started. */
    fun fetchAlbum(b: TgBubble): Int = pending(b).onEach { store.download(it, manual = true) }.size

    /** Files of this message (or album) that are on this phone and may be taken off. */
    fun local(b: TgBubble): List<Int> = partsOf(b).filter { it.send != TgSend.Sending }.mapNotNull { fileOf(it.media) }.filter { it.done }.map { it.id }

    /** Takes the downloaded files of the message (or album) off this phone: the messages stay and the files can be fetched again. False when Telegram's library refused one. */
    suspend fun removeLocal(b: TgBubble): Boolean = local(b).map { id -> store.callTd(TdApi.DeleteFile(id)) }.none { store.failed(it) }

    /** The size of the file of a media in bytes (0 when none), to order a list of files. */
    fun sizeOf(m: TgMedia?): Long = fileOf(m)?.size ?: 0L
}

/** The files of a list, the biggest first (the order is stable for files of one size). */
fun bySizeDesc(items: List<TgBubble>, size: (TgMedia?) -> Long): List<TgBubble> = items.sortedByDescending { size(it.media) }
