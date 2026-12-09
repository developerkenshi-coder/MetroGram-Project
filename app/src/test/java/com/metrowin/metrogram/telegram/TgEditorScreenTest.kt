package com.metrowin.metrogram.telegram

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The editor of a picture before it is sent: what a touch does and what comes back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgEditorScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private var done: PhotoEdit? = null
    private var cancelled = false

    private fun start() {
        val f = File(context.cacheDir, "edit.jpg").apply { outputStream().use { Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 80, it) } }
        rule.setContent { TgPhotoEditor(f, { done = it }, { cancelled = true }) }
    }
    private fun node(t: String) = rule.onNodeWithTag(t, useUnmergedTree = true)
    private fun click(tag: String) { node(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }

    @Test fun theEditorShowsThePictureAndItsTools() {
        start()
        node("tg:editor").assertIsDisplayed()
        node("tg:editor:picture").assertIsDisplayed()
        listOf("tg:editor:turn", "tg:editor:crop", "tg:editor:draw", "tg:editor:text", "tg:editor:undo", "tg:editor:done", "tg:editor:cancel").forEach { node(it).assertIsDisplayed() }
    }

    @Test fun doneWithoutAChoiceReturnsAnEditThatChangesNothing() {
        start()
        click("tg:editor:done")
        assertFalse(done!!.changed)
    }

    @Test fun aTurnIsOneQuarterAndUndoTakesItBack() {
        start()
        click("tg:editor:turn")
        click("tg:editor:undo")
        click("tg:editor:turn")
        click("tg:editor:done")
        assertEquals(1, done!!.turns)
        assertTrue(done!!.changed)
    }

    @Test fun aDragWithTheFingerDrawsAStroke() {
        start()
        click("tg:editor:draw")
        node("tg:editor:canvas").performTouchInput { swipe(Offset(10f, 10f), Offset(width - 10f, height - 10f), 200) }
        rule.waitForIdle()
        click("tg:editor:done")
        assertEquals(1, done!!.strokes.size)
        assertTrue(done!!.strokes.single().points.size >= 2)
    }

    @Test fun cancelReturnsNothing() {
        start()
        click("tg:editor:cancel")
        assertTrue(cancelled)
        assertNull(done)
    }
}
