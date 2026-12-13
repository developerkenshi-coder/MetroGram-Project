package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi

/** What an internal link of Telegram leads to, as TDLib reads it. */
sealed interface TgLinkTarget {
    /** A set of stickers or emoji, with how many it holds and whether it is installed. */
    data class Pack(val set: TgStickerSet) : TgLinkTarget

    /** A proxy to add; nothing is added by reading it. */
    data class Proxy(val input: TgProxyInput) : TgLinkTarget

    /** The chat with the person who has the phone number of the link. */
    data class Person(val chatId: Long) : TgLinkTarget

    /** The link means something this app does not do (a theme, a language pack, a payment…), or nothing at all. */
    data object Unsupported : TgLinkTarget
}

/**
 * The internal links of Telegram (lot L21): `GetInternalLinkType` says what a link is, and only that answer is used, never the text of the link. It does nothing but look:
 * adding a set, a proxy or opening a chat is the yes of the person, asked by the screen afterwards.
 */
class TgLinkTools(private val store: TgStore, private val content: TgContent, private val conv: TgConvTools) {
    suspend fun resolve(link: String): TgLinkTarget = when (val t = store.callTd(TdApi.GetInternalLinkType(link)).also(store::failed)) {
        is TdApi.InternalLinkTypeStickerSet -> content.setByName(t.stickerSetName)?.let(TgLinkTarget::Pack) ?: TgLinkTarget.Unsupported
        is TdApi.InternalLinkTypeProxy -> proxyOf(t.proxy)?.let(TgLinkTarget::Proxy) ?: TgLinkTarget.Unsupported
        is TdApi.InternalLinkTypeUserPhoneNumber -> conv.chatOfPhone(t.phoneNumber)?.let(TgLinkTarget::Person) ?: TgLinkTarget.Unsupported
        else -> TgLinkTarget.Unsupported
    }

    private fun proxyOf(p: TdApi.Proxy?): TgProxyInput? {
        val i = when (val t = p?.type) {
            is TdApi.ProxyTypeMtproto -> TgProxyInput(TgProxyKind.Mtproto, p.server.orEmpty(), p.port, secret = t.secret.orEmpty())
            is TdApi.ProxyTypeSocks5 -> TgProxyInput(TgProxyKind.Socks5, p.server.orEmpty(), p.port, user = t.username.orEmpty(), password = t.password.orEmpty())
            else -> return null
        }
        return i.takeIf(TgProxyLink::valid)
    }
}
