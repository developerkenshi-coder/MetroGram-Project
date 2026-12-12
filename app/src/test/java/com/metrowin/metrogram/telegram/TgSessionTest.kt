package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.security.TgKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The authorization of TDLib as the launcher walks it, with a made-up TDLib. */
class TgSessionTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val key = TgKey(ByteArray(32) { it.toByte() }, fresh = false)
    private val params = TgParams(12345, "abcdef", "/db", "/files", "it", "Phone", "15", "1.0")
    private var wiped = 0

    @After fun end() = scope.cancel()

    private fun session(td: FakeTd, params: TgParams = this.params, key: TgKey? = this.key, before: Job? = null) =
        TgSession(scope, params, key, { wiped++ }, { td }, before)

    @Test
    fun parametersAreSentWithTheDatabaseKeyAndTheDatabasesOn() {
        val td = FakeTd()
        session(td)
        td.auth(TdApi.AuthorizationStateWaitTdlibParameters())
        val p = td.last<TdApi.SetTdlibParameters>()!!
        assertTrue(p.useMessageDatabase && p.useFileDatabase && p.useChatInfoDatabase && p.useSecretChats)
        assertFalse(p.useTestDc)
        assertEquals(12345, p.apiId)
        assertEquals("abcdef", p.apiHash)
        assertEquals("/db", p.databaseDirectory)
        assertEquals("/files", p.filesDirectory)
        assertEquals("it", p.systemLanguageCode)
        assertArrayEquals(key.bytes, p.databaseEncryptionKey)
    }

    @Test
    fun phoneThenCodeThenPasswordThenReady() {
        val td = FakeTd()
        val s = session(td)
        assertEquals(TgAuth.Starting, s.state.value)
        td.auth(TdApi.AuthorizationStateWaitPhoneNumber())
        assertEquals(TgAuth.Phone(), s.state.value)
        s.submitPhone("+39 333-123 4567")
        assertEquals("+393331234567", td.last<TdApi.SetAuthenticationPhoneNumber>()!!.phoneNumber)
        td.auth(codeState())
        val code = s.state.value as TgAuth.Code
        assertEquals(CODE_SMS, code.info.via)
        assertEquals(5, code.info.length)
        assertEquals(60, code.info.timeout)
        assertTrue(code.info.canResend)
        s.submitCode("12 345")
        assertEquals("12345", td.last<TdApi.CheckAuthenticationCode>()!!.code)
        td.auth(passwordState("pet"))
        assertEquals(TgAuth.Password("pet"), s.state.value)
        s.submitPassword("secret")
        assertEquals("secret", td.last<TdApi.CheckAuthenticationPassword>()!!.password)
        td.auth(TdApi.AuthorizationStateReady())
        assertEquals(TgAuth.Ready("Ada Lovelace"), s.state.value)
    }

    @Test
    fun theCodeInTheTelegramAppIsSaidSo() {
        val td = FakeTd()
        val s = session(td)
        td.auth(codeState(TdApi.AuthenticationCodeTypeTelegramMessage(5), next = null))
        val info = (s.state.value as TgAuth.Code).info
        assertEquals(CODE_APP, info.via)
        assertFalse(info.canResend)
    }

    @Test
    fun aNewNumberAsksForTheNameAndShowsTheTerms() {
        val td = FakeTd()
        val s = session(td)
        val terms = TdApi.TermsOfService(TdApi.FormattedText("Be kind", emptyArray()), 0, false)
        td.auth(TdApi.AuthorizationStateWaitRegistration(terms))
        assertEquals(TgAuth.Register("Be kind"), s.state.value)
        s.register(" Ada ", " Lovelace ")
        val r = td.last<TdApi.RegisterUser>()!!
        assertEquals("Ada", r.firstName)
        assertEquals("Lovelace", r.lastName)
    }

    @Test
    fun errorsStayOnTheStepThatAskedAndAreCleanedByTheNextOne() {
        val td = FakeTd { f ->
            when (f) {
                is TdApi.SetAuthenticationPhoneNumber -> err(400, "PHONE_NUMBER_INVALID")
                is TdApi.CheckAuthenticationCode -> err(400, if (f.code == "1") "PHONE_CODE_EXPIRED" else "PHONE_CODE_INVALID")
                is TdApi.CheckAuthenticationPassword -> err(400, "PASSWORD_HASH_INVALID")
                else -> null
            }
        }
        val s = session(td)
        td.auth(TdApi.AuthorizationStateWaitPhoneNumber())
        s.submitPhone("+39 333 123 4567")
        assertEquals(TgAuth.Phone(TgError.InvalidPhone), s.state.value)
        td.auth(codeState())
        s.submitCode("999")
        assertEquals(TgError.WrongCode, (s.state.value as TgAuth.Code).error)
        s.submitCode("1")
        assertEquals(TgError.CodeExpired, (s.state.value as TgAuth.Code).error)
        td.auth(passwordState())
        assertNull((s.state.value as TgAuth.Password).error)
        s.submitPassword("x")
        assertEquals(TgError.WrongPassword, (s.state.value as TgAuth.Password).error)
    }

    @Test
    fun aNumberWithoutAPrefixOrTooShortNeverLeavesThePhone() {
        val td = FakeTd()
        val s = session(td)
        td.auth(TdApi.AuthorizationStateWaitPhoneNumber())
        listOf("3331234567", "+12", "+39 abc 123456", "").forEach {
            s.submitPhone(it)
            assertEquals(TgAuth.Phone(TgError.InvalidPhone), s.state.value)
        }
        assertNull(td.last<TdApi.SetAuthenticationPhoneNumber>())
    }

    @Test
    fun floodWaitCarriesTheSecondsTelegramAsks() {
        assertEquals(TgError.FloodWait(3600), TgErrors.of(err(429, "Too Many Requests: retry after 3600")))
        assertEquals(TgError.FloodWait(30), TgErrors.of(err(420, "FLOOD_WAIT_30")))
        assertEquals(TgError.FloodWait(0), TgErrors.of(err(429, "Too Many Requests")))
        assertEquals(TgError.Rejected(500, "boom"), TgErrors.of(err(500, "boom")))
        assertEquals("1:05", duration(65))
        assertEquals("45 s", duration(45))
        assertEquals("1:00:00", duration(3600))
    }

    @Test
    fun theQrLinkIsAStepAndTheWayBackIsThePhone() {
        val td = FakeTd()
        val s = session(td)
        td.auth(TdApi.AuthorizationStateWaitPhoneNumber())
        s.requestQr()
        assertEquals(0, td.last<TdApi.RequestQrCodeAuthentication>()!!.otherUserIds.size)
        td.auth(TdApi.AuthorizationStateWaitOtherDeviceConfirmation("tg://login?token=abc"))
        assertEquals(TgAuth.Qr("tg://login?token=abc"), s.state.value)
        s.backToPhone()
        assertEquals(TgAuth.Phone(), s.state.value)
    }

    @Test
    fun noConnectionIsShownApartFromTheStep() {
        val td = FakeTd()
        val s = session(td)
        td.auth(TdApi.AuthorizationStateWaitPhoneNumber())
        td.push(TdApi.UpdateConnectionState(TdApi.ConnectionStateWaitingForNetwork()))
        assertTrue(s.waitingForNetwork.value)
        assertEquals(TgAuth.Phone(), s.state.value)
        td.push(TdApi.UpdateConnectionState(TdApi.ConnectionStateReady()))
        assertFalse(s.waitingForNetwork.value)
    }

    @Test
    fun missingKeysStartNothing() {
        var made = false
        val s = TgSession(scope, TgParams(0, "", "/db", "/f", "en", "P", "1", "1"), key, {}, { made = true; FakeTd() })
        assertEquals(TgAuth.MissingKeys, s.state.value)
        assertFalse(made)
        assertTrue(s.closed.isCompleted)
        s.close()
        assertFalse(made)
    }

    @Test
    fun noKeystoreStartsNothing() {
        var made = false
        val s = TgSession(scope, params, null, {}, { made = true; FakeTd() })
        assertEquals(TgAuth.NoKeystore, s.state.value)
        assertFalse(made)
    }

    @Test
    fun aFreshKeyWipesWhatDatabaseLiesThere() {
        session(FakeTd(), key = TgKey(ByteArray(32), fresh = true))
        assertEquals(1, wiped)
        session(FakeTd())
        assertEquals(1, wiped)
    }

    @Test
    fun aRefusedStartIsSaid() {
        val td = FakeTd { if (it is TdApi.SetTdlibParameters) err(400, "Wrong database encryption key") else null }
        val s = session(td)
        td.auth(TdApi.AuthorizationStateWaitTdlibParameters())
        assertEquals(TgAuth.Failed, s.state.value)
    }

    @Test
    fun logOutEndsInClosedAndTheDatabaseIsFree() {
        val td = FakeTd()
        val s = session(td)
        td.auth(TdApi.AuthorizationStateReady())
        s.logOut()
        assertTrue(td.last<TdApi.LogOut>() != null)
        td.auth(TdApi.AuthorizationStateLoggingOut())
        assertEquals(TgAuth.LoggingOut, s.state.value)
        assertFalse(s.closed.isCompleted)
        td.auth(TdApi.AuthorizationStateClosed())
        assertEquals(TgAuth.Closed, s.state.value)
        assertTrue(s.closed.isCompleted)
    }

    @Test
    fun closeAsksTdlibToCloseAndTheNextSessionWaitsForIt() {
        val td = FakeTd()
        val s = session(td)
        td.auth(TdApi.AuthorizationStateReady())
        s.close()
        assertTrue(td.closedAsked)
        assertEquals(TgAuth.Closed, s.state.value)
        assertTrue(s.closed.isCompleted)
        // A session made while the one before is still closing opens nothing until that one is done.
        val gate = Job()
        var made = false
        TgSession(scope, params, key, {}, { made = true; FakeTd() }, gate)
        assertFalse(made)
        gate.complete()
        assertTrue(made)
    }

    @Test
    fun aSessionClosedBeforeItStartedNeverMakesTheClient() {
        val gate = Job()
        var made = false
        val s = TgSession(scope, params, key, {}, { made = true; FakeTd() }, gate)
        s.close()
        gate.complete()
        assertFalse(made)
    }
}
