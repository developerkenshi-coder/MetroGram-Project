package com.metrowin.metrogram.telegram

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The media in the store: files that come down, the policy of the user, albums, sending, taking back, voting. A made-up TDLib. */
class TgMediaStoreTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private var policy = TgAuto.Tap
    private var wifi = false
    private var charging = false
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, auto = { policy }, wifi = { wifi }, charging = { charging })

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()
    private fun open(vararg history: TdApi.Message, chat: TdApi.Chat = chatOf(1, "Ada")) {
        store.onUpdate(TdApi.UpdateNewChat(chat))
        answer = { if (it is TdApi.GetChatHistory) messages(*history) else TdApi.Ok() }
        store.open(chat.id)
    }

    private fun photoOf(b: TgBubble) = b.media as TgMedia.Photo
    private fun last() = store.conv.value!!.bubbles.last()
    private fun temp(name: String = "p.jpg") = File.createTempFile("tgtest", name).apply { writeBytes(ByteArray(10)); deleteOnExit() }

    @Test fun aFileOverTheAutomaticLimitSaysSoOnlyWhenTheDownloadIsOn() {
        val doc = TgMedia.Doc(TgFile(1, 50L shl 20, null, false, false, 0, false, 0), "a.pdf", "application/pdf", null, null)
        assertFalse(store.overAutoLimit(doc, doc.file.size))
        policy = TgAuto.Always
        assertTrue(store.overAutoLimit(doc, doc.file.size))
        assertFalse(store.overAutoLimit(doc, 1000))
    }

    @Test fun theProgressOfAFileReachesTheBubble() {
        open(photoMsg(5, 1))
        val shown = { photoOf(last()).shown()!!.file }
        assertFalse(shown().done)
        store.onUpdate(TdApi.UpdateFile(tdFile(11, 20_000, loading = true, got = 10_000)))
        assertTrue(shown().loading)
        assertEquals(0.5f, shown().progress, 0.001f)
        store.onUpdate(TdApi.UpdateFile(tdFile(11, 20_000, "/data/p.jpg", done = true, got = 20_000)))
        assertTrue(shown().done)
        assertEquals("/data/p.jpg", shown().path)
        // The big one is a file of its own.
        assertFalse(photoOf(last()).full()!!.file.done)
    }

    @Test fun aDownloadTheUserAskedForIsCopiedToTheFolderOfDownloadsButAnAutomaticOneIsNot() {
        val saved = java.util.Collections.synchronizedList(mutableListOf<Pair<String, String>>())
        store.saveDownload = { f, n -> saved += f.path to n }
        policy = TgAuto.Always
        open(media(7, 1, docContent(tdFile(31, 5000), "report.pdf")), photoMsg(5, 1))
        // The photo came by the rules: finished, it is not copied.
        store.onUpdate(TdApi.UpdateFile(tdFile(11, 20_000, "/data/p.jpg", done = true)))
        assertTrue(saved.isEmpty())
        // The document was asked for with a tap: finished, it is copied once, with its name.
        store.download(31, manual = true)
        store.onUpdate(TdApi.UpdateFile(tdFile(31, 5000, "/data/r.pdf", done = true)))
        store.onUpdate(TdApi.UpdateFile(tdFile(31, 5000, "/data/r.pdf", done = true)))
        // The copy runs off the main thread.
        for (i in 0 until 100) { if (saved.isNotEmpty()) break; Thread.sleep(20) }
        Thread.sleep(100)
        assertEquals(listOf("/data/r.pdf" to "report.pdf"), saved.toList())
    }

    @Test fun theDownloadArrowOfAVideoOrAPhotoDoesNotSaveItOutsideTheApp() {
        val saved = java.util.Collections.synchronizedList(mutableListOf<String>())
        store.saveDownload = { f, _ -> saved += f.path }
        open(media(8, 1, videoContent(tdFile(31, 5000))), photoMsg(5, 1))
        store.download(31, manual = true); store.download(11, manual = true)
        store.onUpdate(TdApi.UpdateFile(tdFile(31, 5000, "/data/v.mp4", done = true)))
        store.onUpdate(TdApi.UpdateFile(tdFile(11, 20_000, "/data/p.jpg", done = true)))
        Thread.sleep(200)
        assertTrue(saved.isEmpty())
    }

    @Test fun aFileJustLookedAtIsNeverCopiedToTheFolderOfDownloads() {
        val saved = java.util.Collections.synchronizedList(mutableListOf<String>())
        store.saveDownload = { f, _ -> saved += f.path }
        open(media(8, 1, docContent(tdFile(31, 5000), "report.pdf")))
        // The viewer, the sticker panel and the like fetch without the button of download.
        store.download(31, 4)
        store.onUpdate(TdApi.UpdateFile(tdFile(31, 5000, "/data/r.pdf", done = true)))
        Thread.sleep(200)
        assertTrue(saved.isEmpty())
    }

    @Test fun aChatIsNotDrawnAgainForEveryStepOfAMovingFile() {
        open(photoMsg(5, 1))
        var drawn = 0
        val job = scope.launch(kotlinx.coroutines.Dispatchers.Unconfined) { store.conv.collect { drawn++ } }
        val before = drawn
        for (i in 1..20) store.onUpdate(TdApi.UpdateFile(tdFile(11, 20_000, loading = true, got = i * 100L)))
        // The clock does not move: only the first step is drawn.
        assertEquals(1, drawn - before)
        store.onUpdate(TdApi.UpdateFile(tdFile(11, 20_000, "/data/p.jpg", done = true)))
        assertEquals(2, drawn - before)
        job.cancel()
    }

    @Test fun aVoiceMessageOrAChatThatForbidsSavingIsNeverCopied() {
        val saved = java.util.Collections.synchronizedList(mutableListOf<String>())
        store.saveDownload = { f, _ -> saved += f.path }
        open(media(7, 1, voiceContent(tdFile(51, 4000))), media(8, 1, docContent(tdFile(31, 5000))), chat = chatOf(1, "Ada").apply { hasProtectedContent = true })
        store.download(51, manual = true); store.download(31, manual = true)
        store.onUpdate(TdApi.UpdateFile(tdFile(51, 4000, "/data/v.oga", done = true)))
        store.onUpdate(TdApi.UpdateFile(tdFile(31, 5000, "/data/r.pdf", done = true)))
        Thread.sleep(200)
        assertTrue(saved.isEmpty())
    }

    @Test fun aChatThatIsNotOpenGetsItsPhotosByTheRulesToo() {
        policy = TgAuto.Always
        store.onUpdate(TdApi.UpdateNewChat(chatOf(2, "Other")))
        store.onUpdate(TdApi.UpdateNewMessage(photoMsg(9, 2, small = 21, big = 22)))
        assertEquals(listOf(21), all<TdApi.DownloadFile>().map { it.fileId })
    }

    private fun videoArrives(n: Int) = store.onUpdate(TdApi.UpdateNewMessage(media(n.toLong(), 2, videoContent(tdFile(100 + n, 2L shl 20)))))

    @Test fun aVideoThatTdlibSaysIsAlreadyDownDoesNotKeepASlotOfTheLineForEver() {
        policy = TgAuto.Always
        store.onUpdate(TdApi.UpdateNewChat(chatOf(2, "Other")))
        // The answer of the start says "whole" and no update follows: the slot must be free again, or after eight of them no video ever starts.
        answer = { if (it is TdApi.DownloadFile) tdFile(it.fileId, 2L shl 20, "/data/v${it.fileId}.mp4", done = true) else TdApi.Ok() }
        (1..9).forEach(::videoArrives)
        assertEquals((101..109).toList(), all<TdApi.DownloadFile>().map { it.fileId })
    }

    @Test fun aVideoThatStopsWithoutEndingDoesNotKeepASlotOfTheLineForEver() {
        policy = TgAuto.Always
        store.onUpdate(TdApi.UpdateNewChat(chatOf(2, "Other")))
        answer = { if (it is TdApi.DownloadFile) tdFile(it.fileId, 2L shl 20, loading = true) else TdApi.Ok() }
        (1..8).forEach(::videoArrives)
        // TDLib gives up on each (no network, file gone): not whole, not moving. The line is full of them until this is seen.
        (1..8).forEach { store.onUpdate(TdApi.UpdateFile(tdFile(100 + it, 2L shl 20))) }
        videoArrives(9)
        assertTrue(109 in all<TdApi.DownloadFile>().map { it.fileId })
    }

    @Test fun aSmartDownloadStartsWhenTheChargerComesAndTheLineIsLookedAtAgain() {
        wifi = true
        store.box.setSmart(true)
        store.box.favorite(2, true)
        store.onUpdate(TdApi.UpdateNewChat(chatOf(2, "Other")))
        videoArrives(1)
        // On Wi-Fi but not charging: it waits.
        assertTrue(all<TdApi.DownloadFile>().isEmpty())
        charging = true
        store.tick()
        assertEquals(listOf(101), all<TdApi.DownloadFile>().map { it.fileId })
    }

    @Test fun aDownloadThatStoppedIsTriedAgainAtTheNextLookButOnlyThreeTimes() {
        policy = TgAuto.Always
        store.onUpdate(TdApi.UpdateNewChat(chatOf(2, "Other")))
        answer = { if (it is TdApi.DownloadFile) tdFile(it.fileId, 2L shl 20, loading = true) else TdApi.Ok() }
        videoArrives(1)
        repeat(5) {
            // TDLib gives up (the network went), then the next look at the line.
            store.onUpdate(TdApi.UpdateFile(tdFile(101, 2L shl 20)))
            store.tick()
        }
        assertEquals(4, all<TdApi.DownloadFile>().count { it.fileId == 101 })
    }

    @Test fun theCommandSaveToThePhoneSavesAnyFileAVoiceTooAndADoneFileAtOnce() {
        val saved = java.util.Collections.synchronizedList(mutableListOf<Pair<String, String>>())
        store.saveDownload = { f, n -> saved += f.path to n }
        open(media(7, 1, voiceContent(tdFile(51, 4000))), media(8, 1, docContent(tdFile(31, 5000), "report.pdf")))
        // A file already on the phone is copied at once, without a download.
        store.onUpdate(TdApi.UpdateFile(tdFile(31, 5000, "/data/r.pdf", done = true)))
        val doc = store.conv.value!!.bubbles.first { it.kind == TgKind.Document }
        assertTrue(store.saveToDevice(1, doc.media!!))
        assertTrue(all<TdApi.DownloadFile>().isEmpty())
        // A voice message that is not down yet is downloaded, then copied when whole.
        val voice = store.conv.value!!.bubbles.first { it.kind == TgKind.Voice }
        assertTrue(store.saveToDevice(1, voice.media!!))
        assertEquals(51, all<TdApi.DownloadFile>().single().fileId)
        store.onUpdate(TdApi.UpdateFile(tdFile(51, 4000, "/data/v.oga", done = true)))
        for (i in 0 until 100) { if (saved.size >= 2) break; Thread.sleep(20) }
        assertEquals(setOf("/data/r.pdf" to "report.pdf", "/data/v.oga" to "voice"), saved.toSet())
    }

    @Test fun aTapDownloadsAndAStopCancels() {
        open()
        store.download(11)
        assertEquals(16, all<TdApi.DownloadFile>().single().priority)
        assertEquals(11, all<TdApi.DownloadFile>().single().fileId)
        store.cancelDownload(11)
        assertEquals(11, all<TdApi.CancelDownloadFile>().single().fileId)
    }

    @Test fun byDefaultNothingComesDownWithoutATap() {
        open()
        store.onUpdate(TdApi.UpdateNewMessage(photoMsg(6, 1)))
        assertTrue(all<TdApi.DownloadFile>().isEmpty())
        // ...but the tiny preview is in the message.
        assertNotNull(photoOf(last()).mini)
    }

    @Test fun onWifiOnlyTheSmallSizeComesAndOnlyOnWifi() {
        policy = TgAuto.Wifi
        open()
        store.onUpdate(TdApi.UpdateNewMessage(photoMsg(6, 1)))
        assertTrue(all<TdApi.DownloadFile>().isEmpty())
        wifi = true
        store.onUpdate(TdApi.UpdateNewMessage(photoMsg(7, 1, small = 21, big = 22)))
        assertEquals(listOf(21), all<TdApi.DownloadFile>().map { it.fileId })
        assertEquals(1, all<TdApi.DownloadFile>().single().priority)
    }

    @Test fun ofOurOwnOnlyThePhotoAndNeverAVideoOverTheLimitByThemselves() {
        policy = TgAuto.Always
        open()
        store.onUpdate(TdApi.UpdateNewMessage(photoMsg(6, 1, outgoing = true)))
        assertEquals(listOf(11), all<TdApi.DownloadFile>().map { it.fileId })
        // A video over the limit of the choice (30 MB) waits for a touch: only its still comes.
        store.onUpdate(TdApi.UpdateNewMessage(media(7, 1, videoContent(tdFile(31, 31L shl 20), tdFile(32)))))
        assertEquals(listOf(11, 32), all<TdApi.DownloadFile>().map { it.fileId })
        store.onUpdate(TdApi.UpdateNewMessage(media(8, 1, voiceContent(tdFile(33, 4000)))))
        assertEquals(listOf(11, 32, 33), all<TdApi.DownloadFile>().map { it.fileId })
    }

    @Test fun theHistoryIsFetchedByThePolicyToo() {
        policy = TgAuto.Always
        open(photoMsg(5, 1, small = 41, big = 42))
        assertEquals(listOf(41), all<TdApi.DownloadFile>().map { it.fileId }.distinct())
    }

    @Test fun picturesOfOneAlbumAreOneBubble() {
        open(photoMsg(5, 1, small = 51, big = 52, album = 77, caption = "trip"), photoMsg(6, 1, small = 53, big = 54, album = 77), photoMsg(7, 1))
        val b = store.conv.value!!.bubbles
        assertEquals(2, b.size)
        assertEquals(2, b.first().parts.size)
        assertEquals("trip", b.first().text)
    }

    @Test fun theFaceOfAChatComesWithTheTinyPreviewThenTheFile() {
        val c = chatOf(3, "Bob").apply { photo = TdApi.ChatPhotoInfo(tdFile(61, 3000), tdFile(62, 90_000), TdApi.Minithumbnail(8, 8, byteArrayOf(1)), false, false) }
        store.onUpdate(TdApi.UpdateNewChat(c))
        val face = store.main.value.single().face!!
        assertNotNull(face.mini)
        assertFalse(face.file.done)
        store.onUpdate(TdApi.UpdateFile(tdFile(61, 3000, "/data/a.jpg", done = true)))
        // Photos are published a moment later, together.
        val until = System.currentTimeMillis() + 2000
        while (store.publishWaiting && System.currentTimeMillis() < until) Thread.sleep(10)
        assertTrue(store.main.value.single().face!!.file.done)
    }

    // ---- sending

    private fun out(kind: OutKind = OutKind.Photo, f: File = temp()) = TgOutgoing(f, kind, 100, 80, 0)

    @Test fun aPhotoGoesAsAPhotoWithItsCaptionAndAnAlbumAsAnAlbum() {
        open()
        answer = { if (it is TdApi.SendMessage) media(900, 1, photoContent(photo()), true) else if (it is TdApi.SendMessageAlbum) messages(media(901, 1, photoContent(photo()), true), media(902, 1, photoContent(photo()), true)) else TdApi.Ok() }
        store.sendMedia(listOf(out()), "  hello ")
        val m = all<TdApi.SendMessage>().single().inputMessageContent as TdApi.InputMessagePhoto
        assertEquals("hello", m.caption.text)
        assertEquals(100, m.photo.width)
        store.sendMedia(listOf(out(), out(OutKind.Video)), "two")
        val album = all<TdApi.SendMessageAlbum>().single()
        assertEquals(2, album.inputMessageContents.size)
        assertEquals("two", (album.inputMessageContents[0] as TdApi.InputMessagePhoto).caption.text)
        assertEquals("", (album.inputMessageContents[1] as TdApi.InputMessageVideo).caption.text)
    }

    @Test fun aPictureAndAFileAreTwoSendsBecauseAnAlbumHoldsOneKind() {
        open()
        store.sendMedia(listOf(out(), out(OutKind.Doc)), "c")
        assertEquals(2, all<TdApi.SendMessage>().size)
        val doc = all<TdApi.SendMessage>().map { it.inputMessageContent }.filterIsInstance<TdApi.InputMessageDocument>().single()
        // A file stays a file: TDLib does not guess its type again.
        assertTrue(doc.document.disableContentTypeDetection)
    }

    @Test fun theCopyOfAPhotoStaysWhenTheSendIsDone() {
        open()
        val f = temp()
        answer = { if (it is TdApi.SendMessage) media(900, 1, photoContent(photo()), true) else TdApi.Ok() }
        store.sendMedia(listOf(out(f = f)), "")
        assertTrue(f.exists())
        // Still there while it uploads, and for a retry if it fails.
        store.onUpdate(TdApi.UpdateMessageSendFailed(media(901, 1, photoContent(photo()), true), 900, TdApi.Error(500, "x")))
        assertTrue(f.exists())
        store.onUpdate(TdApi.UpdateMessageSendSucceeded(media(902, 1, photoContent(photo()), true), 900))
        // TDLib goes on naming it: without it the photo shows blurred.
        assertTrue(f.exists())
    }

    @Test fun aRefusedSendDropsTheCopyAndSaysSo() {
        open()
        val f = temp()
        answer = { if (it is TdApi.SendMessage) TdApi.Error(400, "FILE_TOO_BIG") else TdApi.Ok() }
        store.sendMedia(listOf(out(f = f)), "")
        assertFalse(f.exists())
        assertNotNull(store.notice.value)
    }

    @Test fun cancellingASendingMessageDeletesItAndItsCopy() {
        open()
        val f = temp()
        answer = { if (it is TdApi.SendMessage) media(900, 1, photoContent(photo()), true) else TdApi.Ok() }
        store.sendMedia(listOf(out(f = f)), "")
        store.delete(900, false)
        assertFalse(f.exists())
        assertEquals(900L, all<TdApi.DeleteMessages>().single().messageIds.single())
    }

    @Test fun retryAsksTdlibToSendTheMessageAgain() {
        open()
        store.retry(77)
        val r = all<TdApi.ResendMessages>().single()
        assertEquals(1L, r.chatId)
        assertEquals(77L, r.messageIds.single())
    }

    @Test fun aVoiceMessageGoesAsOggFromTheCache() {
        open()
        val f = temp("v.ogg")
        answer = { if (it is TdApi.SendMessage) media(900, 1, voiceContent(tdFile(1)), true) else TdApi.Ok() }
        store.sendVoice(f, 5)
        val v = all<TdApi.SendMessage>().single().inputMessageContent as TdApi.InputMessageVoiceNote
        assertEquals(5, v.voiceNote.duration)
        assertEquals(f.path, (v.voiceNote.voiceNote as TdApi.InputFileLocal).path)
    }

    @Test fun nothingIsSentWhenNoChatIsOpenAndTheCopyGoes() {
        val f = temp()
        store.sendMedia(listOf(out(f = f)), "x")
        assertTrue(all<TdApi.SendMessage>().isEmpty())
        assertFalse(f.exists())
    }

    @Test fun aLocationAndAContactAreSentAsThey() {
        open()
        store.onUpdate(TdApi.UpdateUser(userOf(5, "Ada", "Lovelace").apply { phoneNumber = "+39333" }))
        store.sendLocation(45.5, 9.2)
        val loc = all<TdApi.SendMessage>().last().inputMessageContent as TdApi.InputMessageLocation
        assertEquals(45.5, loc.location.latitude, 0.0)
        store.sendContact(5)
        val c = (all<TdApi.SendMessage>().last().inputMessageContent as TdApi.InputMessageContact).contact
        assertEquals("+39333", c.phoneNumber)
        assertEquals("Ada", c.firstName)
        store.sendContact(6)
        assertEquals(2, all<TdApi.SendMessage>().size)
    }

    @Test fun aVoteGoesToTelegramAndTheNewNumbersComeBack() {
        open(media(5, 1, pollContent("Mon", "Tue")))
        store.vote(5, intArrayOf(1))
        assertEquals(1, all<TdApi.SetPollAnswer>().single().optionIds.single())
        assertFalse((last().media as TgMedia.Poll).voted)
        store.onUpdate(TdApi.UpdatePoll((pollContent("Mon", "Tue", voted = 1)).poll))
        assertTrue((last().media as TgMedia.Poll).voted)
    }
}
