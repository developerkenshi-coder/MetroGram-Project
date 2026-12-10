package com.metrowin.metrogram.telegram

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.view.KeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.ui.DarkColors
import com.metrowin.metrogram.ui.LightColors
import com.metrowin.metrogram.ui.Look
import com.metrowin.metrogram.ui.MetroAccents
import com.metrowin.metrogram.ui.contrast
import com.metrowin.metrogram.ui.isNight
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Ideas 42, 43, 46, 53, 90, 91 and 94 without a screen: the night hours, the backgrounds, the large emoji, the links, the shake, the keys and the disguise. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgLookTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before fun begin() { context.getSharedPreferences("look", 0).edit().clear().commit(); context.getSharedPreferences(TgLook.PREFS, 0).edit().clear().commit(); Look.load(context); TgLook.load(context) }
    @After fun end() { TgLook.wipe(context); context.getSharedPreferences("look", 0).edit().clear().commit(); Look.load(context) }

    // ---- 42: night theme, backgrounds

    @Test
    fun nightHoursRunPastMidnightAndAnEmptySpanIsNeverNight() {
        assertTrue(isNight(23, 21, 7)); assertTrue(isNight(0, 21, 7)); assertTrue(isNight(6, 21, 7))
        assertFalse(isNight(7, 21, 7)); assertFalse(isNight(12, 21, 7)); assertTrue(isNight(21, 21, 7))
        assertTrue(isNight(13, 12, 14)); assertFalse(isNight(14, 12, 14))
        assertFalse(isNight(3, 5, 5))
    }

    @Test
    fun theNightThemeIsDarkAtNightAndLikeThePhoneByDay() {
        Look.chooseTheme(context, Look.NIGHT)
        assertTrue(Look.dark(systemDark = false, hour = 23))
        assertFalse(Look.dark(systemDark = false, hour = 12))
        assertTrue(Look.dark(systemDark = true, hour = 12))
        Look.chooseNight(context, 9, 10)
        assertTrue(Look.dark(false, 9)); assertFalse(Look.dark(false, 23))
        Look.chooseTheme(context, Look.LIGHT); assertFalse(Look.dark(true, 9))
        Look.chooseTheme(context, Look.DARK); assertTrue(Look.dark(false, 12))
        Look.chooseTheme(context, Look.SYSTEM); assertTrue(Look.dark(true, 12)); assertFalse(Look.dark(false, 12))
    }

    @Test
    fun theNightChoiceIsKeptAndWrapsRoundTheClock() {
        Look.chooseTheme(context, Look.NIGHT); Look.chooseNight(context, 25, -3)
        Look.load(context)
        assertEquals(Look.NIGHT, Look.theme); assertEquals(1, Look.nightFrom); assertEquals(21, Look.nightTo)
        Look.chooseTheme(context, 9); assertEquals(Look.NIGHT, Look.theme)
        Look.chooseTransition(context, Look.FLIP); Look.load(context); assertEquals(Look.FLIP, Look.transition)
        Look.chooseTransition(context, 7); assertEquals(Look.FLIP, Look.transition)
    }

    @Test
    fun aBackgroundIsWrittenAsTextAndReadBackAndABadOneIsThePage() {
        listOf(TgBg(), TgBg(TgBgKind.Accent), TgBg(TgBgKind.Picture), TgBg(TgBgKind.Solid, 0), TgBg(TgBgKind.Solid, 20)).forEach { assertEquals(it, TgBg.decode(it.encode())) }
        assertEquals(TgBg(), TgBg.decode(null)); assertEquals(TgBg(), TgBg.decode("s21")); assertEquals(TgBg(), TgBg.decode("sx")); assertEquals(TgBg(), TgBg.decode("zzz"))
    }

    @Test
    fun theTintLeavesTheInkReadableOnEveryColourInBothThemes() {
        for (colors in listOf(DarkColors, LightColors)) for ((i, c) in MetroAccents.withIndex()) {
            for (bg in listOf(TgBg(TgBgKind.Solid, i), TgBg(TgBgKind.Accent))) {
                val tint = bg.tint(colors.background, c)!!
                assertTrue("ink on $bg in dark=${colors.dark}", contrast(colors.foreground, tint) >= 4.5f)
                assertTrue("subtle on $bg in dark=${colors.dark}: ${contrast(colors.subtle, tint)}", contrast(colors.subtle, tint) >= 3f)
            }
        }
        assertNull(TgBg().tint(Color.Black, Color.Red)); assertNull(TgBg(TgBgKind.Picture).tint(Color.Black, Color.Red))
    }

    @Test
    fun theVeilKeepsTheInkReadableOverTheWorstPicture() {
        // A picture can be white or black: the page colour covers it by VEIL.
        val d = DarkColors; val l = LightColors
        fun mix(over: Color, under: Color) = Color(over.red * com.metrowin.metrogram.telegram.VEIL + under.red * (1 - VEIL), over.green * VEIL + under.green * (1 - VEIL), over.blue * VEIL + under.blue * (1 - VEIL))
        assertTrue(contrast(d.foreground, mix(d.background, Color.White)) >= 4.5f)
        assertTrue(contrast(l.foreground, mix(l.background, Color.Black)) >= 4.5f)
    }

    @Test
    fun aPictureIsCutDownByAPowerOfTwo() {
        assertEquals(1, TgLook.sampleSize(800, 600, 1280)); assertEquals(1, TgLook.sampleSize(1280, 700, 1280))
        assertEquals(2, TgLook.sampleSize(4000, 3000, 1280)); assertEquals(8, TgLook.sampleSize(12000, 9000, 1280)); assertEquals(1, TgLook.sampleSize(0, 0, 1280))
    }

    @Test
    fun theBackgroundOfAChatIsKeptWithTheLocalDataAndOldDataStillReads() {
        val local = TgLocal()
        local.setChatBg(5, TgBg(TgBgKind.Solid, 3)); local.setChatBg(6, TgBg(TgBgKind.Accent))
        val back = TgLocalData.fromJson(local.data.value.toJson())
        assertEquals(TgBg(TgBgKind.Solid, 3), TgLocal().also { l -> l.update { back } }.chatBg(5))
        assertEquals(mapOf(5L to "s3", 6L to "a"), back.chatBg)
        local.setChatBg(5, null); assertNull(local.chatBg(5))
        // Data written before this batch has no such key.
        assertTrue(TgLocalData.fromJson(TgLocalData().toJson().replace(Regex(",?\"chatBg\":\\{\\}"), "")).chatBg.isEmpty())
    }

    // ---- 43: text, emoji

    @Test
    fun aMessageOfOneToThreeEmojiIsLargeAndNothingElseIs() {
        assertEquals(1, TgBigEmoji.onlyEmoji("😀")); assertEquals(2, TgBigEmoji.onlyEmoji("😀 🎉")); assertEquals(3, TgBigEmoji.onlyEmoji("😀🎉❤️"))
        assertEquals(1, TgBigEmoji.onlyEmoji("👍🏽")); assertEquals(1, TgBigEmoji.onlyEmoji("👨‍👩‍👧")); assertEquals(1, TgBigEmoji.onlyEmoji("🇮🇹")); assertEquals(2, TgBigEmoji.onlyEmoji("🇮🇹🇩🇪"))
        assertEquals(1, TgBigEmoji.onlyEmoji("1️⃣")); assertEquals(1, TgBigEmoji.onlyEmoji("❤"))
        assertEquals(0, TgBigEmoji.onlyEmoji("😀😀😀😀")); assertEquals(0, TgBigEmoji.onlyEmoji("hi 😀")); assertEquals(0, TgBigEmoji.onlyEmoji("")); assertEquals(0, TgBigEmoji.onlyEmoji("   "))
        assertEquals(0, TgBigEmoji.onlyEmoji("1")); assertEquals(0, TgBigEmoji.onlyEmoji("️")); assertEquals(0, TgBigEmoji.onlyEmoji("😀!"))
    }

    @Test
    fun theTextSizeIsTheChoiceTimesTheBaseAndAnEmojiIsLargerThanThat() {
        assertEquals(18f, TgBigEmoji.size(18f, 100, 0, true), 0.01f)
        assertEquals(25.2f, TgBigEmoji.size(18f, 140, 0, true), 0.01f)
        assertEquals(46.8f, TgBigEmoji.size(18f, 100, 1, true), 0.01f); assertEquals(36f, TgBigEmoji.size(18f, 100, 3, true), 0.01f)
        assertEquals(18f, TgBigEmoji.size(18f, 100, 1, false), 0.01f)
    }

    @Test
    fun theLookChoicesAreKeptAndBadOnesAreRefused() {
        TgLook.chooseText(context, 140); TgLook.chooseText(context, 77); TgLook.chooseCorners(context, TgCorners.Round); TgLook.chooseBigEmoji(context, false)
        TgLook.chooseShake(context, true); TgLook.chooseDoubleTap(context, true); TgLook.chooseVolumeScroll(context, true); TgLook.chooseKeyboard(context, false); TgLook.chooseLinksInTab(context, true)
        TgLook.chooseBackground(context, TgBg(TgBgKind.Solid, 4))
        TgLook.load(context)
        assertEquals(140, TgLook.textScale); assertEquals(TgCorners.Round, TgLook.corners); assertFalse(TgLook.bigEmoji)
        assertTrue(TgLook.shake && TgLook.doubleTap && TgLook.volumeScroll && TgLook.linksInTab); assertFalse(TgLook.keyboard)
        assertEquals(TgBg(TgBgKind.Solid, 4), TgLook.background)
    }

    @Test
    fun theInvasiveGesturesAreOffByDefaultAndAPictureBackgroundWithoutAPictureIsThePage() {
        assertFalse(TgLook.shake); assertFalse(TgLook.doubleTap); assertFalse(TgLook.volumeScroll); assertTrue(TgLook.keyboard); assertFalse(TgLook.linksInTab); assertTrue(TgLook.bigEmoji)
        context.getSharedPreferences(TgLook.PREFS, 0).edit().putString("bg", "p").commit(); TgLook.load(context)
        assertEquals(TgBg(), TgLook.background)
    }

    // ---- 46: links

    private fun provider(vararg packages: String) {
        val pm = shadowOf(context.packageManager)
        pm.addResolveInfoForIntent(Intent(TgLinks.SERVICE_ACTION), packages.map { p -> ResolveInfo().apply { serviceInfo = ServiceInfo().apply { packageName = p; name = "$p.Service" } } })
    }

    @Test
    fun theDefaultBrowserMakesTheTabIfItCanElseTheFirstThatCan() {
        assertEquals("b", TgLinks.pickProvider(listOf("a", "b"), "b")); assertEquals("a", TgLinks.pickProvider(listOf("a", "b"), "c")); assertEquals("a", TgLinks.pickProvider(listOf("a"), null)); assertNull(TgLinks.pickProvider(emptyList(), "b"))
    }

    @Test
    fun aTabIsAskedForWithTheSessionKeyAndOnlyForWebAddresses() {
        val i = TgLinks.tabIntent("https://example.org/x", "com.browser", 0x1BA1E2)!!
        assertEquals("com.browser", i.`package`); assertEquals(Intent.ACTION_VIEW, i.action)
        assertTrue(i.extras!!.containsKey(TgLinks.EXTRA_SESSION)); assertEquals(0xFF1BA1E2.toInt(), i.getIntExtra(TgLinks.EXTRA_TOOLBAR_COLOR, 0))
        assertNull(TgLinks.tabIntent("javascript:alert(1)", null, 0)); assertNull(TgLinks.tabIntent("file:///data/x", null, 0)); assertNull(TgLinks.tabIntent("intent:#Intent;end", null, 0))
        assertNotNull(TgLinks.tabIntent("http://example.org", null, 0))
    }

    @Test
    fun aLinkOpensInATabOrInThePlainBrowserAsChosen() {
        provider("com.browser")
        val app = shadowOf(context as android.app.Application)
        assertTrue(TgLinks.open(context, "https://example.org/a", true, 0))
        val tab = app.nextStartedActivity
        assertEquals("com.browser", tab.`package`); assertTrue(tab.extras!!.containsKey(TgLinks.EXTRA_SESSION))
        assertTrue(TgLinks.open(context, "https://example.org/b", false, 0))
        val plain = app.nextStartedActivity
        assertNull(plain.`package`); assertFalse(plain.extras?.containsKey(TgLinks.EXTRA_SESSION) ?: false); assertEquals("https://example.org/b", plain.dataString)
    }

    @Test
    fun withoutABrowserThatMakesTabsTheLinkOpensAsAPlainPage() {
        val app = shadowOf(context as android.app.Application)
        assertTrue(TgLinks.open(context, "https://example.org/c", true, 0))
        val i = app.nextStartedActivity
        assertNull(i.`package`); assertFalse(i.extras?.containsKey(TgLinks.EXTRA_SESSION) ?: false)
    }

    // ---- 90: shake

    @Test
    fun threeStrongJoltsInASecondAreAShakeAndABumpOrAWalkIsNot() {
        val g = 9.80665f
        fun d() = ShakeDetector()
        var a = d()
        // One bump: several samples within a few milliseconds.
        assertFalse(a.onSample(3 * g, 0f, 0f, 0)); assertFalse(a.onSample(3 * g, 0f, 0f, 20)); assertFalse(a.onSample(3 * g, 0f, 0f, 40)); assertFalse(a.onSample(3 * g, 0f, 0f, 60))
        // Walking: under the threshold.
        a = d(); for (t in 0L..2000L step 50) assertFalse(a.onSample(1.5f * g, 0f, 0f, t))
        // Three jolts, each a quarter second after the one before.
        a = d(); assertFalse(a.onSample(3 * g, 0f, 0f, 0)); assertFalse(a.onSample(-3 * g, 0f, 0f, 250)); assertTrue(a.onSample(3 * g, 0f, 0f, 500))
        // It rests after a shake.
        assertFalse(a.onSample(3 * g, 0f, 0f, 800)); assertFalse(a.onSample(-3 * g, 0f, 0f, 1050)); assertFalse(a.onSample(3 * g, 0f, 0f, 1300))
        // Jolts too far apart are not a shake.
        a = d(); assertFalse(a.onSample(3 * g, 0f, 0f, 0)); assertFalse(a.onSample(3 * g, 0f, 0f, 700)); assertFalse(a.onSample(3 * g, 0f, 0f, 1400))
        // Gravity along any axis is 1 g, not a jolt.
        a = d(); for (t in 0L..1000L step 130) assertFalse(a.onSample(0f, 0f, g, t))
    }

    // ---- 91: keys

    @Test
    fun aKeyAndItsModifiersMeanOneCommandOrNone() {
        assertEquals(TgShortcut.Back, TgShortcut.of(KeyEvent.KEYCODE_ESCAPE, false, false, false))
        assertEquals(TgShortcut.Search, TgShortcut.of(KeyEvent.KEYCODE_F, true, false, false)); assertEquals(TgShortcut.New, TgShortcut.of(KeyEvent.KEYCODE_N, true, false, false))
        assertEquals(TgShortcut.Send, TgShortcut.of(KeyEvent.KEYCODE_ENTER, true, false, false)); assertEquals(TgShortcut.Send, TgShortcut.of(KeyEvent.KEYCODE_NUMPAD_ENTER, true, false, false))
        assertEquals(TgShortcut.Settings, TgShortcut.of(KeyEvent.KEYCODE_COMMA, true, false, false)); assertEquals(TgShortcut.Help, TgShortcut.of(KeyEvent.KEYCODE_SLASH, true, false, false)); assertEquals(TgShortcut.Help, TgShortcut.of(KeyEvent.KEYCODE_F1, false, false, false))
        assertEquals(TgShortcut.ScrollOlder, TgShortcut.of(KeyEvent.KEYCODE_PAGE_UP, false, false, false)); assertEquals(TgShortcut.ScrollNewer, TgShortcut.of(KeyEvent.KEYCODE_PAGE_DOWN, false, false, false))
        // Enter alone, a letter alone, a chord with Alt or Shift: left to the text box.
        assertNull(TgShortcut.of(KeyEvent.KEYCODE_ENTER, false, false, false)); assertNull(TgShortcut.of(KeyEvent.KEYCODE_F, false, false, false)); assertNull(TgShortcut.of(KeyEvent.KEYCODE_F, true, true, false)); assertNull(TgShortcut.of(KeyEvent.KEYCODE_N, true, false, true))
        assertNull(TgShortcut.of(KeyEvent.KEYCODE_ESCAPE, true, false, false))
    }

    private fun press(keyCode: Int, ctrl: Boolean = false, back: () -> Unit = {}, action: Int = KeyEvent.ACTION_DOWN) =
        TgKeys.dispatch(keyCode, action, 0, ctrl, false, false, back)

    @Test
    fun theTopPageAnswersAKeyAndTheEarlierOneAnswersAgainWhenItLeaves() {
        val log = ArrayList<String>()
        val bottom = Any(); val top = Any()
        TgKeys.register(bottom, TgShortcut.Search) { log += "home" }
        TgKeys.register(top, TgShortcut.Search) { log += "chat" }
        assertTrue(press(KeyEvent.KEYCODE_F, ctrl = true)); assertTrue(press(KeyEvent.KEYCODE_F, ctrl = true, action = KeyEvent.ACTION_UP))
        TgKeys.unregister(top, TgShortcut.Search)
        assertTrue(press(KeyEvent.KEYCODE_F, ctrl = true))
        TgKeys.unregister(bottom, TgShortcut.Search)
        assertFalse(press(KeyEvent.KEYCODE_F, ctrl = true))
        assertEquals(listOf("chat", "home"), log)
    }

    @Test
    fun escapeGoesBackWhenNoPageAnswersAndAKeyNobodyAnswersIsLeftToTheSystem() {
        var backs = 0
        assertTrue(press(KeyEvent.KEYCODE_ESCAPE, back = { backs++ })); assertEquals(1, backs)
        assertFalse(press(KeyEvent.KEYCODE_N, ctrl = true))
        assertFalse(press(KeyEvent.KEYCODE_A))
    }

    @Test
    fun theKeyboardChoiceTurnsAllTheKeysOff() {
        var backs = 0
        TgLook.chooseKeyboard(context, false)
        assertFalse(press(KeyEvent.KEYCODE_ESCAPE, back = { backs++ })); assertEquals(0, backs)
    }

    @Test
    fun theVolumeKeysScrollOnlyWhenChosenAndOnlyWhereAPageScrolls() {
        val log = ArrayList<String>()
        val owner = Any()
        TgKeys.register(owner, TgShortcut.ScrollOlder) { log += "older" }
        TgKeys.register(owner, TgShortcut.ScrollNewer) { log += "newer" }
        // Off (the default): the system keeps the volume.
        assertFalse(press(KeyEvent.KEYCODE_VOLUME_UP)); assertTrue(log.isEmpty())
        TgLook.chooseVolumeScroll(context, true)
        assertTrue(press(KeyEvent.KEYCODE_VOLUME_UP)); assertTrue(press(KeyEvent.KEYCODE_VOLUME_UP, action = KeyEvent.ACTION_UP)); assertTrue(press(KeyEvent.KEYCODE_VOLUME_DOWN))
        assertEquals(listOf("older", "newer"), log)
        // A key held down scrolls again; the up that was not ours is not taken.
        assertTrue(TgKeys.dispatch(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, 1, false, false, false) {})
        assertEquals(3, log.size)
        TgKeys.unregister(owner, TgShortcut.ScrollOlder); TgKeys.unregister(owner, TgShortcut.ScrollNewer)
        // No page scrolls: the volume is the system's again.
        assertFalse(press(KeyEvent.KEYCODE_VOLUME_UP)); assertFalse(press(KeyEvent.KEYCODE_VOLUME_UP, action = KeyEvent.ACTION_UP))
    }

    @Test
    fun aCommandRunsOnceWhenAKeyIsHeldButAScrollGoesOn() {
        var sent = 0; var scrolled = 0
        val owner = Any()
        TgKeys.register(owner, TgShortcut.Send) { sent++ }; TgKeys.register(owner, TgShortcut.ScrollOlder) { scrolled++ }
        repeat(4) { r -> TgKeys.dispatch(KeyEvent.KEYCODE_ENTER, KeyEvent.ACTION_DOWN, r, true, false, false) {}; TgKeys.dispatch(KeyEvent.KEYCODE_PAGE_UP, KeyEvent.ACTION_DOWN, r, false, false, false) {} }
        TgKeys.unregister(owner, TgShortcut.Send); TgKeys.unregister(owner, TgShortcut.ScrollOlder)
        assertEquals(1, sent); assertEquals(4, scrolled)
    }

    // ---- 94: disguise

    @Test
    fun theNewIconIsSwitchedOnBeforeTheOldOneGoesOff() {
        val on = mapOf(TgDisguise.Plain to true, TgDisguise.Notes to false, TgDisguise.Calculator to false, TgDisguise.Clock to false)
        assertEquals(listOf(TgDisguise.Calculator to true, TgDisguise.Plain to false), TgDisguises.plan(on, TgDisguise.Calculator))
        assertEquals(emptyList<Pair<TgDisguise, Boolean>>(), TgDisguises.plan(on, TgDisguise.Plain))
        // A cut short change (two on) is mended towards the wish; none on is mended by switching the wish on.
        assertEquals(listOf(TgDisguise.Plain to false), TgDisguises.plan(on + (TgDisguise.Notes to true), TgDisguise.Notes))
        assertEquals(listOf(TgDisguise.Clock to true), TgDisguises.plan(on.mapValues { false }, TgDisguise.Clock))
        assertEquals(TgDisguise.Plain, TgDisguises.current(on.mapValues { false })); assertEquals(TgDisguise.Plain, TgDisguises.current(on + (TgDisguise.Notes to true)))
        assertEquals(TgDisguise.Clock, TgDisguises.current(on + (TgDisguise.Clock to true) + (TgDisguise.Plain to false)))
    }

    @Test
    fun theAliasesOfTheManifestAreOnePlainOnAndTheRestOffAndEachChoiceIsTheOnlyOne() {
        assertEquals(TgDisguise.Plain, TgDisguises.current(TgDisguises.states(context)))
        assertEquals(1, TgDisguises.states(context).count { it.value })
        for (d in TgDisguise.entries + TgDisguise.Plain) {
            TgDisguises.apply(context, d)
            val s = TgDisguises.states(context)
            assertEquals("only $d", listOf(d), s.filterValues { it }.keys.toList())
        }
    }

    @Test
    fun aStartWithNoIconOnMendsItWithThePlainOne() {
        TgDisguise.entries.forEach { context.packageManager.setComponentEnabledSetting(it.component(context), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP) }
        assertEquals(0, TgDisguises.states(context).count { it.value })
        TgDisguises.repair(context)
        assertEquals(listOf(TgDisguise.Plain), TgDisguises.states(context).filterValues { it }.keys.toList())
    }
}
