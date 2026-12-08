package com.metrowin.metrogram.notify

import com.metrowin.metrogram.telegram.TgKind
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure rules: which mode needs what, what a notification may show, sounds, shortcuts and the number for the tile. */
class NotifyRulesTest {
    private val o = NotifyOptions()

    @Test
    fun theDefaultsAreTheSoberOnes() {
        assertEquals(RecvMode.OpenOnly, o.mode)
        assertEquals(Reveal.Unlocked, o.reveal)
        assertFalse(o.names)
    }

    @Test
    fun eachModeNeedsOnlyWhatItUses() {
        assertEquals(Plan(service = false, job = false), NotifyRules.plan(RecvMode.OpenOnly))
        assertEquals(Plan(service = false, job = true), NotifyRules.plan(RecvMode.Periodic))
        assertEquals(Plan(service = true, job = false), NotifyRules.plan(RecvMode.Realtime))
        assertEquals(15 * 60 * 1000L, NotifyRules.PERIOD_MS)
    }

    @Test
    fun theWordsShowOnlyWhenTheUserAndTelegramAllowAndNeverInASecretChat() {
        assertEquals(Detail.Private, NotifyRules.detail(o, secret = false, telegramPreview = true))
        assertEquals(Detail.Full, NotifyRules.detail(o.copy(reveal = Reveal.Always), false, true))
        assertEquals(Detail.Hidden, NotifyRules.detail(o.copy(reveal = Reveal.Never), false, true))
        // Telegram says "no preview" for this chat, or the chat is secret: hidden whatever the user chose.
        assertEquals(Detail.Hidden, NotifyRules.detail(o.copy(reveal = Reveal.Always), false, false))
        assertEquals(Detail.Hidden, NotifyRules.detail(o.copy(reveal = Reveal.Always), true, true))
    }

    @Test
    fun theNameFollowsTheWordsOrTheChoice() {
        assertTrue(NotifyRules.showName(o, Detail.Full))
        assertTrue(NotifyRules.showName(o, Detail.Private))
        assertFalse(NotifyRules.showName(o, Detail.Hidden))
        assertTrue(NotifyRules.showName(o.copy(names = true), Detail.Hidden))
    }

    @Test
    fun theKindOfChatPicksTheChannel() {
        assertEquals(NKind.Private, NotifyRules.kindOf(TdApi.ChatTypePrivate(1), TdApi.NotificationGroupTypeMessages()))
        assertEquals(NKind.Private, NotifyRules.kindOf(TdApi.ChatTypeSecret(1, 2), TdApi.NotificationGroupTypeSecretChat()))
        assertEquals(NKind.Group, NotifyRules.kindOf(TdApi.ChatTypeBasicGroup(1), null))
        assertEquals(NKind.Group, NotifyRules.kindOf(TdApi.ChatTypeSupergroup(1, false), null))
        assertEquals(NKind.Channel, NotifyRules.kindOf(TdApi.ChatTypeSupergroup(1, true), null))
        assertEquals(NKind.Other, NotifyRules.kindOf(TdApi.ChatTypePrivate(1), TdApi.NotificationGroupTypeCalls()))
    }

    @Test
    fun soundAndVibrationNeedTheChoiceTelegramAndNoSilence() {
        assertTrue(NotifyRules.sound(o, NKind.Private, 1, silent = false, now = 10))
        assertFalse(NotifyRules.sound(o.copy(sound = emptySet()), NKind.Private, 1, false, 10))
        assertFalse("sound id 0 is no sound in Telegram", NotifyRules.sound(o, NKind.Private, 0, false, 10))
        assertFalse(NotifyRules.sound(o, NKind.Private, 1, silent = true, now = 10))
        assertFalse("muted everything", NotifyRules.sound(o.copy(muteUntil = 100), NKind.Private, 1, false, 10))
        assertTrue("the mute is over", NotifyRules.sound(o.copy(muteUntil = 100), NKind.Private, 1, false, 100))
        assertFalse(NotifyRules.vibration(o.copy(vibration = setOf(NKind.Group)), NKind.Private, false, 10))
        assertTrue(NotifyRules.vibration(o.copy(vibration = setOf(NKind.Group)), NKind.Group, false, 10))
        assertFalse(NotifyRules.vibration(o.copy(muteUntil = 100), NKind.Group, false, 10))
    }

    @Test
    fun shortcutsAreNotMadeWhenTheUserWantsNoNamesAnywhere() {
        assertTrue(NotifyRules.shortcutsAllowed(o))
        assertFalse(NotifyRules.shortcutsAllowed(o.copy(reveal = Reveal.Never)))
        assertTrue(NotifyRules.shortcutsAllowed(o.copy(reveal = Reveal.Never, names = true)))
    }

    @Test
    fun aMessageIsOneLineAndAMediaIsNamed() {
        assertEquals("hello world", NotifyRules.line(TgKind.Text, " hello\nworld ", "Message"))
        assertEquals("Photo", NotifyRules.line(TgKind.Photo, "", "Photo"))
        assertEquals("Photo · at sea", NotifyRules.line(TgKind.Photo, "at sea", "Photo"))
        assertEquals(300, NotifyRules.line(TgKind.Text, "x".repeat(1000), "Message").length)
    }

    @Test
    fun theTileGetsOnlyANumberAddedUpAndCapped() {
        assertEquals(NotifyRules.Tile(5), NotifyRules.tile(3, 2))
        assertEquals(NotifyRules.Tile(0), NotifyRules.tile(-1, 0))
        assertEquals(NotifyRules.Tile(99_999), NotifyRules.tile(120_000, 5))
    }

    @Test
    fun anAppLockHidesTheWordsOfEveryChatEvenWhenTheChoiceWouldShowThem() {
        val always = NotifyOptions(reveal = Reveal.Always)
        assertEquals(Detail.Full, NotifyRules.detail(always, secret = false, telegramPreview = true))
        assertEquals(Detail.Hidden, NotifyRules.detail(always, secret = false, telegramPreview = true, lockHides = true))
        assertEquals(Detail.Hidden, NotifyRules.detail(NotifyOptions(), secret = false, telegramPreview = true, lockHides = true))
    }
}
