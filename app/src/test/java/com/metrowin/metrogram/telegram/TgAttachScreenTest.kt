package com.metrowin.metrogram.telegram

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.MetroButton
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The attach button of the conversation, with the pickers of the system answered by a made-up registry: what is picked, the questions before it goes, what is sent. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h1600dp")
class TgAttachScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private val store = TgStore(scope, { f ->
        sent += f
        when (f) {
            is TdApi.GetChatHistory -> TdApi.Messages(0, emptyArray())
            is TdApi.GetContacts -> TdApi.Users(2, longArrayOf(7, 8))
            is TdApi.GetUser -> TdApi.User().apply { id = f.userId; firstName = if (f.userId == 7L) "Ada" else "Bruno"; lastName = ""; phoneNumber = "39${f.userId}"; status = TdApi.UserStatusEmpty() }
            else -> TdApi.Ok()
        }
    })

    private var galleryPicks: List<Uri> = emptyList()
    private var documentPick: Uri? = null
    private var cameraOk = true
    private val asked = mutableListOf<Any?>()
    private var permissionAnswer = mapOf("android.permission.ACCESS_FINE_LOCATION" to false, "android.permission.ACCESS_COARSE_LOCATION" to false)

    @Suppress("UNCHECKED_CAST")
    private val owner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                asked += input
                val result: Any? = when (contract) {
                    is ActivityResultContracts.RequestPermission -> false
                    is ActivityResultContracts.PickMultipleVisualMedia -> galleryPicks
                    is ActivityResultContracts.OpenDocument -> documentPick
                    is ActivityResultContracts.TakePicture -> cameraOk
                    is ActivityResultContracts.RequestMultiplePermissions -> permissionAnswer
                    else -> null
                }
                dispatchResult(requestCode, result as O)
            }
        }
    }

    @After fun end() { scope.cancel() }

    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun soon(tag: String) { rule.waitUntil(5000) { exists(tag) }; rule.waitForIdle() }
    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()

    private fun picture(name: String = "pick.jpg"): Uri {
        val f = File(context.cacheDir, name).apply { outputStream().use { Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        return Uri.fromFile(f)
    }

    private fun start(privateChat: Boolean = true) {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(1, "Ada")))
        store.open(1)
        rule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                val attach = rememberAttach(store, { 0L }, { privateChat }, { TgChatKind.Private })
                androidx.compose.foundation.layout.Box {
                    MetroButton("open", androidx.compose.ui.Modifier.testTag("t:open")) { attach.open() }
                    attach.dialogs()
                }
            }
        }
        click("t:open")
    }

    @Test fun theMenuListsWhatCanBeSentAndCancelClosesIt() {
        start()
        listOf("tg:att:gallery", "tg:att:file", "tg:att:camera", "tg:att:round", "tg:att:place", "tg:att:contact", "tg:att:no").forEach { assertTrue(it, exists(it)) }
        click("tg:att:no")
        assertTrue(!exists("tg:att:gallery"))
    }

    @Test fun aContactIsFoundByName() {
        start()
        click("tg:att:contact")
        soon("tg:contactpick:item")
        assertEquals(2, rule.onAllNodesWithTag("tg:contactpick:item", useUnmergedTree = true).fetchSemanticsNodes().size)
        rule.onNode(hasSetTextAction()).performTextReplacement("bru")
        rule.waitForIdle()
        assertEquals(1, rule.onAllNodesWithTag("tg:contactpick:item", useUnmergedTree = true).fetchSemanticsNodes().size)
        click("tg:contactpick:item")
        assertEquals(8L, (all<TdApi.SendMessage>().single().inputMessageContent as TdApi.InputMessageContact).contact.userId)
    }

    @Test fun aBotOfTheAttachMenuIsExplainedAndCanBeOpened() {
        var opened = false
        rule.setContent { WebAskDialog("Wallet", "", { opened = true }, {}) }
        assertTrue(!exists("tg:webask:unsafe"))
        click("tg:webask:open")
        assertTrue(opened)
    }

    @Test fun theCameraAsksForItsPermissionFirstAndARefusalStartsNothing() {
        start()
        click("tg:att:camera")
        assertTrue(asked.isEmpty())
        soon("metro:perm:go"); click("metro:perm:go")
        assertEquals(listOf<Any?>("android.permission.CAMERA"), asked)
    }

    @Test fun aPictureFromTheGalleryAsksThenGoesWithItsCaption() {
        galleryPicks = listOf(picture())
        start()
        click("tg:att:gallery")
        soon("tg:send:go")
        rule.onNodeWithTag("tg:send:count").assertExists()
        rule.onNode(hasSetTextAction()).performTextReplacement("sunset")
        click("tg:send:go")
        rule.waitUntil(5000) { all<TdApi.SendMessage>().isNotEmpty() }
        val m = all<TdApi.SendMessage>().single().inputMessageContent as TdApi.InputMessagePhoto
        assertEquals("sunset", m.caption.text)
    }

    @Test fun theSameChoiceAsAFileSendsADocument() {
        galleryPicks = listOf(picture())
        start()
        click("tg:att:gallery")
        soon("tg:send:asfile")
        click("tg:send:asfile")
        assertTrue(!exists("tg:send:spoiler"))
        click("tg:send:go")
        rule.waitUntil(5000) { all<TdApi.SendMessage>().isNotEmpty() }
        assertTrue(all<TdApi.SendMessage>().single().inputMessageContent is TdApi.InputMessageDocument)
    }

    @Test fun aFileFromThePickerHasNoQuestionAboutCompression() {
        documentPick = picture("doc.jpg")
        start()
        click("tg:att:file")
        soon("tg:send:go")
        assertTrue(!exists("tg:send:asfile"))
        assertTrue(!exists("tg:send:spoiler"))
        click("tg:send:go")
        rule.waitUntil(5000) { all<TdApi.SendMessage>().isNotEmpty() }
        assertTrue(all<TdApi.SendMessage>().single().inputMessageContent is TdApi.InputMessageDocument)
    }

    @Test fun aSpoilerAndSeenOnceCannotBothBeOn() {
        galleryPicks = listOf(picture())
        start()
        click("tg:att:gallery")
        soon("tg:send:once")
        click("tg:send:once")
        assertTrue(exists("tg:send:once"))
        click("tg:send:spoiler")
        click("tg:send:go")
        rule.waitUntil(5000) { all<TdApi.SendMessage>().isNotEmpty() }
        val m = all<TdApi.SendMessage>().single().inputMessageContent as TdApi.InputMessagePhoto
        assertTrue(m.hasSpoiler)
    }

    @Test fun cancellingThePickSendsNothing() {
        galleryPicks = listOf(picture())
        start()
        click("tg:att:gallery")
        soon("tg:send:no")
        click("tg:send:no")
        assertTrue(!exists("tg:send:go"))
        assertTrue(all<TdApi.SendMessage>().isEmpty())
    }

    @Test fun anEmptyPickShowsNoQuestion() {
        galleryPicks = emptyList()
        start()
        click("tg:att:gallery")
        assertTrue(!exists("tg:send:go"))
    }

    @Test fun aDeniedPermissionForThePlaceSaysSo() {
        start()
        click("tg:att:place")
        soon("metro:perm:go"); click("metro:perm:go")
        assertEquals(context.getString(R.string.tg_loc_denied), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertTrue(all<TdApi.SendMessage>().isEmpty())
    }
}
