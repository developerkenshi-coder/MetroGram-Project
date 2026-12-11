package com.metrowin.metrogram.telegram

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Reading a file the person picked: whole when small, refused (not cut) when over the limit. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgFileIoTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun aSmallFileIsReadWholeAndABigOneIsRefused() = runBlocking {
        val small = Uri.parse("content://t/small"); val big = Uri.parse("content://t/big")
        val bytes = ByteArray(30_000) { (it % 251).toByte() }
        shadowOf(context.contentResolver).registerInputStream(small, ByteArrayInputStream(bytes))
        shadowOf(context.contentResolver).registerInputStream(big, ByteArrayInputStream(ByteArray((TgFileIo.MAX_READ + 1).toInt())))
        assertArrayEquals(bytes, TgFileIo.read(context, small))
        assertNull(TgFileIo.read(context, big))
        assertNull(TgFileIo.read(context, Uri.parse("content://t/none")))
    }
}
