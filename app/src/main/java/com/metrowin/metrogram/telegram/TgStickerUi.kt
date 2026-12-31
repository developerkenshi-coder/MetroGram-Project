package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.rememberDeparture
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A set of stickers: its first stickers (as pictures) and the button that adds it to the account or takes it away. */
@Composable
internal fun StickerSetDialog(set: TgStickerSet, s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var installed by remember { mutableStateOf(set.installed) }
    val stickers by produceState(emptyList<TgSticker>(), set.id) { value = s.content.setStickers(set.id).take(24) }
    DialogFrame(onClose, title = set.title) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroText(pluralStringResource(R.plurals.tg_l21_set_count, set.count, set.count), size = 14.sp, weight = FontWeight.Normal, modifier = Modifier.testTag("tg:set:count"))
            stickers.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) { row.forEach { TgThumb(it.thumb ?: it.file, 64.dp, it.emoji.ifEmpty { "🙂" }) } }
            }
            MetroButton(stringResource(if (installed) R.string.tg_r_set_remove else R.string.tg_r_set_add), Modifier.fillMaxWidth().testTag("tg:set:install"), ButtonRole.Primary) {
                scope.launch { if (s.content.install(set.id, !installed)) installed = !installed }
            }
            MetroButton(stringResource(R.string.tg_l20_done), Modifier.fillMaxWidth().testTag("tg:set:done"), onClick = onClose)
        }
    }
}

/** The sets Telegram features: a touch on a name shows the set, the button adds it or takes it away. */
@Composable
internal fun TrendingSetsDialog(s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var look by remember { mutableStateOf<TgStickerSet?>(null) }
    val sets by produceState<List<TgStickerSet>?>(null, tick) { value = s.content.trending() }
    look?.let { StickerSetDialog(it, s) { look = null; tick++ } }
    DialogFrame(onClose, title = stringResource(R.string.tg_l21_trending)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (sets?.isEmpty() == true) PageNote(stringResource(R.string.tg_no_results), Modifier.testTag("tg:trend:none"))
            sets.orEmpty().forEach { set ->
                Row(Modifier.fillMaxWidth().testTag("tg:trend:row"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TgThumb(set.cover?.thumb ?: set.cover?.file, 40.dp, set.cover?.emoji.orEmpty())
                    MetroText(set.title + " · " + set.count, Modifier.weight(1f).metroPress(onClick = { look = set }).testTag("tg:trend:open"), size = 16.sp, weight = FontWeight.Normal, maxLines = 1)
                    MetroButton(stringResource(if (set.installed) R.string.tg_r_set_remove else R.string.tg_r_set_add), Modifier.testTag("tg:trend:install")) {
                        scope.launch { if (s.content.install(set.id, !set.installed)) tick++ }
                    }
                }
            }
        }
    }
}

/** What Telegram suggests while the box holds one emoji and nothing else: a touch on a sticker sends it. Nothing shows when there is none. */
@Composable
internal fun StickerSuggest(content: TgContent, emoji: String, chatId: Long, onSticker: (TgSticker) -> Unit) {
    val list by produceState(emptyList<TgSticker>(), emoji, chatId) { value = emptyList(); delay(250); value = content.suggested(emoji, chatId) }
    if (list.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp).testTag("tg:suggest"), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        list.forEach { st -> val from = rememberDeparture(); TgThumb(st.thumb ?: st.file, 56.dp, st.emoji.ifEmpty { "🙂" }, from.mark.metroPress(onClick = { from.go("sent"); onSticker(st) }).testTag("tg:suggest:item")) }
    }
}
