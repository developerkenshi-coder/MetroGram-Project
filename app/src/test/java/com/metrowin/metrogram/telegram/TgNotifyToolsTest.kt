package com.metrowin.metrogram.telegram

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
import org.junit.Test

/** The notification tools of the account (lot L14): they read what Telegram has, change one field and send it all back. */
class TgNotifyToolsTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L })
    private val tools = TgNotifyTools(store)

    @After fun end() = scope.cancel()

    private fun scopeNow() = TdApi.ScopeNotificationSettings(0, 7, true, true, false, 0, true, false, false)

    @Test
    fun silencingAKindKeepsEverythingElse() = runBlocking {
        answer = { f -> if (f is TdApi.GetScopeNotificationSettings) scopeNow() else TdApi.Ok() }
        assertNull(tools.muteScope(TgNotifyScope.Group, 8))
        val set = sent.filterIsInstance<TdApi.SetScopeNotificationSettings>().single()
        assertTrue(set.scope is TdApi.NotificationSettingsScopeGroupChats)
        assertEquals(8 * 3600, set.notificationSettings.muteFor); assertEquals(7L, set.notificationSettings.soundId); assertTrue(set.notificationSettings.showPreview)
    }

    @Test
    fun mentionsAndPinnedAreFlippedOneAtATime() = runBlocking {
        answer = { f -> if (f is TdApi.GetScopeNotificationSettings) scopeNow() else TdApi.Ok() }
        tools.change(TgNotifyScope.Private) { it.disableMentionNotifications = !it.disableMentionNotifications }
        val s = sent.filterIsInstance<TdApi.SetScopeNotificationSettings>().single().notificationSettings
        assertTrue(s.disableMentionNotifications); assertFalse(s.disablePinnedMessageNotifications)
    }

    @Test
    fun anAnswerOfTelegramThatIsNotThereIsAnErrorAndSendsNothing() = runBlocking {
        answer = { TdApi.Error(500, "X") }
        assertEquals(TgError.Other, tools.change(TgNotifyScope.Channel) { })
        assertTrue(sent.none { it is TdApi.SetScopeNotificationSettings })
    }

    @Test
    fun reactionsAreKnownOnlyOnceTelegramSaidAndKeepTheSound() = runBlocking {
        assertNull(tools.reactions()); assertEquals(TgError.Other, tools.setReactions(TgReactionWho.Everybody, true))
        store.onUpdate(TdApi.UpdateReactionNotificationSettings(TdApi.ReactionNotificationSettings(TdApi.ReactionNotificationSourceContacts(), TdApi.ReactionNotificationSourceNone(), TdApi.ReactionNotificationSourceNone(), 11, false)))
        assertEquals(TgReactionWho.Contacts to false, tools.reactions())
        assertNull(tools.setReactions(TgReactionWho.Everybody, true))
        val r = sent.filterIsInstance<TdApi.SetReactionNotificationSettings>().single().notificationSettings
        assertTrue(r.messageReactionSource is TdApi.ReactionNotificationSourceAll); assertEquals(11L, r.soundId); assertTrue(r.showPreview)
    }

    @Test
    fun resetPutsEveryChoiceBackToTheDefault() = runBlocking {
        assertNull(tools.reset(5))
        val n = sent.filterIsInstance<TdApi.SetChatNotificationSettings>().single().notificationSettings
        assertTrue(n.useDefaultMuteFor && n.useDefaultSound && n.useDefaultShowPreview && n.useDefaultDisablePinnedMessageNotifications && n.useDefaultDisableMentionNotifications)
    }

    @Test
    fun pinnedAlertsFollowTheChatThenItsKind() = runBlocking {
        answer = { f -> if (f is TdApi.GetScopeNotificationSettings) scopeNow().also { it.disablePinnedMessageNotifications = true } else TdApi.Ok() }
        assertTrue("unknown chat: alerts on", tools.pinnedAlerts(99))
        assertNull(tools.setPinnedAlerts(5, true))
        val n = sent.filterIsInstance<TdApi.SetChatNotificationSettings>().single().notificationSettings
        assertFalse(n.useDefaultDisablePinnedMessageNotifications); assertFalse(n.disablePinnedMessageNotifications)
    }
}
