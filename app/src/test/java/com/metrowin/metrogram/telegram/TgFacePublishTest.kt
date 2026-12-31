package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Photos of chats that arrive together make the lists again once, not once each. */
class TgFacePublishTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val store = TgStore(scope, { TdApi.Ok() })

    @After fun end() = scope.cancel()

    @Test fun photosThatArriveTogetherArePublishedOnce() {
        store.faceIds += listOf(11, 12)
        store.onUpdate(TdApi.UpdateFile(tdFile(11, 100, "/a.jpg", done = true)))
        assertTrue(store.publishWaiting)
        store.onUpdate(TdApi.UpdateFile(tdFile(12, 100, "/b.jpg", done = true)))
        val until = System.currentTimeMillis() + 2000
        while (store.publishWaiting && System.currentTimeMillis() < until) Thread.sleep(10)
        assertFalse(store.publishWaiting)
        // The same news again changes nothing and asks for nothing.
        store.onUpdate(TdApi.UpdateFile(tdFile(11, 100, "/a.jpg", done = true)))
        assertEquals(false, store.publishWaiting)
    }

    /** A page that took the face before the file was down sees it come: the tick moves and the store gives the newer file. */
    @Test fun anOldCopyOfAFaceCanBeBroughtUpToDate() {
        store.faceIds += 11
        val before = store.faceTick.value
        store.onUpdate(TdApi.UpdateFile(tdFile(11, 100, "/a.jpg", done = true)))
        assertTrue(store.faceTick.value > before)
        assertEquals("/a.jpg", store.fileNow(11)?.path)
    }

    @Test fun aNewPhotoOfAChatIsTaken() {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Ada")))
        store.onUpdate(TdApi.UpdateChatPhoto(5, TdApi.ChatPhotoInfo(tdFile(21, 10), tdFile(22, 10), null, false, false)))
        assertEquals(21, store.chats[5]!!.photo!!.small.id)
    }

    /** The page of information of a group (and of a person whose own record carries no photo) shows the photo of the chat, not the initials. */
    @Test fun theInformationPageHasThePhotoOfTheChat() = kotlinx.coroutines.runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Ada").apply { photo = TdApi.ChatPhotoInfo(tdFile(21, 10), tdFile(22, 10), null, false, false) }))
        assertEquals(21, TgInfo(store).info(5)!!.face!!.file.id)
    }
}
