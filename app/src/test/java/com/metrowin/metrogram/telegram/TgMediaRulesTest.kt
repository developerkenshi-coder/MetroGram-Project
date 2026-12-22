package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.lock.FakeCrypt
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The rules of download by network, chat and media, the line of transfers, and the sealed media data: pure logic and the file. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgMediaRulesTest {
    private fun file() = File.createTempFile("media", ".dat").also { it.delete() }
    private fun video(size: Long) = TgMedia.Clip(ClipKind.Video, TgFile(1, size, null, false, false, 0, false, 0), null, null, 5, 1, 1, "v.mp4")
    private fun voice(size: Long) = TgMedia.Voice(TgFile(2, size, null, false, false, 0, false, 0), 5)

    @Test fun withoutRulesTheOldThreeWayChoiceHolds() {
        val d = TgMediaData()
        assertEquals(0L, autoLimitFor(d, TgAuto.Tap, TgNet.Wifi, TgChatClass.Private, voice(10)))
        // The default fetches pictures on any network, and nothing heavier.
        assertEquals(10L shl 20, autoLimitFor(d, TgAuto.Photos, TgNet.Mobile, TgChatClass.Channel, TgMedia.Photo(emptyList(), null, 1, 1)))
        assertEquals(0L, autoLimitFor(d, TgAuto.Photos, TgNet.Wifi, TgChatClass.Channel, voice(10)))
        assertEquals(10L shl 20, autoLimitFor(d, TgAuto.Wifi, TgNet.Wifi, TgChatClass.Private, voice(10)))
        assertEquals(0L, autoLimitFor(d, TgAuto.Wifi, TgNet.Mobile, TgChatClass.Private, voice(10)))
        assertEquals(30L shl 20, autoLimitFor(d, TgAuto.Always, TgNet.Roaming, TgChatClass.Private, video(10)))
    }

    @Test fun aRuleBeatsTheOldChoiceForItsNetworkChatAndKind() {
        val box = TgMediaBox()
        box.setRule(TgNet.Mobile, TgChatClass.Group, TgMediaClass.Video, 10L shl 20)
        val d = box.data.value
        assertEquals(10L shl 20, autoLimitFor(d, TgAuto.Tap, TgNet.Mobile, TgChatClass.Group, video(1)))
        // Another network or kind of chat keeps the old choice.
        assertEquals(0L, autoLimitFor(d, TgAuto.Tap, TgNet.Wifi, TgChatClass.Group, video(1)))
        assertEquals(0L, autoLimitFor(d, TgAuto.Tap, TgNet.Mobile, TgChatClass.Private, video(1)))
        // A rule of zero is a rule: it stops what the old choice would fetch.
        box.setRule(TgNet.Roaming, TgChatClass.Private, TgMediaClass.Voice, 0)
        assertEquals(0L, autoLimitFor(box.data.value, TgAuto.Always, TgNet.Roaming, TgChatClass.Private, voice(1)))
    }

    @Test fun theFilesThatComeDownRespectTheSize() {
        assertEquals(emptyList<TgFile>(), autoFilesFor(video(5L shl 20), 3L shl 20))
        assertEquals(1, autoFilesFor(video(2L shl 20), 3L shl 20).size)
        assertEquals(emptyList<TgFile>(), autoFilesFor(video(1), 0))
    }

    @Test fun theSizeStepsGoRoundAndTheChatKindsMapToThreeClasses() {
        var s = 0L
        val seen = (0 until SIZE_STEPS.size).map { s = nextStep(s); s }
        assertEquals(SIZE_STEPS.drop(1) + 0L, seen)
        assertEquals(TgChatClass.Private, chatClassOf(TgChatKind.Secret))
        assertEquals(TgChatClass.Channel, chatClassOf(TgChatKind.Channel))
    }

    @Test fun theLineRunsThreeAtOnceByPriorityAndPauseFreesASlot() {
        val q = TgQueue(2)
        fun t(id: Int, p: Int, smart: Boolean = false) = TgTransfer(id, 1, "f$id", 5L shl 20, p, TgTState.Waiting, smart = smart)
        q.add(t(1, 16)); q.add(t(2, 16)); q.add(t(3, 32)); q.add(t(4, 1, smart = true))
        assertEquals(listOf(3, 1), q.next(false).map { it.fileId })
        assertEquals(emptyList<Int>(), q.next(false).map { it.fileId })
        q.pause(3)
        assertEquals(listOf(2), q.next(false).map { it.fileId })
        // The smart one waits for Wi-Fi and a charger.
        q.finish(1)
        assertEquals(emptyList<Int>(), q.next(false).map { it.fileId })
        assertEquals(listOf(4), q.next(true).map { it.fileId })
        q.resume(3)
        assertEquals(TgTState.Waiting, q.get(3)!!.state)
        q.bump(3, 100)
        assertEquals(32, q.get(3)!!.priority)
        q.bump(3, -100)
        assertEquals(1, q.get(3)!!.priority)
    }

    @Test fun onlyTheLastFewDoneStayInTheList() {
        val q = TgQueue(1)
        (1..9).forEach { q.add(TgTransfer(it, 1, "f", 2L shl 20, 16, TgTState.Waiting)); q.finish(it) }
        assertEquals(TgQueue.KEEP_DONE, q.list().count { it.state == TgTState.Done })
    }

    @Test fun theMediaDataIsSealedKeptAndWiped() {
        val f = file()
        val box = TgMediaBox(f, FakeCrypt())
        box.setRule(TgNet.Wifi, TgChatClass.Channel, TgMediaClass.File, 3L shl 20)
        box.favorite(7, true)
        box.setSmart(true)
        box.addUsage(7, TgNet.Mobile, 100, 5)
        box.addUsage(7, TgNet.Mobile, 50, 0)
        box.setSpace(30, false)
        assertTrue(f.exists())
        assertFalse(String(f.readBytes()).contains("favorites"))
        val again = TgMediaBox(f, FakeCrypt()).data.value
        assertEquals(3L shl 20, again.rules[ruleKey(TgNet.Wifi, TgChatClass.Channel, TgMediaClass.File)])
        assertEquals(setOf(7L), again.favorites)
        assertTrue(again.smart)
        assertEquals(listOf(0L, 150L, 0L), again.usage[7]!!.down)
        assertEquals(listOf(0L, 5L, 0L), again.usage[7]!!.up)
        assertEquals(30, again.spaceDays)
        assertFalse(again.keepFavorites)
        box.wipe()
        assertFalse(f.exists())
        assertEquals(TgMediaData(), box.data.value)
    }

    @Test fun thePlaceOfAVideoIsKeptOnlyInTheMiddleAndTheOldOnesGo() {
        val box = TgMediaBox()
        box.setPosition(1, 60_000, 120_000)
        assertEquals(60_000, box.position(1))
        box.setPosition(1, 2_000, 120_000)
        assertEquals(0, box.position(1))
        box.setPosition(2, 118_000, 120_000)
        assertEquals(0, box.position(2))
        (10..10 + TgMediaBox.MAX_POSITIONS + 5).forEach { box.setPosition(it, 30_000, 90_000) }
        assertEquals(TgMediaBox.MAX_POSITIONS, box.data.value.positions.size)
        assertEquals(0, box.position(10))
    }
}
