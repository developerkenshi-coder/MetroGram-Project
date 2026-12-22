package com.metrowin.metrogram.telegram

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.heading
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.Look
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroAccents
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalResources

/** What is drawn behind the bubbles for [bg]: nothing (the page), a faint tint, or the picture of the person under a veil of the page colour so that the text stays readable. */
@Composable
internal fun ChatBackdrop(bg: TgBg, modifier: Modifier = Modifier) {
    val colors = LocalMetroColors.current
    val tint = bg.tint(colors.background, LocalAccent.current)
    if (tint != null) Box(modifier.background(tint).testTag("tg:bg:tint"))
    else if (bg.kind == TgBgKind.Picture) {
        val context = LocalContext.current
        val picture by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, TgLook.pictureVersion) { value = withContext(Dispatchers.IO) { TgLook.picture(context)?.asImageBitmap() } }
        Box(modifier.testTag("tg:bg:picture")) {
            picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Box(Modifier.fillMaxSize().background(colors.background.copy(alpha = VEIL)))
        }
    }
}

/** How much of the page colour covers the picture: enough that the ink of the theme keeps at least 4.5 to 1 over any picture. */
internal const val VEIL = 0.72f

/** The background chosen for [chat] (its own, or the general one). */
@Composable
internal fun rememberBackground(chat: Long, local: TgLocal): TgBg {
    val data by local.data.collectAsState()
    return data.chatBg[chat]?.let { TgBg.decode(it) } ?: TgLook.background
}

/** The choice of a background: its kind, the colour for [TgBgKind.Solid], the picture. [onPick] gets what was chosen; [general] adds the choice "like the other chats" (for one chat). */
@Composable
internal fun BackgroundChooser(current: TgBg?, tag: String, general: Boolean, onPick: (TgBg?) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { if (TgLook.savePicture(context, uri)) onPick(TgBg(TgBgKind.Picture)) else Toast.makeText(context, R.string.tg_l7_bg_bad, Toast.LENGTH_SHORT).show() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (general) Toggle(stringResource(R.string.tg_l7_bg_general), current == null, "$tag:general", Modifier.weight(1f)) { onPick(null) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(TgBgKind.Theme to R.string.tg_l7_bg_theme, TgBgKind.Accent to R.string.tg_l7_bg_accent, TgBgKind.Solid to R.string.tg_l7_bg_solid, TgBgKind.Picture to R.string.tg_l7_bg_picture).forEach { (kind, label) ->
                Toggle(stringResource(label), current?.kind == kind, "$tag:${kind.name}", Modifier.weight(1f)) {
                    when (kind) {
                        TgBgKind.Solid -> onPick(TgBg(kind, current?.takeIf { it.kind == kind }?.color ?: 0))
                        TgBgKind.Picture -> if (TgLook.hasPicture(context)) onPick(TgBg(kind)) else pick.launch("image/*")
                        else -> onPick(TgBg(kind))
                    }
                }
            }
        }
        if (current?.kind == TgBgKind.Solid) {
            val names = (1..MetroAccents.size).map { stringResource(R.string.tg_l7_bg_colour_desc, it) }
            MetroAccents.chunked(7).forEachIndexed { row, colours ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    colours.forEachIndexed { i, c ->
                        val index = row * 7 + i
                        Box(
                            Modifier.weight(1f).height(40.dp).background(c).metroPress(onClick = { onPick(TgBg(TgBgKind.Solid, index)) })
                                .semantics { contentDescription = names[index]; selected = index == current.color }.testTag("$tag:color:$index"),
                            contentAlignment = Alignment.Center,
                        ) { if (index == current.color) Box(Modifier.size(10.dp).background(Color.White)) }
                    }
                }
            }
        }
        if (current?.kind == TgBgKind.Picture) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MetroButton(stringResource(R.string.tg_l7_bg_pick), Modifier.weight(1f).testTag("$tag:pick")) { pick.launch("image/*") }
            MetroButton(stringResource(R.string.tg_l7_bg_remove), Modifier.weight(1f).testTag("$tag:remove"), ButtonRole.Danger) { TgLook.removePicture(context); onPick(TgBg()) }
        }
        // A small sample: the background with a bubble of each side.
        val shown = current ?: TgLook.background
        Box(Modifier.fillMaxWidth().height(110.dp).semantics { contentDescription = resources.getString(R.string.tg_l7_bg_preview) }.testTag("$tag:preview")) {
            ChatBackdrop(shown, Modifier.fillMaxSize())
            Sample(Modifier.padding(8.dp))
        }
    }
}

/** Two bubbles as the chats draw them, with the text size, corners and emoji of the choices made. */
@Composable
internal fun Sample(modifier: Modifier = Modifier) {
    val colors = LocalMetroColors.current
    val accent = LocalAccent.current
    val size = (16 * TgLook.textScale / 100f).sp
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.widthIn(max = 220.dp).background(colors.surface, com.metrowin.metrogram.ui.BubbleShape(false, TgLook.corners.radius)).padding(horizontal = 12.dp, vertical = 6.dp).padding(bottom = com.metrowin.metrogram.ui.BubbleShape.TAIL)) {
            MetroText(stringResource(R.string.tg_l7_sample_in), size = size, weight = FontWeight.Normal)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(Modifier.widthIn(max = 220.dp).background(accent, com.metrowin.metrogram.ui.BubbleShape(true, TgLook.corners.radius)).padding(horizontal = 12.dp, vertical = 6.dp).padding(bottom = com.metrowin.metrogram.ui.BubbleShape.TAIL)) {
                MetroText(stringResource(R.string.tg_l7_sample_out), size = size, weight = FontWeight.Normal, color = com.metrowin.metrogram.ui.onAccent())
            }
        }
    }
}

/** The dialog of the background of one chat (from the information of the chat). */
@Composable
internal fun ChatBackgroundDialog(d: OrgDialog.Background, local: TgLocal, onClose: () -> Unit) {
    var own by remember { mutableStateOf(local.chatBg(d.id)) }
    DialogFrame(onClose, title = stringResource(R.string.tg_l7_bg_chat)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BackgroundChooser(own, "tg:chatbg", general = true) { bg -> own = bg; local.setChatBg(d.id, bg) }
            MetroButton(stringResource(android.R.string.ok), Modifier.fillMaxWidth().testTag("tg:chatbg:ok"), ButtonRole.Primary, onClick = onClose)
        }
    }
}

/** A line with a name and the switch of Windows Phone, for a choice that is a yes or a no: the left half turns it off, the right half on. */
@Composable
internal fun Switch(label: String, on: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    val colors = LocalMetroColors.current
    val accent = LocalAccent.current
    val at by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, label = "switch")
    val yes = stringResource(R.string.tg_l7_on)
    val no = stringResource(R.string.tg_l7_off)
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MetroText(label, Modifier.weight(1f), size = 16.sp, weight = FontWeight.Normal)
        MetroText(if (on) yes else no, size = 14.sp, weight = FontWeight.Normal, color = colors.subtle, maxLines = 1)
        Box(Modifier.width(72.dp).height(48.dp)) {
            androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
                val h = 24.dp.toPx(); val top = (size.height - h) / 2; val stroke = 2.dp.toPx(); val gap = 3.dp.toPx(); val knob = 12.dp.toPx()
                drawRect(colors.foreground, androidx.compose.ui.geometry.Offset(stroke / 2, top), androidx.compose.ui.geometry.Size(size.width - stroke, h), style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                if (at > 0f) drawRect(accent, androidx.compose.ui.geometry.Offset(gap, top + gap), androidx.compose.ui.geometry.Size((size.width - 2 * gap) * at, h - 2 * gap))
                drawRect(colors.foreground, androidx.compose.ui.geometry.Offset(at * (size.width - knob), top - stroke), androidx.compose.ui.geometry.Size(knob, h + 2 * stroke))
            }
            Row(Modifier.matchParentSize()) {
                Box(Modifier.weight(1f).fillMaxHeight().metroPress(onClick = { onChange(false) }).semantics { contentDescription = "$label, $no"; selected = !on }.testTag("$tag:off"))
                Box(Modifier.weight(1f).fillMaxHeight().metroPress(onClick = { onChange(true) }).semantics { contentDescription = "$label, $yes"; selected = on }.testTag("$tag:on"))
            }
        }
    }
}

@Composable
internal fun Heading(text: String) = MetroText(text, size = 22.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, modifier = Modifier.padding(top = 8.dp).semantics { heading() })

/** The page of the look and the gestures: background, text, corners, emoji, links, transitions, gestures, the keys of a keyboard and the disguise of the app. */
@Composable
internal fun TgLookPage() {
    val context = LocalContext.current
    var disguise by remember { mutableStateOf(TgDisguises.current(TgDisguises.states(context))) }
    var asking by remember { mutableStateOf<TgDisguise?>(null) }
    AccountPage(R.string.tg_l7_title, "tg:look") {
        Heading(stringResource(R.string.tg_l7_bg))
        BackgroundChooser(TgLook.background, "tg:look:bg", general = false) { bg -> TgLook.chooseBackground(context, bg ?: TgBg()) }
        PageNote(stringResource(R.string.tg_l7_bg_note))

        Heading(stringResource(R.string.tg_l7_text))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TgLook.TEXT_SCALES.forEach { p -> Toggle(stringResource(R.string.tg_l7_text_pct, p), TgLook.textScale == p, "tg:look:text:$p", Modifier.weight(1f)) { TgLook.chooseText(context, p) } }
        }
        Heading(stringResource(R.string.tg_l7_corners))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(TgCorners.Square to R.string.tg_l7_corner_square, TgCorners.Soft to R.string.tg_l7_corner_soft, TgCorners.Round to R.string.tg_l7_corner_round).forEach { (c, label) ->
                Toggle(stringResource(label), TgLook.corners == c, "tg:look:corners:${c.name}", Modifier.weight(1f)) { TgLook.chooseCorners(context, c) }
            }
        }
        Heading(stringResource(R.string.tg_l7_avatar))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(50 to R.string.tg_l7_corner_round, 20 to R.string.tg_l7_corner_soft, 0 to R.string.tg_l7_corner_square).forEach { (percent, label) ->
                Toggle(stringResource(label), TgLook.avatar == percent, "tg:look:avatar:$percent", Modifier.weight(1f)) { TgLook.chooseAvatar(context, percent) }
            }
        }
        Switch(stringResource(R.string.tg_l7_grey), com.metrowin.metrogram.ui.Look.grey, "tg:look:grey") { com.metrowin.metrogram.ui.Look.chooseGrey(context, it) }
        Switch(stringResource(R.string.tg_l7_contrast), com.metrowin.metrogram.ui.Look.contrast, "tg:look:contrast") { com.metrowin.metrogram.ui.Look.chooseContrast(context, it) }
        Switch(stringResource(R.string.tg_l7_sysfont), com.metrowin.metrogram.ui.Look.systemFont, "tg:look:sysfont") { com.metrowin.metrogram.ui.Look.chooseSystemFont(context, it) }
        Switch(stringResource(R.string.tg_l7_compact), TgLook.compact, "tg:look:compact") { TgLook.chooseCompact(context, it) }
        Switch(stringResource(R.string.tg_l7_emoji), TgLook.bigEmoji, "tg:look:emoji") { TgLook.chooseBigEmoji(context, it) }
        PageNote(stringResource(R.string.tg_l7_emoji_note))
        Sample(Modifier.testTag("tg:look:sample"))

        Heading(stringResource(R.string.tg_l7_links))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Toggle(stringResource(R.string.tg_l7_links_tab), TgLook.linksInTab, "tg:look:links:tab", Modifier.weight(1f)) { TgLook.chooseLinksInTab(context, true) }
            Toggle(stringResource(R.string.tg_l7_links_browser), !TgLook.linksInTab, "tg:look:links:browser", Modifier.weight(1f)) { TgLook.chooseLinksInTab(context, false) }
        }
        PageNote(stringResource(R.string.tg_l7_links_note))

        Heading(stringResource(R.string.tg_l7_motion))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(Look.TURNSTILE to R.string.tg_l7_motion_turnstile, Look.FLIP to R.string.tg_l7_motion_flip, Look.NO_MOTION to R.string.tg_l7_motion_none).forEach { (style, label) ->
                Toggle(stringResource(label), Look.transition == style, "tg:look:motion:$style", Modifier.weight(1f)) { Look.chooseTransition(context, style) }
            }
        }
        PageNote(stringResource(R.string.tg_l7_motion_note))

        Heading(stringResource(R.string.tg_l7_gestures))
        Switch(stringResource(R.string.tg_l7_g_shake), TgLook.shake, "tg:look:shake") { TgLook.chooseShake(context, it) }
        Switch(stringResource(R.string.tg_l7_g_double), TgLook.doubleTap, "tg:look:double") { TgLook.chooseDoubleTap(context, it) }
        Switch(stringResource(R.string.tg_l26_sounds), TgLook.chatSounds, "tg:look:sounds") { TgLook.chooseChatSounds(context, it) }
        Switch(stringResource(R.string.tg_l26_buzz), TgLook.touchBuzz, "tg:look:buzz") { TgLook.chooseTouchBuzz(context, it) }
        Switch(stringResource(R.string.tg_l7_g_volume), TgLook.volumeScroll, "tg:look:volume") { TgLook.chooseVolumeScroll(context, it) }
        PageNote(stringResource(R.string.tg_l7_g_note))

        Heading(stringResource(R.string.tg_l7_keys))
        Switch(stringResource(R.string.tg_l7_keys_on), TgLook.keyboard, "tg:look:keys") { TgLook.chooseKeyboard(context, it) }
        Column(Modifier.testTag("tg:look:keylist"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            TgShortcut.entries.forEach { k ->
                Row(Modifier.fillMaxWidth()) {
                    MetroText(k.keys, Modifier.widthIn(min = 110.dp), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
                    MetroText(stringResource(shortcutLabel(k)), Modifier.weight(1f), size = 14.sp, weight = FontWeight.Normal)
                }
            }
        }

        Heading(stringResource(R.string.tg_l7_dis))
        MetroText(stringResource(R.string.tg_l7_dis_now, stringResource(disguise.label)), Modifier.testTag("tg:look:disnow"), size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
        TgDisguise.entries.forEach { d ->
            Toggle(stringResource(d.label), disguise == d, "tg:look:dis:${d.name}", Modifier.fillMaxWidth()) { if (d != disguise) asking = d }
        }
        PageNote(stringResource(R.string.tg_l7_dis_note))
    }
    asking?.let { d ->
        DialogFrame({ asking = null }, title = stringResource(R.string.tg_l7_dis_ask_title)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MetroText(stringResource(R.string.tg_l7_dis_ask), Modifier.testTag("tg:look:disask"), size = 14.sp, weight = FontWeight.Normal)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MetroButton(stringResource(R.string.tg_l7_dis_yes), Modifier.weight(1f).testTag("tg:look:disyes"), ButtonRole.Primary) {
                        asking = null
                        TgDisguises.apply(context, d)
                        disguise = TgDisguises.current(TgDisguises.states(context))
                    }
                    MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:look:disno")) { asking = null }
                }
            }
        }
    }
}

internal fun shortcutLabel(k: TgShortcut): Int = when (k) {
    TgShortcut.Back -> R.string.tg_l7_key_back
    TgShortcut.Search -> R.string.tg_l7_key_search
    TgShortcut.New -> R.string.tg_l7_key_new
    TgShortcut.Send -> R.string.tg_l7_key_send
    TgShortcut.Settings -> R.string.tg_l7_key_settings
    TgShortcut.Help -> R.string.tg_l7_key_help
    TgShortcut.ScrollOlder -> R.string.tg_l7_key_older
    TgShortcut.ScrollNewer -> R.string.tg_l7_key_newer
    TgShortcut.EditLast -> R.string.tg_l11_key_edit
}
