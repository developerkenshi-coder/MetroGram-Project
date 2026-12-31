package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.ATT_MAX_BYTES
import org.drinkless.tdlib.TdApi

/** What an internal link of Telegram leads to, as TDLib reads it. */
sealed interface TgLinkTarget {
    /** A set of stickers or emoji, with how many it holds and whether it is installed. */
    data class Pack(val set: TgStickerSet) : TgLinkTarget

    /** A proxy to add; nothing is added by reading it. */
    data class Proxy(val input: TgProxyInput) : TgLinkTarget

    /** The chat with the person who has the phone number of the link. */
    data class Person(val chatId: Long) : TgLinkTarget

    /** A theme of Telegram with its file; applied only after its preview. */
    class Theme(val name: String, val bytes: ByteArray) : TgLinkTarget

    /** The link means something this app does not do (a language pack, a payment…), or nothing at all. */
    data object Unsupported : TgLinkTarget

    data class Invoice(val name: String) : TgLinkTarget

    /** A mini app of a bot, with the address Telegram gives for it. */
    data class WebApp(val name: String, val url: String) : TgLinkTarget

    /** A game of a bot, to send to a chat. */
    data class Game(val botId: Long, val short: String) : TgLinkTarget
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
        is TdApi.InternalLinkTypeInvoice -> TgLinkTarget.Invoice(t.invoiceName)
        is TdApi.InternalLinkTypeTheme -> theme(t.themeName) ?: TgLinkTarget.Unsupported
        is TdApi.InternalLinkTypeMainWebApp -> botOf(t.botUsername)?.let { (bot, name) ->
            (store.callTd(TdApi.GetMainWebApp(0, bot, t.startParameter, webAppLook())).also(store::failed) as? TdApi.MainWebApp)?.url?.url?.let { TgLinkTarget.WebApp(name, it) }
        } ?: TgLinkTarget.Unsupported
        is TdApi.InternalLinkTypeWebApp -> botOf(t.botUsername)?.let { (bot, name) ->
            (store.callTd(TdApi.GetWebAppLinkUrl(0, bot, t.webAppShortName, t.startParameter, false, webAppLook())).also(store::failed) as? TdApi.HttpUrl)?.url?.let { TgLinkTarget.WebApp(name, it) }
        } ?: TgLinkTarget.Unsupported
        is TdApi.InternalLinkTypeGame -> botOf(t.botUsername)?.let { TgLinkTarget.Game(it.first, t.gameShortName) } ?: TgLinkTarget.Unsupported
        else -> TgLinkTarget.Unsupported
    }

    private fun webAppLook() = TdApi.WebAppOpenParameters(null, "MetroGram", TdApi.WebAppOpenModeFullSize())

    /** The id and the name of the bot of a link. */
    private suspend fun botOf(username: String): Pair<Long, String>? {
        val chat = store.callTd(TdApi.SearchPublicChat(username)).also(store::failed) as? TdApi.Chat ?: return null
        return (chat.type as? TdApi.ChatTypePrivate)?.let { it.userId to chat.title.orEmpty() }
    }

    /** In the scope of the store: the picker that asked is already gone when Telegram answers. */
    fun sendGame(chatId: Long, botId: Long, short: String) = store.fireTd(TdApi.SendMessage(chatId, null, null, null, null, TdApi.InputMessageGame(botId, short)))

    /** The preview of the link carries the files of the theme, one for each kind of app: the one for Android is fetched. */
    private suspend fun theme(name: String): TgLinkTarget.Theme? {
        val preview = store.callTd(TdApi.GetLinkPreview(TdApi.FormattedText("https://t.me/addtheme/$name", emptyArray()), null)) as? TdApi.LinkPreview
        val doc = (preview?.type as? TdApi.LinkPreviewTypeTheme)?.documents?.firstOrNull {
            it.fileName.orEmpty().endsWith(".attheme", true) || it.mimeType == "application/x-tgtheme-android"
        } ?: return null
        if (doc.document.size > ATT_MAX_BYTES) return null
        val file = store.callTd(TdApi.DownloadFile(doc.document.id, 16, 0, 0, true)) as? TdApi.File ?: return null
        val bytes = file.local.path.takeIf { file.local.isDownloadingCompleted }?.let { TgThemes.read(java.io.File(it)) } ?: return null
        return TgLinkTarget.Theme(preview.title.orEmpty().ifEmpty { name }, bytes)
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
