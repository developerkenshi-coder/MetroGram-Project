package com.metrowin.metrogram.telegram

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.Look
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroColors
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroToast
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.attPalette
import com.metrowin.metrogram.ui.parseAttheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The preview of a theme that waits for a yes, over whatever page is open. */
@Composable
internal fun ThemeAsk() {
    val (name, bytes) = TgThemes.asked ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Null while it is read; an empty pair when it is not a theme.
    val read by produceState<Result<com.metrowin.metrogram.ui.AttPalette?>?>(null, bytes) { value = withContext(Dispatchers.Default) { runCatching { parseAttheme(bytes)?.let(::attPalette) } } }
    val result = read ?: return
    val palette = result.getOrNull()
    val close = { TgThemes.asked = null }
    DialogFrame(close, title = stringResource(R.string.tg_theme_file_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroText(name, size = 18.sp, weight = FontWeight.SemiBold, maxLines = 2)
            if (palette == null) PageNote(stringResource(R.string.tg_theme_bad), Modifier.testTag("tg:att:bad"))
            else CompositionLocalProvider(
                LocalMetroColors provides MetroColors(palette.dark, palette.background, palette.foreground, palette.subtle, palette.surface, palette),
                LocalAccent provides palette.accent,
            ) {
                Column(Modifier.fillMaxWidth().background(palette.wallTop ?: palette.background).padding(10.dp).testTag("tg:att:preview"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.fillMaxWidth().background(palette.background).padding(8.dp)) {
                        MetroText(name, size = 16.sp, weight = FontWeight.SemiBold, maxLines = 1)
                        MetroText(stringResource(R.string.tg_l7_sample_in), size = 14.sp, color = palette.subtle, maxLines = 1)
                    }
                    Sample()
                    Box(Modifier.fillMaxWidth().height(8.dp).background(palette.accent))
                }
            }
            if (palette != null) MetroButton(stringResource(R.string.tg_theme_apply), Modifier.fillMaxWidth().testTag("tg:att:apply"), ButtonRole.Primary) {
                scope.launch {
                    if (!withContext(Dispatchers.IO) { TgThemes.install(context, name, bytes) }) MetroToast.show(context, R.string.tg_theme_bad)
                    close()
                }
            }
            MetroButton(stringResource(android.R.string.cancel), Modifier.fillMaxWidth().testTag("tg:att:cancel")) { close() }
        }
    }
}

/** In the settings of the look: a theme from a file, the installed ones, and the way back to the colours of the app. */
@Composable
internal fun ThemeFiles() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var changed by remember { mutableIntStateOf(0) }
    val installed by produceState(emptyList<String>(), Look.attName, changed) { value = withContext(Dispatchers.IO) { TgThemes.list(context) } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val found = withContext(Dispatchers.IO) {
                val bytes = TgThemes.read(context, uri) ?: return@withContext null
                val name = runCatching { context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } }.getOrNull()
                name.orEmpty() to bytes
            }
            if (found == null) MetroToast.show(context, R.string.tg_theme_bad) else TgThemes.ask(found.first, found.second)
        }
    }
    Heading(stringResource(R.string.tg_theme_file_title))
    installed.forEach { name ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            MetroButton(name, Modifier.weight(1f).testTag("tg:att:use:$name"), if (Look.attName == name) ButtonRole.Primary else ButtonRole.Normal) {
                scope.launch { if (!withContext(Dispatchers.IO) { TgThemes.apply(context, name) }) MetroToast.show(context, R.string.tg_theme_bad) }
            }
            MetroButton(stringResource(R.string.tg_theme_remove), Modifier.testTag("tg:att:remove:$name")) {
                scope.launch { withContext(Dispatchers.IO) { TgThemes.remove(context, name) }; changed++ }
            }
        }
    }
    MetroButton(stringResource(R.string.tg_theme_choose), Modifier.fillMaxWidth().testTag("tg:att:choose")) { pick.launch(arrayOf("*/*")) }
    if (Look.att != null) MetroButton(stringResource(R.string.tg_theme_back), Modifier.fillMaxWidth().testTag("tg:att:back")) { Look.clearAtt(context) }
}
