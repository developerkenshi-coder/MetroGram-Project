package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tools for files of messages (lot L15): albums fetched whole, files taken off the phone, the order by size. */
class TgMediaToolsTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L })
    private val tools = TgMediaTools(store)

    @After fun end() = scope.cancel()

    private fun file(id: Int, size: Long, done: Boolean, loading: Boolean = false) = TgFile(id, size, if (done) "/f/$id" else null, done, loading, 0, false, 0, 0)
    private fun doc(id: Int, size: Long, done: Boolean, loading: Boolean = false) = TgMedia.Doc(file(id, size, done, loading), "n$id", "text/plain", null, null)
    private fun bubble(id: Long, media: TgMedia?, parts: List<TgBubble> = emptyList()) =
        TgBubble(id, 0, false, null, TgKind.Text, "", emptyList(), null, null, false, TgSend.Sent, media, parts = parts)

    @Test
    fun anAlbumFetchesOnlyWhatIsMissingAndNotComingYet() {
        val album = bubble(1, null, listOf(bubble(2, doc(10, 100, true)), bubble(3, doc(11, 100, false)), bubble(4, doc(12, 100, false, loading = true)), bubble(5, doc(13, 100, false))))
        assertEquals(listOf(11, 13), tools.pending(album))
        assertEquals(2, tools.fetchAlbum(album))
    }

    @Test
    fun aSingleMessageIsItsOwnPart() {
        assertEquals(listOf(7), tools.pending(bubble(1, doc(7, 5, false))))
        assertTrue(tools.pending(bubble(1, null)).isEmpty())
    }

    @Test
    fun onlyDownloadedFilesAreTakenOffAndAnErrorIsReported() = runBlocking {
        val album = bubble(1, null, listOf(bubble(2, doc(10, 100, true)), bubble(3, doc(11, 100, false))))
        assertEquals(listOf(10), tools.local(album))
        assertTrue(tools.removeLocal(album))
        assertEquals(listOf(10), sent.filterIsInstance<TdApi.DeleteFile>().map { it.fileId })
        answer = { TdApi.Error(400, "X") }
        assertFalse(tools.removeLocal(album))
    }

    @Test
    fun aFileBeingSentIsNeverTakenOff() {
        val sending = bubble(1, doc(5, 10, true)).copy(send = TgSend.Sending)
        assertTrue(tools.local(sending).isEmpty())
    }

    @Test
    fun filesAreOrderedBiggestFirst() {
        val a = bubble(1, doc(1, 10, true)); val b = bubble(2, doc(2, 300, true)); val c = bubble(3, null); val d = bubble(4, doc(3, 50, true))
        assertEquals(listOf(2L, 4L, 1L, 3L), bySizeDesc(listOf(a, b, c, d), tools::sizeOf).map { it.id })
    }

    @Test
    fun theSpeedOfVoicesStillGoesRound() {
        assertEquals(1.5f, nextSpeed(1f)); assertEquals(2f, nextSpeed(1.5f)); assertEquals(1f, nextSpeed(2f))
    }
}
