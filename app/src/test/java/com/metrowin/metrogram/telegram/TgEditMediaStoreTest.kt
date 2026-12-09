package com.metrowin.metrogram.telegram

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Editing the caption, replacing the media and sending to be seen once: what goes to TDLib, with a made-up one. */
class TgEditMediaStoreTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, auto = { TgAuto.Tap }, wifi = { false })

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()
    private fun open(vararg history: TdApi.Message) {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(1, "Ada")))
        answer = { if (it is TdApi.GetChatHistory) messages(*history) else TdApi.Ok() }
        store.open(1)
    }
    private fun temp() = File.createTempFile("tgtest", "p.jpg").apply { writeBytes(ByteArray(10)); deleteOnExit() }
    private fun out(f: File = temp(), once: Boolean = false) = TgOutgoing(f, OutKind.Photo, 100, 80, 0).once(once)

    @Test fun theWordsOfAPhotoAreItsCaptionAndMayBeTakenAway() {
        open(photoMsg(5, 1, outgoing = true, caption = "old"))
        store.edit(5, "new")
        val e = all<TdApi.EditMessageCaption>().single()
        assertEquals(5L, e.messageId)
        assertEquals("new", e.caption.text)
        store.edit(5, "  ")
        assertEquals("", all<TdApi.EditMessageCaption>().last().caption.text)
        assertTrue(all<TdApi.EditMessageText>().isEmpty())
    }

    @Test fun theWordsOfATextMessageStayAText() {
        open(textMsg(5, 1, "old", outgoing = true))
        store.edit(5, "new")
        assertEquals("new", all<TdApi.EditMessageText>().single().inputMessageContent.let { (it as TdApi.InputMessageText).text.text })
        assertTrue(all<TdApi.EditMessageCaption>().isEmpty())
    }

    @Test fun theMediaOfASentPhotoIsReplacedAndTheCaptionStays() {
        open(photoMsg(5, 1, outgoing = true, caption = "keep"))
        assertTrue(store.canReplace(5))
        val f = temp()
        store.replaceMedia(5, out(f))
        val e = all<TdApi.EditMessageMedia>().single()
        assertEquals(5L, e.messageId)
        assertEquals("keep", (e.inputMessageContent as TdApi.InputMessagePhoto).caption.text)
        assertTrue(f.exists())
    }

    @Test fun theNewFileGoesWhenTelegramRefusesTheReplacement() {
        open(photoMsg(5, 1, outgoing = true))
        answer = { if (it is TdApi.EditMessageMedia) TdApi.Error(400, "MESSAGE_NOT_MODIFIED") else TdApi.Ok() }
        val f = temp()
        store.replaceMedia(5, out(f))
        assertFalse(f.exists())
    }

    @Test fun aMessageOfSomeoneElseOrAViewOnceOneCannotBeReplaced() {
        open(photoMsg(5, 1, outgoing = false), photoMsg(6, 1, outgoing = true).also { (it.content as TdApi.MessagePhoto).isSecret = true }, textMsg(7, 1, "t", outgoing = true))
        listOf(5L, 6L, 7L).forEach { assertFalse(store.canReplace(it)) }
        val f = temp()
        store.replaceMedia(5, out(f))
        assertTrue(all<TdApi.EditMessageMedia>().isEmpty())
        assertFalse(f.exists())
    }

    @Test fun aViewOnceSendGoesAloneWithTheSelfDestructAndMarksTheBubble() {
        open()
        answer = { if (it is TdApi.SendMessage) media(900, 1, photoContent(photo()), true) else TdApi.Ok() }
        store.sendMedia(listOf(out(once = true), out()), "hi")
        val sends = all<TdApi.SendMessage>().map { it.inputMessageContent as TdApi.InputMessagePhoto }
        assertEquals(2, sends.size)
        assertTrue(all<TdApi.SendMessageAlbum>().isEmpty())
        assertTrue(sends.any { it.selfDestructType is TdApi.MessageSelfDestructTypeImmediately })
        assertTrue(sends.any { it.selfDestructType == null })
    }

    @Test fun aReceivedOneViewPictureIsFlaggedAndNotDownloadedByItself() {
        open()
        val m = photoMsg(6, 1).also { (it.content as TdApi.MessagePhoto).isSecret = true }
        store.onUpdate(TdApi.UpdateNewMessage(m))
        assertTrue(store.conv.value!!.bubbles.last().oneView)
        assertTrue(all<TdApi.DownloadFile>().isEmpty())
    }

    @Test fun openingTheContentTellsTelegramItWasSeen() {
        open()
        store.openContent(1, 6)
        val o = all<TdApi.OpenMessageContent>().single()
        assertEquals(1L, o.chatId)
        assertEquals(6L, o.messageId)
    }
}
