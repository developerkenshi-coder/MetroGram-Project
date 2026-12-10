package com.metrowin.metrogram.telegram

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** L8 on the store and on the choices: what is kept, the clipboard, the panic, forgetting, strangers and the preview that reads nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgGuardStoreTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L })
    private var now = 10_000L
    private val clipboard get() = context.getSystemService(ClipboardManager::class.java)

    @Before fun begin() {
        context.getSharedPreferences(TgSafe.PREFS, 0).edit().clear().commit()
        TgSafe.load(context); TgClip.reset(); TgClip.clock = { now }
    }

    @After fun end() { scope.cancel(); TgClip.reset(); TgClip.clock = System::currentTimeMillis; TgPanic.cancel(); TgSafe.wipe(context) }

    // ---- the choices

    @Test
    fun theWarningsAreOnAndTheThingsThatChangeWhatYouSeeAreOffUntilChosen() {
        assertTrue(TgSafe.cleanLinks && TgSafe.fileWarn && TgSafe.scamAlarm && TgSafe.sensitive && TgSafe.panicConfirm)
        assertFalse(TgSafe.privacy || TgSafe.requests || TgSafe.panic)
        assertEquals(30, TgSafe.clipSeconds)
        assertEquals(TgLinkClean.DEFAULT_PARAMS, TgSafe.trackers)
    }

    @Test
    fun everyChoiceIsKeptAcrossALoadAndTakenAwayByTheWipe() {
        TgSafe.choosePrivacy(context, true); TgSafe.chooseCleanLinks(context, false); TgSafe.chooseFileWarn(context, false); TgSafe.chooseScamAlarm(context, false)
        TgSafe.chooseRequests(context, true); TgSafe.chooseSensitive(context, false); TgSafe.chooseClip(context, 60); TgSafe.choosePanic(context, true); TgSafe.choosePanicConfirm(context, false)
        TgSafe.load(context)
        assertTrue(TgSafe.privacy && TgSafe.requests && TgSafe.panic)
        assertFalse(TgSafe.cleanLinks || TgSafe.fileWarn || TgSafe.scamAlarm || TgSafe.sensitive || TgSafe.panicConfirm)
        assertEquals(60, TgSafe.clipSeconds)
        TgSafe.chooseClip(context, 7)
        assertEquals(60, TgSafe.clipSeconds)
        TgSafe.wipe(context)
        assertFalse(TgSafe.privacy || TgSafe.requests || TgSafe.panic)
        assertTrue(TgSafe.cleanLinks && TgSafe.panicConfirm)
        assertEquals(30, TgSafe.clipSeconds)
    }

    @Test
    fun theListOfTrackingParametersTakesNewOnesRefusesBadOnesAndGoesBack() {
        assertTrue(TgSafe.addTracker(context, "  Ref_Code "))
        assertTrue("ref_code" in TgSafe.trackers)
        assertFalse(TgSafe.addTracker(context, "ref_code"))
        assertFalse(TgSafe.addTracker(context, ""))
        assertFalse(TgSafe.addTracker(context, "a b"))
        assertFalse(TgSafe.addTracker(context, "x".repeat(41)))
        assertTrue(TgSafe.addTracker(context, "mc_*"))
        TgSafe.load(context)
        assertTrue("ref_code" in TgSafe.trackers && "mc_*" in TgSafe.trackers)
        // The new word works on a real address.
        assertEquals(listOf("ref_code"), TgLinkClean.inspect("https://example.org/a?ref_code=5&q=1", TgSafe.trackers, true).removed)
        TgSafe.removeTracker(context, "ref_code")
        assertFalse("ref_code" in TgSafe.trackers)
        TgSafe.resetTrackers(context); TgSafe.load(context)
        assertEquals(TgLinkClean.DEFAULT_PARAMS, TgSafe.trackers)
    }

    // ---- the privacy screen

    @Test
    fun aMessageUncoveredStaysSoOnlyInItsChatAndComesBackOnHideAll() {
        assertFalse(TgCover.isShown(1, 5))
        TgCover.show(1, 5)
        assertTrue(TgCover.isShown(1, 5))
        assertFalse(TgCover.isShown(2, 5))
        assertFalse(TgCover.isShown(1, 6))
        TgCover.hideAll()
        assertFalse(TgCover.isShown(1, 5))
    }

    // ---- the clipboard

    private fun clip(): String? = clipboard.primaryClip?.getItemAt(0)?.text?.toString()

    @Test
    fun aCodeLeavesTheClipboardWhenItsTimeComesAndOnlyIfItIsStillThere() {
        TgClip.copy(context, "483920")
        assertEquals("483920", clip()); assertTrue(TgClip.waiting())
        now += 29_000; TgClip.sweep(context)
        assertEquals("483920", clip())
        now += 2_000; TgClip.sweep(context)
        assertNull(clip()); assertFalse(TgClip.waiting())
    }

    @Test
    fun somethingElseThePersonCopiedInTheMeantimeIsLeftAlone() {
        TgClip.copy(context, "483920")
        clipboard.setPrimaryClip(ClipData.newPlainText("x", "my shopping list"))
        now += 60_000; TgClip.sweep(context)
        assertEquals("my shopping list", clip())
    }

    @Test
    fun textThatIsNoCodeIsNeverSetToGoAndTheChoiceOffKeepsEverything() {
        TgClip.copy(context, "see you at nine, bring the book")
        assertFalse(TgClip.waiting())
        TgSafe.chooseClip(context, 0)
        TgClip.copy(context, "483920")
        assertFalse(TgClip.waiting())
        now += 3_600_000; TgClip.sweep(context)
        assertEquals("483920", clip())
    }

    @Test
    fun theWipeForgetsTheCodeThatWaited() {
        TgClip.copy(context, "483920")
        TgClip.reset()
        assertFalse(TgClip.waiting())
    }

    // ---- the panic key

    @Test
    fun fiveVolumeDownKeysAskAndNothingHappensWhileTheChoiceIsOff() {
        repeat(5) { TgPanic.onVolumeDown(context, 100L * it) }
        assertFalse(TgPanic.asking.value)
        TgSafe.choosePanic(context, true)
        repeat(4) { TgPanic.onVolumeDown(context, 100L * it) }
        assertFalse(TgPanic.asking.value)
        TgPanic.onVolumeDown(context, 400)
        assertTrue(TgPanic.asking.value)
        TgPanic.cancel()
        assertFalse(TgPanic.asking.value)
    }

    @Test
    fun withTheConfirmationOffTheGestureWipesAtOnceAndTheWipeTakesTheChoicesAway() {
        TgSafe.choosePanic(context, true); TgSafe.choosePanicConfirm(context, false)
        repeat(5) { TgPanic.onVolumeDown(context, 100L * it) }
        assertFalse(TgPanic.asking.value)
        assertFalse(TgSafe.panic)
    }

    @Test
    fun theButtonOfThePageAsksEvenWhenTheGestureIsOff() {
        TgPanic.trigger(context, force = true)
        assertTrue(TgPanic.asking.value)
        TgPanic.wipe(context)
        assertFalse(TgPanic.asking.value)
    }

    // ---- forgetting on this phone

    @Test
    fun theCacheLosesTheOldCopiesAndKeepsTheRecentOnes() {
        val dir = File.createTempFile("cache", "").also { it.delete(); it.mkdirs() }
        val old = File(dir, "old.bin").apply { writeText("a"); setLastModified(1_000_000_000L) }
        val fresh = File(dir, "fresh.bin").apply { writeText("b"); setLastModified(1_000_000_000L + 8 * 86_400_000L) }
        val nowMs = 1_000_000_000L + 10 * 86_400_000L
        assertEquals(1, TgForget.cleanCache(dir, 7, nowMs))
        assertFalse(old.exists()); assertTrue(fresh.exists())
        // Zero days: everything but the last hour.
        val hour = File(dir, "hour.bin").apply { writeText("c"); setLastModified(nowMs - 1_000) }
        assertEquals(1, TgForget.cleanCache(dir, 0, nowMs))
        assertTrue(hour.exists()); assertFalse(fresh.exists())
        assertEquals(0, TgForget.cleanCache(null, 7, nowMs))
    }

    // ---- strangers

    private fun stranger(id: Long = 20, bar: TdApi.ChatActionBar? = TdApi.ChatActionBarReportAddBlock(false, null), contact: Boolean = false, verified: Boolean = false, outgoing: Boolean = false) {
        store.onUpdate(TdApi.UpdateUser(userOf(id, "Eve").apply { isContact = contact; if (verified) verificationStatus = TdApi.VerificationStatus(true, false, false, 0) }))
        store.onUpdate(TdApi.UpdateNewChat(chatOf(id, "Eve", last = textMsg(1, id, "hello", outgoing = outgoing)).apply { actionBar = bar }))
    }

    private fun requests() = store.main.value.filter { it.request != 0L }.map { it.id }

    @Test
    fun aStrangerWhoWroteFirstIsARequestAndAContactOrAVerifiedAccountIsNot() {
        stranger(20); stranger(21, contact = true); stranger(22, verified = true); stranger(23, bar = null)
        assertEquals(listOf(20L), requests())
        assertEquals(20L, store.main.value.first { it.id == 20L }.request)
    }

    @Test
    fun aRequestStopsBeingOneWhenTheBarGoesWhenIWroteBackOrWhenAccepted() {
        stranger(20)
        store.onUpdate(TdApi.UpdateChatActionBar(20, null))
        assertEquals(emptyList<Long>(), requests())
        store.onUpdate(TdApi.UpdateChatActionBar(20, TdApi.ChatActionBarReportSpam(false)))
        assertEquals(listOf(20L), requests())
        store.local.accept(20)
        store.onUpdate(TdApi.UpdateChatActionBar(20, TdApi.ChatActionBarReportSpam(false)))
        assertEquals(emptyList<Long>(), requests())
        stranger(24, outgoing = true)
        assertEquals(emptyList<Long>(), requests())
    }

    @Test
    fun theServiceAndTheSavedMessagesAreNeverRequests() {
        stranger(TgScam.SERVICE_ID)
        assertEquals(emptyList<Long>(), requests())
    }

    @Test
    fun theAcceptedStrangersSurviveTheSavedFile() {
        val l = TgLocal(); l.accept(5); l.accept(9)
        val back = TgLocalData.fromJson(l.data.value.toJson())
        assertEquals(setOf(5L, 9L), back.accepted)
    }

    // ---- the preview

    @Test
    fun thePreviewReadsTheLastMessagesOldestFirstAndSendsNothingThatMarksThemRead() {
        answer = { f -> if (f is TdApi.GetChatHistory) messages(textMsg(3, 7, "c"), textMsg(2, 7, "b"), textMsg(1, 7, "a")) else TdApi.Ok() }
        val list = runBlocking { store.peek(7) }
        assertEquals(listOf("a", "b", "c"), list.map { it.text })
        assertEquals(1, sent.size)
        assertTrue(sent.single() is TdApi.GetChatHistory)
        assertTrue(sent.none { it is TdApi.OpenChat || it is TdApi.ViewMessages })
    }

    @Test
    fun aFailedPreviewIsEmptyAndNotAnError() {
        answer = { TdApi.Error(500, "x") }
        assertEquals(emptyList<TgBubble>(), runBlocking { store.peek(7) })
    }
}
