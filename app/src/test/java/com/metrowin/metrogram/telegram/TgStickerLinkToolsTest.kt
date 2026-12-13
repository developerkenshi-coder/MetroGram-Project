package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.lock.FakeCrypt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Stickers (trending, order, suggested, a set by its name, the set of a group) and internal links (lot L21) with a made-up TDLib. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgStickerLinkToolsTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object? = { null }
    private val store = TgStore(scope, { f -> sent += f; answer(f) ?: TdApi.Ok() }, { 1_000_000_000L })
    private val content = TgContent(store, store.rich) { 1_000_000_000L }
    private val links = TgLinkTools(store, content, TgConvTools(store))

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()
    private fun sticker(id: Int, emoji: String = "😀") = TdApi.Sticker(1, 7, 512, 512, emoji, TdApi.StickerFormatWebp(), null, null, tdFile(id))
    private fun pack(id: Long, title: String, name: String = "cats", stickers: Int = 2) = TdApi.StickerSet().apply {
        this.id = id; this.title = title; this.name = name; isInstalled = false; this.stickers = Array(stickers) { sticker(it + 10) }
    }

    @Test
    fun trendingSetsComeWithTheirNameAndSize() = runBlocking {
        answer = { if (it is TdApi.GetTrendingStickerSets) TdApi.TrendingStickerSets(1, arrayOf(TdApi.StickerSetInfo().apply { id = 7; title = "Cats"; name = "cats"; size = 30; isInstalled = true }), false) else null }
        val t = content.trending().single()
        assertEquals(TgStickerSet(7, "Cats", 30, true, null, false, "cats"), t)
        assertEquals(0, all<TdApi.GetTrendingStickerSets>().single().offset)
    }

    @Test
    fun theOrderOfTheSetsGoesToTelegram() = runBlocking {
        assertTrue(content.reorderSets(listOf(3, 1, 2)))
        assertEquals(listOf(3L, 1L, 2L), all<TdApi.ReorderInstalledStickerSets>().single().stickerSetIds.toList())
    }

    @Test
    fun suggestedStickersAreAskedForTheEmojiAndTheChat() = runBlocking {
        answer = { if (it is TdApi.GetStickers) TdApi.Stickers(arrayOf(sticker(5), sticker(6))) else null }
        assertEquals(2, content.suggested("😀", 9).size)
        val g = all<TdApi.GetStickers>().single()
        assertEquals(Triple("😀", 9L, 20), Triple(g.query, g.chatId, g.limit))
    }

    @Test
    fun aSetIsFoundByItsShortName() = runBlocking {
        answer = { if (it is TdApi.SearchStickerSet) pack(7, "Cats") else null }
        val s = content.setByName("cats")!!
        assertEquals(Triple(7L, "Cats", 2), Triple(s.id, s.title, s.count))
        assertEquals("cats", all<TdApi.SearchStickerSet>().single().name)
    }

    @Test
    fun theGroupStickerSetGoesToTelegramForTheSupergroupOfTheChat() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Hikers", type = TdApi.ChatTypeSupergroup(50, false))))
        assertTrue(TgGroupTools(store).setStickers(5, 7))
        val c = all<TdApi.SetSupergroupStickerSet>().single()
        assertEquals(50L to 7L, c.supergroupId to c.stickerSetId)
    }

    @Test
    fun aLinkToASetIsReadByTelegramNotByItsText() = runBlocking {
        answer = {
            when (it) {
                is TdApi.GetInternalLinkType -> TdApi.InternalLinkTypeStickerSet("cats", false)
                is TdApi.SearchStickerSet -> pack(7, "Cats")
                else -> null
            }
        }
        val t = links.resolve("https://t.me/addstickers/other") as TgLinkTarget.Pack
        assertEquals("cats", all<TdApi.SearchStickerSet>().single().name)
        assertEquals(7L, t.set.id)
        assertTrue(all<TdApi.ChangeStickerSet>().isEmpty()) // looking installs nothing
    }

    @Test
    fun aProxyLinkGivesTheProxyAndAddsNothing() = runBlocking {
        answer = { if (it is TdApi.GetInternalLinkType) TdApi.InternalLinkTypeProxy(TdApi.Proxy("p.example.org", 443, TdApi.ProxyTypeMtproto("ee00"))) else null }
        assertEquals(TgLinkTarget.Proxy(TgProxyInput(TgProxyKind.Mtproto, "p.example.org", 443, secret = "ee00")), links.resolve("tg://proxy?server=p.example.org&port=443&secret=ee00"))
        answer = { if (it is TdApi.GetInternalLinkType) TdApi.InternalLinkTypeProxy(TdApi.Proxy("s.example.org", 1080, TdApi.ProxyTypeSocks5("u", "p"))) else null }
        assertEquals(TgLinkTarget.Proxy(TgProxyInput(TgProxyKind.Socks5, "s.example.org", 1080, user = "u", password = "p")), links.resolve("tg://socks?server=s.example.org&port=1080"))
        answer = { if (it is TdApi.GetInternalLinkType) TdApi.InternalLinkTypeProxy(TdApi.Proxy("h.example.org", 80, TdApi.ProxyTypeHttp("", "", false))) else null }
        assertEquals(TgLinkTarget.Unsupported, links.resolve("tg://proxy?server=h.example.org&port=80")) // a kind this app cannot use
        assertTrue(all<TdApi.AddProxy>().isEmpty())
    }

    @Test
    fun aPhoneNumberLinkLeadsToTheChatAndAnythingElseIsUnsupported() = runBlocking {
        answer = {
            when (it) {
                is TdApi.GetInternalLinkType -> TdApi.InternalLinkTypeUserPhoneNumber("15551234567", "", false, "")
                is TdApi.SearchUserByPhoneNumber -> userOf(9, "Ada")
                is TdApi.CreatePrivateChat -> chatOf(9, "Ada")
                else -> null
            }
        }
        assertEquals(TgLinkTarget.Person(9), links.resolve("https://t.me/+15551234567"))
        assertEquals("15551234567", all<TdApi.SearchUserByPhoneNumber>().single().phoneNumber)
        answer = { if (it is TdApi.GetInternalLinkType) TdApi.InternalLinkTypeUnknownDeepLink("tg://foo") else null }
        assertEquals(TgLinkTarget.Unsupported, links.resolve("tg://foo"))
    }
}
