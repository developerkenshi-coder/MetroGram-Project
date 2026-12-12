package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tools of privacy and security (lot L13): what they ask of Telegram, and what the person sees of a site that asks to log in. */
class TgSecurityToolsTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L })
    private val account = TgAccount(store)

    @After fun end() = scope.cancel()

    @Test
    fun newPrivacyKindsAskTheRightSettings() {
        assertTrue(TgPrivacy.Birthdate.setting() is TdApi.UserPrivacySettingShowBirthdate)
        assertTrue(TgPrivacy.Bio.setting() is TdApi.UserPrivacySettingShowBio)
        assertTrue(TgPrivacy.ForwardLink.setting() is TdApi.UserPrivacySettingShowLinkInForwardedMessages)
        assertTrue(TgPrivacy.FindByPhone.setting() is TdApi.UserPrivacySettingAllowFindingByPhoneNumber)
        assertTrue(TgPrivacy.Calls.setting() is TdApi.UserPrivacySettingAllowCalls)
    }

    @Test
    fun nobodyCannotFindByNumberAndAsksNothing() = runBlocking {
        assertEquals(TgError.Other, account.setPrivacy(TgPrivacy.FindByPhone, TgWho.Nobody))
        assertTrue(sent.isEmpty())
        answer = { f -> if (f is TdApi.GetUserPrivacySettingRules) TdApi.UserPrivacySettingRules(emptyArray()) else TdApi.Ok() }
        assertNull(account.setPrivacy(TgPrivacy.FindByPhone, TgWho.Contacts))
        assertTrue(sent.any { it is TdApi.SetUserPrivacySettingRules })
    }

    @Test
    fun sessionsKeepWhatTheyAcceptAndTheIdleTimeIsRead() = runBlocking {
        val s = TdApi.Session().apply { id = 5; canAcceptSecretChats = true; canAcceptCalls = false; applicationName = "App"; applicationVersion = "1"; location = "X" }
        answer = { f -> if (f is TdApi.GetActiveSessions) TdApi.Sessions(arrayOf(s), 90) else TdApi.Ok() }
        val row = account.sessions().value!!.single()
        assertTrue(row.secret); assertEquals(false, row.calls)
        assertEquals(90, account.sessionTtl())
        assertNull(account.setSessionTtl(30)); assertNull(account.setSessionSecret(5, false)); assertNull(account.setSessionCalls(5, true))
        assertEquals(30, sent.filterIsInstance<TdApi.SetInactiveSessionTtl>().single().inactiveSessionTtlDays)
        assertEquals(false, sent.filterIsInstance<TdApi.ToggleSessionCanAcceptSecretChats>().single().canAcceptSecretChats)
        assertEquals(true, sent.filterIsInstance<TdApi.ToggleSessionCanAcceptCalls>().single().canAcceptCalls)
    }

    @Test
    fun sitesAreListedAndLoggedOut() = runBlocking {
        val w = TdApi.ConnectedWebsite().apply { id = 8; domainName = "example.org"; browser = "Firefox"; platform = "Linux"; location = "Rome"; lastActiveDate = 5 }
        answer = { f -> if (f is TdApi.GetConnectedWebsites) TdApi.ConnectedWebsites(arrayOf(w)) else TdApi.Ok() }
        val row = account.sites().value!!.single()
        assertEquals("example.org", row.domain); assertEquals("Firefox, Linux", row.how)
        assertNull(account.disconnectSite(8)); assertNull(account.disconnectAllSites())
        assertEquals(8L, sent.filterIsInstance<TdApi.DisconnectWebsite>().single().websiteId)
        assertTrue(sent.any { it is TdApi.DisconnectAllWebsites })
    }

    @Test
    fun theSiteIsNamedByTelegramBeforeAnythingOpens() = runBlocking {
        answer = { f -> if (f is TdApi.GetLoginUrlInfo) TdApi.LoginUrlInfoRequestConfirmation("https://x.org/a", "x.org", 3, true) else TdApi.HttpUrl("https://x.org/ok") }
        val ask = account.loginInfo(5, 6, 7).value!!
        assertEquals(TgLoginAsk("x.org", true), ask.first); assertNull(ask.second)
        assertEquals("https://x.org/ok", account.loginUrl(5, 6, 7, true).value)
        val g = sent.filterIsInstance<TdApi.GetLoginUrl>().single(); assertTrue(g.allowWriteAccess)
        answer = { TdApi.LoginUrlInfoOpen("https://y.org", true) }
        assertEquals("https://y.org", account.loginInfo(5, 6, 7).value!!.second)
    }

    @Test
    fun theLoginButtonOfAMessageBecomesAButton() {
        val b = TdApi.InlineKeyboardButton().apply { text = "Go"; type = TdApi.InlineKeyboardButtonTypeLoginUrl("https://x.org", 42, "") }
        val m = markupOf(TdApi.ReplyMarkupInlineKeyboard(arrayOf(arrayOf(b)), false))!!
        assertEquals(TgBtnKind.Login, m.rows.single().single().kind); assertEquals("42", m.rows.single().single().payload)
    }

    @Test
    fun resetAndDeleteGoWithWhatWasGiven() = runBlocking {
        assertNull(account.resetNotifications()); assertTrue(sent.any { it is TdApi.ResetAllNotificationSettings })
        assertNull(account.deleteAccount("pw"))
        val d = sent.filterIsInstance<TdApi.DeleteAccount>().single(); assertEquals("pw", d.password); assertEquals("", d.reason)
        answer = { TdApi.Error(400, "PASSWORD_HASH_INVALID") }
        assertEquals(TgError.WrongPassword, account.deleteAccount("bad"))
    }
}
