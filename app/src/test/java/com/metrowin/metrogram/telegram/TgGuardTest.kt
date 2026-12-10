package com.metrowin.metrogram.telegram

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ideas 66, 67, 71, 73, 74, 75, 77 and 78: the rules, on a computer, with no phone and no network. */
class TgGuardTest {
    // ---- 71: links

    @Test fun trackingParametersGoAndTheOthersStayInTheirOrder() {
        val r = TgLinkClean.inspect("https://shop.example.com/p?id=7&utm_source=tg&utm_medium=x&color=red&fbclid=abc#top")
        assertEquals("https://shop.example.com/p?id=7&color=red#top", r.url)
        assertEquals(listOf("utm_source", "utm_medium", "fbclid"), r.removed)
        assertEquals("shop.example.com", r.host)
        assertTrue(r.warnings.isEmpty())
    }

    @Test fun anAddressWithOnlyTrackingLosesTheQuestionMark() {
        assertEquals("https://example.org/a", TgLinkClean.inspect("https://example.org/a?gclid=1&UTM_Campaign=2").url)
    }

    @Test fun theListIsTheChoiceOfThePersonAndCleaningCanBeOff() {
        assertEquals("https://example.org/?ref=me", TgLinkClean.inspect("https://example.org/?ref=me&x=1", listOf("x")).url)
        assertEquals("https://example.org/?x=1", TgLinkClean.inspect("https://example.org/?x=1", listOf("x"), clean = false).url)
        assertEquals("https://example.org/?q=1", TgLinkClean.inspect("https://example.org/?q=1&sid9=2", listOf("sid*")).url)
    }

    @Test fun theRealHostIsTheOneAfterTheAtSignAndWithoutPort() {
        val r = TgLinkClean.inspect("https://www.paypal.com@evil.example.net:8443/login")
        assertEquals("evil.example.net", r.host)
        assertTrue(TgLinkWarn.Userinfo in r.warnings)
        assertEquals("example.net", TgLinkClean.registrable(r.host))
    }

    @Test fun shortLinksPunycodeAddressesAndPlainHttpAreWarnedAbout() {
        assertTrue(TgLinkWarn.Shortener in TgLinkClean.inspect("https://bit.ly/3abc").warnings)
        assertTrue(TgLinkWarn.Punycode in TgLinkClean.inspect("https://xn--pypal-4ve.com/").warnings)
        assertTrue(TgLinkWarn.IpAddress in TgLinkClean.inspect("http://192.168.0.7/x").warnings)
        assertTrue(TgLinkWarn.NotSecure in TgLinkClean.inspect("http://example.org").warnings)
        assertEquals("example.org", TgLinkClean.hostOf("HTTP://Example.ORG./x"))
    }

    @Test fun otherAddressesAreLeftAlone() {
        val r = TgLinkClean.inspect("mailto:a@b.it?utm_source=x")
        assertEquals("mailto:a@b.it?utm_source=x", r.url)
        assertEquals("", r.host)
        assertEquals("", TgLinkClean.hostOf("tel:+39123"))
    }

    @Test fun registrableNamesKeepTheSecondLevelOfACountry() {
        assertEquals("paypal.com", TgLinkClean.registrable("login.paypal.com"))
        assertEquals("example.co.uk", TgLinkClean.registrable("shop.example.co.uk"))
        assertEquals("agenziaentrate.gov.it", TgLinkClean.registrable("www.agenziaentrate.gov.it"))
    }

    // ---- 73: files

    @Test fun anApkIsAlwaysWarnedAboutWhateverTheType() {
        assertEquals(listOf(TgFileRisk.Apk), TgFileCheck.check("update.apk", "application/vnd.android.package-archive"))
        assertTrue(TgFileRisk.Apk in TgFileCheck.check("fattura.pdf.apk", "application/pdf"))
        assertTrue(TgFileRisk.Apk in TgFileCheck.check("game", "application/vnd.android.package-archive"))
    }

    @Test fun aDoubleExtensionAndAReversedNameAreCaught() {
        assertEquals(listOf(TgFileRisk.Executable, TgFileRisk.DoubleExtension), TgFileCheck.check("invoice.pdf.exe", ""))
        assertTrue(TgFileRisk.Disguised in TgFileCheck.check("photo_‮gpj.apk", ""))
        assertEquals(emptyList<TgFileRisk>(), TgFileCheck.check("holiday.photo.jpg", "image/jpeg"))
    }

    @Test fun aTypeThatDoesNotFitTheNameIsCaught() {
        assertTrue(TgFileRisk.Mismatch in TgFileCheck.check("photo.jpg", "application/x-msdownload"))
        assertTrue(TgFileRisk.Mismatch in TgFileCheck.check("movie.mp4", "audio/mpeg"))
        assertTrue(TgFileRisk.Mismatch in TgFileCheck.check("setup.exe", "image/jpeg"))
        assertFalse(TgFileRisk.Mismatch in TgFileCheck.check("report.pdf", "application/pdf"))
        assertFalse(TgFileRisk.Mismatch in TgFileCheck.check("song.mp3", "application/octet-stream"))
        assertEquals(emptyList<TgFileRisk>(), TgFileCheck.check("notes.txt", "text/plain"))
    }

    // ---- 74: scams

    private val contacts = listOf(1L to "Marco Rossi", 2L to "Giulia Bianchi")

    @Test fun aNameThatLooksLikeAContactButIsNotIsCaught() {
        // The first "a" and the "o" are Cyrillic letters.
        assertTrue(TgScamReason.Imitates in TgScam.check("ciao", emptyList(), "Mаrсo Rossi", 99, contacts))
        assertTrue(TgScamReason.Imitates in TgScam.check("ciao", emptyList(), "Marco  Rossi ​", 99, contacts))
        assertTrue(TgScamReason.Imitates in TgScam.check("ciao", emptyList(), "Giulia Bianchii", 99, contacts))
        // The contact itself, and a name that is only alike in a few letters, are not.
        assertFalse(TgScamReason.Imitates in TgScam.check("ciao", emptyList(), "Marco Rossi", 1, contacts))
        assertFalse(TgScamReason.Imitates in TgScam.check("ciao", emptyList(), "Marta Rossi", 99, contacts))
    }

    @Test fun aNameThatClaimsToBeAServiceIsCaughtButTheServiceAccountIsNot() {
        assertTrue(TgScamReason.OfficialName in TgScam.check("hi", emptyList(), "Telegram Support", 99, emptyList()))
        assertTrue(TgScamReason.OfficialName in TgScam.check("hi", emptyList(), "PayPal Assistenza", 99, emptyList()))
        assertFalse(TgScamReason.OfficialName in TgScam.check("code 12345", emptyList(), "Telegram", TgScam.SERVICE_ID, emptyList()))
        assertFalse(TgScamReason.OfficialName in TgScam.check("hi", emptyList(), "Support Team Bob", 99, emptyList()))
    }

    @Test fun aLinkThatLooksLikeABankOrAShopIsCaught() {
        listOf(
            "https://paypa1.com/login", "https://paypal.secure-login.xyz/a", "https://poste-italiane-verifica.com/", "https://arnazon.com/", "https://amazon.xyz/x", "https://intesasanpaolo-clienti.com/",
            "https://unicredlt.it/", "https://postepay-verifica.com/x",
        ).forEach { assertNotNull(it, TgScam.lookalike(TgLinkClean.hostOf(it))) }
        listOf("https://www.paypal.com/me", "https://amazon.it/gp", "https://accounts.google.com", "https://www.poste.it/", "https://example.org", "https://papal.com", "https://apple.fr/x", "https://ing.com").forEach {
            assertNull(it, TgScam.lookalike(TgLinkClean.hostOf(it)))
        }
        assertTrue(TgScamReason.BankLink in TgScam.check("vai su https://paypa1.com/x", emptyList(), null, 0, emptyList()))
        assertTrue(TgLinkWarn.Lookalike in TgLinkClean.inspect("https://paypa1.com/x").warnings)
    }

    @Test fun aLinkThatSaysOneAddressAndGoesToAnotherIsCaught() {
        val text = "controlla poste.it ora"
        val span = TgSpan(10, 18, TgStyle.Link, TgTarget.Url("https://evil.example.net/x"))
        assertTrue(TgScamReason.LinkMismatch in TgScam.check(text, listOf(span), null, 0, emptyList()))
        val same = TgSpan(10, 18, TgStyle.Link, TgTarget.Url("https://www.poste.it/x"))
        assertFalse(TgScamReason.LinkMismatch in TgScam.check(text, listOf(same), null, 0, emptyList()))
    }

    @Test fun theTypicalWordsOfAFraudNeedTwoPhrasesOrOneAndALink() {
        val one = "Il tuo account è stato sospeso"
        assertFalse(TgScamReason.Phrases in TgScam.check(one, emptyList(), null, 0, emptyList()))
        assertTrue(TgScamReason.Phrases in TgScam.check("$one, clicca sul link https://example.org/v", emptyList(), null, 0, emptyList()))
        assertTrue(TgScamReason.Phrases in TgScam.check("$one. Ultimo avviso!", emptyList(), null, 0, emptyList()))
        assertTrue(TgScamReason.Phrases in TgScam.check("Your account has been suspended. Verify your account now", emptyList(), null, 0, emptyList()))
        assertTrue(TgScamReason.Phrases in TgScam.check("Ihr Konto wurde gesperrt - letzte Mahnung", emptyList(), null, 0, emptyList()))
        assertTrue(TgScamReason.Phrases in TgScam.check("Voce ganhou! Lucro garantido", emptyList(), null, 0, emptyList()))
        assertEquals(emptyList<TgScamReason>(), TgScam.check("ci vediamo alle otto, porto io il pane", emptyList(), "Marta", 5, contacts))
    }

    // ---- 77: sensitive data

    @Test fun anIbanIsFoundOnlyWhenItsCheckDigitsAreRight() {
        assertTrue(TgSensitiveData.ibanValid("IT60X0542811101000000123456"))
        assertTrue(TgSensitiveData.ibanValid("DE89370400440532013000"))
        assertFalse(TgSensitiveData.ibanValid("IT60X0542811101000000123457"))
        assertEquals(setOf(TgSensitive.Iban), TgSensitiveData.find("bonifico a IT60 X054 2811 1010 0000 0123 456 grazie"))
        assertEquals(setOf(TgSensitive.Iban), TgSensitiveData.find("it60x0542811101000000123456"))
        assertEquals(emptySet<TgSensitive>(), TgSensitiveData.find("IT60 X054 2811 1010 0000 0123 457"))
    }

    @Test fun aCardNumberIsFoundOnlyWhenLuhnAgrees() {
        assertTrue(TgSensitiveData.luhn("4111111111111111"))
        assertFalse(TgSensitiveData.luhn("4111111111111112"))
        assertFalse(TgSensitiveData.luhn("0000000000000000"))
        assertEquals(setOf(TgSensitive.Card), TgSensitiveData.find("la carta è 4111 1111 1111 1111 scade 12/29"))
        assertEquals(setOf(TgSensitive.Card), TgSensitiveData.find("4111-1111-1111-1111"))
        assertEquals(emptySet<TgSensitive>(), TgSensitiveData.find("il mio numero è 3331234567 chiamami"))
        assertEquals(emptySet<TgSensitive>(), TgSensitiveData.find("ordine 1234567890123"))
    }

    @Test fun aPasswordOrPinSaidInWordsIsFound() {
        assertEquals(setOf(TgSensitive.Password), TgSensitiveData.find("password: hunter2"))
        assertEquals(setOf(TgSensitive.Password), TgSensitiveData.find("la password è Pa55word!"))
        assertEquals(setOf(TgSensitive.Password), TgSensitiveData.find("Mot de passe = abc123"))
        assertEquals(setOf(TgSensitive.Password), TgSensitiveData.find("il pin 4821"))
        assertEquals(setOf(TgSensitive.Password), TgSensitiveData.find("CVV: 123"))
        assertEquals(emptySet<TgSensitive>(), TgSensitiveData.find("ho dimenticato la password ieri"))
        assertEquals(setOf(TgSensitive.Iban, TgSensitive.Password), TgSensitiveData.find("DE89 3704 0044 0532 0130 00 password: x1"))
    }

    // ---- 78: codes

    @Test fun aCodeIsDigitsAloneOrDigitsInALineThatSaysCode() {
        assertTrue(TgCodeText.isCode("12345"))
        assertTrue(TgCodeText.isCode("482 913"))
        assertTrue(TgCodeText.isCode("Login code: 48291. Do not give this code to anyone."))
        assertTrue(TgCodeText.isCode("Il tuo codice di verifica è 902114"))
        assertFalse(TgCodeText.isCode("ci vediamo alle 20:30 da Marco"))
        assertFalse(TgCodeText.isCode("l'ordine 123456 è arrivato"))
        assertFalse(TgCodeText.isCode("123"))
        assertFalse(TgCodeText.isCode(""))
    }

    // ---- 75: the card of a stranger

    private val now = 1_800_000_000L // January 2027

    @Test fun aMarkOfTelegramIsEnoughForHigh() {
        assertEquals(TgRiskLevel.High, TgRisk(scam = true, inCommon = 5, regYear = 2015).level(now))
        assertEquals(TgRiskLevel.High, TgRisk(fake = true).level(now))
    }

    @Test fun aYoungAccountWithNoGroupsInCommonIsHighAndAnOldOneWithFriendsIsLow() {
        assertEquals(TgRiskLevel.High, TgRisk(inCommon = 0, regYear = 2026, regMonth = 12, canReport = true).level(now))
        assertEquals(TgRiskLevel.Low, TgRisk(inCommon = 3, regYear = 2019, regMonth = 5).level(now))
        assertEquals(TgRiskLevel.Medium, TgRisk(inCommon = 0, regYear = 2019, regMonth = 5).level(now))
        assertEquals(TgRiskLevel.Medium, TgRisk(inCommon = 2, regYear = 2026, regMonth = 6).level(now))
        // Nothing is known: no groups in common is the only point.
        assertEquals(TgRiskLevel.Medium, TgRisk().level(now))
        assertEquals(-1, TgRisk().ageMonths(2027, 1))
        assertEquals(7, TgRisk(regYear = 2026, regMonth = 6).ageMonths(2027, 1))
    }

    @Test fun aNameChangedLatelyCountsAsAPoint() {
        val lately = (now - 3 * 86_400L).toInt()
        assertEquals(TgRiskLevel.High, TgRisk(inCommon = 0, canReport = true, nameChanged = lately).level(now))
        assertEquals(TgRiskLevel.Medium, TgRisk(inCommon = 1, canReport = true, nameChanged = (now - 90 * 86_400L).toInt()).level(now))
    }

    // ---- 67: the panic gesture

    @Test fun fivePressesWithinThreeSecondsMakeTheGestureAndSlowOnesDoNot() {
        val k = TgPanicKeys()
        assertFalse(k.press(0)); assertFalse(k.press(500)); assertFalse(k.press(1000)); assertFalse(k.press(1500))
        assertTrue(k.press(2000))
        // The count starts again after it fired.
        assertFalse(k.press(2100))
        val slow = TgPanicKeys()
        assertFalse((0 until 8).any { slow.press(it * 1000L) })
    }

    // ---- 66: forgetting the copies of the app

    @Test fun theCacheOfTheAppLosesWhatIsOldAndKeepsWhatIsNew() {
        val dir = File.createTempFile("cache", "").also { it.delete(); it.mkdirs() }
        val old = File(dir, "old.jpg").also { it.writeText("x"); it.setLastModified(1_000_000_000_000L - 10 * 86_400_000L) }
        val fresh = File(dir, "fresh.jpg").also { it.writeText("x"); it.setLastModified(1_000_000_000_000L - 3_600_000L / 2) }
        val sub = File(dir, "sub").also { it.mkdirs() }; File(sub, "a").writeText("x"); sub.setLastModified(1_000_000_000_000L - 30 * 86_400_000L)
        assertEquals(2, TgForget.cleanCache(dir, 7, 1_000_000_000_000L))
        assertFalse(old.exists()); assertTrue(fresh.exists()); assertFalse(sub.exists())
        // "0" is "everything but the last hour".
        old.writeText("x"); old.setLastModified(1_000_000_000_000L - 2 * 3_600_000L)
        assertEquals(1, TgForget.cleanCache(dir, 0, 1_000_000_000_000L))
        assertTrue(fresh.exists())
        dir.deleteRecursively()
    }
}
