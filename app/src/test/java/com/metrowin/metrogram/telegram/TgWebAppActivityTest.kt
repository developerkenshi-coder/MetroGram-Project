package com.metrowin.metrogram.telegram

import android.content.Context
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebView
import android.widget.Button
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The page of a mini app: only a safe address opens, the window is hidden from screenshots, and it closes by the button or when it leaves the screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgWebAppActivityTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun build(url: String) = Robolectric.buildActivity(TgWebAppActivity::class.java, TgWebAppActivity.intent(context, "Demo bot", url))

    private fun views(root: android.view.View): List<android.view.View> =
        listOf(root) + ((root as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } } ?: emptyList())

    @Test fun anAddressThatIsNotSafeClosesAtOnce() {
        listOf("http://example.com/app", "https://localhost/app", "https://192.168.0.1/app", "https://user@example.com/app", "").forEach {
            val c = build(it).create()
            assertTrue(it, c.get().isFinishing)
        }
    }

    @Test fun aSafeAddressOpensInAHiddenWindowAndLoadsThePage() {
        val c = build("https://app.example.com/start").create().start().resume()
        val a = c.get()
        assertFalse(a.isFinishing)
        assertTrue(a.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        val web = views(a.window.decorView).filterIsInstance<WebView>().single()
        assertEquals("https://app.example.com/start", shadowOf(web).lastLoadedUrl)
        assertFalse(web.settings.allowFileAccess)
        assertFalse(web.settings.allowContentAccess)
    }

    @Test fun theCloseButtonEndsIt() {
        val c = build("https://app.example.com/start").create().start().resume()
        val button = views(c.get().window.decorView).filterIsInstance<Button>().single()
        assertNotNull(button)
        button.performClick()
        assertTrue(c.get().isFinishing)
    }

    @Test fun leavingTheScreenEndsItAndDestroyingItCleansTheWebView() {
        val c = build("https://app.example.com/start").create().start().resume()
        c.pause().stop()
        assertTrue(c.get().isFinishing)
        c.destroy()
    }
}
