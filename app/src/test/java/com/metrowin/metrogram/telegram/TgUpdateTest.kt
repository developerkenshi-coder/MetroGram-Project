package com.metrowin.metrogram.telegram

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The update from the releases on GitHub: which one, from where, and what is never installed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgUpdateTest {
    @get:Rule val rule = createComposeRule()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val apk = ByteArray(200_000) { (it % 251).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    private val files = "https://github.com/developerkenshi-coder/MetroGram-Project/releases/download"
    private val asked = mutableListOf<String>()

    @Before fun clean() { forgetProviders(); File(context.cacheDir, "open").deleteRecursively() }

    private fun file(version: String, abi: String = "", digest: String = "sha256:$sha", url: String = "$files/v$version/MetroGram-$version$abi.apk", size: Int = apk.size) =
        """{"name":"MetroGram-$version$abi.apk","size":$size,"digest":"$digest","browser_download_url":"$url"}"""
    private fun release(version: String, vararg assets: String, more: String = "", body: String = "### New\\n- one") = """{"tag_name":"v$version","body":"$body",$more"assets":[${assets.joinToString()}]}"""
    private fun newest(vararg releases: String, abis: List<String> = listOf("arm64-v8a")) = TgUpdates.newest("[${releases.joinToString()}]", "27.1S", abis)

    private class Reply(url: URL, private val code: Int, private val body: ByteArray, private val location: String?) : HttpsURLConnection(url) {
        override fun getResponseCode() = code
        override fun getInputStream(): InputStream = ByteArrayInputStream(body)
        override fun getHeaderField(name: String?) = if (name == "Location") location else null
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getCipherSuite() = ""
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
    }

    /** GitHub made up: the list of releases, then the file after a redirect to [moved]. */
    private fun updates(json: String, sent: ByteArray = apk, moved: String = "https://release-assets.githubusercontent.com/x?sig=1", code: Int = 200, ours: Boolean = true) =
        TgUpdates(CoroutineScope(Dispatchers.Unconfined), installed = "27.1S", isThisApp = { _, _ -> ours }) { url ->
            asked += url.toString()
            when (url.host) {
                "api.github.com" -> Reply(url, code, json.toByteArray(), null)
                "github.com" -> Reply(url, 302, ByteArray(0), moved)
                else -> Reply(url, 200, sent, null)
            }
        }

    private fun show(u: TgUpdates) = rule.setContent { UpdateSection(u) }
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun exists(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private fun started(): Intent? = shadowOf(context as Application).nextStartedActivity
    private fun left() = File(context.cacheDir, "open").walk().filter { it.isFile }.toList()

    @Test
    fun theVersionsAreComparedByNumber() {
        assertTrue(TgUpdates.newer("27.2S", "27.1S"))
        assertTrue(TgUpdates.newer("27.10S", "27.9S"))
        assertTrue(TgUpdates.newer("27.1.1S", "27.1S"))
        for ((a, b) in listOf("27.1S" to "27.1S", "26.12S" to "27.1S", "27.1" to "27.1.0S", "nightly" to "27.1S")) assertFalse("$a $b", TgUpdates.newer(a, b))
    }

    @Test
    fun theNewestUsableReleaseIsFoundWithTheFileOfThePhone() {
        val found = newest(release("27.2S", file("27.2S")), release("27.10S", file("27.10S"), file("27.10S", "-arm64-v8a")), release("27.3S", file("27.3S")))!!
        assertEquals("27.10S", found.version)
        assertEquals("$files/v27.10S/MetroGram-27.10S-arm64-v8a.apk", found.url)
        assertEquals("$files/v27.10S/MetroGram-27.10S.apk", newest(release("27.10S", file("27.10S"), file("27.10S", "-arm64-v8a")), abis = listOf("riscv64"))!!.url)
        assertNull(newest())
        assertNull(newest(release("27.1S", file("27.1S"))))
        assertNull(newest(release("27.2S", file("27.2S"), more = "\"draft\":true,"), release("27.3S", file("27.3S"), more = "\"prerelease\":true,")))
        // Nothing to check it with, another repository, no APK: as if it were not there, and it hides no other.
        val odd = arrayOf(release("28.1S", file("28.1S", digest = "")), release("28.2S", file("28.2S", url = "https://github.com/other/repo/releases/download/v28.2S/MetroGram-28.2S.apk")), release("28.3S"), "{}")
        assertNull(newest(*odd))
        assertEquals("27.2S", newest(*odd, release("27.2S", file("27.2S")))!!.version)
    }

    @Test
    fun onlyTheRepositoryOfTheAppIsAsked() {
        fun ok(u: String) = TgUpdates.allowed(URL(u))
        assertTrue(ok(TgUpdates.RELEASES))
        assertTrue(ok("$files/v27.2S/MetroGram-27.2S.apk"))
        for (u in listOf(
            "http://api.github.com/repos/developerkenshi-coder/MetroGram-Project/releases", "https://api.github.com/repos/other/repo/releases", "https://github.com/other/repo/releases/download/v1/a.apk",
            "$files/../../../other/repo/releases/download/v1/a.apk", "https://github.com.evil.org/developerkenshi-coder/MetroGram-Project/releases/download/v1/a.apk",
            "https://github.com@evil.org/developerkenshi-coder/MetroGram-Project/releases/download/v1/a.apk", "https://raw.githubusercontent.com/x", "https://evil.org/",
        )) assertFalse(u, ok(u))
    }

    @Test
    fun theNotesAreInTheLanguageOfThePerson() {
        val body = "**First** version\r\n\r\n### Chats\r\n- Uses `a` and [b](https://x.y)\r\n\r\n<details>\r\n<summary><b>Italiano</b></summary>\r\n\r\n### Chat\r\n- Uno\r\n\r\n</details>\r\n"
        assertEquals(listOf("First version", "### Chats", "• Uses a and b"), TgUpdates.notes(body, "de"))
        assertEquals(listOf("### Chat", "• Uno"), TgUpdates.notes(body, "it"))
        assertEquals(listOf("only English"), TgUpdates.notes("only English", "it"))
        // The real file, as the release workflow cuts it.
        val real = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "CHANGELOG.md") }.first { it.isFile }.readText().substringAfter("\n## ").substringAfter('\n')
        for (l in listOf("en", "it")) assertFalse(l, TgUpdates.notes(real, l).let { n -> n.size < 20 || n.any { '<' in it || "**" in it || it.startsWith("- ") } })
    }

    @Test
    fun aNewVersionShowsWhatChangesAndOpensTheInstaller() {
        show(updates("[${release("27.2S", file("27.2S"))}]"))
        assertFalse(exists("tg:update:line")); assertTrue("nothing is asked before a touch", asked.isEmpty())
        click("tg:update:check")
        rule.waitUntil(10_000) { exists("tg:update:notes") }
        rule.onNode(hasText("• one")).assertExists()
        assertEquals(listOf(TgUpdates.RELEASES), asked)
        click("tg:update:install")
        var i: Intent? = null
        rule.waitUntil(10_000) { i = i ?: started(); i != null }
        assertEquals(Intent.ACTION_VIEW, i!!.action)
        assertEquals("application/vnd.android.package-archive", i!!.type)
        assertTrue(i!!.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertTrue(left().single().readBytes().contentEquals(apk))
        // The installer was closed: the file is not downloaded again.
        val before = asked.size
        click("tg:update:install")
        assertEquals(Intent.ACTION_VIEW, started()!!.action)
        assertEquals(before, asked.size)
        click("tg:update:close"); rule.waitUntil(5_000) { !exists("tg:update:notes") }
    }

    private fun refused(u: TgUpdates) {
        show(u); click("tg:update:check"); rule.waitUntil(10_000) { u.state.step == UpdateStep.Found }
        click("tg:update:install"); rule.waitUntil(10_000) { u.state.step == UpdateStep.Failed }
        assertNull(started())
        assertTrue(left().isEmpty())
        assertEquals("the person can try again", "27.2S", u.state.release!!.version)
    }

    private val good = "[" + release("27.2S", file("27.2S")) + "]"
    @Test fun anotherFileOfTheSameSizeIsRefused() = refused(updates(good, sent = apk.copyOf().also { it[9] = 0x55 }))
    @Test fun aLongerFileIsRefused() = refused(updates(good, sent = apk + 1))
    @Test fun aShorterFileIsRefused() = refused(updates(good, sent = apk.copyOf(1_000)))
    @Test fun anotherAppIsRefused() = refused(updates(good, ours = false))
    @Test fun aRedirectOutOfGitHubIsRefused() {
        refused(updates(good, moved = "https://evil.org/a.apk"))
        assertFalse(asked.any { "evil" in it })
    }

    private fun nothingToShow(u: TgUpdates, end: UpdateStep) {
        show(u); click("tg:update:check")
        rule.waitUntil(10_000) { u.state.step == end }
        rule.onNodeWithTag("tg:update:check").assertIsEnabled()
        assertFalse(exists("tg:update:notes"))
    }

    @Test fun noReleaseIsNoError() = nothingToShow(updates("[]"), UpdateStep.Latest)
    @Test fun noAnswerIsAnError() = nothingToShow(updates("{}", code = 403), UpdateStep.Failed)
}
