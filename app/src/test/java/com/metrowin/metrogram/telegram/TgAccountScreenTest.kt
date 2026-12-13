package com.metrowin.metrogram.telegram

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import com.metrowin.metrogram.lock.typeIn
import com.metrowin.metrogram.security.TgKey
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/** The pages of the account on screen, with a made-up TDLib: devices, two steps, privacy, blocked people, proxy, space. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h2000dp")
class TgAccountScreenTest {
    @get:Rule val rule = createComposeRule()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val session by lazy { TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td }) }

    @After fun end() = scope.cancel()

    private fun page(content: @androidx.compose.runtime.Composable (TgSession) -> Unit) { rule.setContent { content(session) }; rule.waitForIdle() }
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun has(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private inline fun <reified T : TdApi.Function<*>> sent() = td.sent.filterIsInstance<T>()

    private fun device(id: Long, current: Boolean = false, unconfirmed: Boolean = false) = TdApi.Session().apply {
        this.id = id; isCurrent = current; isUnconfirmed = unconfirmed; applicationName = "App$id"; applicationVersion = "1"; deviceModel = "Model$id"; location = "Place$id"; lastActiveDate = 1_700_000_000
    }

    @Test
    fun sessionsListTheDevicesAndEndingOneAsksFirst() {
        td.answer = { if (it is TdApi.GetActiveSessions) TdApi.Sessions(arrayOf(device(1, current = true), device(2), device(3)), 180) else null }
        page { TgSessionsPage(it) }
        assertTrue(has("tg:ses:row:1") && has("tg:ses:row:2") && has("tg:ses:row:3"))
        assertFalse("the device in hand has no button to end it", has("tg:ses:end:1"))
        click("tg:ses:end:2")
        rule.onNodeWithTag("tg:ses:confirmend").assertExists()
        click("tg:ses:confirmend:no")
        assertTrue(sent<TdApi.TerminateSession>().isEmpty())
        click("tg:ses:end:2"); click("tg:ses:confirmend:yes")
        assertEquals(2L, sent<TdApi.TerminateSession>().single().sessionId)
    }

    @Test
    fun theDialogsShowOnTheScreenWhenThePageIsHostedAsTheHomeDoes() {
        td.answer = { if (it is TdApi.GetActiveSessions) TdApi.Sessions(arrayOf(device(1, current = true), device(2)), 180) else null }
        page { s -> Column(Modifier.fillMaxSize()) { Over { TgSessionsPage(s) } } }
        click("tg:ses:end:2")
        rule.onNodeWithTag("tg:ses:confirmend").assertIsDisplayed()
    }

    @Test
    fun endingAllTheOthersAsksFirstAndSaysWhatItDoes() {
        td.answer = { if (it is TdApi.GetActiveSessions) TdApi.Sessions(arrayOf(device(1, current = true), device(2)), 180) else null }
        page { TgSessionsPage(it) }
        click("tg:ses:endall")
        assertTrue(sent<TdApi.TerminateAllOtherSessions>().isEmpty())
        click("tg:ses:confirmend:yes")
        assertEquals(1, sent<TdApi.TerminateAllOtherSessions>().size)
    }

    @Test
    fun aNewDeviceWaitsForYouToSayIfItWasYouAndOnlyThenItIsKeptOrEnded() {
        td.answer = { if (it is TdApi.GetActiveSessions) TdApi.Sessions(arrayOf(device(1, current = true), device(2, unconfirmed = true)), 180) else null }
        page { TgSessionsPage(it) }
        rule.onNodeWithTag("tg:ses:unconfirmed").assertExists()
        click("tg:ses:confirm:2")
        assertEquals(2L, sent<TdApi.ConfirmSession>().single().sessionId)
        click("tg:ses:reject:2")
        assertEquals(2L, sent<TdApi.TerminateSession>().single().sessionId)
    }

    @Test
    fun withNoPasswordItOffersToSetOneAndSendsItWithHintAndEmail() {
        td.answer = { f -> when (f) { is TdApi.GetPasswordState -> TdApi.PasswordState(false, "", false, false, null, "", 0); is TdApi.SetPassword -> TdApi.PasswordState(true, "pet", true, false, null, "", 0); else -> null } }
        page { TgTwoStepPage(it) }
        rule.onNodeWithTag("tg:two:off").assertExists()
        click("tg:two:set")
        rule.typeIn("tg:two:f:new", "s3cret"); rule.typeIn("tg:two:f:again", "different")
        click("tg:two:f:go")
        rule.onNodeWithTag("tg:two:f:mismatch").assertExists()
        assertTrue(sent<TdApi.SetPassword>().isEmpty())
        rule.typeIn("tg:two:f:again", "s3cret"); rule.typeIn("tg:two:f:hint", "pet"); rule.typeIn("tg:two:f:email", "a@x.org")
        click("tg:two:f:go")
        with(sent<TdApi.SetPassword>().single()) { assertEquals("s3cret", newPassword); assertEquals("pet", newHint); assertEquals("a@x.org", newRecoveryEmailAddress); assertTrue(setRecoveryEmailAddress) }
        rule.onAllNodesWithTag("tg:two:form").assertCountEquals(0)
    }

    @Test
    fun aWrongCurrentPasswordIsShownAndTheFormStaysOpen() {
        td.answer = { f -> when (f) { is TdApi.GetPasswordState -> TdApi.PasswordState(true, "pet", false, false, null, "", 0); is TdApi.SetPassword -> TdApi.Error(400, "PASSWORD_HASH_INVALID"); else -> null } }
        page { TgTwoStepPage(it) }
        rule.onNodeWithTag("tg:two:on").assertExists()
        click("tg:two:remove")
        rule.typeIn("tg:two:f:old", "bad")
        click("tg:two:f:go")
        rule.onNodeWithTag("tg:two:f:error").assertExists()
        rule.onNodeWithTag("tg:two:form").assertExists()
    }

    @Test
    fun aRecoveryEmailWaitingForItsCodeIsSaidAndConfirmed() {
        td.answer = { f -> when (f) { is TdApi.GetPasswordState -> TdApi.PasswordState(true, "", false, false, TdApi.EmailAddressAuthenticationCodeInfo("a***@x.org", 6), "", 0); is TdApi.CheckRecoveryEmailAddressCode -> TdApi.PasswordState(true, "", true, false, null, "", 0); else -> null } }
        page { TgTwoStepPage(it) }
        rule.onNodeWithTag("tg:two:pending").assertExists()
        click("tg:two:code")
        rule.typeIn("tg:two:f:code", "123456")
        click("tg:two:f:go")
        assertEquals("123456", sent<TdApi.CheckRecoveryEmailAddressCode>().single().code)
    }

    @Test
    fun exceptionsOfAPrivacyChoiceAreListedAddedAndTakenOut() {
        td.answer = { f -> when (f) {
            is TdApi.GetUserPrivacySettingRules -> TdApi.UserPrivacySettingRules(arrayOf(TdApi.UserPrivacySettingRuleAllowUsers(longArrayOf(7)), TdApi.UserPrivacySettingRuleAllowAll()))
            is TdApi.GetAccountTtl -> TdApi.AccountTtl(180)
            else -> null
        } }
        session.store.onUpdate(TdApi.UpdateNewChat(chatOf(7, "Ada")))
        session.store.onUpdate(TdApi.UpdateNewChat(chatOf(8, "Bob")))
        page { TgPrivacyPage(it) }
        click("tg:pri:Phone:exc")
        rule.onNodeWithTag("tg:pex").assertExists()
        assertEquals(1, rule.onAllNodesWithTag("tg:pex:allow:row").fetchSemanticsNodes().size)
        // Adding Bob to the kept out: he is written as a restriction, and the old exception stays.
        click("tg:pex:add:deny")
        rule.onAllNodesWithTag("tg:pex:out:row").fetchSemanticsNodes().let { assertEquals(1, it.size) }
        click("tg:pex:out:row"); click("tg:pex:out:done")
        val set = sent<TdApi.SetUserPrivacySettingRules>().last()
        assertEquals(listOf("RestrictUsers", "AllowUsers", "AllowAll"), set.rules.rules.map { it.javaClass.simpleName.removePrefix("UserPrivacySettingRule") })
        assertEquals(listOf(8L), (set.rules.rules[0] as TdApi.UserPrivacySettingRuleRestrictUsers).userIds.toList())
        // Taking the first out leaves the restriction and the base.
        click("tg:pex:allow:remove")
        assertEquals(listOf("RestrictUsers", "AllowAll"), sent<TdApi.SetUserPrivacySettingRules>().last().rules.rules.map { it.javaClass.simpleName.removePrefix("UserPrivacySettingRule") })
    }

    @Test
    fun theNumberIsChangedWithACodeSentToTheNewOne() {
        td.answer = { f -> when (f) {
            is TdApi.GetUserPrivacySettingRules -> TdApi.UserPrivacySettingRules(arrayOf(TdApi.UserPrivacySettingRuleAllowAll()))
            is TdApi.GetAccountTtl -> TdApi.AccountTtl(180)
            is TdApi.SendPhoneNumberCode -> TdApi.AuthenticationCodeInfo("+39111", TdApi.AuthenticationCodeTypeSms(5), null, 60)
            else -> null
        } }
        page { TgPrivacyPage(it) }
        click("tg:pri:phone")
        rule.typeIn("tg:phone:new", "+39111")
        click("tg:phone:send")
        assertEquals("+39111", sent<TdApi.SendPhoneNumberCode>().single().phoneNumber)
        rule.typeIn("tg:phone:code", "12345")
        click("tg:phone:check")
        assertEquals("12345", sent<TdApi.CheckPhoneNumberCode>().single().code)
        rule.onNodeWithTag("tg:phone:done").assertExists()
    }

    @Test
    fun whatTelegramSuggestsShowsOnThePrivacyPageAndCanBePutAway() {
        td.answer = { f -> when (f) { is TdApi.GetUserPrivacySettingRules -> TdApi.UserPrivacySettingRules(arrayOf(TdApi.UserPrivacySettingRuleAllowAll())); is TdApi.GetAccountTtl -> TdApi.AccountTtl(180); else -> null } }
        session.store.onUpdate(TdApi.UpdateSuggestedActions(arrayOf(TdApi.SuggestedActionSetBirthdate(), TdApi.SuggestedActionUpgradePremium()), emptyArray()))
        page { TgPrivacyPage(it) }
        assertEquals(1, rule.onAllNodesWithTag("tg:sg:text").fetchSemanticsNodes().size)
        click("tg:sg:hide")
        assertTrue(sent<TdApi.HideSuggestedAction>().single().action is TdApi.SuggestedActionSetBirthdate)
    }

    @Test
    fun privacyChoicesAreSentAsTheyAreMade() {
        td.answer = { f -> when (f) { is TdApi.GetUserPrivacySettingRules -> TdApi.UserPrivacySettingRules(arrayOf(TdApi.UserPrivacySettingRuleAllowAll())); is TdApi.GetAccountTtl -> TdApi.AccountTtl(180); else -> null } }
        page { TgPrivacyPage(it) }
        click("tg:pri:Phone:Nobody")
        assertTrue(sent<TdApi.SetUserPrivacySettingRules>().single().setting is TdApi.UserPrivacySettingShowPhoneNumber)
        click("tg:pri:ttl:365")
        assertEquals(365, sent<TdApi.SetAccountTtl>().single().ttl.days)
    }

    @Test
    fun blockedPeopleCanBeUnblockedAndAnEmptyListSaysSo() {
        var blocked = true
        td.answer = { f -> when (f) {
            is TdApi.GetBlockedMessageSenders -> if (blocked) TdApi.MessageSenders(1, arrayOf(TdApi.MessageSenderUser(3))) else TdApi.MessageSenders(0, emptyArray())
            is TdApi.GetUser -> userOf(3, "Eve")
            is TdApi.SetMessageSenderBlockList -> { blocked = false; null }
            else -> null
        } }
        page { TgBlockedPage(it) }
        assertTrue(has("tg:blk:row:3"))
        click("tg:blk:unblock:3")
        rule.waitForIdle()
        rule.onNodeWithTag("tg:blk:none").assertExists()
    }

    @Test
    fun aProxyLinkFillsTheFormAndTheProxyIsAddedAndUsed() {
        td.answer = { f -> if (f is TdApi.GetProxies) TdApi.AddedProxies(emptyArray()) else null }
        page { TgProxyPage(it) }
        rule.typeIn("tg:prx:link", "tg://proxy?server=p.example.org&port=443&secret=ee0011")
        click("tg:prx:add")
        with(sent<TdApi.AddProxy>().single()) { assertTrue(enable); assertEquals("p.example.org", proxy.server); assertEquals(443, proxy.port); assertEquals("ee0011", (proxy.type as TdApi.ProxyTypeMtproto).secret) }
    }

    @Test
    fun aProxyThatIsNotFilledInIsRefusedOnTheScreenAndNeverSent() {
        td.answer = { f -> if (f is TdApi.GetProxies) TdApi.AddedProxies(emptyArray()) else null }
        page { TgProxyPage(it) }
        click("tg:prx:add")
        rule.onNodeWithTag("tg:prx:result").assertExists()
        assertTrue(sent<TdApi.AddProxy>().isEmpty())
    }

    @Test
    fun theTestSaysIfTelegramAnswersThroughTheProxy() {
        td.answer = { f -> when (f) { is TdApi.GetProxies -> TdApi.AddedProxies(emptyArray()); is TdApi.TestProxy -> if (f.proxy.server == "good.org") TdApi.Ok() else TdApi.Error(400, "timeout"); else -> null } }
        page { TgProxyPage(it) }
        click("tg:prx:kind:Socks5")
        rule.typeIn("tg:prx:server", "good.org"); rule.typeIn("tg:prx:port", "1080")
        click("tg:prx:test")
        rule.onNodeWithTag("tg:prx:result").assertExists()
        assertEquals("good.org", sent<TdApi.TestProxy>().single().proxy.server)
        rule.typeIn("tg:prx:server", "bad.org")
        click("tg:prx:test")
        assertEquals(2, sent<TdApi.TestProxy>().size)
    }

    @Test
    fun aProxyInUseCanBeStoppedAndOneCanBeRemoved() {
        td.answer = { f -> if (f is TdApi.GetProxies) TdApi.AddedProxies(arrayOf(TdApi.AddedProxy(4, 0, true, "", TdApi.Proxy("a.org", 1, TdApi.ProxyTypeSocks5("", ""))), TdApi.AddedProxy(5, 0, false, "", TdApi.Proxy("b.org", 2, TdApi.ProxyTypeMtproto("ee"))))) else null }
        page { TgProxyPage(it) }
        click("tg:prx:off")
        assertEquals(1, sent<TdApi.DisableProxy>().size)
        click("tg:prx:use:5")
        assertEquals(5, sent<TdApi.EnableProxy>().single().proxyId)
        click("tg:prx:remove:4")
        assertEquals(4, sent<TdApi.RemoveProxy>().single().proxyId)
    }

    @Test
    fun spaceShowsTheSizesAndClearingTheCacheAsksFirst() {
        td.answer = { f -> when (f) {
            is TdApi.GetStorageStatisticsFast -> TdApi.StorageStatisticsFast(5_000_000, 12, 2_000_000, 0, 0)
            is TdApi.GetNetworkStatistics -> TdApi.NetworkStatistics(0, arrayOf(TdApi.NetworkStatisticsEntryFile(null, TdApi.NetworkTypeWiFi(), 1000, 2000)))
            else -> null
        } }
        page { TgStoragePage(it) }
        rule.onNodeWithTag("tg:sto:files").assertExists()
        rule.onNodeWithTag("tg:sto:traffic").assertExists()
        click("tg:sto:clear")
        assertTrue(sent<TdApi.OptimizeStorage>().isEmpty())
        click("tg:sto:confirm:no")
        assertTrue(sent<TdApi.OptimizeStorage>().isEmpty())
        click("tg:sto:clear"); click("tg:sto:confirm:yes")
        assertEquals(1, sent<TdApi.OptimizeStorage>().size)
    }

    @Test
    fun nothingOfTheseScreensIsWrittenToTheLog() {
        ShadowLog.clear()
        td.answer = { f -> when (f) {
            is TdApi.GetProxies -> TdApi.AddedProxies(arrayOf(TdApi.AddedProxy(4, 0, true, "", TdApi.Proxy("secret-host.org", 1, TdApi.ProxyTypeMtproto("sekret-value")))))
            else -> null
        } }
        page { TgProxyPage(it) }
        val log = ShadowLog.getLogs().joinToString("\n") { it.msg.orEmpty() }
        assertFalse(log, log.contains("secret-host") || log.contains("sekret"))
    }
}
