package com.metrowin.metrogram.telegram

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Before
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

/** What leaves the phone: copies in the private cache, no EXIF position in a photo, files kept apart, nothing left behind. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class TgOutTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    // The provider keeps its folders in a static map; each test has a cache folder of its own.
    @Before fun forgetProviders() {
        (androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null) as MutableMap<*, *>).clear()
    }

    /** A real JPEG with a position (Milan) and an orientation in its EXIF. */
    private fun jpeg(w: Int, h: Int, orientation: Int = ExifInterface.ORIENTATION_NORMAL, name: String = "pic.jpg"): File {
        val f = File(context.cacheDir, "src_$name").apply { parentFile!!.mkdirs() }
        f.outputStream().use { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(f.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "45/1,27/1,51/1")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "9/1,11/1,24/1")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
            setAttribute(ExifInterface.TAG_GPS_ALTITUDE, "120/1")
            saveAttributes()
        }
        return f
    }

    private fun hasPosition(f: File) = ExifInterface(f.path).getLatLong(FloatArray(2)) || ExifInterface(f.path).getAttribute(ExifInterface.TAG_GPS_LATITUDE) != null

    @Test fun theTestPhotoReallyCarriesAPosition() {
        assertTrue(hasPosition(jpeg(40, 30)))
    }

    @Test fun aPhotoIsDrawnAgainWithoutAnyPositionAndUpright() {
        val src = jpeg(80, 40, ExifInterface.ORIENTATION_ROTATE_90)
        val out = TgOut.prepare(context, Uri.fromFile(src), asFile = false)!!
        assertEquals(OutKind.Photo, out.kind)
        assertFalse(hasPosition(out.file))
        assertNull(ExifInterface(out.file.path).getAttribute(ExifInterface.TAG_ORIENTATION)?.takeIf { it != "0" && it != "1" })
        // 80 wide by 40 high turned a quarter: 40 by 80.
        assertEquals(40, out.w)
        assertEquals(80, out.h)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(out.file.path, bounds)
        assertEquals(40, bounds.outWidth)
        // The copy lives in its own folder of the private cache, and the original is untouched.
        assertTrue(out.file.path.startsWith(File(context.cacheDir, "send").path))
        assertTrue(hasPosition(src))
    }

    @Test fun aBigPhotoIsShrunk() {
        val src = jpeg(5200, 1300, name = "big.jpg")
        val out = TgOut.prepare(context, Uri.fromFile(src), asFile = false)!!
        assertTrue(maxOf(out.w, out.h) <= TgOut.MAX_SIDE)
        assertTrue(maxOf(out.w, out.h) > 1000)
    }

    @Test fun aPhotoSentAsAFileLosesItsPositionToo() {
        val src = jpeg(40, 30)
        val out = TgOut.prepare(context, Uri.fromFile(src), asFile = true)!!
        assertEquals(OutKind.Doc, out.kind)
        // The name of a picture is not sent: it can say who, where and when.
        assertEquals("photo.jpg", out.file.name)
        assertFalse(hasPosition(out.file))
        assertTrue(hasPosition(src))
    }

    @Test fun stripPositionTakesTheTagsOutOfTheFileItself() {
        val f = jpeg(40, 30)
        assertTrue(TgOut.stripPosition(f))
        assertFalse(hasPosition(f))
    }

    @Test fun anyOtherFileIsCopiedAsItIsUnderASafeName() {
        val src = File(context.cacheDir, "notes.txt").apply { writeText("hello") }
        val out = TgOut.prepare(context, Uri.fromFile(src), asFile = false)!!
        assertEquals(OutKind.Doc, out.kind)
        assertEquals("hello", out.file.readText())
        assertEquals("notes.txt", out.file.name)
    }

    @Test fun aFileThatCannotBeReadIsRefused() {
        assertNull(TgOut.prepare(context, Uri.fromFile(File(context.cacheDir, "missing.bin")), asFile = true))
        // ...and leaves no folder behind.
        assertTrue(File(context.cacheDir, "send").listFiles().orEmpty().all { it.list().orEmpty().isNotEmpty() || !it.exists() })
    }

    @Test fun aCameraShotBecomesAPhotoAndTheOriginalGoes() {
        val shot = TgOut.cameraTarget(context)
        jpeg(60, 30).copyTo(shot, true)
        val out = TgOut.prepareCamera(context, shot, asFile = false)!!
        assertEquals(OutKind.Photo, out.kind)
        assertFalse(hasPosition(out.file))
        assertFalse(shot.exists())
        // A shot that was never taken is nothing.
        val none = TgOut.cameraTarget(context)
        assertNull(TgOut.prepareCamera(context, none, asFile = false))
    }

    @Test fun aRoundVideoThatCannotBeReadOrIsMissingGivesNothingAndTheShotGoes() {
        val shot = TgOut.roundTarget(context).also { it.writeBytes(ByteArray(64)) }
        assertNull(TgOut.prepareRound(context, shot))
        assertFalse(shot.exists())
        assertNull(TgOut.prepareRound(context, TgOut.roundTarget(context)))
        // Nothing is left in the folder of the files to send.
        assertTrue(File(context.cacheDir, "send").listFiles().orEmpty().none { it.walkTopDown().any { f -> f.isFile && f.name == "round.mp4" } })
    }

    @Test fun droppingAFileTakesItsFolderAndOldLeftoversAreSwept() {
        val f = TgOut.target(context, "send", "x.bin").also { it.writeText("x") }
        val dir = f.parentFile!!
        TgOut.drop(f)
        assertFalse(f.exists())
        assertFalse(dir.exists())
        val old = TgOut.target(context, "send", "old.bin").also { it.writeText("x") }
        val fresh = TgOut.target(context, "send", "new.bin").also { it.writeText("x") }
        old.parentFile!!.setLastModified(System.currentTimeMillis() - 3 * 24 * 3600 * 1000L)
        TgOut.sweep(context)
        assertFalse(old.exists())
        assertTrue(fresh.exists())
    }

    @Test fun anotherAppGetsAReadOnlyContentAddressOfACopy() {
        val src = File(context.cacheDir, "doc.pdf").apply { writeText("pdf") }
        val uri = TgOut.shareUri(context, src, "doc.pdf")
        assertNotNull(uri)
        assertEquals("content", uri!!.scheme)
        assertEquals(context.packageName + ".files", uri.authority)
        assertTrue(uri.path!!.contains("open"))
        // A path outside the two folders of the provider is refused.
        val inside = File(context.filesDir, "secret.txt").apply { writeText("s") }
        assertTrue(runCatching { androidx.core.content.FileProvider.getUriForFile(context, TgOut.authority(context), inside) }.isFailure)
    }
}
