package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The gallery of all media: one search over all chats, pages, one view pictures left out, tiles drawn again when a file comes. */
class TgGalleryStoreTest {
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(CoroutineScope(Dispatchers.Unconfined), { f -> sent += f; answer(f) })

    private fun found(next: String, vararg m: TdApi.Message) = TdApi.FoundMessages(m.size, m, next)

    @Test fun oneSearchOverAllChatsWithTheFilterOfTheKindAndTheNextOffset() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(1, "Ada")))
        store.onUpdate(TdApi.UpdateNewChat(chatOf(2, "Bob")))
        answer = { found("n1", photoMsg(5, 1, small = 11, big = 12), media(6, 2, videoContent(tdFile(31, 4L shl 20), tdFile(32)))) }
        val page = store.gallery(TgGalleryKind.All, "")!!
        val s = sent.filterIsInstance<TdApi.SearchMessages>().single()
        assertTrue(s.filter is TdApi.SearchMessagesFilterPhotoAndVideo)
        assertNull(s.chatList)
        assertEquals("", s.offset)
        assertEquals("n1", page.next)
        assertEquals(listOf("Ada", "Bob"), page.items.map { it.title })
        store.gallery(TgGalleryKind.Videos, "n1")
        assertTrue(sent.filterIsInstance<TdApi.SearchMessages>().last().filter is TdApi.SearchMessagesFilterVideo)
        assertEquals("n1", sent.filterIsInstance<TdApi.SearchMessages>().last().offset)
    }

    @Test fun aOneViewPictureNeverEntersTheGalleryAndAFailureIsNull() = runBlocking {
        val secret = media(7, 1, TdApi.MessagePhoto(photo(size("m", tdFile(21, 100), 320, 240)), null, ft(""), false, false, true))
        answer = { found("", secret, photoMsg(8, 1)) }
        assertEquals(listOf(8L), store.gallery(TgGalleryKind.Photos, "")!!.items.map { it.message.id })
        answer = { err(500, "x") }
        assertNull(store.gallery(TgGalleryKind.All, ""))
    }

    @Test fun aTileIsDrawnAgainWhenItsFileComes() = runBlocking {
        answer = { found("", photoMsg(5, 1, small = 11, big = 12)) }
        val item = store.gallery(TgGalleryKind.All, "")!!.items.single()
        assertEquals(false, (store.bubbleOf(item.message).media as TgMedia.Photo).shown()!!.file.done)
        val before = store.galleryTick.value
        store.onUpdate(TdApi.UpdateFile(tdFile(11, 20_000, "/p.jpg", done = true)))
        assertEquals(before + 1, store.galleryTick.value)
        assertEquals(true, (store.bubbleOf(item.message).media as TgMedia.Photo).shown()!!.file.done)
    }
}
