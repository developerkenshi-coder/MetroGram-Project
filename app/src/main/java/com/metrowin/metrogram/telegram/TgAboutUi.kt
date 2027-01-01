package com.metrowin.metrogram.telegram

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.Unlocked
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroToast
import com.metrowin.metrogram.ui.MetroType
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@Composable
private fun Words(text: Int) = MetroText(stringResource(text), size = MetroType.Body, weight = FontWeight.Normal, lineHeight = 22.sp)

/** The bug ticket: what to write, then a mail to the author with the log of the app attached (see [TgBugReport]). */
@Composable
internal fun TgBugPage(s: TgSession, network: () -> String = { "?" }) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var description by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    AccountPage(R.string.sec_bug, "tg:bug") {
        Heading(stringResource(R.string.bug_invite_title))
        listOf(R.string.bug_invite_what, R.string.bug_invite_how, R.string.bug_invite_repro).forEach { PageNote(stringResource(it)) }
        MetroTextField(description, { description = it }, stringResource(R.string.bug_field), Modifier.testTag("tg:bug:field"), singleLine = false, capital = KeyboardCapitalization.Sentences)
        MetroButton(stringResource(R.string.bug_send), Modifier.fillMaxWidth().testTag("tg:bug:send"), ButtonRole.Primary, enabled = description.isNotBlank() && !busy) {
            busy = true
            scope.launch {
                // TDLib may be the very thing that hangs: the ticket does not wait for it.
                val report = withTimeoutOrNull(3_000) { TgDiagReport.text(diagInfoOf(s, network())) } ?: "TDLib does not answer"
                val log = withContext(Dispatchers.IO) { TgBugReport.writeLog(context, report) }
                if (log == null) MetroToast.show(context, R.string.bug_log_failed)
                context.startActivity(Intent.createChooser(TgBugReport.mail(description, log), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                busy = false
            }
        }
        PageNote(stringResource(R.string.bug_send_hint))
        PageNote(stringResource(R.string.bug_privacy))
    }
}

/** One project of the author: what it is, where to get it and the pictures that show it. */
private class Project(
    val name: String, val about: Int, val store: Int, val url: String, val pictures: List<Int>,
    /** The height of a thumbnail: a phone screen is tall, a keyboard is a strip. */
    val thumbnail: Int = 220,
    val notes: List<Int> = emptyList(),
)

private const val GITHUB = "https://github.com/developerkenshi-coder/"

private val FREE = listOf(
    Project("MetroGram", R.string.prj_metrogram_about, R.string.prj_github, GITHUB + "MetroGram-Project", listOf(R.drawable.prj_metrogram_1, R.drawable.prj_metrogram_2, R.drawable.prj_metrogram_3, R.drawable.prj_metrogram_4), notes = listOf(R.string.prj_this_app)),
    Project("MetroWin Launcher", R.string.prj_launcher_about, R.string.prj_github, GITHUB + "MetroWinLauncher", listOf(R.drawable.prj_launcher_1, R.drawable.prj_launcher_2, R.drawable.prj_launcher_3, R.drawable.prj_launcher_4, R.drawable.prj_launcher_5, R.drawable.prj_launcher_6)),
    Project("MetroWin Keyboard", R.string.prj_keyboard_about, R.string.prj_github, GITHUB + "MetroWin-Keyboard", listOf(R.drawable.prj_keyboard_looks, R.drawable.prj_keyboard_classic, R.drawable.prj_keyboard_glass, R.drawable.prj_keyboard_droid), 110),
)

private val NOT_FREE = listOf(
    Project("SpesaTracker", R.string.prj_spesa_about, R.string.prj_play, "https://play.google.com/store/apps/details?id=com.spesatracker.app", listOf(R.drawable.prj_spesa_1, R.drawable.prj_spesa_2, R.drawable.prj_spesa_3, R.drawable.prj_spesa_4, R.drawable.prj_spesa_5, R.drawable.prj_spesa_6)),
)

/** The projects of the author, free software first, then the one that is not; every picture can be enlarged. */
@Composable
internal fun TgProjectsPage() {
    var viewing by remember { mutableStateOf<Pair<Project, Int>?>(null) }
    AccountPage(R.string.sec_projects, "tg:projects") {
        Heading(stringResource(R.string.prj_foss))
        PageNote(stringResource(R.string.prj_foss_hint))
        FREE.forEach { p -> ProjectCard(p) { viewing = p to it } }
        Heading(stringResource(R.string.prj_nonfoss))
        PageNote(stringResource(R.string.prj_nonfoss_hint))
        NOT_FREE.forEach { p -> ProjectCard(p) { viewing = p to it } }
    }
    viewing?.let { (project, start) -> PictureViewer(project, start) { viewing = null } }
}

@Composable
private fun ProjectCard(project: Project, onPicture: (Int) -> Unit) {
    val context = LocalContext.current
    Column(Modifier.padding(bottom = 12.dp).testTag("tg:projects:${project.name}"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MetroText(project.name, size = 22.sp, color = LocalAccent.current)
        Words(project.about)
        project.notes.forEach { PageNote(stringResource(it)) }
        MetroButton(stringResource(project.store), Modifier.fillMaxWidth().testTag("tg:projects:${project.name}:link")) { openLink(context, project.url) }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(project.pictures) { n, picture ->
                Image(painterResource(picture), "${project.name} ${n + 1}", Modifier.height(project.thumbnail.dp).metroPress(onClick = { onPicture(n) }).testTag("tg:projects:${project.name}:picture:$n"), contentScale = ContentScale.Fit)
            }
        }
    }
}

/** The pictures of a project full screen: swipe for the next, double tap to zoom in and out, drag to move when zoomed, a tap or back to close. */
@Composable
private fun PictureViewer(project: Project, start: Int, onClose: () -> Unit) {
    val pager = rememberPagerState(initialPage = start) { project.pictures.size }
    var zoomed by remember { mutableStateOf(false) }
    Unlocked { Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).testTag("tg:projects:viewer")) {
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed) { page ->
                var offset by remember { mutableStateOf(Offset.Zero) }
                var scale by remember { mutableFloatStateOf(1f) }
                Image(
                    painterResource(project.pictures[page]), "${project.name} ${page + 1}",
                    Modifier.fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { if (!zoomed) onClose() }, onDoubleTap = {
                                zoomed = scale == 1f
                                scale = if (zoomed) 2.5f else 1f
                                offset = Offset.Zero
                            })
                        }
                        .pointerInput(zoomed) { if (zoomed) detectDragGestures { change, amount -> change.consume(); offset += amount } }
                        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                    contentScale = ContentScale.Fit,
                )
            }
            MetroText("${pager.currentPage + 1} / ${project.pictures.size}", Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp), size = MetroType.Body, color = Color.White)
        }
    } }
}

internal const val KOFI_URL = "https://ko-fi.com/kenshi1299"

/** A thank-you from the author: a word, the link to leave a tip for his cat, and who made the app. */
@Composable
internal fun TgTipPage() {
    val context = LocalContext.current
    AccountPage(R.string.sec_tip, "tg:tip") {
        Heading(stringResource(R.string.tip_title))
        Words(R.string.tip_p1)
        MetroButton(stringResource(R.string.tip_button), Modifier.fillMaxWidth().testTag("tg:tip:link"), ButtonRole.Primary) { openLink(context, KOFI_URL) }
        Words(R.string.tip_p2)
        Words(R.string.tip_p3)
        Heading(stringResource(R.string.tip_credits))
        Credit(R.drawable.tip_kenshi, "Kenshi", R.string.tip_kenshi)
        Credit(R.drawable.tip_maty, "Maty", R.string.tip_maty)
    }
}

/** A person (or a cat) in the thanks: a photo of them, the name, and what they did. */
@Composable
private fun Credit(photo: Int, name: String, role: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Image(painterResource(photo), name, Modifier.size(104.dp), contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MetroText(name, size = 22.sp, color = LocalAccent.current)
            PageNote(stringResource(role))
        }
    }
}

/** When the invitation to follow the author on Ko-fi is shown: once, at the first start after an update, or 48 hours after a fresh install. */
internal object KofiBanner {
    const val WAIT_MS = 48L * 3_600_000L

    /** Kept apart from [TgTips]: "show the hints again" must not bring this back. */
    private fun prefs(context: Context) = context.getSharedPreferences("kofi", Context.MODE_PRIVATE)

    /** [firstInstall] and [lastUpdate] are the times Android keeps for the package: the same on a fresh install. */
    fun due(seen: Boolean, firstInstall: Long, lastUpdate: Long, now: Long): Boolean = !seen && (lastUpdate - firstInstall > 1_000L || now - firstInstall >= WAIT_MS)

    fun due(context: Context): Boolean {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return due(prefs(context).getBoolean("seen", false), info.firstInstallTime, info.lastUpdateTime, System.currentTimeMillis())
    }

    fun close(context: Context) = prefs(context).edit { putBoolean("seen", true) }
}

/** The invitation itself. It counts as seen only when it is closed, so nothing that ends the app first can lose it. */
@Composable
internal fun KofiDialog() {
    val context = LocalContext.current
    var show by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { if (KofiBanner.due(context)) show = true }
    if (!show) return
    fun done() { KofiBanner.close(context); show = false }
    DialogFrame(::done, Modifier.testTag("tg:kofi"), stringResource(R.string.kofi_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(painterResource(R.drawable.ic_kofi), null, Modifier.size(72.dp).align(Alignment.CenterHorizontally))
            PageNote(stringResource(R.string.kofi_text))
            MetroButton(stringResource(R.string.kofi_open), Modifier.fillMaxWidth().testTag("tg:kofi:open"), ButtonRole.Primary) { done(); openLink(context, KOFI_URL) }
            MetroButton(stringResource(R.string.kofi_close), Modifier.fillMaxWidth().testTag("tg:kofi:close"), onClick = ::done)
        }
    }
}
