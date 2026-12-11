package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.security.PassCrypt
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The export of a chat: reading it page by page from a made-up TDLib, the three formats, the sealed file, and the chats that may not be saved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgExportTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val utc = ZoneId.of("UTC")
    private val sent = mutableListOf<TdApi.Function<*>>()

    /** A chat of [n] messages numbered 1..n; a page starts at the asked id (the message itself comes again, as TDLib does) and goes back in time. */
    private fun fake(n: Int): (TdApi.Function<*>) -> TdApi.Object = { f ->
        sent += f
        if (f is TdApi.GetChatHistory) {
            val top = if (f.fromMessageId == 0L) n.toLong() else f.fromMessageId
            val ids = (top downTo maxOf(1L, top - f.limit + 1))
            messages(*ids.map { textMsg(it, 5, "m$it", outgoing = it % 2L == 0L, date = 1_700_000_000 + it.toInt()) }.toTypedArray())
        } else TdApi.Ok()
    }

    private fun store(answer: (TdApi.Function<*>) -> TdApi.Object, chat: TdApi.Chat = chatOf(5, "Ada & <Bob>")): TgStore {
        val s = TgStore(scope, { answer(it) }, { 1_000_000L })
        s.onUpdate(TdApi.UpdateNewChat(chat))
        return s
    }

    @After fun end() = scope.cancel()

    @Test
    fun theWholeChatIsReadInPagesAndComesBackOldestFirstWithoutRepeats() = runBlocking {
        val r = TgExport(store(fake(250))).read(5, "Me")
        assertEquals(250, r.lines.size)
        assertEquals((1L..250L).toList(), r.lines.map { it.id })
        assertFalse(r.truncated); assertFalse(r.refused)
        assertEquals("m1", r.lines.first().text)
        // The chat of two people: the other side has the name of the chat, the own messages "Me".
        assertEquals("Me", r.lines.first { it.outgoing }.from)
        assertEquals("Ada & <Bob>", r.lines.first { !it.outgoing }.from)
    }

    @Test
    fun aLongChatIsCutAtTheLimitAndSaysSo() = runBlocking {
        val r = TgExport(store(fake(350))).read(5, "Me", max = 120)
        assertEquals(120, r.lines.size)
        assertTrue(r.truncated)
        assertEquals(350L, r.lines.last().id)
        assertEquals(231L, r.lines.first().id)
    }

    @Test
    fun aProtectedChatAndASecretChatAreNotRead() = runBlocking {
        val protected = chatOf(5, "P").also { it.hasProtectedContent = true }
        val a = TgExport(store(fake(10), protected)).read(5, "Me")
        assertTrue(a.refused); assertTrue(a.lines.isEmpty())
        assertTrue("no message was even asked for", sent.none { it is TdApi.GetChatHistory })
        val b = TgExport(store(fake(10), chatOf(5, "S", type = TdApi.ChatTypeSecret(1, 5)))).read(5, "Me")
        assertTrue(b.refused)
        assertTrue(TgExport(store(fake(10))).read(99, "Me").refused)
    }

    private val lines = listOf(
        TgExportLine(1, 1_700_000_000, "Ada", 7, false, TgKind.Text, "hello <b>& \"you\"", false, 0),
        TgExportLine(2, 1_700_000_060, "Me", 1, true, TgKind.Photo, "holiday\nsecond line", true, 1),
    )

    @Test
    fun theTextFormatHasTimeNameKindAndText() {
        val t = TgExport.text("Ada", lines, utc)
        assertTrue(t.contains("2023-11-14 22:13:20  Ada: hello <b>& \"you\""))
        assertTrue(t.contains("Me: [photo] holiday\nsecond line (edited)"))
    }

    @Test
    fun theHtmlFormatEscapesEverythingThatCouldBeCode() {
        val h = TgExport.html("<script>x</script>", lines, utc)
        assertFalse(h.contains("<script>"))
        assertTrue(h.contains("&lt;script&gt;x&lt;/script&gt;"))
        assertTrue(h.contains("hello &lt;b&gt;&amp; &quot;you&quot;"))
        assertTrue(h.contains("holiday<br>second line"))
        assertTrue(h.contains("class=\"me\""))
    }

    @Test
    fun theJsonFormatIsValidAndHasEveryField() {
        val j = JSONObject(TgExport.json("Ada", 5, lines))
        assertEquals(2, j.getInt("count"))
        val m = j.getJSONArray("messages").getJSONObject(1)
        assertEquals("holiday\nsecond line", m.getString("text"))
        assertEquals("Photo", m.getString("kind")); assertTrue(m.getBoolean("out")); assertTrue(m.getBoolean("edited")); assertEquals(1, m.getInt("replyTo"))
    }

    @Test
    fun aSealedExportOpensOnlyWithThePassphraseAndIsNotReadableWithout() {
        val plain = TgExport.file(TgExportFormat.Text, "Ada", 5, lines, null, utc)
        assertTrue(String(plain).contains("hello"))
        val sealed = TgExport.file(TgExportFormat.Text, "Ada", 5, lines, "correct horse battery", utc)
        assertTrue(PassCrypt.isSealed(sealed))
        assertFalse(String(sealed, Charsets.ISO_8859_1).contains("hello"))
        assertEquals(String(plain), String(PassCrypt.open(sealed, "correct horse battery")!!))
        assertNull(PassCrypt.open(sealed, "wrong horse battery"))
    }

    @Test
    fun theFileNameIsSafeAndSayswhatItIs() {
        assertEquals("Ada_Bob.json", TgExport.fileName("Ada / Bob?", TgExportFormat.Json, false))
        assertEquals("chat.html.mgenc", TgExport.fileName("///", TgExportFormat.Html, true))
        assertTrue(TgExport.fileName("x".repeat(200), TgExportFormat.Text, false).length <= 44)
        assertNotNull(TgExportFormat.entries.firstOrNull { it.mime == "text/html" })
    }
}
