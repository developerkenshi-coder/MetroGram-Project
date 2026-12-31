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

/** The folders of the account (lot L20) with a made-up TDLib: made, changed, taken away, suggested, shared and joined by link. */
class TgFolderToolsTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L })
    private val folders = TgFolderTools(store)

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()

    @Test
    fun aFolderNeedsANameAndSomethingInIt() {
        assertFalse(TgFolderDraft().valid)
        assertFalse(TgFolderDraft(name = "Work").valid)
        assertFalse(TgFolderDraft(included = listOf(1)).valid)
        assertTrue(TgFolderDraft(name = "Work", included = listOf(1)).valid)
        assertTrue(TgFolderDraft(name = "Work", bots = true).valid)
    }

    @Test
    fun onlyAFolderOfChosenChatsCanBeShared() {
        val d = TgFolderDraft(name = "A", included = listOf(1))
        assertTrue(d.canShare)
        assertFalse(d.copy(groups = true).canShare)
        assertFalse(d.copy(excluded = listOf(2)).canShare)
        assertFalse(d.copy(excludeMuted = true).canShare)
        assertFalse(TgFolderDraft(name = "A").canShare)
    }

    @Test
    fun theDraftGoesToTelegramWithAShortNameAndPinsOnlyOfItsChats() = runBlocking {
        val d = TgFolderDraft(name = "  A very long folder name  ", icon = "Work", included = listOf(1, 2), excluded = listOf(9), pinned = listOf(2, 7), contacts = true, excludeRead = true)
        assertTrue(folders.save(0, d))
        val f = all<TdApi.CreateChatFolder>().single().folder
        assertEquals("A very long f", "A very long folder name".take(13))
        assertEquals("A very long ", f.name.text.text)
        assertEquals("Work", f.icon.name)
        assertEquals(listOf(1L, 2L), f.includedChatIds.toList())
        assertEquals(listOf(9L), f.excludedChatIds.toList())
        assertEquals(listOf(2L), f.pinnedChatIds.toList())
        assertTrue(f.includeContacts && f.excludeRead && !f.includeBots && !f.excludeMuted)
    }

    @Test
    fun savingAnExistingFolderEditsItAndAFailureIsSaid() = runBlocking {
        assertTrue(folders.save(5, TgFolderDraft(name = "A", included = listOf(1))))
        assertEquals(5, all<TdApi.EditChatFolder>().single().chatFolderId)
        answer = { TdApi.Error(400, "no") }
        assertFalse(folders.save(0, TgFolderDraft(name = "A", included = listOf(1))))
    }

    @Test
    fun aFolderIsLoadedAsADraft() = runBlocking {
        answer = {
            TdApi.ChatFolder().apply {
                name = TdApi.ChatFolderName(TdApi.FormattedText("Work", emptyArray()), false); icon = TdApi.ChatFolderIcon("Work")
                includedChatIds = longArrayOf(1, 2); pinnedChatIds = longArrayOf(2); includeBots = true; isShareable = true; colorId = -1
            }
        }
        val d = folders.load(5)!!
        assertEquals(TgFolderDraft("Work", "Work", listOf(1, 2), emptyList(), listOf(2), bots = true, shareable = true), d)
        answer = { TdApi.Error(404, "no") }
        assertNull(folders.load(5))
    }

    @Test
    fun takingAFolderAwayCanLeaveTheChosenChats() = runBlocking {
        assertTrue(folders.delete(5, listOf(1, 2)))
        val d = all<TdApi.DeleteChatFolder>().single()
        assertEquals(5, d.chatFolderId)
        assertEquals(listOf(1L, 2L), d.leaveChatIds.toList())
        folders.delete(6)
        assertEquals(0, all<TdApi.DeleteChatFolder>().last().leaveChatIds.size)
    }

    @Test
    fun theChatsToLeaveAreTheOnesTelegramNames() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(1, "One")))
        answer = { if (it is TdApi.GetChatFolderChatsToLeave) TdApi.Chats().apply { chatIds = longArrayOf(1) } else TdApi.Ok() }
        assertEquals(listOf("One"), folders.toLeave(5).map { it.title })
    }

    @Test
    fun suggestedFoldersComeWithTheirReason() = runBlocking {
        answer = {
            TdApi.RecommendedChatFolders().apply {
                chatFolders = arrayOf(TdApi.RecommendedChatFolder(TdApi.ChatFolder().apply { name = TdApi.ChatFolderName(TdApi.FormattedText("Bots", emptyArray()), false); includeBots = true }, "All your bots"))
            }
        }
        val i = folders.ideas().single()
        assertEquals("Bots", i.draft.name)
        assertTrue(i.draft.bots)
        assertEquals("All your bots", i.why)
    }

    @Test
    fun linksAreMadeListedAndTakenAway() = runBlocking {
        answer = {
            when (it) {
                is TdApi.CreateChatFolderInviteLink -> TdApi.ChatFolderInviteLink("https://t.me/addlist/abc", it.name, it.chatIds)
                is TdApi.GetChatFolderInviteLinks -> TdApi.ChatFolderInviteLinks().apply { inviteLinks = arrayOf(TdApi.ChatFolderInviteLink("https://t.me/addlist/abc", "A", longArrayOf(1))) }
                else -> TdApi.Ok()
            }
        }
        assertEquals(TgFolderLink("https://t.me/addlist/abc", "A", listOf(1, 2)), folders.share(5, "A", listOf(1, 2)))
        assertEquals(listOf(TgFolderLink("https://t.me/addlist/abc", "A", listOf(1))), folders.links(5))
        assertTrue(folders.unshare(5, "https://t.me/addlist/abc"))
        assertEquals("https://t.me/addlist/abc", all<TdApi.DeleteChatFolderInviteLink>().single().inviteLink)
    }

    @Test
    fun aLinkIsLookedAtBeforeAnythingIsAdded() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(1, "One")))
        answer = {
            if (it is TdApi.CheckChatFolderInviteLink) TdApi.ChatFolderInviteLinkInfo(
                TdApi.ChatFolderInfo().apply { name = TdApi.ChatFolderName(TdApi.FormattedText("Shared", emptyArray()), false) }, longArrayOf(1), longArrayOf(4, 5),
            ) else TdApi.Ok()
        }
        val inv = folders.check("https://t.me/addlist/abc")!!
        assertEquals(Triple("Shared", listOf("One"), 2), Triple(inv.name, inv.missing.map { it.title }, inv.present))
        assertTrue(all<TdApi.AddChatFolderByInviteLink>().isEmpty())
        assertTrue(folders.join("https://t.me/addlist/abc", listOf(1)))
        assertEquals(listOf(1L), all<TdApi.AddChatFolderByInviteLink>().single().chatIds.toList())
    }
}
