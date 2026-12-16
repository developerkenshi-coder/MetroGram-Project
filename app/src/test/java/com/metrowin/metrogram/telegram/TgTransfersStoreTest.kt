package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The queue of big downloads, the smart download, the rules by network and the data counter, in the store with a made-up TDLib. */
class TgTransfersStoreTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private var policy = TgAuto.Tap
    private var network = TgNet.Wifi
    private var plugged = false
    private var clock = 1_000_000L
    private val box = TgMediaBox()
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, now = { clock }, auto = { policy }, wifi = { network == TgNet.Wifi }, box = box, net = { network }, charging = { plugged })

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()
    private fun big(id: Int, size: Long = 5L shl 20) = tdFile(id, size)
    private fun open(chat: TdApi.Chat = chatOf(1, "Ada"), vararg history: TdApi.Message) {
        store.onUpdate(TdApi.UpdateNewChat(chat))
        answer = { if (it is TdApi.GetChatHistory) messages(*history) else TdApi.Ok() }
        store.open(chat.id)
    }
    private fun video(id: Long, file: Int, size: Long = 5L shl 20) = media(id, 1, videoContent(big(file, size)))

    @Test fun smallFilesGoAtOnceAndBigOnesThroughTheLineEightAtATimeButATouchNeverWaits() {
        open(history = (0 until 10).map { video(5L + it, 31 + it) }.toTypedArray())
        store.download(11)
        assertEquals(listOf(11), all<TdApi.DownloadFile>().map { it.fileId })
        sent.clear()
        (31..40).forEach { store.download(it) }
        assertEquals((31..38).toList(), all<TdApi.DownloadFile>().map { it.fileId })
        assertEquals(8, store.transfers.value.count { it.state == TgTState.Running })
        assertEquals(2, store.transfers.value.count { it.state == TgTState.Waiting })
        // What a person touches starts at once, out of the line, at the top priority.
        sent.clear()
        store.download(40, 32, manual = true)
        assertEquals(40, all<TdApi.DownloadFile>().single().fileId)
        assertEquals(32, all<TdApi.DownloadFile>().single().priority)
        // One ends: the next in the line starts by itself.
        sent.clear()
        // (the one of the touch counts as running, so two have to end to free a place)
        store.onUpdate(TdApi.UpdateFile(tdFile(32, 5L shl 20, "/y", done = true, got = 5L shl 20)))
        store.onUpdate(TdApi.UpdateFile(tdFile(31, 5L shl 20, "/x", done = true, got = 5L shl 20)))
        assertEquals(39, all<TdApi.DownloadFile>().last().fileId)
        assertEquals(TgTState.Done, store.transfers.value.first { it.fileId == 31 }.state)
    }

    @Test fun pauseCancelsAtTdlibAndResumeStartsAgainWithTheNewPriority() {
        open(history = arrayOf(video(5, 31)))
        store.download(31)
        store.pauseTransfer(31)
        assertEquals(31, all<TdApi.CancelDownloadFile>().single().fileId)
        assertEquals(TgTState.Paused, store.transfers.value.single().state)
        sent.clear()
        store.resumeTransfer(31)
        assertEquals(16, all<TdApi.DownloadFile>().single().priority)
        store.bumpTransfer(31, 100)
        assertEquals(32, all<TdApi.DownloadFile>().last().priority)
        store.cancelDownload(31)
        assertTrue(store.transfers.value.isEmpty())
    }

    @Test fun aFailedDownloadStaysInTheListToTryAgain() {
        open(history = arrayOf(video(5, 31)))
        answer = { if (it is TdApi.DownloadFile) err(500, "x") else TdApi.Ok() }
        store.download(31)
        assertEquals(TgTState.Failed, store.transfers.value.single().state)
        answer = { TdApi.Ok() }
        store.resumeTransfer(31)
        assertEquals(TgTState.Running, store.transfers.value.single().state)
    }

    @Test fun theRulesOfTheNetworkDecideWhatComesByItself() {
        box.setRule(TgNet.Wifi, TgChatClass.Private, TgMediaClass.Video, 10L shl 20)
        open()
        store.onUpdate(TdApi.UpdateNewMessage(video(7, 41)))
        assertEquals(listOf(41), all<TdApi.DownloadFile>().map { it.fileId })
        sent.clear()
        network = TgNet.Roaming
        store.onUpdate(TdApi.UpdateNewMessage(video(8, 42)))
        assertTrue(all<TdApi.DownloadFile>().isEmpty())
        // Too big for the rule.
        network = TgNet.Wifi
        store.onUpdate(TdApi.UpdateNewMessage(video(9, 43, 50L shl 20)))
        assertTrue(all<TdApi.DownloadFile>().isEmpty())
    }

    @Test fun smartDownloadWaitsForWifiAndAChargerAndOnlyForFavorites() {
        box.setSmart(true)
        box.favorite(1, true)
        open()
        network = TgNet.Mobile
        store.onUpdate(TdApi.UpdateNewMessage(video(7, 51)))
        assertTrue(all<TdApi.DownloadFile>().isEmpty())
        assertEquals(TgTState.Waiting, store.transfers.value.single().state)
        network = TgNet.Wifi
        store.tick()
        assertTrue(all<TdApi.DownloadFile>().isEmpty())
        plugged = true
        store.tick()
        val d = all<TdApi.DownloadFile>().single()
        assertEquals(51, d.fileId)
        assertEquals(1, d.priority)
        // Not a favorite: nothing is queued.
        box.favorite(1, false)
        sent.clear()
        store.onUpdate(TdApi.UpdateNewMessage(video(8, 52)))
        assertTrue(all<TdApi.DownloadFile>().isEmpty())
        assertEquals(1, store.transfers.value.size)
    }

    @Test fun theCounterAddsWhatAFileMovedByNetworkAndIsWrittenEveryTenSeconds() {
        open(history = arrayOf(video(5, 31)))
        network = TgNet.Mobile
        store.onUpdate(TdApi.UpdateFile(tdFile(31, 5L shl 20, loading = true, got = 1000)))
        clock += 11_000
        store.onUpdate(TdApi.UpdateFile(tdFile(31, 5L shl 20, loading = true, got = 3000)))
        assertEquals(listOf(0L, 3000L, 0L), box.data.value.usage[1]!!.down)
        network = TgNet.Wifi
        store.onUpdate(TdApi.UpdateFile(tdFile(31, 5L shl 20, loading = true, got = 3500)))
        // Not yet written (under ten seconds)...
        assertEquals(0L, box.data.value.usage[1]!!.down[0])
        store.flushUsage()
        assertEquals(500L, box.data.value.usage[1]!!.down[0])
    }
}
