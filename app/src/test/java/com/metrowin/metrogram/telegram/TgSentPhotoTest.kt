package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TgSentPhotoTest {
    private val sent = mutableListOf<TdApi.Function<*>>()
    private val store = TgStore(CoroutineScope(Dispatchers.Unconfined), { f -> sent += f; TdApi.Ok() })

    @Test
    fun theCopyOfASentPhotoStays() {
        val temp = File.createTempFile("photo", ".jpg")
        store.temps[1] = temp
        store.dropSent(1, TdApi.MessagePhoto())
        assertTrue(temp.exists())
        temp.delete()
    }

    @Test
    fun theCopyOfASentVideoGoes() {
        val temp = File.createTempFile("video", ".mp4")
        store.temps[1] = temp
        store.dropSent(1, TdApi.MessageDocument(TdApi.Document().apply { document = TdApi.File() }, null))
        assertFalse(temp.exists())
    }

    @Test
    fun aFileThatIsGoneIsFetchedAgainOnce() {
        store.heal(5)
        store.heal(5)
        assertEquals(listOf(TdApi.DeleteFile::class, TdApi.DownloadFile::class), sent.map { it::class })
    }

    @Test
    fun ourOwnPhotoThatIsNotHereComesDown() {
        val file = TdApi.File().apply { id = 7; size = 1000; local = TdApi.LocalFile(); remote = TdApi.RemoteFile() }
        val size = TdApi.PhotoSize("x", file, 800, 600, IntArray(0))
        val store = TgStore(CoroutineScope(Dispatchers.Unconfined), { f -> sent += f; TdApi.Ok() }, auto = { TgAuto.Always })
        store.autoFetch(TdApi.Message().apply { isOutgoing = true; content = TdApi.MessagePhoto().apply { photo = TdApi.Photo(false, null, arrayOf(size)) } })
        assertEquals(listOf(7), sent.filterIsInstance<TdApi.DownloadFile>().map { it.fileId })
    }
}
