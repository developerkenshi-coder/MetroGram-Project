package com.metrowin.metrogram.telegram

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgBitmapsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun png(name: String, w: Int, h: Int): File =
        tmp.newFile(name).also { f -> f.outputStream().use { createBitmap(w, h).compress(Bitmap.CompressFormat.PNG, 100, it) } }

    @Test fun aBigPictureIsReadAtASmallerSizeButNeverBelowTheAskedSide() {
        val big = png("big.png", 2000, 1000)
        val bmp = TgBitmaps.file(big.path, 640)!!
        // 2000 / 2 = 1000 >= 640 and 2000 / 4 = 500 < 640: sample size 2.
        assertEquals(1000, bmp.width)
        assertTrue(maxOf(bmp.width, bmp.height) >= 640)
    }

    @Test fun aSmallPictureIsReadAsItIs() {
        val bmp = TgBitmaps.file(png("small.png", 300, 200).path, 640)!!
        assertEquals(300, bmp.width)
        assertEquals(200, bmp.height)
    }

    @Test fun theSamePictureAtTheSameSizeComesFromTheCache() {
        val f = png("same.png", 400, 400)
        assertSame(TgBitmaps.file(f.path, 640), TgBitmaps.file(f.path, 640))
    }

    @Test fun theBytesOfAPictureAreDecoded() {
        val out = java.io.ByteArrayOutputStream().also { createBitmap(8, 6).compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertNotNull(TgBitmaps.bytes(out.toByteArray()))
    }
}
