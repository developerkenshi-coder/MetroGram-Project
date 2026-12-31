package com.metrowin.metrogram.telegram

import java.net.URI
import java.net.URLDecoder
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** What came back of a call: the [value], or the [error] in words the screen can say. */
class TgAnswer<out T>(val value: T?, val error: TgError?) {
    val ok get() = error == null
}

/** One device that is signed in to the account: no address, only what Telegram says to identify it. */
data class TgSessionRow(val id: Long, val current: Boolean, val unconfirmed: Boolean, val app: String, val device: String, val place: String, val lastActive: Int, val secret: Boolean = false, val calls: Boolean = false)

/** A site where the account was used to log in ("Log in with Telegram"). */
data class TgSiteRow(val id: Long, val domain: String, val how: String, val place: String, val lastActive: Int)

/** What a site asks before it gets the person in: the real domain, and whether it also wants to write to the person. */
data class TgLoginAsk(val domain: String, val write: Boolean)

/** Who may see something about the person: the base choice of Telegram's privacy (the exceptions of Telegram stay as they are). */
enum class TgWho { Everybody, Contacts, Nobody }

enum class TgPrivacy(val setting: () -> TdApi.UserPrivacySetting) {
    LastSeen({ TdApi.UserPrivacySettingShowStatus() }),
    Phone({ TdApi.UserPrivacySettingShowPhoneNumber() }),
    Photo({ TdApi.UserPrivacySettingShowProfilePhoto() }),
    Invites({ TdApi.UserPrivacySettingAllowChatInvites() }),
    Birthdate({ TdApi.UserPrivacySettingShowBirthdate() }),
    Bio({ TdApi.UserPrivacySettingShowBio() }),
    ForwardLink({ TdApi.UserPrivacySettingShowLinkInForwardedMessages() }),

    /** Telegram lets only everybody or the contacts find a person by the number: the choice "nobody" does not exist here. */
    FindByPhone({ TdApi.UserPrivacySettingAllowFindingByPhoneNumber() }),
    Calls({ TdApi.UserPrivacySettingAllowCalls() }),
    /** Voice and video messages: Premium only. */
    Voice({ TdApi.UserPrivacySettingAllowPrivateVoiceAndVideoNoteMessages() }),
    /** With whom the call may go directly, phone to phone (the address is then seen by the other side). */
    CallsDirect({ TdApi.UserPrivacySettingAllowPeerToPeerCalls() }),
}

/** A proxy the person added, as the list shows it: the secret and the password are never shown. */
data class TgProxyRow(val id: Int, val server: String, val port: Int, val kind: TgProxyKind, val enabled: Boolean, val lastUsed: Int)
enum class TgProxyKind { Socks5, Mtproto, Other }

/** What the person typed to add a proxy: SOCKS5 with a user and a password (may be empty), or MTProto with a secret. */
data class TgProxyInput(val kind: TgProxyKind, val server: String, val port: Int, val secret: String = "", val user: String = "", val password: String = "")

data class TgStorage(val filesBytes: Long, val fileCount: Int, val databaseBytes: Long)

object TgProxyLink {
    /** The port and the server of a number in the box: 1..65535, and a name or an address with no spaces. */
    fun valid(i: TgProxyInput): Boolean = i.server.isNotBlank() && i.server.none { it.isWhitespace() || it == '/' } && i.port in 1..65535 &&
        (i.kind != TgProxyKind.Mtproto || i.secret.isNotBlank()) && i.kind != TgProxyKind.Other

    /** A link that Telegram users share to get past a block (`tg://proxy?server=..&port=..&secret=..`, `tg://socks?...`, or the same on `t.me`); null when it is none. */
    fun parse(text: String): TgProxyInput? {
        val uri = runCatching { URI(text.trim()) }.getOrNull() ?: return null
        val socks = uri.host == "socks" || uri.path == "/socks"
        val proxy = uri.host == "proxy" || uri.path == "/proxy"
        val ok = (uri.scheme == "tg" && (socks || proxy)) || (uri.scheme == "https" && (uri.host == "t.me" || uri.host == "telegram.me") && (socks || proxy))
        if (!ok) return null
        val q = (uri.rawQuery ?: return null).split('&').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to URLDecoder.decode(it[1], "UTF-8") } }.toMap()
        val server = q["server"] ?: return null
        val port = q["port"]?.toIntOrNull() ?: return null
        val input = if (socks) TgProxyInput(TgProxyKind.Socks5, server, port, user = q["user"].orEmpty(), password = q["pass"].orEmpty())
        else TgProxyInput(TgProxyKind.Mtproto, server, port, secret = q["secret"] ?: return null)
        return input.takeIf(::valid)
    }

    /** The link to share a proxy (what [parse] reads): `tg://proxy` with the secret, or `tg://socks` with the user and the password when there are some. */
    fun link(i: TgProxyInput): String {
        fun e(v: String) = java.net.URLEncoder.encode(v, "UTF-8")
        val base = "server=${e(i.server)}&port=${i.port}"
        return when (i.kind) {
            TgProxyKind.Mtproto -> "tg://proxy?$base&secret=${e(i.secret)}"
            else -> "tg://socks?$base" + (if (i.user.isNotEmpty()) "&user=${e(i.user)}" else "") + (if (i.password.isNotEmpty()) "&pass=${e(i.password)}" else "")
        }
    }
}


/**
 * The account side of Telegram: devices, two steps, deletion of an idle account, privacy, blocked people, proxies and the space the app uses. Each call asks TDLib;
 * nothing is kept here, and nothing of it is written to a log (a proxy secret, a password and an address are the kind of text that must not be).
 */
class TgAccount(private val store: TgStore) {
    private suspend fun call(f: TdApi.Function<*>) = store.callTd(f)
    private fun <T> reply(r: TdApi.Object, value: (TdApi.Object) -> T?): TgAnswer<T> = if (r is TdApi.Error) TgAnswer(null, TgErrors.of(r)) else TgAnswer(value(r), null)
    private suspend fun done(f: TdApi.Function<*>): TgError? = (call(f) as? TdApi.Error)?.let(TgErrors::of)

    // ---- devices

    private fun rowOf(it: TdApi.Session) = TgSessionRow(
        it.id, it.isCurrent, it.isUnconfirmed, listOf(it.applicationName, it.applicationVersion).filter { s -> !s.isNullOrBlank() }.joinToString(" "),
        listOf(it.deviceModel, it.platform, it.systemVersion).filter { s -> !s.isNullOrBlank() }.distinct().joinToString(", "), it.location.orEmpty(), it.lastActiveDate, it.canAcceptSecretChats, it.canAcceptCalls,
    )

    suspend fun sessions(): TgAnswer<List<TgSessionRow>> = reply(call(TdApi.GetActiveSessions())) { o -> (o as? TdApi.Sessions)?.sessions?.map(::rowOf) }

    /** After how many days of not being used a device is ended by Telegram (0 when it did not say). */
    suspend fun sessionTtl(): Int? = (call(TdApi.GetActiveSessions()) as? TdApi.Sessions)?.inactiveSessionTtlDays?.takeIf { it > 0 }
    suspend fun setSessionTtl(days: Int): TgError? = done(TdApi.SetInactiveSessionTtl(days))
    suspend fun setSessionSecret(id: Long, on: Boolean): TgError? = done(TdApi.ToggleSessionCanAcceptSecretChats(id, on))
    suspend fun setSessionCalls(id: Long, on: Boolean): TgError? = done(TdApi.ToggleSessionCanAcceptCalls(id, on))

    // ---- sites that were logged in with Telegram

    suspend fun sites(): TgAnswer<List<TgSiteRow>> = reply(call(TdApi.GetConnectedWebsites())) { o ->
        (o as? TdApi.ConnectedWebsites)?.websites?.map {
            TgSiteRow(it.id, it.domainName.orEmpty(), listOf(it.browser, it.platform).filter { s -> !s.isNullOrBlank() }.joinToString(", "), it.location.orEmpty(), it.lastActiveDate)
        }
    }

    suspend fun disconnectSite(id: Long): TgError? = done(TdApi.DisconnectWebsite(id))
    suspend fun disconnectAllSites(): TgError? = done(TdApi.DisconnectAllWebsites())

    /** The button of a message that logs the person in on a site: what the site is, or the address when Telegram needs no question. The domain is the one Telegram checked, not the words of the button. */
    suspend fun loginInfo(chatId: Long, messageId: Long, buttonId: Long): TgAnswer<Pair<TgLoginAsk?, String?>> = reply(call(TdApi.GetLoginUrlInfo(chatId, messageId, buttonId))) { o ->
        when (o) {
            is TdApi.LoginUrlInfoOpen -> null to o.url
            is TdApi.LoginUrlInfoRequestConfirmation -> TgLoginAsk(o.domain.orEmpty(), o.requestWriteAccess) to null
            else -> null
        }
    }

    /** The address to open once the person said yes ([write]: the site may also write to them). */
    suspend fun loginUrl(chatId: Long, messageId: Long, buttonId: Long, write: Boolean): TgAnswer<String> = reply(call(TdApi.GetLoginUrl(chatId, messageId, buttonId, write))) { (it as? TdApi.HttpUrl)?.url }

    // ---- deleting, resetting

    /** Puts every setting of notifications (the account's, per kind and per chat) back as Telegram has it at the start. */
    suspend fun resetNotifications(): TgError? = done(TdApi.ResetAllNotificationSettings())

    /** Deletes the account for good: no way back. [password] of the two steps when it is on. */
    suspend fun deleteAccount(password: String): TgError? = done(TdApi.DeleteAccount("", password))

    suspend fun terminate(id: Long): TgError? = done(TdApi.TerminateSession(id))
    suspend fun terminateOthers(): TgError? = done(TdApi.TerminateAllOtherSessions())

    /** Lets another device in: [link] is what its QR code says (read by [TgQrLogin]); the person confirmed first. The session that Telegram opened on success. */
    suspend fun confirmQr(link: String): TgAnswer<TgSessionRow> {
        val l = TgQrLogin.clean(link) ?: return TgAnswer(null, TgError.BadLink)
        return reply(call(TdApi.ConfirmQrCodeAuthentication(l))) { o ->
            (o as? TdApi.Session)?.let(::rowOf)
        }
    }

    /** "It was me": a session waiting for confirmation is kept. */
    suspend fun confirm(id: Long): TgError? = done(TdApi.ConfirmSession(id))

    // ---- two steps

    suspend fun password(): TgAnswer<TdApi.PasswordState> = reply(call(TdApi.GetPasswordState())) { it as? TdApi.PasswordState }

    /** Sets, changes (with [old]) or removes ([new] empty) the password; [email] is the address for recovery ("" for none): Telegram may then send a code to confirm it. */
    suspend fun setPassword(old: String, new: String, hint: String, email: String): TgAnswer<TdApi.PasswordState> =
        reply(call(TdApi.SetPassword(old, new, hint, email.isNotBlank(), email.trim()))) { it as? TdApi.PasswordState }

    suspend fun confirmEmail(code: String): TgAnswer<TdApi.PasswordState> = reply(call(TdApi.CheckRecoveryEmailAddressCode(code.trim()))) { it as? TdApi.PasswordState }

    // ---- an idle account

    suspend fun ttlDays(): Int? = (call(TdApi.GetAccountTtl()) as? TdApi.AccountTtl)?.days
    suspend fun setTtlDays(days: Int): TgError? = done(TdApi.SetAccountTtl(TdApi.AccountTtl(days)))

    // ---- privacy

    private fun base(r: TdApi.UserPrivacySettingRule) = r is TdApi.UserPrivacySettingRuleAllowAll || r is TdApi.UserPrivacySettingRuleAllowContacts ||
        r is TdApi.UserPrivacySettingRuleRestrictAll || r is TdApi.UserPrivacySettingRuleRestrictContacts

    suspend fun privacy(k: TgPrivacy): TgAnswer<TgWho> = reply(call(TdApi.GetUserPrivacySettingRules(k.setting()))) { o ->
        val rules = (o as? TdApi.UserPrivacySettingRules)?.rules.orEmpty()
        when {
            rules.any { it is TdApi.UserPrivacySettingRuleAllowAll } -> TgWho.Everybody
            rules.any { it is TdApi.UserPrivacySettingRuleAllowContacts } -> TgWho.Contacts
            else -> TgWho.Nobody
        }
    }

    /** Puts the base choice and keeps the exceptions the person made in another app (named people or groups). */
    suspend fun setPrivacy(k: TgPrivacy, who: TgWho): TgError? {
        if (k == TgPrivacy.FindByPhone && who == TgWho.Nobody) return TgError.Other
        val old = (call(TdApi.GetUserPrivacySettingRules(k.setting())) as? TdApi.UserPrivacySettingRules)?.rules.orEmpty()
        val choice: TdApi.UserPrivacySettingRule = when (who) {
            TgWho.Everybody -> TdApi.UserPrivacySettingRuleAllowAll()
            TgWho.Contacts -> TdApi.UserPrivacySettingRuleAllowContacts()
            TgWho.Nobody -> TdApi.UserPrivacySettingRuleRestrictAll()
        }
        return done(TdApi.SetUserPrivacySettingRules(k.setting(), TdApi.UserPrivacySettingRules((old.filterNot(::base) + choice).toTypedArray())))
    }

    // ---- blocked people

    suspend fun blocked(offset: Int): TgAnswer<List<Pair<Long, String>>> {
        val r = call(TdApi.GetBlockedMessageSenders(TdApi.BlockListMain(), offset, 50))
        if (r is TdApi.Error) return TgAnswer(null, TgErrors.of(r))
        val ids = (r as? TdApi.MessageSenders)?.senders?.filterIsInstance<TdApi.MessageSenderUser>()?.map { it.userId }.orEmpty()
        return TgAnswer(ids.map { it to nameOfUser(it) }, null)
    }

    private suspend fun nameOfUser(id: Long): String {
        store.nameOf(id).takeIf { it.isNotBlank() }?.let { return it }
        (call(TdApi.GetUser(id)) as? TdApi.User)?.let { store.knowUser(it) }
        return store.nameOf(id)
    }

    suspend fun unblock(userId: Long): TgError? = done(TdApi.SetMessageSenderBlockList(TdApi.MessageSenderUser(userId), null))

    // ---- proxies

    private fun kindOf(t: TdApi.ProxyType?) = when (t) { is TdApi.ProxyTypeSocks5 -> TgProxyKind.Socks5; is TdApi.ProxyTypeMtproto -> TgProxyKind.Mtproto; else -> TgProxyKind.Other }

    suspend fun proxies(): TgAnswer<List<TgProxyRow>> = reply(call(TdApi.GetProxies())) { o ->
        (o as? TdApi.AddedProxies)?.proxies?.map { TgProxyRow(it.id, it.proxy.server, it.proxy.port, kindOf(it.proxy.type), it.isEnabled, it.lastUsedDate) }
    }

    private fun proxyOf(i: TgProxyInput) = TdApi.Proxy(i.server.trim(), i.port, if (i.kind == TgProxyKind.Mtproto) TdApi.ProxyTypeMtproto(i.secret.trim()) else TdApi.ProxyTypeSocks5(i.user, i.password))

    /** True when Telegram answers through the proxy (the test asks a server of Telegram, with ten seconds to answer). */
    suspend fun testProxy(i: TgProxyInput): TgError? = if (!TgProxyLink.valid(i)) TgError.Other else done(TdApi.TestProxy(proxyOf(i), 0, 10.0))

    /** What was typed to add the proxy [id], secret and password included: only for the screen that shares it, at the touch of the person. */
    suspend fun proxyInput(id: Int): TgProxyInput? = (call(TdApi.GetProxies()) as? TdApi.AddedProxies)?.proxies?.firstOrNull { it.id == id }?.let { p ->
        when (val t = p.proxy.type) {
            is TdApi.ProxyTypeMtproto -> TgProxyInput(TgProxyKind.Mtproto, p.proxy.server, p.proxy.port, secret = t.secret)
            is TdApi.ProxyTypeSocks5 -> TgProxyInput(TgProxyKind.Socks5, p.proxy.server, p.proxy.port, user = t.username, password = t.password)
            else -> null
        }
    }

    /**
     * The proxy in use does not work: tries the others one by one (each test is a real connection to Telegram, ten seconds at most) and puts the first that answers in use.
     * The id of that proxy, or null when none works (the one in use stays as it was).
     */
    suspend fun rotateProxy(): Int? {
        val all = (call(TdApi.GetProxies()) as? TdApi.AddedProxies)?.proxies.orEmpty()
        val order = all.filter { !it.isEnabled && (it.proxy.type is TdApi.ProxyTypeMtproto || it.proxy.type is TdApi.ProxyTypeSocks5) }
        for (p in order) {
            if (call(TdApi.TestProxy(p.proxy, 0, 10.0)) is TdApi.Error) continue
            return if (call(TdApi.EnableProxy(p.id)) is TdApi.Error) null else p.id
        }
        return null
    }

    suspend fun addProxy(i: TgProxyInput, enable: Boolean): TgError? = if (!TgProxyLink.valid(i)) TgError.Other else done(TdApi.AddProxy(proxyOf(i), enable, ""))
    suspend fun enableProxy(id: Int): TgError? = done(TdApi.EnableProxy(id))
    suspend fun disableProxy(): TgError? = done(TdApi.DisableProxy())
    suspend fun removeProxy(id: Int): TgError? = done(TdApi.RemoveProxy(id))

    // ---- space

    suspend fun storage(): TgAnswer<TgStorage> = reply(call(TdApi.GetStorageStatisticsFast())) { o -> (o as? TdApi.StorageStatisticsFast)?.let { TgStorage(it.filesSize, it.fileCount, it.databaseSize) } }

    /** Deletes the files TDLib can download again (photos, videos, voice and the rest) and keeps the chats and the database. */
    suspend fun clearCache(): TgError? = done(TdApi.OptimizeStorage(0, -1, -1, -1, emptyArray(), LongArray(0), LongArray(0), false, 1))

    /** The files of one chat on this phone: how many bytes and how many files ([chatId] 0 is what belongs to no chat). */
    class TgChatSpace(val chatId: Long, val size: Long, val count: Int, val title: String = "", val kind: TgSpaceOf = TgSpaceOf.Private)

    /** The chats that take most room on this phone, biggest first. */
    suspend fun spaceByChat(limit: Int = 50): TgAnswer<List<TgChatSpace>> = reply(call(TdApi.GetStorageStatistics(limit))) { o ->
        (o as? TdApi.StorageStatistics)?.byChat.orEmpty().map { TgChatSpace(it.chatId, it.size, it.count) }.filter { it.size > 0 }.sortedByDescending { it.size }
    }

    /** [spaceByChat] with the name and the kind of each chat; what belongs to no chat (or to one that is gone) is left out. */
    suspend fun spaceNamed(limit: Int = 200): TgAnswer<List<TgChatSpace>> {
        val all = spaceByChat(limit)
        return TgAnswer(all.value?.mapNotNull { sp ->
            val c = if (sp.chatId == 0L) null else call(TdApi.GetChat(sp.chatId)) as? TdApi.Chat
            c?.let {
                val kind = when (val t = it.type) { is TdApi.ChatTypeSupergroup -> if (t.isChannel) TgSpaceOf.Channel else TgSpaceOf.Group; is TdApi.ChatTypeBasicGroup -> TgSpaceOf.Group; else -> TgSpaceOf.Private }
                TgChatSpace(sp.chatId, sp.size, sp.count, it.title.orEmpty(), kind)
            }
        }, all.error)
    }

    /** Deletes the files of [chatIds] that TDLib can download again; the messages stay. Nothing for an empty list (TDLib would take it as every chat). */
    suspend fun clearChats(chatIds: List<Long>): TgError? =
        if (chatIds.isEmpty()) null else done(TdApi.OptimizeStorage(0, -1, -1, -1, emptyArray(), chatIds.toLongArray(), LongArray(0), false, 1))

    /** Deletes the files of one chat that TDLib can download again. */
    suspend fun clearChat(chatId: Long): TgError? = done(TdApi.OptimizeStorage(0, -1, -1, -1, emptyArray(), longArrayOf(chatId), LongArray(0), false, 1))

    /** Deletes the files not opened for [days] days (those made in the last hour stay), except those of the chats in [keep]. */
    suspend fun cleanOlderThan(days: Int, keep: Set<Long>): TgError? =
        done(TdApi.OptimizeStorage(1L shl 50, days * 86_400, Int.MAX_VALUE, 3_600, emptyArray(), LongArray(0), keep.toLongArray(), false, 1))

    /** Keeps the files that can be downloaded again under [bytes]: the ones used longest ago go first (those of the chats in [keep] stay). */
    suspend fun capCache(bytes: Long, keep: Set<Long>): TgError? =
        done(TdApi.OptimizeStorage(bytes, Int.MAX_VALUE, Int.MAX_VALUE, 3_600, emptyArray(), LongArray(0), keep.toLongArray(), false, 1))

    /** The files on this phone by kind of content, biggest first. */
    suspend fun spaceByKind(): TgAnswer<List<Pair<TgSpaceKind, Long>>> = reply(call(TdApi.GetStorageStatistics(1))) { o -> (o as? TdApi.StorageStatistics)?.let(::kindsOf) }

    /** Bytes sent and received so far, by TDLib, in all kinds of network. */
    suspend fun traffic(): Pair<Long, Long>? = (call(TdApi.GetNetworkStatistics(false)) as? TdApi.NetworkStatistics)?.entries?.fold(0L to 0L) { (s, r), e ->
        when (e) {
            is TdApi.NetworkStatisticsEntryFile -> s + e.sentBytes to r + e.receivedBytes
            is TdApi.NetworkStatisticsEntryCall -> s + e.sentBytes to r + e.receivedBytes
            else -> s to r
        }
    }
}

/**
 * Changes the proxy by itself when the one in use is blocked (idea 97): TDLib says "connecting to the proxy" and it does not come up within [waitMs], so the other proxies are tried one by one
 * ([TgAccount.rotateProxy]) and the first that answers is put in use. Only when the person turned it on ([on]); no network at all is a different state and changes nothing.
 */
class TgProxyRotation(private val scope: kotlinx.coroutines.CoroutineScope, private val s: TgSession, private val on: () -> Boolean, private val waitMs: Long = 20_000, private val onChange: (Int) -> Unit = {}) {
    private var waiting: kotlinx.coroutines.Job? = null

    init {
        s.observe { u ->
            if (u is TdApi.UpdateConnectionState) {
                waiting?.cancel()
                waiting = if (u.state is TdApi.ConnectionStateConnectingToProxy && on()) scope.launch { kotlinx.coroutines.delay(waitMs); s.account.rotateProxy()?.let(onChange) } else null
            }
        }
    }
}

/** The three kinds the space of the chats is divided into. */
enum class TgSpaceOf { Private, Group, Channel }
