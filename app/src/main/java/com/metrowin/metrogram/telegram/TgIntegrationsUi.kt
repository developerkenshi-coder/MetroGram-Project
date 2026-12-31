package com.metrowin.metrogram.telegram

import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.notify.SharePrefs
import com.metrowin.metrogram.notify.TgWidget
import com.metrowin.metrogram.notify.WidgetOptions
import com.metrowin.metrogram.notify.WidgetPrefs
import com.metrowin.metrogram.notify.TileOptions
import com.metrowin.metrogram.notify.TilePrefs
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote

/** What MetroGram offers to the launcher and to other apps: the tile on the Start screen (idea 51), and later the widget, the quick settings tile and sharing into the app. */
@Composable
internal fun TgIntegrationsPage(s: TgSession) {
    val context = LocalContext.current
    val options by TilePrefs.flow(context).collectAsState()
    val rows by s.store.main.collectAsState()
    var picking by remember { mutableStateOf(false) }
    fun change(o: TileOptions) = TilePrefs.save(context, o)
    AccountPage(R.string.tg_l10_int_title, "tg:int") {
        PageNote(stringResource(R.string.tg_l10_int_intro))

        // ---- 51: the tile on the Start screen of the launcher
        PageNote(stringResource(R.string.tg_l10_tile_title), Modifier.padding(top = 6.dp))
        PageNote(stringResource(R.string.tg_l10_tile_note))
        if (context.packageManager.resolveContentProvider(com.metrowin.metrogram.notify.TileUnread.AUTHORITY, 0) == null) PageNote(stringResource(R.string.tg_tile_nolauncher), Modifier.testTag("tg:tile:none"))
        val chosen = options.chatId.takeIf { it != 0L }?.let { id -> rows.firstOrNull { it.id == id }?.title ?: s.store.chatOf(id)?.title }
        PageNote(if (options.chatId == 0L) stringResource(R.string.tg_l10_tile_all) else stringResource(R.string.tg_l10_tile_one, chosen.orEmpty()), Modifier.testTag("tg:tile:now"))
        MetroButton(stringResource(R.string.tg_l10_tile_all_btn), Modifier.fillMaxWidth().testTag("tg:tile:all")) { change(options.copy(chatId = 0)); picking = false }
        MetroButton(stringResource(R.string.tg_l10_tile_pick), Modifier.fillMaxWidth().testTag("tg:tile:pick")) { picking = !picking }
        if (picking) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rows.take(40).forEach { r ->
                MetroButton(r.title.ifBlank { r.id.toString() }, Modifier.fillMaxWidth().testTag("tg:tile:chat:${r.id}")) { change(options.copy(chatId = r.id)); picking = false }
            }
        }
        Toggle(stringResource(R.string.tg_l14_tile_muted), options.withMuted, "tg:tile:muted", Modifier.fillMaxWidth()) { change(options.copy(withMuted = !options.withMuted)) }
        MetroTextField(options.title, { change(options.copy(title = it.take(TilePrefs.MAX_TITLE))) }, stringResource(R.string.tg_l10_tile_name_hint), Modifier.testTag("tg:tile:name"), capital = KeyboardCapitalization.Words)
        if (options.chatId != 0L && chosen != null && options.title != chosen.take(TilePrefs.MAX_TITLE)) {
            MetroButton(stringResource(R.string.tg_l10_tile_name_use), Modifier.fillMaxWidth().testTag("tg:tile:use")) { change(options.copy(title = chosen.take(TilePrefs.MAX_TITLE))) }
        }
        if (options.title.isNotEmpty()) PageNote(stringResource(R.string.tg_l10_tile_name_warn), Modifier.testTag("tg:tile:warn"))

        // ---- 47: share into the app, and Direct Share
        PageNote(stringResource(R.string.tg_l10_share_section), Modifier.padding(top = 6.dp))
        PageNote(stringResource(R.string.tg_l10_share_note))
        val share by SharePrefs.flow(context).collectAsState()
        Toggle(stringResource(R.string.tg_l10_share_direct), share.direct, "tg:int:direct", Modifier.fillMaxWidth()) { SharePrefs.save(context, share.copy(direct = !share.direct)) }
        if (share.direct) {
            PageNote(stringResource(R.string.tg_l10_share_max))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..4).forEach { n -> Choice(n.toString(), share.max == n, "tg:int:max:$n", Modifier.weight(1f)) { SharePrefs.save(context, share.copy(max = n)) } }
            }
            PageNote(stringResource(R.string.tg_l10_share_direct_note), Modifier.testTag("tg:int:direct:note"))
        }

        // ---- 92: the widget of unread chats and the quick settings tile
        PageNote(stringResource(R.string.tg_l10_widget_section), Modifier.padding(top = 6.dp))
        PageNote(stringResource(R.string.tg_l10_widget_note))
        val widget by WidgetPrefs.flow(context).collectAsState()
        Toggle(stringResource(R.string.tg_l10_widget_names), widget.names, "tg:int:wnames", Modifier.fillMaxWidth()) { WidgetPrefs.save(context, WidgetOptions(!widget.names)); TgWidget.refresh(context) }
        PageNote(stringResource(R.string.tg_l10_qs_note), Modifier.testTag("tg:int:qs:note"))
    }
}
