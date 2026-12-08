package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The account calls, as [TgAccount] makes them to a made-up TDLib: devices, two steps, privacy, blocked people, proxies, space. */
class TgAccountTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L })
    private val account = TgAccount(store)

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> last() = sent.filterIsInstance<T>().last()

    private fun session(id: Long, current: Boolean = false, unconfirmed: Boolean = false) =
        TdApi.Session().apply {
            this.id = id; isCurrent = current; isUnconfirmed = unconfirmed; applicationName = "Telegram Desktop"; applicationVersion = "5.1"
            deviceModel = "PC"; platform = "Linux"; systemVersion = "6.1"; location = "Rome, Italy"; lastActiveDate = 1_700_000_000; ipAddress = "203.0.113.9"
        }

    @Test
    fun sessionsAreListedWithoutTheirNetworkAddress() = runBlocking {
        answer = { if (it is TdApi.GetActiveSessions) TdApi.Sessions(arrayOf(session(1, current = true), session(2)), 180) else TdApi.Ok() }
        val rows = account.sessions().value!!
        assertEquals(2, rows.size)
        assertEquals("Telegram Desktop 5.1", rows[1].app)
        assertEquals("PC, Linux, 6.1", rows[1].device)
        assertEquals("Rome, Italy", rows[1].place)
        assertFalse(rows.toString().contains("203.0.113.9"))
    }

    @Test
    fun oneOrAllOtherSessionsAreEndedAndAnUnknownOneCanBeConfirmed() = runBlocking {
        assertNull(account.terminate(7))
        assertEquals(7L, last<TdApi.TerminateSession>().sessionId)
        assertNull(account.terminateOthers())
        assertNotNull(last<TdApi.TerminateAllOtherSessions>())
        assertNull(account.confirm(9))
        assertEquals(9L, last<TdApi.ConfirmSession>().sessionId)
    }

    @Test
    fun anErrorOfTelegramComesBackAsWordsAndNotAsAnException() = runBlocking {
        answer = { TdApi.Error(400, "SESSION_TOO_FRESH_86400") }
        assertNotNull(account.terminate(1))
        assertFalse(account.sessions().ok)
    }

    @Test
    fun aPasswordIsSetWithItsHintAndEmailAndRemovedByAnEmptyOne() = runBlocking {
        answer = { TdApi.PasswordState(true, "pet", true, false, TdApi.EmailAddressAuthenticationCodeInfo("a***@x.org", 6), "", 0) }
        val r = account.setPassword("", "s3cret", "pet", "a@x.org")
        assertEquals("a***@x.org", r.value!!.recoveryEmailAddressCodeInfo.emailAddressPattern)
        with(last<TdApi.SetPassword>()) {
            assertEquals("", oldPassword); assertEquals("s3cret", newPassword); assertEquals("pet", newHint); assertTrue(setRecoveryEmailAddress); assertEquals("a@x.org", newRecoveryEmailAddress)
        }
        account.setPassword("s3cret", "", "", "")
        with(last<TdApi.SetPassword>()) { assertEquals("s3cret", oldPassword); assertEquals("", newPassword); assertFalse(setRecoveryEmailAddress) }
        account.confirmEmail(" 123456 ")
        assertEquals("123456", last<TdApi.CheckRecoveryEmailAddressCode>().code)
    }

    @Test
    fun aWrongOldPasswordIsAWrongPassword() = runBlocking {
        answer = { TdApi.Error(400, "PASSWORD_HASH_INVALID") }
        assertEquals(TgError.WrongPassword, account.setPassword("bad", "new", "", "").error)
    }

    @Test
    fun theTimeBeforeAnIdleAccountIsDeletedIsReadAndSet() = runBlocking {
        answer = { if (it is TdApi.GetAccountTtl) TdApi.AccountTtl(365) else TdApi.Ok() }
        assertEquals(365, account.ttlDays())
        assertNull(account.setTtlDays(90))
        assertEquals(90, last<TdApi.SetAccountTtl>().ttl.days)
    }

    private fun rules(vararg r: TdApi.UserPrivacySettingRule) = TdApi.UserPrivacySettingRules(arrayOf(*r))

    @Test
    fun privacyIsReadAsEverybodyContactsOrNobody() = runBlocking {
        answer = { rules(TdApi.UserPrivacySettingRuleAllowAll()) }
        assertEquals(TgWho.Everybody, account.privacy(TgPrivacy.LastSeen).value)
        answer = { rules(TdApi.UserPrivacySettingRuleRestrictUsers(longArrayOf(5)), TdApi.UserPrivacySettingRuleAllowContacts(), TdApi.UserPrivacySettingRuleRestrictAll()) }
        assertEquals(TgWho.Contacts, account.privacy(TgPrivacy.Phone).value)
        answer = { rules(TdApi.UserPrivacySettingRuleRestrictAll()) }
        assertEquals(TgWho.Nobody, account.privacy(TgPrivacy.Photo).value)
    }

    @Test
    fun settingPrivacyPutsTheBaseChoiceAndKeepsTheExceptionsOfAnotherApp() = runBlocking {
        val except = TdApi.UserPrivacySettingRuleAllowUsers(longArrayOf(5))
        answer = { if (it is TdApi.GetUserPrivacySettingRules) rules(except, TdApi.UserPrivacySettingRuleAllowAll()) else TdApi.Ok() }
        assertNull(account.setPrivacy(TgPrivacy.LastSeen, TgWho.Nobody))
        val set = last<TdApi.SetUserPrivacySettingRules>()
        assertTrue(set.setting is TdApi.UserPrivacySettingShowStatus)
        assertEquals(listOf<Class<*>>(TdApi.UserPrivacySettingRuleAllowUsers::class.java, TdApi.UserPrivacySettingRuleRestrictAll::class.java), set.rules.rules.map { it.javaClass })
        account.setPrivacy(TgPrivacy.Invites, TgWho.Contacts)
        assertTrue(last<TdApi.SetUserPrivacySettingRules>().setting is TdApi.UserPrivacySettingAllowChatInvites)
        assertTrue(last<TdApi.SetUserPrivacySettingRules>().rules.rules.last() is TdApi.UserPrivacySettingRuleAllowContacts)
    }

    @Test
    fun blockedPeopleAreListedByNameAndCanBeUnblocked() = runBlocking {
        answer = { f ->
            when (f) {
                is TdApi.GetBlockedMessageSenders -> TdApi.MessageSenders(2, arrayOf(TdApi.MessageSenderUser(3), TdApi.MessageSenderChat(9)))
                is TdApi.GetUser -> userOf(f.userId, "Eve", "Mallory")
                else -> TdApi.Ok()
            }
        }
        assertEquals(listOf(3L to "Eve Mallory"), account.blocked(0).value)
        assertNull(account.unblock(3))
        with(last<TdApi.SetMessageSenderBlockList>()) { assertEquals(3L, (senderId as TdApi.MessageSenderUser).userId); assertNull(blockList) }
    }

    @Test
    fun proxiesAreListedWithoutTheirSecretAndAddedAndTested() = runBlocking {
        answer = { f -> if (f is TdApi.GetProxies) TdApi.AddedProxies(arrayOf(TdApi.AddedProxy(4, 1_700_000_000, true, "", TdApi.Proxy("p.example.org", 443, TdApi.ProxyTypeMtproto("ee00aa"))))) else TdApi.Ok() }
        val row = account.proxies().value!!.single()
        assertEquals(TgProxyRow(4, "p.example.org", 443, TgProxyKind.Mtproto, true, 1_700_000_000), row)
        assertFalse(row.toString().contains("ee00aa"))
        val mt = TgProxyInput(TgProxyKind.Mtproto, "p.example.org", 443, secret = "ee00aa")
        assertNull(account.testProxy(mt))
        assertEquals(10.0, last<TdApi.TestProxy>().timeout, 0.0)
        assertNull(account.addProxy(TgProxyInput(TgProxyKind.Socks5, "s.example.org", 1080, user = "u", password = "p"), true))
        with(last<TdApi.AddProxy>()) { assertTrue(enable); assertEquals("u", (proxy.type as TdApi.ProxyTypeSocks5).username) }
        assertNull(account.enableProxy(4)); assertNull(account.disableProxy()); assertNull(account.removeProxy(4))
        assertEquals(4, last<TdApi.RemoveProxy>().proxyId)
    }

    @Test
    fun aProxyThatIsNotValidIsNeverSentToTelegram() = runBlocking {
        val before = sent.size
        assertNotNull(account.addProxy(TgProxyInput(TgProxyKind.Socks5, "", 1080), true))
        assertNotNull(account.addProxy(TgProxyInput(TgProxyKind.Socks5, "x.org", 70000), true))
        assertNotNull(account.addProxy(TgProxyInput(TgProxyKind.Mtproto, "x.org", 443, secret = ""), true))
        assertNotNull(account.testProxy(TgProxyInput(TgProxyKind.Socks5, "bad host", 1)))
        assertEquals(before, sent.size)
    }

    @Test
    fun aProxyLinkFillsTheForm() {
        assertEquals(TgProxyInput(TgProxyKind.Mtproto, "p.example.org", 443, secret = "ee0011"), TgProxyLink.parse("tg://proxy?server=p.example.org&port=443&secret=ee0011"))
        assertEquals(TgProxyInput(TgProxyKind.Mtproto, "p.example.org", 8443, secret = "ee0011"), TgProxyLink.parse("https://t.me/proxy?server=p.example.org&port=8443&secret=ee0011"))
        assertEquals(TgProxyInput(TgProxyKind.Socks5, "s.example.org", 1080, user = "me", password = "p w"), TgProxyLink.parse("tg://socks?server=s.example.org&port=1080&user=me&pass=p%20w"))
        assertNull(TgProxyLink.parse("https://evil.example/proxy?server=a&port=1&secret=x"))
        assertNull(TgProxyLink.parse("tg://proxy?server=a&port=0&secret=x"))
        assertNull(TgProxyLink.parse("tg://proxy?server=a&port=1"))
        assertNull(TgProxyLink.parse("hello"))
    }

    @Test
    fun spaceIsReadAndTheCacheIsClearedWithoutTouchingTheChats() = runBlocking {
        answer = { f -> if (f is TdApi.GetStorageStatisticsFast) TdApi.StorageStatisticsFast(5_000_000, 12, 2_000_000, 0, 0) else TdApi.Ok() }
        assertEquals(TgStorage(5_000_000, 12, 2_000_000), account.storage().value)
        assertNull(account.clearCache())
        with(last<TdApi.OptimizeStorage>()) { assertEquals(0L, size); assertEquals(-1, ttl); assertEquals(-1, count); assertEquals(0, fileTypes.size); assertEquals(0, chatIds.size); assertFalse(returnDeletedFileStatistics) }
    }

    @Test
    fun trafficAddsEverythingSentAndReceived() = runBlocking {
        answer = { TdApi.NetworkStatistics(0, arrayOf(TdApi.NetworkStatisticsEntryFile(null, TdApi.NetworkTypeWiFi(), 10, 20), TdApi.NetworkStatisticsEntryCall(TdApi.NetworkTypeWiFi(), 1, 2, 3.0))) }
        assertEquals(11L to 22L, account.traffic())
    }
}
