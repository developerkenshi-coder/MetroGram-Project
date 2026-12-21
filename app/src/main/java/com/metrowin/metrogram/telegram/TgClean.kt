package com.metrowin.metrogram.telegram

import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile

/**
 * Takes the traces out of the media a person sends: every EXIF tag of a JPEG (camera, date, position, software, thumbnail) except the turn of the picture, the text chunks of a PNG, the
 * tags and the times of an MP4 or MOV (the position of the phone sits in `udta`). A file that cannot be read is left as it is and the caller says so. Nothing here logs a name or a path.
 */
object TgClean {
    /** The name a sent picture or video gets in place of its own: it says nothing of the phone, the app or the day. */
    fun neutralName(mime: String, original: String): String {
        val ext = original.substringAfterLast('.', "").lowercase().takeIf { it.length in 2..4 && it.all { c -> c.isLetterOrDigit() } }
        return when {
            mime.startsWith("image/") -> "photo." + (ext ?: "jpg")
            mime.startsWith("video/") -> "video." + (ext ?: "mp4")
            else -> original
        }
    }

    // ---- JPEG

    private val KEEP_APP = setOf(0xE0, 0xE2, 0xEE) // JFIF, the colour profile, Adobe's colour flag

    /** A JPEG without its metadata: only the segments the picture needs. [orientation] (EXIF 1..8) is kept in a minimal EXIF segment when it is not the normal one. Null when [b] is not a JPEG. */
    fun jpeg(b: ByteArray, orientation: Int = 1): ByteArray? {
        if (b.size < 4 || b[0] != 0xFF.toByte() || b[1] != 0xD8.toByte()) return null
        val out = ByteArrayOutputStream(b.size)
        out.write(0xFF); out.write(0xD8)
        if (orientation in 2..8) out.write(orientationSegment(orientation))
        var p = 2
        while (p + 4 <= b.size) {
            if (b[p] != 0xFF.toByte()) return null
            val marker = b[p + 1].toInt() and 0xFF
            if (marker == 0xFF) { p++; continue }
            if (marker == 0xDA) { out.write(b, p, b.size - p); return out.toByteArray() }
            if (marker == 0xD9) { out.write(0xFF); out.write(0xD9); return out.toByteArray() }
            val len = ((b[p + 2].toInt() and 0xFF) shl 8) or (b[p + 3].toInt() and 0xFF)
            if (len < 2 || p + 2 + len > b.size) return null
            val metadata = marker == 0xFE || (marker in 0xE0..0xEF && marker !in KEEP_APP)
            if (!metadata) out.write(b, p, 2 + len)
            p += 2 + len
        }
        return null
    }

    private fun orientationSegment(o: Int): ByteArray {
        val tiff = byteArrayOf(
            'M'.code.toByte(), 'M'.code.toByte(), 0, 0x2A, 0, 0, 0, 8, // big endian, the first IFD at 8
            0, 1, // one entry
            0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, o.toByte(), 0, 0, // Orientation, SHORT, one value
            0, 0, 0, 0, // no next IFD
        )
        val payload = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + tiff
        val len = payload.size + 2
        return byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (len shr 8).toByte(), len.toByte()) + payload
    }

    /** Cleans the JPEG [f] in place; true when it is clean afterwards. */
    fun jpegFile(f: File): Boolean = runCatching {
        val orientation = runCatching { ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
        val clean = jpeg(f.readBytes(), orientation) ?: return false
        f.writeBytes(clean)
        true
    }.getOrDefault(false)

    // ---- PNG

    private val PNG_DROP = setOf("tEXt", "zTXt", "iTXt", "eXIf", "tIME")

    /** A PNG without its text, EXIF and time chunks. Null when [b] is not a PNG. */
    fun png(b: ByteArray): ByteArray? {
        val sig = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10)
        if (b.size < 8 || !b.copyOf(8).contentEquals(sig)) return null
        val out = ByteArrayOutputStream(b.size)
        out.write(b, 0, 8)
        var p = 8
        while (p + 12 <= b.size) {
            val len = ((b[p].toLong() and 0xFF) shl 24 or ((b[p + 1].toLong() and 0xFF) shl 16) or ((b[p + 2].toLong() and 0xFF) shl 8) or (b[p + 3].toLong() and 0xFF)).toInt()
            if (len < 0 || p + 12 + len > b.size) return null
            val type = String(b, p + 4, 4, Charsets.ISO_8859_1)
            if (type !in PNG_DROP) out.write(b, p, 12 + len)
            p += 12 + len
        }
        return out.toByteArray()
    }

    fun pngFile(f: File): Boolean = runCatching { png(f.readBytes())?.let { f.writeBytes(it); true } ?: false }.getOrDefault(false)

    // ---- MP4 / MOV

    private val CONTAINERS = setOf("moov", "trak", "mdia")
    private val TIMED = setOf("mvhd", "tkhd", "mdhd")

    /**
     * Cleans an MP4 or MOV in place, without moving a byte (so no offset inside the file changes): the boxes `udta` and `meta` (tags, the position) and the top level `uuid` and `XMP_` become
     * `free`, and the creation and modification times are set to zero. True when the file was walked to its end.
     */
    fun mp4(f: File): Boolean = runCatching {
        RandomAccessFile(f, "rw").use { r -> walk(r, 0, r.length(), 0) }
    }.getOrDefault(false)

    private fun walk(r: RandomAccessFile, start: Long, end: Long, depth: Int): Boolean {
        var p = start
        val head = ByteArray(8)
        while (p + 8 <= end) {
            r.seek(p); r.readFully(head)
            var size = ((head[0].toLong() and 0xFF) shl 24) or ((head[1].toLong() and 0xFF) shl 16) or ((head[2].toLong() and 0xFF) shl 8) or (head[3].toLong() and 0xFF)
            val type = String(head, 4, 4, Charsets.ISO_8859_1)
            var header = 8L
            if (size == 1L) { header = 16; size = r.readLong() } else if (size == 0L) size = end - p
            if (size < header || p + size > end) return false
            when {
                type == "udta" || type == "meta" || (depth == 0 && (type == "uuid" || type == "XMP_")) -> { r.seek(p + 4); r.write("free".toByteArray(Charsets.ISO_8859_1)) }
                type in CONTAINERS -> if (!walk(r, p + header, p + size, depth + 1)) return false
                type in TIMED -> zeroTimes(r, p + header, p + size)
            }
            p += size
        }
        return p == end
    }

    private fun zeroTimes(r: RandomAccessFile, bodyStart: Long, end: Long) {
        r.seek(bodyStart)
        val version = r.read()
        val n = if (version == 1) 16 else 8
        if (bodyStart + 4 + n > end) return
        r.seek(bodyStart + 4)
        r.write(ByteArray(n))
    }

    /** Cleans [f] by its [mime]; true when it is clean (or has nothing to clean). */
    fun file(f: File, mime: String): Boolean = when {
        mime == "image/jpeg" -> jpegFile(f)
        mime == "image/png" -> pngFile(f)
        mime.startsWith("video/") && (mime.contains("mp4") || mime.contains("quicktime") || mime.contains("3gpp")) -> mp4(f)
        else -> true
    }
}
