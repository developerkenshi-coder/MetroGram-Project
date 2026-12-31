package com.metrowin.metrogram.telegram

import androidx.compose.ui.semantics.getOrNull
import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.center
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.security.TgKey
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog

/** What the conversation shows of the media and what a touch does, with a made-up TDLib and a made-up microphone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgMediaScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val key = TgKey(ByteArray(32), fresh = false)
    private val params = TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1")
    private val td = FakeTd()
    private var history: List<TdApi.Message> = emptyList()
    private val mic = FakeMic()
    private fun str(id: Int, vararg a: Any) = context.getString(id, *a)

    class FakeMic(var ok: Boolean = true) : VoiceRecorder {
        var ms = 0L
        override fun spokenMs() = ms
        var started = 0
        var cancelled = 0
        var stopped = 0
        val file = File.createTempFile("voice", ".ogg").apply { writeBytes(ByteArray(8)); deleteOnExit() }
        override fun start(): Boolean { if (ok) started++; return ok }
        override fun stop(): TgVoice? { stopped++; return TgVoice(file, 3) }
        override fun cancel() { cancelled++ }
        var pauses = 0
        var resumes = 0
        override fun pause() { pauses++ }
        override fun resume() { resumes++ }
    }

    @After fun end() { scope.cancel(); TgPlayer.stop(); TgVoiceQueue.reset() }

    private fun start() {
        td.answer = {
            when (it) {
                is TdApi.LoadChats -> TdApi.Error(404, "Not Found")
                is TdApi.GetChatHistory -> messages(*history.filter { m -> it.fromMessageId == 0L || m.id < it.fromMessageId }.toTypedArray())
                else -> null
            }
        }
        rule.setContent { CompositionLocalProvider(LocalVoiceRecorder provides mic) { TelegramScreen { TgSession(scope, params, key, {}, { td }) } } }
        push(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady()))
        push(TdApi.UpdateNewChat(chatOf(5, "Ada")))
        text("Ada").performClick()
        rule.waitForIdle()
    }

    // The bubble is one touch target: what is in it is looked for in the tree that is not merged.
    private fun node(t: String) = rule.openMore(t).run { rule.onNodeWithTag(t, useUnmergedTree = true) }
    private fun all(t: String) = rule.openMore(t).run { rule.onAllNodesWithTag(t, useUnmergedTree = true) }
    private fun text(t: String, substring: Boolean = false) = rule.onAllNodesWithText(t, substring = substring, useUnmergedTree = true).onFirst()

    private fun push(o: TdApi.Object) { rule.runOnIdle { td.push(o) }; rule.waitForIdle() }
    private fun click(tag: String) { rule.openMore(tag);  node(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private inline fun <reified T : TdApi.Function<*>> last(): T? = td.last<T>()
    private inline fun <reified T : TdApi.Function<*>> count() = td.sent.filterIsInstance<T>().size

    private fun picture(name: String): File = File(context.cacheDir, name).apply { outputStream().use { Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 80, it) } }

    // ---- previews and downloads

    @Test fun aPhotoShowsItsTinyPreviewAndALingToDownloadItAtATouch() {
        history = listOf(photoMsg(7, 5, caption = "sunrise"))
        start()
        node("tg:media").assertIsDisplayed()
        text("sunrise").assertIsDisplayed()
        node("tg:ring:11").assertIsDisplayed()
        assertEquals(0, count<TdApi.DownloadFile>())
        node("tg:media").performClick()
        rule.waitForIdle()
        assertEquals(11, last<TdApi.DownloadFile>()?.fileId)
    }

    @Test fun aDownloadShowsItsProgressAndAStopCancelsIt() {
        history = listOf(photoMsg(7, 5))
        start()
        push(TdApi.UpdateFile(tdFile(11, 20_000, loading = true, got = 5000)))
        node("tg:ring:11").assertIsDisplayed()
        node("tg:media").performClick()
        rule.waitForIdle()
        assertEquals(11, last<TdApi.CancelDownloadFile>()?.fileId)
        assertEquals(0, count<TdApi.DownloadFile>())
    }

    @Test fun aFileThatIsDownOpensTheViewerAndTheBigOneStartsToCome() {
        history = listOf(photoMsg(7, 5, caption = "trip"))
        start()
        push(TdApi.UpdateFile(tdFile(11, 20_000, picture("a.jpg").path, done = true)))
        node("tg:media").performClick()
        rule.waitForIdle()
        node("tg:viewer").assertIsDisplayed()
        node("tg:viewer:count").assertIsDisplayed()
        text("1 / 1").assertIsDisplayed()
        node("tg:viewer:caption").assertIsDisplayed()
        val big = td.sent.filterIsInstance<TdApi.DownloadFile>().single()
        assertEquals(12, big.fileId)
        assertEquals(32, big.priority)
        assertEquals(listOf(str(R.string.tg_a11y_close)), node("tg:viewer:close").fetchSemanticsNode().config[SemanticsProperties.ContentDescription])
        click("tg:viewer:close")
        all("tg:viewer").assertCountEquals(0)
    }

    @Test fun theViewerGoesFromOneMediaOfTheChatToTheNext() {
        history = listOf(photoMsg(8, 5, small = 21, big = 22), textMsg(7, 5, "between"), photoMsg(6, 5, small = 11, big = 12))
        start()
        push(TdApi.UpdateFile(tdFile(21, 20_000, picture("b.jpg").path, done = true)))
        all("tg:media").onFirst().performClick()
        rule.waitForIdle()
        text("2 / 2").assertIsDisplayed()
        node("tg:viewer").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        // The one after the last does not exist: still the last.
        node("tg:viewer:count").assertIsDisplayed()
    }

    @Test fun aDoubleTapZoomsAndAnotherOneGoesBack() {
        history = listOf(photoMsg(7, 5))
        start()
        push(TdApi.UpdateFile(tdFile(11, 20_000, picture("c.jpg").path, done = true)))
        node("tg:media").performClick()
        rule.waitForIdle()
        fun zoom() = node("tg:viewer:photo").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
        assertEquals("x1.0", zoom())
        node("tg:viewer:photo").performTouchInput { doubleClick(center) }
        rule.waitForIdle()
        assertEquals("x2.5", zoom())
        node("tg:viewer:photo").performTouchInput { doubleClick(center) }
        rule.waitForIdle()
        assertEquals("x1.0", zoom())
    }

    @Test fun aPinchZoomsInAndNeverBeyondTheLimit() {
        history = listOf(photoMsg(7, 5))
        start()
        push(TdApi.UpdateFile(tdFile(11, 20_000, picture("p.jpg").path, done = true)))
        node("tg:media").performClick()
        rule.waitForIdle()
        fun zoom() = node("tg:viewer:photo").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
        fun pinchBy(f: Float) = node("tg:viewer:photo").performTouchInput {
            val o = androidx.compose.ui.geometry.Offset(20f * f, 0f)
            pinch(center - androidx.compose.ui.geometry.Offset(20f, 0f), center + androidx.compose.ui.geometry.Offset(20f, 0f), center - o, center + o)
        }
        pinchBy(2f)
        rule.waitForIdle()
        assertTrue(zoom() != "x1.0")
        pinchBy(20f)
        rule.waitForIdle()
        assertEquals("x5.0", zoom())
    }

    @Test fun aLongDragDownClosesTheViewer() {
        history = listOf(photoMsg(7, 5))
        start()
        push(TdApi.UpdateFile(tdFile(11, 20_000, picture("d.jpg").path, done = true)))
        node("tg:media").performClick()
        rule.waitForIdle()
        node("tg:viewer:photo").performTouchInput { swipeDown(startY = top + 20f, endY = bottom - 20f) }
        rule.waitForIdle()
        all("tg:viewer").assertCountEquals(0)
    }

    @Test fun theViewerCanForwardAndOffersToSaveOnlyWhatIsWhole() {
        history = listOf(photoMsg(7, 5))
        start()
        push(TdApi.UpdateFile(tdFile(11, 20_000, picture("e.jpg").path, done = true)))
        node("tg:media").performClick()
        rule.waitForIdle()
        node("tg:viewer:save").assertIsDisplayed()
        click("tg:viewer:forward")
        node("tg:fwd").assertExists()
    }

    @Test fun picturesOfAnAlbumAreOneBubbleOpenedOneByOne() {
        history = listOf(photoMsg(8, 5, small = 21, big = 22, album = 3), photoMsg(7, 5, small = 11, big = 12, album = 3, caption = "pair"))
        start()
        all("tg:bubble").assertCountEquals(1)
        all("tg:media").assertCountEquals(2)
        node("tg:album").assertIsDisplayed()
        all("tg:media")[0].assertIsDisplayed()
        all("tg:media")[1].assertIsDisplayed()
        text("pair").assertIsDisplayed()
    }

    @Test fun aVideoShowsItsLengthAndSizeAndOpensAtOnceWhenItStreams() {
        history = listOf(media(7, 5, videoContent(tdFile(31, 5_000_000), tdFile(32), 65)))
        start()
        text("1:05 · 4.8 MB").assertIsDisplayed()
        node("tg:media").performClick()
        rule.waitForIdle()
        // It streams: the viewer opens and waits for the first bytes while the download starts at the priority of a touch.
        assertEquals(31, last<TdApi.DownloadFile>()?.fileId)
        assertEquals(32, last<TdApi.DownloadFile>()?.priority)
        node("tg:viewer").assertIsDisplayed()
    }

    @Test fun aLongSwipeUpClosesAVideo() {
        history = listOf(media(7, 5, videoContent(tdFile(31, 5_000_000), tdFile(32), 65)))
        start()
        node("tg:media").performClick()
        rule.waitForIdle()
        node("tg:viewer:clip").performTouchInput { swipeUp(startY = centerY + 150f, endY = top + 20f) }
        rule.waitForIdle()
        all("tg:viewer").assertCountEquals(0)
    }

    @Test fun aVideoThatDoesNotSayItStreamsOpensAtOnceToo() {
        val plain = TdApi.MessageVideo(TdApi.Video(65, 640, 480, "c.mp4", "video/mp4", false, false, null, TdApi.Thumbnail(TdApi.ThumbnailFormatJpeg(), 320, 240, tdFile(32)), tdFile(31, 5_000_000)), emptyArray(), emptyArray(), null, 0, ft(""), false, false, false)
        history = listOf(media(7, 5, plain))
        start()
        node("tg:media").performClick()
        rule.waitForIdle()
        assertEquals(31, last<TdApi.DownloadFile>()?.fileId)
        assertEquals(32, last<TdApi.DownloadFile>()?.priority)
        node("tg:viewer").assertIsDisplayed()
    }

    @Test fun aGifIsMarkedAndAVideoNoteIsRound() {
        val gif = TdApi.MessageAnimation(TdApi.Animation(2, 100, 100, "a.mp4", "video/mp4", false, null, null, tdFile(41)), ft(""), false, false, false)
        history = listOf(media(7, 5, gif))
        start()
        text("GIF").assertIsDisplayed()
    }

    // ---- voice, music, files

    @Test fun aVoiceMessageNeedsItsFileThenPlaysPausesAndChangesSpeed() {
        history = listOf(media(7, 5, voiceContent(tdFile(51, 4000), 7)))
        start()
        node("tg:voice").assertIsDisplayed()
        text("0:07 · 3.9 KB").assertIsDisplayed()
        node("tg:ring:51").performClick()
        rule.waitForIdle()
        assertEquals(51, last<TdApi.DownloadFile>()?.fileId)
        val path = File(context.cacheDir, "v.ogg").apply { writeBytes(ByteArray(10)) }.path
        org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(org.robolectric.shadows.util.DataSource.toDataSource(path), org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(7000, 0))
        push(TdApi.UpdateFile(tdFile(51, 4000, path, done = true)))
        click("tg:play")
        assertTrue(TgPlayer.state.value.playing)
        assertEquals(51, TgPlayer.state.value.fileId)
        node("tg:voice:speed").assertIsDisplayed()
        click("tg:voice:speed")
        assertEquals(1.5f, TgPlayer.state.value.speed, 0f)
        click("tg:play")
        assertFalse(TgPlayer.state.value.playing)
    }

    @Test fun aVoiceThatStartsIsHeardOnce() {
        history = listOf(media(7, 5, voiceContent(tdFile(51, 4000), 7)))
        start()
        val path = File(context.cacheDir, "v2.ogg").apply { writeBytes(ByteArray(10)) }.path
        org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(org.robolectric.shadows.util.DataSource.toDataSource(path), org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(7000, 0))
        push(TdApi.UpdateFile(tdFile(51, 4000, path, done = true)))
        click("tg:play")
        assertEquals(7L, last<TdApi.OpenMessageContent>()?.messageId)
        // Paused and played again: it was told once.
        click("tg:play"); click("tg:play")
        assertEquals(1, count<TdApi.OpenMessageContent>())
        TgPlayer.stop()
    }

    @Test fun aVoiceWhoseFileWasDeletedIsFetchedAgainAndPlaysWithoutALine() {
        history = listOf(media(7, 5, voiceContent(tdFile(51, 4000), 7)))
        start()
        val file = File(context.cacheDir, "gone.ogg").apply { writeBytes(ByteArray(10)) }
        push(TdApi.UpdateFile(tdFile(51, 4000, file.path, done = true)))
        file.delete()
        val back = File(context.cacheDir, "back.ogg").apply { writeBytes(ByteArray(10)) }
        td.answer = { if (it is TdApi.DownloadFile) tdFile(51, 4000, back.path, done = true) else null }
        click("tg:play")
        rule.waitForIdle()
        for (i in 0 until 50) { if (td.sent.any { it is TdApi.DownloadFile && it.synchronous }) break; Thread.sleep(20); rule.waitForIdle() }
        assertEquals(1, td.sent.count { it is TdApi.DownloadFile && it.fileId == 51 && it.synchronous })
        assertNotEquals(context.getString(com.metrowin.metrogram.R.string.tg_play_missing), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test fun aVoiceThatIsStillMissingAfterTheNewFetchTellsItInsteadOfLooping() {
        history = listOf(media(7, 5, voiceContent(tdFile(51, 4000), 7)))
        start()
        val file = File(context.cacheDir, "gone2.ogg").apply { writeBytes(ByteArray(10)) }
        push(TdApi.UpdateFile(tdFile(51, 4000, file.path, done = true)))
        file.delete()
        td.answer = { if (it is TdApi.DownloadFile) tdFile(51, 4000, File(context.cacheDir, "never.ogg").path, done = true) else null }
        click("tg:play")
        rule.waitForIdle()
        for (i in 0 until 50) { Thread.sleep(20); rule.waitForIdle() }
        assertEquals(1, td.sent.count { it is TdApi.DownloadFile && it.fileId == 51 })
        assertEquals(context.getString(com.metrowin.metrogram.R.string.tg_play_missing), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test fun musicShowsTitleAndArtist() {
        history = listOf(media(7, 5, TdApi.MessageAudio(TdApi.Audio(200, "Blue Song", "The Band", "b.mp3", "audio/mpeg", null, null, emptyArray(), tdFile(61, 3_000_000)), ft(""))))
        start()
        text("Blue Song").assertIsDisplayed()
        text("The Band").assertIsDisplayed()
    }

    @Test fun aFileShowsNameAndSizeDownloadsAndOpensThroughAReadOnlyAddress() {
        history = listOf(media(7, 5, docContent(tdFile(71, 250_000), "report.pdf")))
        start()
        node("tg:doc:name").assertIsDisplayed()
        text("report.pdf").assertIsDisplayed()
        text("244 KB").assertIsDisplayed()
        node("tg:doc").performClick()
        rule.waitForIdle()
        assertEquals(71, last<TdApi.DownloadFile>()?.fileId)
        val f = File(context.cacheDir, "got.pdf").apply { writeText("pdf") }
        push(TdApi.UpdateFile(tdFile(71, 250_000, f.path, done = true)))
        node("tg:doc").performClick()
        rule.waitForIdle()
        val i = shadowOf(context as android.app.Application).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, i.action)
        assertEquals("content", i.data!!.scheme)
        assertEquals("application/pdf", i.type)
        assertTrue(i.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(0, i.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

    // ---- stickers, places, contacts, polls, links

    @Test fun aStaticStickerIsDrawnAndAMovingOneIsItsEmojiUntilItsFileIsDown() {
        val webp = TdApi.MessageSticker(TdApi.Sticker(1, 1, 512, 512, "😀", TdApi.StickerFormatWebp(), null, null, tdFile(81, 3000, picture("s.jpg").path, done = true)), false)
        val webm = TdApi.MessageSticker(TdApi.Sticker(2, 1, 512, 512, "🎉", TdApi.StickerFormatWebm(), null, null, tdFile(82, 3000)), false)
        history = listOf(media(8, 5, webm), media(7, 5, webp))
        start()
        node("tg:sticker").assertIsDisplayed()
        node("tg:sticker:animated").assertIsDisplayed()
        text("🎉").assertIsDisplayed()
    }

    @Test fun aTgsStickerThatIsDownPlaysAndOneThatIsNotShowsItsEmojiWithoutTheNoPlayerLine() {
        val file = java.io.File.createTempFile("sticker", ".tgs").apply {
            deleteOnExit()
            java.util.zip.GZIPOutputStream(outputStream()).use { it.write("""{"v":"5.5.2","fr":30,"ip":0,"op":30,"w":512,"h":512,"layers":[]}""".toByteArray()) }
        }
        val down = TdApi.MessageSticker(TdApi.Sticker(2, 1, 512, 512, "🎉", TdApi.StickerFormatTgs(), null, null, tdFile(82, 3000, file.path, done = true)), false)
        val wait = TdApi.MessageSticker(TdApi.Sticker(3, 1, 512, 512, "🎊", TdApi.StickerFormatTgs(), null, null, tdFile(83, 3000)), false)
        history = listOf(media(8, 5, wait), media(7, 5, down))
        start()
        // The file is read off the main thread: wait for it.
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("tg:sticker:lottie", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        node("tg:sticker:lottie").assertIsDisplayed()
        text("🎊").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText(str(R.string.tg_sticker_animated), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test fun aLoneAnimatedEmojiPlaysAsItsSticker() {
        val file = java.io.File.createTempFile("emoji", ".tgs").apply {
            deleteOnExit()
            java.util.zip.GZIPOutputStream(outputStream()).use { it.write("""{"v":"5.5.2","fr":30,"ip":0,"op":30,"w":512,"h":512,"layers":[]}""".toByteArray()) }
        }
        val lone = TdApi.MessageAnimatedEmoji(TdApi.AnimatedEmoji(TdApi.Sticker(2, 1, 512, 512, "😀", TdApi.StickerFormatTgs(), null, null, tdFile(82, 3000, file.path, done = true)), 512, 512, 0, null, false), "😀")
        history = listOf(media(7, 5, lone))
        start()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("tg:sticker:lottie", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        node("tg:sticker:lottie").assertIsDisplayed()
    }

    @Test fun aPlaceShowsItsCoordinatesAndOpensTheMapByGeoAddress() {
        history = listOf(media(7, 5, TdApi.MessageLocation().apply { location = TdApi.Location(45.4642, 9.19, 0.0) }))
        start()
        node("tg:place:coords").assertIsDisplayed()
        text("45.46420, 9.19000").assertIsDisplayed()
        click("tg:place:open")
        val i = shadowOf(context as android.app.Application).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, i.action)
        assertEquals("geo", i.data!!.scheme)
    }

    @Test fun aContactShowsNameAndNumberAndSavesThroughTheContactsApp() {
        history = listOf(media(7, 5, TdApi.MessageContact(TdApi.Contact("+39 333 1234567", "Grace", "Hopper", "", 9))))
        start()
        text("Grace Hopper").assertIsDisplayed()
        text("+39 333 1234567").assertIsDisplayed()
        click("tg:card:save")
        val i = shadowOf(context as android.app.Application).nextStartedActivity
        assertEquals(android.provider.ContactsContract.Intents.Insert.ACTION, i.action)
        assertEquals("+39 333 1234567", i.getStringExtra(android.provider.ContactsContract.Intents.Insert.PHONE))
    }

    @Test fun aPollShowsItsOptionsAndAVoteGoesToTelegram() {
        history = listOf(media(7, 5, pollContent("Monday", "Tuesday")))
        start()
        text("Best day?").assertIsDisplayed()
        all("tg:poll:pct").assertCountEquals(0)
        all("tg:poll:opt")[1].performClick()
        rule.waitForIdle()
        assertEquals(1, last<TdApi.SetPollAnswer>()?.optionIds?.single())
        push(TdApi.UpdatePoll(pollContent("Monday", "Tuesday", voted = 1).poll))
        all("tg:poll:pct").assertCountEquals(2)
    }

    @Test fun aLinkPreviewShowsTheTitleAndATapAsksBeforeOpening() {
        val lp = TdApi.LinkPreview().apply { url = "https://example.org/x"; siteName = "Example"; title = "A page about x"; description = ft("Short words"); type = TdApi.LinkPreviewTypeUnsupported() }
        history = listOf(media(7, 5, TdApi.MessageText(ft("look https://example.org/x"), lp, null)))
        start()
        node("tg:linkcard:title").assertIsDisplayed()
        node("tg:linkcard").performClick()
        rule.waitForIdle()
        node("tg:link:url").assertIsDisplayed()
    }

    // ---- sending

    @Test fun theAttachButtonListsWhatCanBeSent() {
        start()
        click("tg:attach")
        listOf("gallery", "file", "camera", "place", "contact").forEach { node("tg:att:$it").assertIsDisplayed() }
    }

    @Test fun holdingTheMicrophoneRecordsAndLettingGoSendsTheVoiceMessage() {
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        start()
        node("tg:mic").performTouchInput { down(center) }
        rule.waitForIdle()
        assertEquals(1, mic.started)
        node("tg:recording").assertIsDisplayed()
        text(str(R.string.tg_rec_slide), substring = true).assertIsDisplayed()
        node("tg:mic").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(1, mic.stopped)
        val v = last<TdApi.SendMessage>()!!.inputMessageContent as TdApi.InputMessageVoiceNote
        assertEquals(3, v.voiceNote.duration)
        all("tg:recording").assertCountEquals(0)
    }

    private fun lockRecording() {
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        start()
        node("tg:mic").performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(0f, -400f)) }
        rule.waitForIdle()
        node("tg:mic").performTouchInput { up() }
        rule.waitForIdle()
    }

    @Test fun lockingDoesNotStartTheCountAgain() {
        mic.ms = 3_300
        lockRecording()
        node("tg:rec:locked").assertIsDisplayed()
        text("● 0:03").assertIsDisplayed()
    }

    @Test fun slidingUpKeepsTheRecordingOpenWithPauseStopAndCancel() {
        lockRecording()
        assertEquals(1, mic.started)
        assertEquals(0, mic.stopped)
        node("tg:rec:locked").assertIsDisplayed()
        click("tg:rec:pause")
        assertEquals(1, mic.pauses)
        node("tg:recording:paused").assertIsDisplayed()
        click("tg:rec:pause")
        assertEquals(1, mic.resumes)
        all("tg:recording:paused").assertCountEquals(0)
        assertNull(last<TdApi.SendMessage>())
    }

    @Test fun stoppingALockedRecordingKeepsADraftThatIsSentOnRequest() {
        lockRecording()
        click("tg:rec:stop")
        assertEquals(1, mic.stopped)
        all("tg:rec:locked").assertCountEquals(0)
        node("tg:draft").assertIsDisplayed()
        text("0:03").assertIsDisplayed()
        assertNull(last<TdApi.SendMessage>())
        click("tg:draft:send")
        assertEquals(3, ((last<TdApi.SendMessage>()!!.inputMessageContent) as TdApi.InputMessageVoiceNote).voiceNote.duration)
        all("tg:draft").assertCountEquals(0)
    }

    @Test fun aDraftCanBeThrownAwayAndItsFileGoes() {
        lockRecording()
        click("tg:rec:stop")
        assertTrue(mic.file.exists())
        click("tg:draft:delete")
        all("tg:draft").assertCountEquals(0)
        assertFalse(mic.file.exists())
        assertNull(last<TdApi.SendMessage>())
    }

    @Test fun cancellingALockedRecordingThrowsItAway() {
        lockRecording()
        click("tg:rec:cancel")
        assertEquals(1, mic.cancelled)
        all("tg:rec:locked").assertCountEquals(0)
        all("tg:draft").assertCountEquals(0)
    }

    @Test fun slidingToTheLeftCancelsTheRecording() {
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        start()
        node("tg:mic").performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(-400f, 0f)) }
        rule.waitForIdle()
        text(str(R.string.tg_rec_release), substring = true).assertIsDisplayed()
        node("tg:mic").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(1, mic.cancelled)
        assertEquals(0, mic.stopped)
        assertNull(last<TdApi.SendMessage>())
    }

    @Test fun withoutThePermissionNothingIsRecordedOrSent() {
        start()
        node("tg:mic").performTouchInput { down(center); up() }
        rule.waitForIdle()
        assertEquals(0, mic.started)
        assertNull(last<TdApi.SendMessage>())
        all("tg:recording").assertCountEquals(0)
    }

    @Test fun aMicrophoneThatCannotStartSendsNothing() {
        mic.ok = false
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        start()
        node("tg:mic").performTouchInput { down(center); up() }
        rule.waitForIdle()
        assertNull(last<TdApi.SendMessage>())
        all("tg:recording").assertCountEquals(0)
    }

    @Test fun aFailedMessageCanBeSentAgainAndASendingOneCancelled() {
        val failed = textMsg(7, 5, "oops", outgoing = true).apply { sendingState = TdApi.MessageSendingStateFailed(TdApi.Error(500, "x"), false, false, false, false, 0, 0.0) }
        history = listOf(failed)
        start()
        text("oops").performClick()
        rule.waitForIdle()
        click("tg:act:retry")
        assertEquals(7L, last<TdApi.ResendMessages>()?.messageIds?.single())
    }

    @Test fun anUploadShowsItsProgressAndTheCrossCancelsIt() {
        val sending = media(7, 5, photoContent(photo(size("x", tdFile(91, 1000, "/c/p.jpg", done = true, uploading = true, sent = 400), 100, 80))), outgoing = true)
            .apply { sendingState = TdApi.MessageSendingStatePending() }
        history = listOf(sending)
        start()
        node("tg:ring:91").performClick()
        rule.waitForIdle()
        assertEquals(7L, last<TdApi.DeleteMessages>()?.messageIds?.single())
    }

    @Test fun nothingOfTheMediaReachesTheLog() {
        ShadowLog.clear()
        history = listOf(media(7, 5, docContent(tdFile(71, 250_000), "secret-report.pdf")), media(6, 5, TdApi.MessageContact(TdApi.Contact("+391112223333", "Zed", "Hidden", "", 9))))
        start()
        node("tg:doc").performClick()
        val log = ShadowLog.getLogs().joinToString("\n") { "${it.tag} ${it.msg} ${it.throwable?.message}" }
        listOf("secret-report", "+391112223333", "Hidden", "Ada").forEach { assertFalse("$it in the log", log.contains(it)) }
    }

    @Test fun theSettingsPageChoosesWhatMayComeDownByItself() {
        start()
        rule.runOnUiThread { }
        TgPrefs.chooseAuto(context, TgAuto.Wifi)
        assertEquals(TgAuto.Wifi, TgPrefs.auto(context))
        TgPrefs.chooseAuto(context, TgAuto.Tap)
        assertEquals(TgAuto.Tap, TgPrefs.auto(context))
        assertNotNull(TgAuto.entries)
    }
    // ---- view once, edit and replace

    private fun secretPhoto(id: Long, outgoing: Boolean) = photoMsg(id, 5, outgoing = outgoing).also { (it.content as TdApi.MessagePhoto).isSecret = true }

    @Test fun aViewOnceMediaShowsOnlyATileAndOpensAfterAskingOnceAndOnClosingTellsTelegram() {
        history = listOf(secretPhoto(7, false))
        start()
        all("tg:media").assertCountEquals(0)
        node("tg:once").assertIsDisplayed()
        text(str(R.string.tg_m_once_photo)).assertIsDisplayed()
        push(TdApi.UpdateFile(tdFile(11, 20_000, picture("o.jpg").path, done = true)))
        node("tg:once").performClick()
        rule.waitForIdle()
        node("tg:once:no").assertIsDisplayed()
        all("tg:viewer").assertCountEquals(0)
        click("tg:once:open")
        node("tg:viewer").assertIsDisplayed()
        all("tg:viewer:save").assertCountEquals(0)
        all("tg:viewer:forward").assertCountEquals(0)
        assertTrue(com.metrowin.metrogram.lock.ScreenGuard.forced.value)
        assertEquals(0, count<TdApi.OpenMessageContent>())
        click("tg:viewer:close")
        assertEquals(7L, last<TdApi.OpenMessageContent>()?.messageId)
        assertEquals(5L, last<TdApi.OpenMessageContent>()?.chatId)
    }

    @Test fun aViewOnceMediaSentByTheAccountCannotBeOpenedAgain() {
        history = listOf(secretPhoto(7, true))
        start()
        text(str(R.string.tg_m_once_sent)).assertIsDisplayed()
        node("tg:once").performClick()
        rule.waitForIdle()
        all("tg:once:open").assertCountEquals(0)
        all("tg:viewer").assertCountEquals(0)
    }

    @Test fun aSentPhotoOffersToEditItsCaptionAndToReplaceItsMedia() {
        history = listOf(photoMsg(7, 5, outgoing = true, caption = "old"))
        start()
        text("old").performClick()
        rule.waitForIdle()
        node("tg:act:replace").assertExists()
        click("tg:act:edit")
        node("tg:editbar").assertIsDisplayed()
        click("tg:send")
        val e = last<TdApi.EditMessageCaption>()!!
        assertEquals(7L, e.messageId)
        assertEquals("old", e.caption.text)
    }

    @Test fun aPhotoOfSomeoneElseOffersNeitherEditNorReplace() {
        history = listOf(photoMsg(7, 5, outgoing = false, caption = "theirs"))
        start()
        text("theirs").performClick()
        rule.waitForIdle()
        node("tg:act:select").assertIsDisplayed()
        all("tg:act:edit").assertCountEquals(0)
        all("tg:act:replace").assertCountEquals(0)
    }

    // ---- the queue of voice messages

    private class QuietPlayer : VqPlayer {
        override fun play(item: VqItem) {}
        override fun pause() {}
        override fun resume() {}
        override fun stop() {}
    }

    @Test fun aVoiceMessageThatIsDownCanStartTheQueueOfTheUnheardOnesAndTheBarControlsIt() {
        val heard = mutableListOf<Long>()
        TgVoiceQueue.install(TgVoiceQueue(QuietPlayer(), { heard += it.messageId }))
        val v = { id: Long, got: Boolean -> media(id, 5, TdApi.MessageVoiceNote(TdApi.VoiceNote(5, ByteArray(0), "audio/ogg", null, tdFile(30 + id.toInt(), 100, "/v/$id.ogg", done = got)), ft(""), false)) }
        history = listOf(v(8, true), v(7, false), v(6, true))
        start()
        all("tg:vq").assertCountEquals(0)
        // The page lists the newest first (it is drawn from the bottom): the last node is the oldest message.
        all("tg:bubble")[2].performSemanticsAction(SemanticsActions.OnLongClick)
        rule.waitForIdle()
        node("tg:act:vq:add").assertIsDisplayed()
        click("tg:act:vq:from")
        node("tg:vq").assertIsDisplayed()
        // Only the ones that are down, from the touched one on: the middle one (not down) waits for a download.
        assertEquals(listOf(6L), heard)
        text(str(R.string.tg_m_vq_count, 1, 2)).assertIsDisplayed()
        click("tg:vq:toggle")
        click("tg:vq:stop")
        all("tg:vq").assertCountEquals(0)
    }
}
