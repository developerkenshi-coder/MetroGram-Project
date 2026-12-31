package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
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
import com.metrowin.metrogram.R
import com.metrowin.metrogram.security.PassCrypt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The hub of data and integrations and the page of the backup, with a file chooser of their own in place of the one of the system. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgToolsScreenTest {
    @get:Rule val rule = createComposeRule()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private fun text(id: Int) = context.getString(id)

    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun type(tag: String, text: String) { rule.onAllNodes(hasSetTextAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag)))).onFirst().performTextReplacement(text); rule.waitForIdle() }
    private fun statusIs(id: Int) = rule.onNodeWithTag("tg:bak:status").assertTextEquals(text(id))

    @Test
    fun theHubOpensTheBackup() {
        val went = mutableListOf<TgRoute>()
        rule.setContent { TgToolsPage(onRoute = { went += it }) }
        rule.onNodeWithTag("tg:tools:title").assertIsDisplayed()
        click("tg:tools:backup")
        assertEquals(listOf<TgRoute>(TgRoute.Backup), went)
    }

    /** A chooser that keeps what was saved and gives back what the test says on "pick". */
    private class Files { var saved: ByteArray? = null; var name = ""; var next: ByteArray? = null; var onSaved: (Boolean) -> Unit = {}; var onPicked: (ByteArray?) -> Unit = {} }

    private fun page(local: TgLocal, files: Files) = rule.setContent {
        TgBackupPage(local, now = { 5 }) { onSaved, onPicked ->
            files.onSaved = onSaved; files.onPicked = onPicked
            TgIo({ n, b -> files.name = n; files.saved = b; onSaved(true) }, { onPicked(files.next) })
        }
    }

    @Test
    fun aShortPassphraseSavesNothing() {
        val files = Files()
        page(TgLocal(), files)
        type("tg:bak:pass", "short")
        rule.onNodeWithTag("tg:bak:short").assertIsDisplayed()
        click("tg:bak:save")
        assertEquals(null, files.saved)
        click("tg:bak:restore")
        assertFalse(exists("tg:bak:status"))
    }

    @Test
    fun theBackupIsSavedSealed() {
        val a = TgLocal().also { it.setNote(3, "only on this phone"); it.addLabel("Family", 2) }
        val files = Files()
        page(a, files)
        type("tg:bak:pass", "correct horse battery")
        click("tg:bak:save")
        rule.waitUntil(15_000) { files.saved != null }
        assertTrue(files.name.endsWith(".mgbackup"))
        assertTrue(PassCrypt.isSealed(files.saved!!))
        assertEquals("the file opens with the passphrase and has the note", true, String(PassCrypt.open(files.saved!!, "correct horse battery")!!).contains("only on this phone"))
        rule.waitUntil(5_000) { exists("tg:bak:status") }
        statusIs(R.string.tg_l10_backup_saved)
    }

    @Test
    fun aBackupIsPutBackWithTheRightPassphraseAndRefusedWithAWrongOne() {
        val file = TgBackup.seal(context, TgLocal().also { it.setNote(3, "from the file") }, "correct horse battery", 1)
        val b = TgLocal().also { it.setNote(1, "mine") }
        val files = Files().also { it.next = file }
        page(b, files)
        type("tg:bak:pass", "another passphrase")
        click("tg:bak:restore")
        rule.waitUntil(15_000) { exists("tg:bak:status") && b.note(1) == "mine" && runCatching { statusIs(R.string.tg_l10_backup_wrong); true }.getOrDefault(false) }
        assertEquals("mine", b.note(1))
        type("tg:bak:pass", "correct horse battery")
        click("tg:bak:restore")
        // Shown first: nothing changes before the yes.
        rule.waitUntil(15_000) { exists("tg:bak:confirm:yes") }
        assertEquals("mine", b.note(1))
        click("tg:bak:confirm:yes")
        rule.waitUntil(15_000) { b.note(3) == "from the file" }
        assertEquals("", b.note(1))
        rule.waitUntil(5_000) { runCatching { statusIs(R.string.tg_l10_backup_restored); true }.getOrDefault(false) }
    }

    @Test
    fun aFileThatIsNotABackupAndAFileThatCannotBeReadSayso() {
        val files = Files().also { it.next = "plain text".toByteArray() }
        page(TgLocal(), files)
        type("tg:bak:pass", "correct horse battery")
        click("tg:bak:restore")
        rule.waitUntil(15_000) { runCatching { statusIs(R.string.tg_l10_backup_not); true }.getOrDefault(false) }
        files.next = null
        click("tg:bak:restore")
        rule.waitUntil(5_000) { runCatching { statusIs(R.string.tg_l10_backup_unreadable); true }.getOrDefault(false) }
    }
}
