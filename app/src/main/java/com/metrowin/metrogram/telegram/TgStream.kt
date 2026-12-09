package com.metrowin.metrogram.telegram

import android.media.MediaDataSource
import java.io.IOException
import java.io.RandomAccessFile

/**
 * What the Android player reads when a video plays while it is still coming down: the file of TDLib as it grows. A read waits until the bytes it asks for are down in one
 * piece ([prefix] says how many from the start; [done] when the file is whole) and reads them from the file. Waiting is bounded: a stalled download ends in an error, not a hang.
 */
class TgStreamSource(
    private val path: String, private val total: Long, private val prefix: () -> Long, private val done: () -> Boolean,
    private val patienceMs: Long = 30_000, private val pollMs: Long = 100,
) : MediaDataSource() {
    private var file: RandomAccessFile? = null

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        if (position >= total) return -1
        val want = minOf(position + size, total)
        var waited = 0L
        while (!done() && prefix() < want) {
            if (waited >= patienceMs) throw IOException("stalled")
            Thread.sleep(pollMs)
            waited += pollMs
        }
        val f = file ?: RandomAccessFile(path, "r").also { file = it }
        f.seek(position)
        val n = f.read(buffer, offset, (want - position).toInt())
        return if (n <= 0) -1 else n
    }

    override fun getSize(): Long = total

    override fun close() { file?.close(); file = null }
}

/** The speeds of the video player: normal, 1.5, 2 and slow, and round again. */
val VIDEO_SPEEDS = floatArrayOf(1f, 1.5f, 2f, 0.5f)

fun nextVideoSpeed(current: Float): Float = VIDEO_SPEEDS[(VIDEO_SPEEDS.indexOfFirst { kotlin.math.abs(it - current) < 0.01f } + 1) % VIDEO_SPEEDS.size]

/** How much of a streaming video must be down before the player starts: enough for the header and the first seconds. */
const val STREAM_MIN = 512L * 1024
