package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.security.TgKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The pages of the access, with a made-up TDLib: number, code, password, ready, errors, wait, QR, new account, exit. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TelegramScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val key = TgKey(ByteArray(32), fresh = false)
    private val params = TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1")
    private fun str(id: Int, vararg a: Any) = context.getString(id, *a)

    @After fun end() = scope.cancel()

    private fun start(td: FakeTd, p: TgParams = params, onOpen: () -> Unit = {}) {
        rule.setContent { TelegramScreen { onOpen(); TgSession(scope, p, key, {}, { td }) } }
        rule.runOnIdle { td.auth(TdApi.AuthorizationStateWaitPhoneNumber()) }
        rule.waitForIdle()
    }

    private fun push(td: FakeTd, o: TdApi.Object) { rule.runOnIdle { td.push(o) }; rule.waitForIdle() }
    private fun auth(td: FakeTd, s: TdApi.AuthorizationState) = push(td, TdApi.UpdateAuthorizationState(s))
    private fun type(index: Int, text: String) { rule.onAllNodes(hasSetTextAction())[index].performTextReplacement(text) }
    // By semantics: the panel of a dialog slides in, and a touch lands where it is while it moves.
    private fun tap(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun click(tag: String) { rule.onNodeWithTag(tag).performScrollTo().performClick(); rule.waitForIdle() }

    @Test
    fun withoutKeysThePageSaysWhatIsMissingAndWhere() {
        rule.setContent { TelegramScreen { TgSession(scope, TgParams(0, "", "/db", "/f", "en", "P", "1", "1"), key, {}, { FakeTd() }) } }
        rule.onNodeWithTag("tg:missing").assertIsDisplayed()
        val text = str(R.string.tg_missing_text)
        assertTrue(text.contains("my.telegram.org") && text.contains("API development tools"))
        rule.onNodeWithTag("tg:open_my_telegram").assertIsDisplayed()
        rule.onNodeWithTag("tg:input_api_id").assertExists()
        rule.onNodeWithTag("tg:input_api_hash").assertExists()
        rule.onNodeWithTag("tg:save_keys").assertExists()
        rule.onNodeWithTag("tg:unofficial").assertExists()
    }

    @Test
    fun theKeysCopiedTogetherAreFoundInTheClipboard() {
        var openCount = 0
        val hash = "0123456789abcdef0123456789abcdef"
        context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("k", "App api_id: 123456\nApp api_hash: $hash"))
        rule.setContent {
            TelegramScreen {
                openCount++
                TgSession(scope, TgParams(if (openCount == 1) 0 else 123456, if (openCount == 1) "" else hash, "/db", "/f", "en", "P", "1", "1"), key, {}, { FakeTd() })
            }
        }
        click("tg:paste_keys")
        click("tg:save_keys")
        assertEquals(2, openCount)
    }

    @Test
    fun keyInputInAppTriggersSessionReload() {
        var openCount = 0
        rule.setContent {
            TelegramScreen {
                openCount++
                val p = if (openCount == 1) TgParams(0, "", "/db", "/f", "en", "P", "1", "1") else TgParams(12345, "abcdef", "/db", "/f", "en", "P", "1", "1")
                TgSession(scope, p, key, {}, { FakeTd() })
            }
        }
        rule.onNodeWithTag("tg:missing").assertIsDisplayed()
        type(0, "12345")
        type(1, "abcdef")
        click("tg:save_keys")
        assertEquals(2, openCount)
    }

    @Test
    fun everyPageSaysTheAppIsAnUnofficialClient() {
        start(FakeTd())
        rule.onNodeWithText(str(R.string.tg_unofficial)).assertExists()
    }

    @Test
    fun anEmailLoginAsksForTheAddressThenForTheCodeThatCameThere() {
        val td = FakeTd()
        start(td)
        auth(td, TdApi.AuthorizationStateWaitEmailAddress(false, false))
        type(0, "me@example.org")
        click("tg:next")
        assertEquals("me@example.org", td.last<TdApi.SetAuthenticationEmailAddress>()!!.emailAddress)
        auth(td, TdApi.AuthorizationStateWaitEmailCode(false, false, TdApi.EmailAddressAuthenticationCodeInfo("m*@e*.org", 6), null))
        rule.onNodeWithText(str(R.string.tg_l22_emailcode_note, "m*@e*.org")).assertExists()
        type(0, "123 456")
        click("tg:next")
        assertEquals("123456", (td.last<TdApi.CheckAuthenticationEmailCode>()!!.code as TdApi.EmailAddressAuthenticationCode).code)
        click("tg:resend")
        assertNotNull(td.last<TdApi.ResendAuthenticationCode>())
    }

    @Test
    fun anAddressWithoutAnAtIsNotSent() {
        val td = FakeTd()
        start(td)
        auth(td, TdApi.AuthorizationStateWaitEmailAddress(false, false))
        type(0, "nobody")
        click("tg:next")
        assertTrue(td.last<TdApi.SetAuthenticationEmailAddress>() == null)
    }

    @Test
    fun numberThenCodeThenPasswordThenReady() {
        val td = FakeTd()
        start(td)
        type(0, "+39 333 123 4567")
        click("tg:next")
        assertEquals("+393331234567", td.last<TdApi.SetAuthenticationPhoneNumber>()!!.phoneNumber)
        auth(td, codeState())
        rule.onNodeWithText(str(R.string.tg_code_sms, "+393331234567")).assertExists()
        rule.onNodeWithTag("tg:wait").assertExists()
        type(0, "12345")
        click("tg:next")
        assertEquals("12345", td.last<TdApi.CheckAuthenticationCode>()!!.code)
        auth(td, passwordState("my pet"))
        rule.onNodeWithText(str(R.string.tg_password_tip, "my pet")).assertExists()
        type(0, "secret")
        click("tg:next")
        assertEquals("secret", td.last<TdApi.CheckAuthenticationPassword>()!!.password)
        auth(td, TdApi.AuthorizationStateReady())
        // The choices of the first start come over the home: four steps to pass them.
        repeat(4) { tap("tg:welcome:next") }
        rule.onNodeWithText(str(R.string.tg_tab_settings), ignoreCase = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(str(R.string.tg_ready_as, "Ada Lovelace")).assertExists()
    }

    @Test
    fun theCodeCameInTheTelegramApp() {
        val td = FakeTd()
        start(td)
        auth(td, codeState(TdApi.AuthenticationCodeTypeTelegramMessage(5), next = null))
        rule.onNodeWithText(str(R.string.tg_code_app)).assertExists()
        assertTrue(rule.onAllNodesWithTag("tg:wait").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun theCodeCanBeAskedAgainWhenTheTimeIsOut() {
        val td = FakeTd()
        start(td)
        auth(td, codeState(timeout = 0))
        click("tg:resend")
        assertNotNull(td.last<TdApi.ResendAuthenticationCode>())
    }

    @Test
    fun errorsAreSaidInWords() {
        val td = FakeTd { f ->
            when (f) {
                is TdApi.SetAuthenticationPhoneNumber -> err(429, "Too Many Requests: retry after 125")
                is TdApi.CheckAuthenticationCode -> err(400, "PHONE_CODE_INVALID")
                else -> null
            }
        }
        start(td)
        type(0, "+39 333 123 4567")
        click("tg:next")
        rule.onNodeWithText(str(R.string.tg_err_flood, "2:05")).assertExists()
        // A number with no prefix does not even leave the phone.
        type(0, "333 123 4567")
        click("tg:next")
        rule.onNodeWithText(str(R.string.tg_err_phone)).assertExists()
        auth(td, codeState())
        type(0, "000")
        click("tg:next")
        rule.onNodeWithText(str(R.string.tg_err_code)).assertExists()
    }

    @Test
    fun noNetworkIsSaid() {
        val td = FakeTd()
        start(td)
        push(td, TdApi.UpdateConnectionState(TdApi.ConnectionStateWaitingForNetwork()))
        rule.onNodeWithTag("tg:offline").assertExists()
        push(td, TdApi.UpdateConnectionState(TdApi.ConnectionStateReady()))
        assertTrue(rule.onAllNodesWithTag("tg:offline").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun theNumberStartsWithThePrefixOfTheCountryOfTheSim() {
        org.robolectric.Shadows.shadowOf(context.getSystemService(android.telephony.TelephonyManager::class.java)).setSimCountryIso("it")
        val td = FakeTd()
        td.answer = { f -> if (f is TdApi.GetCountries) TdApi.Countries(arrayOf(TdApi.CountryInfo("DE", "Deutschland", "Germany", "", false, arrayOf("49")), TdApi.CountryInfo("IT", "Italia", "Italy", "", false, arrayOf("39")))) else null }
        start(td)
        rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("tg:phone"))).assertTextEquals("+39")
    }

    @Test
    fun aKnownPrefixIsNeverOverwrittenAndAnUnknownCountryLeavesThePlus() {
        val c = arrayOf(TdApi.CountryInfo("IT", "Italia", "Italy", "", false, arrayOf("39")), TdApi.CountryInfo("XX", "X", "X", "", false, emptyArray()))
        assertEquals("+39", countryPrefix(c, "it"))
        assertEquals(null, countryPrefix(c, "xx"))
        assertEquals(null, countryPrefix(c, "fr"))
        assertEquals(null, countryPrefix(c, ""))
    }

    @Test
    fun theQrCodeIsDrawnAndThePhoneIsTheWayBack() {
        val td = FakeTd()
        start(td)
        click("tg:qr")
        assertNotNull(td.last<TdApi.RequestQrCodeAuthentication>())
        auth(td, TdApi.AuthorizationStateWaitOtherDeviceConfirmation("tg://login?token=abc"))
        rule.onNodeWithTag("tg:qrcode").assertIsDisplayed()
        click("tg:back")
        rule.onNodeWithTag("tg:phone", useUnmergedTree = true).assertExists()
    }

    @Test
    fun aNewNumberAsksForTheName() {
        val td = FakeTd()
        start(td)
        auth(td, TdApi.AuthorizationStateWaitRegistration(TdApi.TermsOfService(TdApi.FormattedText("Be kind", emptyArray()), 0, false)))
        rule.onNodeWithText("Be kind").assertExists()
        click("tg:next")
        assertTrue("a name is needed", td.last<TdApi.RegisterUser>() == null)
        type(0, "Ada")
        type(1, "Lovelace")
        click("tg:next")
        assertEquals("Ada", td.last<TdApi.RegisterUser>()!!.firstName)
    }

    @Test
    fun exitAsksThenLogsOutAndTheAccessCanStartAgain() {
        val td = FakeTd()
        var opened = 0
        start(td, onOpen = { opened++ })
        auth(td, TdApi.AuthorizationStateReady())
        // The choices of the first start come over the home: four steps to pass them.
        repeat(4) { tap("tg:welcome:next") }
        // The exit is on the page "settings" of the pivot.
        rule.onNodeWithText(str(R.string.tg_tab_settings), ignoreCase = true).performClick()
        rule.waitForIdle()
        tap("tg:exit")
        // Cancelled: nothing is sent.
        tap("tg:exit:no")
        assertTrue(td.last<TdApi.LogOut>() == null)
        tap("tg:exit")
        tap("tg:exit:ok")
        assertNotNull(td.last<TdApi.LogOut>())
        auth(td, TdApi.AuthorizationStateLoggingOut())
        rule.onNodeWithText(str(R.string.tg_logging_out)).assertExists()
        auth(td, TdApi.AuthorizationStateClosed())
        // The screen made a session of its own again, which starts a new client: here the same made-up one, asking for the number.
        assertEquals(2, opened)
    }
}
