package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.security.Crypt
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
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

/** The accounts of the phone (37), the sign in of another device by its QR (49) and the proxies shared by QR and changed by themselves (97). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgAccountsTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(scope, { f -> sent += f; answer(f) })
    private val account = TgAccount(store)
    private val plain = object : Crypt { override fun encrypt(plain: String) = "x" + plain; override fun decrypt(text: String) = text.removePrefix("x") }

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()

    // ---- 37

    @Test
    fun oneAccountIsTheOldPlaceAndTheOthersHaveTheirOwnDatabaseAndKey() {
        val root = File("/data")
        assertEquals(File("/data/tdlib"), TgAccountBook.dir(root, 0))
        assertEquals(File("/data/tdlib.key"), TgAccountBook.keyFile(root, 0))
        assertEquals(File("/data/tdlib-2"), TgAccountBook.dir(root, 2))
        assertEquals(File("/data/tdlib-2.key"), TgAccountBook.keyFile(root, 2))
        val book = TgAccountBook()
        assertEquals(0, book.active())
        assertEquals(listOf(0), book.slots().map { it.slot })
    }

    @Test
    fun theBookAddsActivatesAndRemovesAndStopsAtThree() {
        val book = TgAccountBook()
        assertEquals(1, book.add())
        assertEquals(1, book.active())
        assertEquals(2, book.add())
        assertNull(book.add()) // three at most
        assertTrue(book.activate(0))
        assertFalse(book.activate(7))
        book.remove(0)
        assertEquals(listOf(1, 2), book.slots().map { it.slot })
        assertEquals(1, book.active()) // the next one opens
        book.remove(2)
        assertEquals(1, book.active())
        assertEquals(0, book.add()) // the lowest place free is used again
        book.remove(0); book.remove(1)
        assertEquals(listOf(TgSlot(0, "")), book.slots()) // none left: back to the one empty place
    }

    @Test
    fun theNamesAndTheChoiceAreKeptSealedAndSurviveAReopen() {
        val dir = Files.createTempDirectory("acc").toFile()
        val f = File(dir, "accounts.dat")
        val book = TgAccountBook(f, plain)
        book.setName(0, "Ada Lovelace")
        book.add()
        book.setName(1, "Work")
        assertFalse(f.readText().contains("Ada Lovelace") && !f.readText().startsWith("x")) // goes through the crypt
        val again = TgAccountBook(f, plain)
        assertEquals(1, again.active())
        assertEquals(listOf("Ada Lovelace", "Work"), again.slots().map { it.name })
        // A file that cannot be read counts as one account.
        f.writeText("garbage")
        assertEquals(listOf(0), TgAccountBook(f, plain).slots().map { it.slot })
        again.wipe()
        assertFalse(f.exists())
        dir.deleteRecursively()
    }

    @Test
    fun whatAClosedAccountLeftIsDeletedAndTheOthersAreNotTouched() {
        val root = Files.createTempDirectory("tdroot").toFile()
        for (s in 0..3) { File(TgAccountBook.dir(root, s), "db").mkdirs(); TgAccountBook.keyFile(root, s).writeText("k$s") }
        File(root, "tdlib-3.key.tmp").writeText("t")
        TgAccountBook.erase(root, 1)
        assertFalse(TgAccountBook.dir(root, 1).exists() || TgAccountBook.keyFile(root, 1).exists())
        // The sweep removes the accounts the book does not know (here 3), never the ones it knows or the old place.
        TgAccountBook.sweep(root, listOf(TgSlot(0, ""), TgSlot(2, "")))
        assertTrue(TgAccountBook.dir(root, 0).exists() && TgAccountBook.keyFile(root, 0).exists())
        assertTrue(TgAccountBook.dir(root, 2).exists() && TgAccountBook.keyFile(root, 2).exists())
        assertFalse(TgAccountBook.dir(root, 3).exists() || TgAccountBook.keyFile(root, 3).exists() || File(root, "tdlib-3.key.tmp").exists())
        root.deleteRecursively()
    }

    // ---- 49

    @Test
    fun onlyTheLinkOfALoginIsTakenFromAQr() {
        assertEquals("tg://login?token=AbCdEfGh12_-xyz", TgQrLogin.clean("  tg://login?token=AbCdEfGh12_-xyz "))
        assertEquals("tg://login?token=AbCdEfGh12", TgQrLogin.clean("tg://login?token=AbCdEfGh12&x=1"))
        for (bad in listOf("", "https://t.me/ada", "tg://resolve?domain=ada", "tg://login", "tg://login?token=", "tg://login?token=short", "tg://login?token=has space here", "http://evil.example/login?token=AbCdEfGh12", "tg://proxy?server=a&port=1&secret=ab")) assertNull(bad, TgQrLogin.clean(bad))
    }

    @Test
    fun aQrCodeDrawnAndReadBackGivesTheSameLink() {
        val link = "tg://login?token=AbCdEfGh1234567890_-"
        val m = com.google.zxing.qrcode.QRCodeWriter().encode(link, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0, mapOf(com.google.zxing.EncodeHintType.MARGIN to 4))
        val scale = 6
        val w = m.width * scale
        val px = IntArray(w * w) { i -> if (m.get(i % w / scale, i / w / scale)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        assertEquals(link, TgQrLogin.decode(w, w, px))
        assertNull(TgQrLogin.decode(w, w, IntArray(w * w) { 0xFFFFFFFF.toInt() })) // a white picture has none
    }

    @Test
    fun theDeviceIsLetInOnlyWithAValidLinkAndTheSessionIsSaid() = runBlocking {
        answer = { f -> if (f is TdApi.ConfirmQrCodeAuthentication) TdApi.Session().apply { id = 5; applicationName = "Telegram Desktop"; applicationVersion = "5.0"; deviceModel = "PC"; platform = "Linux"; location = "Rome" } else TdApi.Ok() }
        val r = account.confirmQr("tg://login?token=AbCdEfGh12").value!!
        assertEquals("tg://login?token=AbCdEfGh12", all<TdApi.ConfirmQrCodeAuthentication>().single().link)
        assertEquals("Telegram Desktop 5.0", r.app)
        assertEquals("Rome", r.place)
        // Something else is never sent to Telegram.
        assertEquals(TgError.BadLink, account.confirmQr("https://t.me/login/AbCdEfGh12").error)
        assertEquals(1, all<TdApi.ConfirmQrCodeAuthentication>().size)
    }

    @Test
    fun anOldCodeIsSaidAsExpired() = runBlocking {
        answer = { TdApi.Error(400, "AUTH_TOKEN_EXPIRED") }
        assertEquals(TgError.CodeExpired, account.confirmQr("tg://login?token=AbCdEfGh12").error)
    }

    // ---- 97

    @Test
    fun aProxyLinkIsMadeAndReadBackForBothKinds() {
        val m = TgProxyInput(TgProxyKind.Mtproto, "proxy.example.org", 443, secret = "dd00ff+/=")
        assertEquals(m, TgProxyLink.parse(TgProxyLink.link(m)))
        val s = TgProxyInput(TgProxyKind.Socks5, "10.0.0.1", 1080, user = "ada lovelace", password = "p&ss=w?rd")
        assertEquals(s, TgProxyLink.parse(TgProxyLink.link(s)))
        val open = TgProxyInput(TgProxyKind.Socks5, "10.0.0.1", 1080)
        assertEquals("tg://socks?server=10.0.0.1&port=1080", TgProxyLink.link(open))
        assertEquals(open, TgProxyLink.parse(TgProxyLink.link(open)))
    }

    @Test
    fun theSecretOfAProxyComesOnlyWhenAskedForThatProxy() = runBlocking {
        answer = { f ->
            if (f is TdApi.GetProxies) TdApi.AddedProxies(arrayOf(
                TdApi.AddedProxy(1, 0, true, "", TdApi.Proxy("a.example", 443, TdApi.ProxyTypeMtproto("sec"))),
                TdApi.AddedProxy(2, 0, false, "", TdApi.Proxy("b.example", 1080, TdApi.ProxyTypeSocks5("u", "p"))),
                TdApi.AddedProxy(3, 0, false, "", TdApi.Proxy("c.example", 80, TdApi.ProxyTypeHttp("u", "p", false))),
            )) else TdApi.Ok()
        }
        assertEquals(TgProxyInput(TgProxyKind.Mtproto, "a.example", 443, secret = "sec"), account.proxyInput(1))
        assertEquals(TgProxyInput(TgProxyKind.Socks5, "b.example", 1080, user = "u", password = "p"), account.proxyInput(2))
        assertNull(account.proxyInput(3)) // a kind this app does not share
        assertNull(account.proxyInput(9))
        // The list of the page still shows no secret.
        assertTrue(account.proxies().value!!.none { it.toString().contains("sec") })
    }

    @Test
    fun aBlockedProxyIsReplacedByTheFirstOtherThatAnswers() = runBlocking {
        val tested = mutableListOf<String>()
        answer = { f ->
            when (f) {
                is TdApi.GetProxies -> TdApi.AddedProxies(arrayOf(
                    TdApi.AddedProxy(1, 0, true, "", TdApi.Proxy("blocked.example", 443, TdApi.ProxyTypeMtproto("s"))),
                    TdApi.AddedProxy(2, 0, false, "", TdApi.Proxy("dead.example", 443, TdApi.ProxyTypeMtproto("s"))),
                    TdApi.AddedProxy(3, 0, false, "", TdApi.Proxy("alive.example", 443, TdApi.ProxyTypeMtproto("s"))),
                    TdApi.AddedProxy(4, 0, false, "", TdApi.Proxy("later.example", 443, TdApi.ProxyTypeMtproto("s"))),
                ))
                is TdApi.TestProxy -> { tested += f.proxy.server; if (f.proxy.server == "alive.example") TdApi.Ok() else TdApi.Error(500, "timeout") }
                else -> TdApi.Ok()
            }
        }
        assertEquals(3, account.rotateProxy())
        assertEquals(listOf("dead.example", "alive.example"), tested) // the one in use is not tried, the rest is not after the first that works
        assertEquals(3, all<TdApi.EnableProxy>().single().proxyId)
    }

    @Test
    fun withNoProxyThatWorksTheOneInUseStays() = runBlocking {
        answer = { f ->
            when (f) {
                is TdApi.GetProxies -> TdApi.AddedProxies(arrayOf(TdApi.AddedProxy(1, 0, true, "", TdApi.Proxy("a", 443, TdApi.ProxyTypeMtproto("s"))), TdApi.AddedProxy(2, 0, false, "", TdApi.Proxy("b", 443, TdApi.ProxyTypeMtproto("s")))))
                is TdApi.TestProxy -> TdApi.Error(500, "timeout")
                else -> TdApi.Ok()
            }
        }
        assertNull(account.rotateProxy())
        assertTrue(all<TdApi.EnableProxy>().isEmpty())
    }

    @Test
    fun theProxyChangesByItselfOnlyAfterTheWaitAndOnlyWhenOn() = runBlocking {
        val td = FakeTd { f ->
            when (f) {
                is TdApi.GetProxies -> TdApi.AddedProxies(arrayOf(TdApi.AddedProxy(1, 0, true, "", TdApi.Proxy("a", 443, TdApi.ProxyTypeMtproto("s"))), TdApi.AddedProxy(2, 0, false, "", TdApi.Proxy("b", 443, TdApi.ProxyTypeMtproto("s")))))
                else -> null
            }
        }
        val s = TgSession(CoroutineScope(Dispatchers.Default), TgParams(1, "h", "/db", "/f", "en", "P", "1", "1"), com.metrowin.metrogram.security.TgKey(ByteArray(32), false), {}, { td })
        var on = false
        val changed = mutableListOf<Int>()
        TgProxyRotation(CoroutineScope(Dispatchers.Default), s, { on }, waitMs = 80) { changed += it }
        delay(100)
        td.push(TdApi.UpdateConnectionState(TdApi.ConnectionStateConnectingToProxy()))
        delay(250)
        assertTrue("off: nothing changes", changed.isEmpty() && td.sent.none { it is TdApi.EnableProxy })
        on = true
        td.push(TdApi.UpdateConnectionState(TdApi.ConnectionStateConnectingToProxy()))
        td.push(TdApi.UpdateConnectionState(TdApi.ConnectionStateReady())) // it came up before the wait ended
        delay(250)
        assertTrue("it came up: nothing changes", td.sent.none { it is TdApi.EnableProxy })
        td.push(TdApi.UpdateConnectionState(TdApi.ConnectionStateWaitingForNetwork())) // no network is not a blocked proxy
        delay(250)
        assertTrue(td.sent.none { it is TdApi.EnableProxy })
        td.push(TdApi.UpdateConnectionState(TdApi.ConnectionStateConnectingToProxy()))
        delay(400)
        assertEquals(listOf(2), changed)
        assertNotNull(td.last<TdApi.EnableProxy>())
    }
}
