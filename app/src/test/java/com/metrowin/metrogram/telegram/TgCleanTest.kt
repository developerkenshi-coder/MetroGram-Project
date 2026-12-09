package com.metrowin.metrogram.telegram

import android.graphics.Bitmap
import android.media.ExifInterface
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The cleaning of what a picture or video carries: EXIF, text chunks, tags and times of an MP4, and the name. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class TgCleanTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun taggedJpeg(orientation: Int = ExifInterface.ORIENTATION_NORMAL): File {
        val f = File.createTempFile("tagged", ".jpg")
        f.outputStream().use { Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(f.path).apply {
            setAttribute(ExifInterface.TAG_MAKE, "AcmeCam"); setAttribute(ExifInterface.TAG_MODEL, "X100"); setAttribute(ExifInterface.TAG_SOFTWARE, "EditorPro")
            setAttribute(ExifInterface.TAG_DATETIME, "2026:12:09 10:11:12"); setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "45/1,27/1,51/1"); setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "9/1,11/1,24/1"); setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
            saveAttributes()
        }
        return f
    }

    @Test fun aJpegLosesEveryTagButKeepsItsPixelsAndItsTurn() {
        val f = taggedJpeg(ExifInterface.ORIENTATION_ROTATE_90)
        assertTrue(String(f.readBytes(), Charsets.ISO_8859_1).contains("AcmeCam"))
        assertTrue(TgClean.jpegFile(f))
        val text = String(f.readBytes(), Charsets.ISO_8859_1)
        listOf("AcmeCam", "X100", "EditorPro", "2026:12:09").forEach { assertFalse(it, text.contains(it)) }
        val exif = ExifInterface(f.path)
        assertFalse(exif.getLatLong(FloatArray(2)))
        assertNull(exif.getAttribute(ExifInterface.TAG_MAKE))
        assertEquals(ExifInterface.ORIENTATION_ROTATE_90, exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        // Still a picture.
        assertNotNull(android.graphics.BitmapFactory.decodeFile(f.path))
    }

    @Test fun aNormalJpegGetsNoExifSegmentAtAll() {
        val f = taggedJpeg()
        TgClean.jpegFile(f)
        assertFalse(String(f.readBytes(), Charsets.ISO_8859_1).contains("Exif"))
    }

    @Test fun somethingThatIsNotAJpegIsNotTouched() {
        assertNull(TgClean.jpeg(byteArrayOf(1, 2, 3, 4, 5)))
        assertNull(TgClean.jpeg(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 0x7F, 0x7F, 0)))
        assertNull(TgClean.png(byteArrayOf(1, 2, 3)))
    }

    private fun chunk(type: String, data: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        o.write(byteArrayOf((data.size shr 24).toByte(), (data.size shr 16).toByte(), (data.size shr 8).toByte(), data.size.toByte()))
        o.write(type.toByteArray()); o.write(data)
        val crc = CRC32().apply { update(type.toByteArray()); update(data) }.value
        o.write(byteArrayOf((crc shr 24).toByte(), (crc shr 16).toByte(), (crc shr 8).toByte(), crc.toByte()))
        return o.toByteArray()
    }

    @Test fun aPngLosesItsTextAndTimeChunksOnly() {
        val sig = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10)
        val ihdr = chunk("IHDR", ByteArray(13)); val idat = chunk("IDAT", byteArrayOf(1, 2, 3)); val iend = chunk("IEND", ByteArray(0))
        val src = sig + ihdr + chunk("tEXt", "Author\u0000Ada".toByteArray()) + chunk("tIME", ByteArray(7)) + idat + chunk("eXIf", byteArrayOf(9)) + iend
        assertArrayEquals(sig + ihdr + idat + iend, TgClean.png(src))
    }

    private fun box(type: String, body: ByteArray = ByteArray(0)): ByteArray {
        val n = body.size + 8
        return byteArrayOf((n shr 24).toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte()) + type.toByteArray() + body
    }

    @Test fun anMp4LosesItsTagsAndTimesWithoutMovingAByte() {
        val times = ByteArray(4 + 8 + 4) { if (it >= 4) 0x7F else 0 } // version and flags, creation, modification, timescale
        val mvhd = box("mvhd", times)
        val loc = box("udta", box("©xyz", "+45.4642+009.1900/".toByteArray()))
        val moov = box("moov", mvhd + loc + box("trak", box("tkhd", times) + box("meta", ByteArray(4))))
        val file = File.createTempFile("vid", ".mp4").apply { writeBytes(box("ftyp", "isom".toByteArray()) + moov + box("mdat", ByteArray(20) { 5 })) }
        val before = file.readBytes()
        assertTrue(String(before, Charsets.ISO_8859_1).contains("+45.4642"))
        assertTrue(TgClean.mp4(file))
        val after = file.readBytes()
        assertEquals(before.size, after.size)
        val text = String(after, Charsets.ISO_8859_1)
        assertFalse(text.contains("udta")); assertFalse(text.contains("meta")); assertTrue(text.contains("free"))
        // The creation and modification times are zero; the boxes that matter are where they were.
        assertTrue(text.contains("mvhd") && text.contains("trak") && text.contains("mdat"))
        val at = text.indexOf("mvhd") + 4
        assertTrue(after.slice(at + 4 until at + 12).all { it == 0.toByte() })
        assertEquals(0x7F.toByte(), after[at + 12])
    }

    @Test fun aBrokenMp4IsReportedNotCut() {
        val f = File.createTempFile("bad", ".mp4").apply { writeBytes(byteArrayOf(0, 0, 0, 99, 'm'.code.toByte(), 'o'.code.toByte(), 'o'.code.toByte(), 'v'.code.toByte(), 1)) }
        assertFalse(TgClean.mp4(f))
    }

    @Test fun picturesAndVideosGoOutWithANeutralNameAndDocumentsKeepTheirs() {
        assertEquals("photo.jpg", TgClean.neutralName("image/jpeg", "IMG_20261209_Anna_Rossi_Milano.jpg"))
        assertEquals("photo.png", TgClean.neutralName("image/png", "x.PNG"))
        assertEquals("video.mp4", TgClean.neutralName("video/mp4", "Mario at the beach.MOV.mp4"))
        assertEquals("video.mp4", TgClean.neutralName("video/mp4", ""))
        assertEquals("contract.pdf", TgClean.neutralName("application/pdf", "contract.pdf"))
    }

    @Test fun sendingAJpegAsAFileStripsEverythingAndRenamesIt() {
        val src = taggedJpeg(ExifInterface.ORIENTATION_NORMAL)
        val out = TgOut.prepare(context, Uri.fromFile(src), asFile = true)!!
        assertEquals("photo.jpg", out.file.name)
        assertFalse(String(out.file.readBytes(), Charsets.ISO_8859_1).contains("AcmeCam"))
        assertFalse(ExifInterface(out.file.path).getLatLong(FloatArray(2)))
        val doc = File(context.cacheDir, "paper.pdf").apply { writeBytes(ByteArray(10)) }
        assertEquals("paper.pdf", TgOut.prepare(context, Uri.fromFile(doc), asFile = true)!!.file.name)
    }
}
