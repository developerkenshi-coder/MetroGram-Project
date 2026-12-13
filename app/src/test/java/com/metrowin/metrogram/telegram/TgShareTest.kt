package com.metrowin.metrogram.telegram

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.security.TgKey
import java.io.ByteArrayInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Sharing into the app: what is taken from an intent and what is refused, the page that asks the chat, and what goes to Telegram. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgShareTest {
    @get:Rule val rule = createComposeRule()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })
    @After fun end() { scope.cancel(); TgShare.clear() }

    private fun send(text: String? = null, vararg uris: String, subject: String? = null, multiple: Boolean = false, shortcut: String? = null) =
        Intent(if (multiple) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).apply {
            if (text != null) putExtra(Intent.EXTRA_TEXT, text)
            if (subject != null) putExtra(Intent.EXTRA_SUBJECT, subject)
            if (multiple) putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris.map { Uri.parse(it) })) else uris.firstOrNull()?.let { putExtra(Intent.EXTRA_STREAM, Uri.parse(it)) }
            if (shortcut != null) putExtra(Intent.EXTRA_SHORTCUT_ID, shortcut)
        }

    @Test
    fun textIsTakenWithItsSubjectAndCutAtTheLimit() {
        assertEquals("hello", TgShare.parse(send("hello"))!!.text)
        assertEquals("Title\nhttps://x.org/a_b_c", TgShare.parse(send("https://x.org/a_b_c", subject = "Title"))!!.text)
        assertEquals("https://x.org Title", TgShare.parse(send("https://x.org Title", subject = "Title"))!!.text)
        assertEquals(TgShare.MAX_TEXT, TgShare.parse(send("x".repeat(10_000)))!!.text.length)
    }

    @Test
    fun onlyContentAddressesOfOtherAppsAreTakenAndAtMostTen() {
        val own = "com.metrowin.metrogram.files"
        val item = TgShare.parse(send(null, "content://media/1", "file:///data/data/com.metrowin.metrogram/x", "content://$own/secret", "content://other.app/2", multiple = true), own)!!
        assertEquals(listOf("content://media/1", "content://other.app/2"), item.files.map { it.toString() })
        val many = TgShare.parse(send(null, *(1..25).map { "content://m/$it" }.toTypedArray(), multiple = true), own)!!
        assertEquals(TgShare.MAX_FILES, many.files.size)
    }

    @Test
    fun anIntentWithNothingToTakeOrOfAnotherKindIsNothing() {
        assertNull(TgShare.parse(send(null)))
        assertNull(TgShare.parse(send(null, "file:///x")))
        assertNull(TgShare.parse(Intent(Intent.ACTION_VIEW).putExtra(Intent.EXTRA_TEXT, "x")))
        assertNull(TgShare.parse(null))
    }

    @Test
    fun theChatOfDirectShareComesFromTheShortcutAndNothingElseIsTrusted() {
        assertEquals(42L, TgShare.parse(send("x", shortcut = "share:42"))!!.chat)
        assertEquals(0L, TgShare.parse(send("x", shortcut = "chat:42"))!!.chat)
        assertEquals(0L, TgShare.parse(send("x", shortcut = "share:abc"))!!.chat)
    }

    @Test
    fun theActivityIsOfferedTheShareSheetForTextPicturesAndManyFiles() {
        val pm = context.packageManager
        fun targets(action: String, type: String) = pm.queryIntentActivities(Intent(action).setType(type).addCategory(Intent.CATEGORY_DEFAULT), 0).map { it.activityInfo.name }
        assertTrue(targets(Intent.ACTION_SEND, "text/plain").contains("com.metrowin.metrogram.telegram.TelegramActivity"))
        assertTrue(targets(Intent.ACTION_SEND, "image/png").isNotEmpty())
        assertTrue(targets(Intent.ACTION_SEND_MULTIPLE, "image/jpeg").isNotEmpty())
        assertTrue(targets(Intent.ACTION_SEND, "application/pdf").isNotEmpty())
    }

    private fun page(item: TgShareItem, sent: (Long) -> Unit = {}) {
        td.push(TdApi.UpdateNewChat(chatOf(1, "Ada", last = textMsg(1, 1, "x"))))
        td.push(TdApi.UpdateNewChat(chatOf(2, "Work")))
        rule.setContent { TgSharePage(item, session, sent) }
        rule.waitForIdle()
    }
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun type(tag: String, text: String) { rule.onAllNodes(hasSetTextAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag)))).onFirst().performTextReplacement(text); rule.waitForIdle() }

    @Test
    fun nothingGoesUntilAChatIsPickedAndConfirmed() {
        var done = 0L
        page(TgShareItem("a_b_c https://x.org", emptyList())) { done = it }
        rule.onNodeWithTag("tg:share:what").assertIsDisplayed()
        assertTrue(td.sent.none { it is TdApi.SendMessage })
        click("tg:share:chat:1")
        rule.onNodeWithTag("tg:share:ask").assertIsDisplayed()
        assertTrue(td.sent.none { it is TdApi.SendMessage })
        click("tg:share:ok")
        rule.waitUntil(5_000) { td.sent.any { it is TdApi.SendMessage } }
        val m = td.last<TdApi.SendMessage>()!!
        assertEquals(1L, m.chatId)
        // The text goes as it is, with no style read into it.
        assertEquals("a_b_c https://x.org", (m.inputMessageContent as TdApi.InputMessageText).text.text)
        assertEquals(0, (m.inputMessageContent as TdApi.InputMessageText).text.entities.size)
    }

    @Test
    fun theChatCanBeSearchedAndAChoiceCanBeTakenBack() {
        page(TgShareItem("hi", emptyList()))
        type("tg:share:search", "wor")
        assertFalse(exists("tg:share:chat:1")); assertTrue(exists("tg:share:chat:2"))
        click("tg:share:chat:2"); click("tg:share:no")
        assertTrue(exists("tg:share:search"))
    }

    @Test
    fun aShareCanGoToSeveralChatsAndEachGetsItsOwnCopy() {
        page(TgShareItem("hello all", emptyList()))
        click("tg:share:chat:1")
        click("tg:share:more")
        assertFalse("the chat already chosen is not offered again", exists("tg:share:chat:1"))
        click("tg:share:chat:2")
        click("tg:share:ok")
        rule.waitUntil(5_000) { td.sent.count { it is TdApi.SendMessage } == 2 }
        assertEquals(setOf(1L, 2L), td.sent.filterIsInstance<TdApi.SendMessage>().map { it.chatId }.toSet())
    }

    @Test
    fun theListOfChatsCanBeCutByFolder() {
        td.push(TdApi.UpdateChatFolders(arrayOf(TdApi.ChatFolderInfo().apply { id = 5; name = TdApi.ChatFolderName(TdApi.FormattedText("Work", emptyArray()), true) }), 0, false))
        td.push(TdApi.UpdateNewChat(chatOf(1, "Ada", last = textMsg(1, 1, "x"))))
        td.push(TdApi.UpdateNewChat(chatOf(2, "Boss").apply { chatLists = arrayOf(TdApi.ChatListFolder(5)) }))
        rule.setContent { TgSharePage(TgShareItem("hi", emptyList()), session) {} }
        rule.waitForIdle()
        assertTrue(exists("tg:share:chat:1") && exists("tg:share:chat:2"))
        click("tg:share:tab:5")
        assertFalse(exists("tg:share:chat:1")); assertTrue(exists("tg:share:chat:2"))
        click("tg:share:tab:0")
        assertTrue(exists("tg:share:chat:1"))
    }

    @Test
    fun theChatOfDirectShareIsAlreadyChosenButStillAsksForAYes() {
        page(TgShareItem("hi", emptyList(), chat = 2))
        rule.onNodeWithTag("tg:share:ask").assertIsDisplayed()
        assertTrue(td.sent.none { it is TdApi.SendMessage })
    }

    @Test
    fun aSharedFileIsCopiedToThePrivateCacheAndSentAsAFile() {
        val uri = Uri.parse("content://other.app/doc.pdf")
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(ByteArray(300) { it.toByte() }))
        page(TgShareItem("", listOf(uri), chat = 1))
        click("tg:share:ok")
        rule.waitUntil(8_000) { td.sent.any { it is TdApi.SendMessage } }
        val c = td.last<TdApi.SendMessage>()!!.inputMessageContent as TdApi.InputMessageDocument
        val path = (c.document.document as TdApi.InputFileLocal).path
        assertTrue(path.startsWith(context.cacheDir.path)); assertTrue(path.endsWith("doc.pdf"))
        assertEquals(1, td.sent.count { it is TdApi.SendMessage })
    }

    @Test
    fun cancelLetsTheShareGo() {
        TgShare.offer(context, send("hello"))
        assertNotNull(TgShare.pending.value)
        page(TgShare.pending.value!!)
        click("tg:share:cancel")
        assertNull(TgShare.pending.value)
    }
}
