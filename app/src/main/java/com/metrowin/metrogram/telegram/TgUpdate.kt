package com.metrowin.metrogram.telegram

import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.metrowin.metrogram.BuildConfig
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroType
import com.metrowin.metrogram.ui.PageNote
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** A release newer than this app: its version, what changed (Markdown) and the APK for this phone with the size and the SHA-256 that GitHub gives for it. */
internal class TgRelease(val version: String, val notes: String, val url: String, val size: Long, val sha256: String)

internal enum class UpdateStep { Idle, Checking, Latest, Found, Loading, Ready, Failed }

/** [release] is null until one is found; [apk] is the checked file, ready for the installer. */
internal data class UpdateState(val step: UpdateStep, val release: TgRelease? = null, val percent: Int = 0, val apk: File? = null)

/**
 * The update of the app, only from the releases of its own repository and only at a touch. HTTPS, the hosts of GitHub alone (checked at each redirect), the size and the SHA-256 of the
 * release, and the package must be this app: Android then refuses whatever is not signed with the same key. The download goes on if the page is closed.
 */
internal class TgUpdates(
    private val scope: CoroutineScope = MainScope(),
    private val installed: String = BuildConfig.VERSION_NAME,
    private val isThisApp: (Context, File) -> Boolean = { c, f -> c.packageManager.getPackageArchiveInfo(f.path, 0)?.packageName == c.packageName },
    private val connect: (URL) -> HttpsURLConnection = { it.openConnection() as HttpsURLConnection },
) {
    var state by mutableStateOf(UpdateState(UpdateStep.Idle))
        private set

    /** Asks GitHub; the answer is the [state]. What is found already, or on its way, stays. */
    fun check() {
        if (state.step == UpdateStep.Checking || state.release != null) return
        state = UpdateState(UpdateStep.Checking)
        scope.launch {
            state = withContext(Dispatchers.IO) { runCatching { newest(open(RELEASES).inputStream.use { it.readBytes().decodeToString() }, installed, Build.SUPPORTED_ABIS.toList()) } }
                .fold({ UpdateState(if (it == null) UpdateStep.Latest else UpdateStep.Found, it) }, { UpdateState(UpdateStep.Failed) })
        }
    }

    /** Downloads the release found and opens the installer of Android, which asks the person; a file that is here already is only opened again. */
    fun install(context: Context) {
        val release = state.release ?: return
        if (state.step == UpdateStep.Loading) return
        state.apk?.takeIf { it.isFile }?.let { openInstaller(context, it); return }
        state = UpdateState(UpdateStep.Loading, release)
        scope.launch {
            val apk = withContext(Dispatchers.IO) {
                val file = TgOut.target(context, "open", "MetroGram-${release.version}.apk")
                file.takeIf { runCatching { download(release, it) && isThisApp(context, it) }.getOrDefault(false) }.also { if (it == null) TgOut.drop(file) }
            }
            state = if (apk == null) UpdateState(UpdateStep.Failed, release) else UpdateState(UpdateStep.Ready, release, 100, apk)
            // With the app out of sight Android opens nothing: the button opens it later.
            if (apk != null) openInstaller(context, apk)
        }
    }

    private fun openInstaller(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, TgOut.authority(context), apk)
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, docMime(apk.name, "")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Blocking. False when the file is not the one of the [release]. */
    private fun download(release: TgRelease, target: File): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        var done = 0L
        open(release.url).inputStream.use { input ->
            target.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    done += n
                    if (done > release.size) return false
                    out.write(buffer, 0, n)
                    digest.update(buffer, 0, n)
                    val percent = (done * 100 / release.size).toInt()
                    if (percent != state.percent) state = state.copy(percent = percent)
                }
            }
        }
        return done == release.size && digest.digest().joinToString("") { "%02x".format(it) } == release.sha256
    }

    /** Blocking. Follows the redirects by hand, so that none leaves GitHub. */
    private fun open(address: String): HttpsURLConnection {
        var url = URL(address)
        repeat(4) {
            if (!allowed(url)) throw IOException("not GitHub")
            val c = connect(url)
            c.instanceFollowRedirects = false
            c.connectTimeout = 20_000
            c.readTimeout = 30_000
            // The one Android sends by itself says the model of the phone.
            c.setRequestProperty("User-Agent", "MetroGram")
            when (val code = c.responseCode) {
                200 -> return c
                301, 302, 303, 307, 308 -> { url = URL(url, c.getHeaderField("Location")); c.disconnect() }
                else -> { c.disconnect(); throw IOException("$code") }
            }
        }
        throw IOException("too many redirects")
    }

    companion object {
        private const val REPO = "/developerkenshi-coder/MetroGram-Project"
        const val RELEASES = "https://api.github.com/repos$REPO/releases"
        private const val FILES = "$REPO/releases/download/"

        /** One for the process: a page that closes does not stop the download. */
        val shared by lazy { TgUpdates() }

        fun allowed(url: URL): Boolean = url.protocol == "https" && url.userInfo == null && url.port == -1 && when (url.host) {
            "api.github.com" -> url.toString() == RELEASES
            "github.com" -> url.path.startsWith(FILES) && ".." !in url.path
            // Where GitHub moves the files of a release, with a signed address.
            "release-assets.githubusercontent.com", "objects.githubusercontent.com" -> true
            else -> false
        }

        /** `v27.1S` and `27.1S` are 27, 1: the letter does not count. */
        private fun numbers(version: String) = Regex("""^v?(\d+(?:\.\d+)*)""").find(version)?.groupValues?.get(1)?.split('.')?.map { it.toLong() }

        fun newer(a: String, b: String): Boolean {
            val x = numbers(a) ?: return false
            val y = numbers(b) ?: return false
            val i = (0 until maxOf(x.size, y.size)).firstOrNull { x.getOrElse(it) { 0L } != y.getOrElse(it) { 0L } } ?: return false
            return x.getOrElse(i) { 0L } > y.getOrElse(i) { 0L }
        }

        /** The release with the highest number that is newer than [installed]. The one GitHub calls "latest" goes by date, so it is not trusted. */
        fun newest(json: String, installed: String, abis: List<String>): TgRelease? {
            val all = JSONArray(json)
            return (0 until all.length()).mapNotNull { runCatching { read(all.getJSONObject(it), abis) }.getOrNull() }.filter { newer(it.version, installed) }
                .reduceOrNull { best, next -> if (newer(next.version, best.version)) next else best }
        }

        /** Null for a draft, a test version, or a release without an APK that can be checked. The small APK of the processor first, then the universal one (the names of scripts/release.sh). */
        private fun read(release: JSONObject, abis: List<String>): TgRelease? {
            if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null
            val version = release.getString("tag_name").removePrefix("v")
            val files = release.getJSONArray("assets").let { a -> (0 until a.length()).map(a::getJSONObject) }
            val file = (abis.map { "MetroGram-$version-$it.apk" } + "MetroGram-$version.apk").firstNotNullOfOrNull { name -> files.firstOrNull { it.getString("name") == name } } ?: return null
            val sha = file.getString("digest").removePrefix("sha256:").lowercase()
            val url = file.getString("browser_download_url")
            if (!sha.matches(Regex("[0-9a-f]{64}")) || file.getLong("size") <= 0 || !allowed(URL(url))) return null
            return TgRelease(version, release.optString("body"), url, file.getLong("size"), sha)
        }

        /** The notes in the language of the person: CHANGELOG.md is in English, with the Italian text folded in a `<details>` after it. */
        fun notes(body: String, language: String): List<String> {
            val text = body.replace("\r\n", "\n")
            val italian = text.substringAfter("</summary>", "").substringBefore("</details>")
            return (if (language == "it" && italian.isNotBlank()) italian else text.substringBefore("<details>"))
                .lines().map { it.trim().replace(Regex("^[-*] "), "• ").replace("**", "").replace("`", "").replace(Regex("""\[([^]]*)]\([^)]*\)"""), "$1") }.filter { it.isNotEmpty() }
        }
    }
}

/** Under the version: the look for a newer one and, when there is, what changes and the button that installs it. */
@Composable
internal fun UpdateSection(updates: TgUpdates = TgUpdates.shared) {
    val context = LocalContext.current
    val now = updates.state
    var open by rememberSaveable { mutableStateOf(false) }
    MetroButton(stringResource(R.string.upd_check), Modifier.fillMaxWidth().testTag("tg:update:check"), enabled = now.step != UpdateStep.Checking) { updates.check(); open = true }
    UpdateLine(now)
    val release = now.release
    if (open && release != null) DialogFrame({ open = false }, Modifier.testTag("tg:update"), stringResource(R.string.upd_title, release.version)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()).testTag("tg:update:notes"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TgUpdates.notes(release.notes, LocalConfiguration.current.locales[0].language).forEach { line ->
                    if (line.startsWith("#")) MetroText(line.trimStart('#', ' '), Modifier.semantics { heading() }, size = MetroType.Body, weight = FontWeight.SemiBold, color = LocalAccent.current)
                    else MetroText(line, size = MetroType.Body, weight = FontWeight.Normal)
                }
            }
            PageNote(stringResource(R.string.upd_hint))
            UpdateLine(now)
            MetroButton(
                if (now.step == UpdateStep.Ready) stringResource(R.string.upd_open) else stringResource(R.string.upd_install, Formatter.formatShortFileSize(context, release.size)),
                Modifier.fillMaxWidth().testTag("tg:update:install"), ButtonRole.Primary, enabled = now.step != UpdateStep.Loading,
            ) { updates.install(context.applicationContext) }
            MetroButton(stringResource(R.string.kofi_close), Modifier.fillMaxWidth().testTag("tg:update:close")) { open = false }
        }
    }
}

@Composable
private fun UpdateLine(now: UpdateState) {
    val text = when (now.step) {
        UpdateStep.Checking -> stringResource(R.string.upd_checking)
        UpdateStep.Latest -> stringResource(R.string.upd_latest)
        UpdateStep.Loading -> stringResource(R.string.upd_loading, now.percent)
        UpdateStep.Failed -> stringResource(R.string.upd_failed)
        else -> return
    }
    // The percent would be read aloud a hundred times.
    PageNote(text, Modifier.semantics { if (now.step != UpdateStep.Loading) liveRegion = LiveRegionMode.Polite }.testTag("tg:update:line"))
}
