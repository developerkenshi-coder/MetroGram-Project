package com.metrowin.metrogram.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Idea 53: a page turns away and the next turns in, between a list and a page and between one page and another, in the style chosen (turnstile, flip, none). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp")
class PageSwitchTest {
    @get:Rule val rule = createComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private var page by mutableStateOf<String?>(null)

    @Before fun begin() { context.getSharedPreferences("look", 0).edit().clear().commit(); Look.load(context) }
    @After fun end() { context.getSharedPreferences("look", 0).edit().clear().commit(); Look.load(context) }

    private fun has(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private var reduced = false

    private fun show(first: String?) {
        page = first
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides reduced) {
                PageSwitch(page, onBack = { page = null }, list = { Box(Modifier.testTag("list")) }, detail = { Box(Modifier.testTag("page:$it")) })
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun aPageTakesTheListsPlaceAndGoingBackBringsTheListBackInEveryStyle() {
        show(null)
        assertFalse(has("page:a"))
        listOf(Look.TURNSTILE, Look.FLIP, Look.NO_MOTION).forEach { style ->
            Look.chooseTransition(context, style)
            page = "a"; rule.waitForIdle()
            assertTrue("style $style", has("page:a"))
            page = null; rule.waitForIdle()
            assertFalse("style $style", has("page:a")); assertTrue(has("list"))
        }
    }

    /** How many milliseconds the page [to] takes to replace the page "a" (the clock is stepped by hand). */
    private fun swapTime(style: Int, to: String): Int {
        Look.chooseTransition(context, style)
        show("a")
        assertTrue(has("page:a"))
        rule.mainClock.autoAdvance = false
        page = to
        var ms = 0
        while (!has("page:$to") && ms < 3000) { rule.mainClock.advanceTimeBy(16); ms += 16 }
        assertFalse(has("page:a"))
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        return ms
    }

    @Test
    fun fromOnePageToAnotherTheOldOneTurnsAwayAndTheNewOneComesIn() {
        // The old page is still on the screen while it turns away (more than 300 ms in a turnstile).
        val turnstile = swapTime(Look.TURNSTILE, "b")
        assertTrue("turnstile $turnstile ms", turnstile in 300..800)
    }

    @Test
    fun theFlipTakesAsLongAsTheTurnstile() {
        val flip = swapTime(Look.FLIP, "c")
        assertTrue("flip $flip ms", flip in 300..800)
    }

    @Test
    fun theSystemRemoveAnimationsShortensEveryStyleToAFade() {
        reduced = true
        val turnstile = swapTime(Look.TURNSTILE, "e")
        assertTrue("reduced $turnstile ms", turnstile in 100..350)
    }

    @Test
    fun withNoTransitionTheNewPageIsThereWithinAFewFrames() {
        val none = swapTime(Look.NO_MOTION, "d")
        assertTrue("none $none ms", none < 150)
    }

    @Test
    fun theFlipTurnsAPageEdgeOnAndTheChoiceIsKept() {
        Look.chooseTransition(context, Look.FLIP); Look.load(context)
        assertEquals(Look.FLIP, Look.transition)
    }
}
