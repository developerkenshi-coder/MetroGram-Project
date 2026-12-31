package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.security.AtomicEncryptedFile
import com.metrowin.metrogram.security.Crypt
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Opening at once, rows that stay equal, files that are not lost, searches without accents, and two parsers fed with noise. */
class TgRobustTest {
    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @After fun end() = scope.cancel()

    @Test fun whatThePhoneHoldsShowsBeforeTheServerAnswers() {
        val server = CompletableDeferred<TdApi.Object>()
        val store = TgStore(scope, { f -> if (f is TdApi.GetChatHistory) (if (f.onlyLocal) messages(textMsg(2, 5, "b"), textMsg(1, 5, "a")) else server.await()) else TdApi.Ok() })
        store.open(5)
        assertEquals(listOf(1L, 2L), store.conv.value!!.bubbles.map { it.id })
        assertTrue(store.conv.value!!.loading)
    }

    @Test fun twoLooksAtTheSameChatGiveEqualRowsAndBubbles() {
        val store = TgStore(scope, { TdApi.Ok() })
        val m = textMsg(3, 5, "hello")
        assertEquals(store.bubblesOf(listOf(m), 5), store.bubblesOf(listOf(m), 5))
        val face = TgFile(1, 10, "/a", true, false, 10, false, 0)
        assertEquals(TgFace(face, null), TgFace(TgFile(1, 10, "/a", true, false, 10, false, 0), null))
    }

    private class Fake(var broken: Boolean = false) : Crypt {
        override fun encrypt(plain: String) = "sealed:$plain"
        override fun decrypt(text: String): String? = if (broken) null else text.removePrefix("sealed:")
    }

    @Test fun aFileThatCannotBeReadIsKeptBesideTheNewOne() {
        val file = File(tmp.root, "x.dat")
        val crypt = Fake()
        AtomicEncryptedFile(file, crypt).write("old")
        crypt.broken = true
        val again = AtomicEncryptedFile(file, crypt)
        assertEquals(null, again.read())
        assertTrue(again.write("new"))
        assertEquals("sealed:old", File(tmp.root, "x.dat.bad").readText())
        assertEquals("sealed:new", file.readText())
        assertFalse(File(tmp.root, "x.dat.tmp").exists())
    }

    @Test fun searchPaysNoMindToAccentsAndCapitals() {
        assertTrue("Niccolò Müller".has("nicco") && "Niccolò Müller".has("MULLER"))
        assertFalse("Anna".has("bo"))
    }

    @Test fun theTraceOfACrashKeepsNoWordsOfTheError() {
        val trace = TgCrash.trace(IllegalStateException("Mario +39 333", RuntimeException("secret words")))
        assertTrue(trace.startsWith("java.lang.IllegalStateException\nat "))
        assertTrue("java.lang.RuntimeException" in trace)
        assertFalse("Mario" in trace || "secret" in trace)
    }

    @Test fun theKindOfNetworkIsNamedForTdlib() {
        assertTrue(TgNetwork.typeOf(wifi = true, mobile = true, roaming = false) is TdApi.NetworkTypeWiFi)
        assertTrue(TgNetwork.typeOf(wifi = false, mobile = true, roaming = true) is TdApi.NetworkTypeMobileRoaming)
        assertTrue(TgNetwork.typeOf(wifi = false, mobile = false, roaming = false) is TdApi.NetworkTypeOther)
    }

    @Test fun noiseBreaksNeitherTheMarksNorThePlaces() {
        val signs = "*_~|`\\[]()>;:-@#\n aè0123456789.ChatInfo"
        val random = Random(7)
        repeat(3000) {
            val s = (1..random.nextInt(60)).map { signs[random.nextInt(signs.length)] }.joinToString("")
            val parsed = TgMarks.parse(s)
            parsed.entities.orEmpty().forEach { assertTrue(s, it.offset >= 0 && it.offset + it.length <= parsed.text.length) }
            TgRoute.textOf(TgRoute.stackOf(s))
        }
    }
}
