package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.onAccent
import com.metrowin.metrogram.ui.ThemeStyle
import com.metrowin.metrogram.ui.LocalStyle
import com.metrowin.metrogram.ui.rowCard
import com.metrowin.metrogram.ui.classic
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.blur
import com.metrowin.metrogram.ui.drawMark
import com.metrowin.metrogram.ui.Mark
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.heading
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
internal fun ChatBackdrop(bg: TgBg, modifier: Modifier = Modifier, /** How far the chat has been scrolled, for the picture to move a little behind it. */ scrolled: () -> Float = { 0f }) {
    val colors = LocalMetroColors.current
    val tint = bg.tint(colors.background, LocalAccent.current)
    if (bg.kind == TgBgKind.Theme && colors.att != null) ThemeBackdrop(colors, modifier)
    else if (tint != null) Box(modifier.background(tint).testTag("tg:bg:tint"))
    else if (bg.kind == TgBgKind.Gradient) {
        // Two of the colours, one into the other, faint over the page.
        val top = lerp(colors.background, MetroAccents[(bg.color / 100).coerceIn(MetroAccents.indices)], TgBg.SOLID_TINT)
        val bottom = lerp(colors.background, MetroAccents[(bg.color % 100).coerceIn(MetroAccents.indices)], TgBg.SOLID_TINT)
        Box(modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(top, bottom))).testTag("tg:bg:gradient"))
    } else if (bg.kind == TgBgKind.Pattern) Pattern(bg.color, lerp(colors.background, LocalAccent.current, 0.22f), modifier.testTag("tg:bg:pattern"))
    else if (bg.kind == TgBgKind.Picture) {
        val context = LocalContext.current
        val own = if (bg.color == 1) LocalTgChatId.current else 0L
        val picture by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, TgLook.pictureVersion, own) { value = withContext(Dispatchers.IO) { (if (own != 0L) TgLook.chatPicture(context, own) else TgLook.picture(context))?.asImageBitmap() } }
        Box(modifier.testTag("tg:bg:picture")) {
            picture?.let {
                Image(it, null, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.12f; scaleY = 1.12f; translationY = scrolled().coerceIn(0f, 1f) * size.height * 0.1f - size.height * 0.05f }.blur(TgLook.blur.dp), contentScale = ContentScale.Crop)
            }
            Box(Modifier.fillMaxSize().background(colors.background.copy(alpha = TgLook.veil)))
        }
    }
}

/** The chats of a theme of Telegram: its picture under a veil of the page colour, else its colour or gradient (already checked against the words). */
@Composable
private fun ThemeBackdrop(colors: com.metrowin.metrogram.ui.MetroColors, modifier: Modifier) {
    val att = colors.att ?: return
    val context = LocalContext.current
    val picture by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, com.metrowin.metrogram.ui.Look.attName) { value = withContext(Dispatchers.IO) { TgThemes.wallpaper(context)?.asImageBitmap() } }
    val page = androidx.compose.ui.graphics.Brush.verticalGradient(listOf(att.wallTop ?: att.background, att.wallBottom ?: att.background))
    Box(modifier.background(page).testTag("tg:bg:att")) {
        picture?.let {
            Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(att.background.copy(alpha = VEIL)))
        }
    }
}

/** How much of the page colour covers the picture: enough that the ink of the theme keeps at least 4.5 to 1 over any picture. */
internal const val VEIL = 0.72f

/** The background chosen for [chat] (its own, or the general one). */
@Composable
internal fun rememberBackground(chat: Long, local: TgLocal): TgBg {
    val data by local.data.collectAsState()
    val topic = LocalTgStore.current?.topicOf(chat) as? org.drinkless.tdlib.TdApi.MessageTopicForum
    val own = topic?.let { data.topics[topicKey(chat, it.forumTopicId.toLong())]?.bg }?.takeIf { it.isNotEmpty() }
    return (own ?: data.chatBg[chat])?.let { TgBg.decode(it) } ?: TgLook.background
}

/** The choice of a background: its kind, the colour for [TgBgKind.Solid], the picture. [onPick] gets what was chosen; [general] adds the choice "like the other chats" (for one chat). */
@Composable
internal fun BackgroundChooser(current: TgBg?, tag: String, general: Boolean, onPick: (TgBg?) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { if (TgLook.savePicture(context, uri)) onPick(TgBg(TgBgKind.Picture)) else com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_l7_bg_bad) }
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
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Toggle(stringResource(R.string.tg_bg_pattern), current?.kind == TgBgKind.Pattern, "$tag:Pattern", Modifier.weight(1f)) { onPick(TgBg(TgBgKind.Pattern, current?.takeIf { it.kind == TgBgKind.Pattern }?.color ?: 0)) }
            Toggle(stringResource(R.string.tg_bg_gradient), current?.kind == TgBgKind.Gradient, "$tag:Gradient", Modifier.weight(1f)) { onPick(TgBg(TgBgKind.Gradient, current?.takeIf { it.kind == TgBgKind.Gradient }?.color ?: 413)) }
        }
        if (current?.kind == TgBgKind.Pattern) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (0..2).forEach { i -> Box(Modifier.weight(1f).height(64.dp).border(if (current.color == i) 3.dp else 1.dp, if (current.color == i) LocalAccent.current else LocalMetroColors.current.subtle).metroPress(onClick = { onPick(TgBg(TgBgKind.Pattern, i)) }).testTag("$tag:drawing:$i")) { Pattern(i, LocalAccent.current, Modifier.fillMaxSize()) } }
        }
        // Two rows of colours: the one the shade starts from and the one it ends in.
        if (current?.kind == TgBgKind.Gradient) listOf(true, false).forEach { start ->
            val now = if (start) current.color / 100 else current.color % 100
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MetroAccents.forEachIndexed { i, c -> Box(Modifier.size(36.dp).background(c).metroPress(onClick = { onPick(TgBg(TgBgKind.Gradient, if (start) i * 100 + current.color % 100 else current.color / 100 * 100 + i)) }).testTag("$tag:${if (start) "from" else "to"}:$i"), contentAlignment = Alignment.Center) { if (i == now) Box(Modifier.size(10.dp).background(Color.White)) } }
            }
        }
        if (current?.kind == TgBgKind.Picture) {
            MetroText(stringResource(R.string.tg_veil), size = 14.sp, weight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(VEIL, 0.82f, 0.9f).forEach { v -> Toggle("${(v * 100).toInt()}%", TgLook.veil == v, "$tag:veil:${(v * 100).toInt()}", Modifier.weight(1f)) { TgLook.chooseVeil(context, v) } }
            }
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                MetroText(stringResource(R.string.tg_blur), size = 14.sp, weight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0, 8, 20).forEach { d -> Toggle("$d", TgLook.blur == d, "$tag:blur:$d", Modifier.weight(1f)) { TgLook.chooseBlur(context, d) } }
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
    val att = colors.att
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.widthIn(max = 220.dp).background(att?.inBubble ?: colors.surface, com.metrowin.metrogram.ui.BubbleShape(false, TgLook.corners.radius, style = LocalStyle.current)).padding(horizontal = 12.dp, vertical = 6.dp).padding(bottom = com.metrowin.metrogram.ui.BubbleShape.room())) {
            MetroText(stringResource(R.string.tg_l7_sample_in), size = size, weight = FontWeight.Normal, color = att?.inText ?: colors.foreground)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(Modifier.widthIn(max = 220.dp).background(att?.outBubble ?: accent, com.metrowin.metrogram.ui.BubbleShape(true, TgLook.corners.radius, style = LocalStyle.current)).padding(horizontal = 12.dp, vertical = 6.dp).padding(bottom = com.metrowin.metrogram.ui.BubbleShape.room())) {
                MetroText(stringResource(R.string.tg_l7_sample_out), size = size, weight = FontWeight.Normal, color = att?.outText ?: com.metrowin.metrogram.ui.onAccent())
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
            ChatAccentChooser(d.id)
            MetroButton(stringResource(android.R.string.ok), Modifier.fillMaxWidth().testTag("tg:chatbg:ok"), ButtonRole.Primary, onClick = onClose)
        }
    }
}

/** A line with a name and the switch of Windows Phone, for a choice that is a yes or a no: a tap anywhere on the line, or on either half of the switch, turns it the other way. */
@Composable
internal fun Switch(label: String, on: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    val colors = LocalMetroColors.current
    val accent = LocalAccent.current
    val at by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, label = "switch")
    val yes = stringResource(R.string.tg_l7_on)
    val no = stringResource(R.string.tg_l7_off)
    Row(Modifier.fillMaxWidth().rowCard(first = true, last = true).heightIn(min = 48.dp).metroPress(onClick = { onChange(!on) }, maxTiltDegrees = 3f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MetroText(label, Modifier.weight(1f), size = 16.sp, weight = FontWeight.Normal)
        if (classic) MetroText(if (on) yes else no, size = 14.sp, weight = FontWeight.Normal, color = colors.subtle, maxLines = 1)
        val style = LocalStyle.current
        val onInk = onAccent()
        Box(Modifier.width(72.dp).height(48.dp)) {
            androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
                if (style != ThemeStyle.Classic) {
                    val glass = style == ThemeStyle.Glass
                    val w = (if (glass) 58.dp else 56.dp).toPx(); val h = 32.dp.toPx()
                    val left = size.width - w; val top = (size.height - h) / 2
                    val r = androidx.compose.ui.geometry.CornerRadius(h / 2)
                    drawRoundRect(androidx.compose.ui.graphics.lerp(colors.subtle.copy(alpha = 0.45f), if (glass) androidx.compose.ui.graphics.Color(0xFF34C759) else accent, at), androidx.compose.ui.geometry.Offset(left, top), androidx.compose.ui.geometry.Size(w, h), r)
                    // Glass: a wide white pill. Droid: a dot that grows as it turns on, with a tick.
                    if (glass) {
                        val knob = 34.dp.toPx(); val pad = 2.dp.toPx()
                        drawRoundRect(Color.White, androidx.compose.ui.geometry.Offset(left + pad + at * (w - knob - 2 * pad), top + pad), androidx.compose.ui.geometry.Size(knob, h - 2 * pad), r)
                    } else {
                        val d = (16 + 10 * at).dp.toPx()
                        val c = androidx.compose.ui.geometry.Offset(left + h / 2 + at * (w - h), top + h / 2)
                        drawCircle(if (at > 0.5f) onInk else colors.foreground, d / 2, c)
                        if (at > 0.5f) drawMark(Mark.Check, c, 14.dp.toPx(), accent)
                    }
                    return@Canvas
                }
                val h = 24.dp.toPx(); val top = (size.height - h) / 2; val stroke = 2.dp.toPx(); val gap = 3.dp.toPx(); val knob = 12.dp.toPx()
                drawRect(colors.foreground, androidx.compose.ui.geometry.Offset(stroke / 2, top), androidx.compose.ui.geometry.Size(size.width - stroke, h), style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                if (at > 0f) drawRect(accent, androidx.compose.ui.geometry.Offset(gap, top + gap), androidx.compose.ui.geometry.Size((size.width - 2 * gap) * at, h - 2 * gap))
                drawRect(colors.foreground, androidx.compose.ui.geometry.Offset(at * (size.width - knob), top - stroke), androidx.compose.ui.geometry.Size(knob, h + 2 * stroke))
            }
            Row(Modifier.matchParentSize()) {
                Box(Modifier.weight(1f).fillMaxHeight().metroPress(onClick = { onChange(!on) }).semantics { contentDescription = "$label, $no"; selected = !on }.testTag("$tag:off"))
                Box(Modifier.weight(1f).fillMaxHeight().metroPress(onClick = { onChange(!on) }).semantics { contentDescription = "$label, $yes"; selected = on }.testTag("$tag:on"))
            }
        }
    }
}

@Composable
internal fun Heading(text: String) {
    // A section of Glass is named small and grey, as on iOS; the others in the accent.
    val glass = LocalStyle.current == ThemeStyle.Glass
    MetroText(text, size = if (glass) 15.sp else if (classic) 32.sp else 18.sp, weight = if (classic) FontWeight.Light else FontWeight.SemiBold, color = if (glass) LocalMetroColors.current.subtle else LocalAccent.current, modifier = Modifier.padding(start = if (classic) 0.dp else 12.dp, top = 8.dp).semantics { heading() })
}

/** The page of the look and the gestures: background, text, corners, emoji, links, transitions, gestures, the keys of a keyboard and the disguise of the app. */
@Composable
internal fun TgLookPage() {
    val context = LocalContext.current
    var disguise by remember { mutableStateOf(TgDisguises.current(TgDisguises.states(context))) }
    var asking by remember { mutableStateOf<TgDisguise?>(null) }
    AccountPage(R.string.tg_l7_title, "tg:look") {
        LookSettings()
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
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Toggle(stringResource(R.string.tg_dense_tight), TgLook.compact, "tg:look:dense:0", Modifier.weight(1f)) { TgLook.chooseCompact(context, true); TgLook.chooseWide(context, false) }
            Toggle(stringResource(R.string.tg_dense_normal), !TgLook.compact && !TgLook.wide, "tg:look:dense:1", Modifier.weight(1f)) { TgLook.chooseCompact(context, false); TgLook.chooseWide(context, false) }
            Toggle(stringResource(R.string.tg_dense_wide), TgLook.wide, "tg:look:dense:2", Modifier.weight(1f)) { TgLook.chooseCompact(context, false); TgLook.chooseWide(context, true) }
        }
        Switch(stringResource(R.string.tg_tiles), TgLook.tiles, "tg:look:tiles") { TgLook.chooseTiles(context, it) }
        Switch(stringResource(R.string.tg_look_saved_folders), TgLook.savedEverywhere, "tg:look:savedfolders") { TgLook.chooseSavedEverywhere(context, it) }
        Switch(stringResource(R.string.tg_look_recent), TgLook.recentSearch, "tg:look:recent") { TgLook.chooseRecentSearch(context, it) }
        Switch(stringResource(R.string.tg_look_top), TgLook.topPeople, "tg:look:top") { TgLook.chooseTopPeople(context, it) }
        Switch(stringResource(R.string.tg_u_back_arrow), TgLook.backArrow, "tg:look:back") { TgLook.chooseBackArrow(context, it) }
        Switch(stringResource(R.string.tg_tail), TgLook.tail, "tg:look:tail") { TgLook.chooseTail(context, it) }
        Switch(stringResource(R.string.tg_l7_emoji), TgLook.bigEmoji, "tg:look:emoji") { TgLook.chooseBigEmoji(context, it) }
        PageNote(stringResource(R.string.tg_l7_emoji_note))
        Sample(Modifier.testTag("tg:look:sample"))
        var reset by remember { mutableStateOf(false) }
        MetroButton(stringResource(R.string.tg_u_reset), Modifier.fillMaxWidth().testTag("tg:look:reset")) { reset = true }
        if (reset) ConfirmDialog(stringResource(R.string.tg_u_reset), stringResource(R.string.tg_u_reset_ask), stringResource(R.string.tg_u_reset), "tg:look:reset:ask", { reset = false; TgLook.restore(context) }, { reset = false })

        WpSettings()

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
        PageNote(stringResource(R.string.ui_wp_speed))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(Look.FULL to R.string.ui_wp_speed_full, Look.FAST to R.string.ui_wp_speed_fast, Look.MINIMAL to R.string.ui_wp_speed_minimal).forEach { (speed, label) ->
                Toggle(stringResource(label), Look.speed == speed, "tg:look:speed:$speed", Modifier.weight(1f)) { Look.chooseSpeed(context, speed) }
            }
        }
        Switch(stringResource(R.string.tg_l7_fast), Look.fast, "tg:look:fast") { Look.chooseFast(context, it) }
        PageNote(stringResource(R.string.tg_l7_fast_note))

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
        TgDisguise.entries.filter { it.colour < 0 }.forEach { d ->
            Toggle(stringResource(d.label), disguise == d, "tg:look:dis:${d.name}", Modifier.fillMaxWidth()) { if (d != disguise) asking = d }
        }
        PageNote(stringResource(R.string.tg_l7_dis_note))
        // The same icon in one of the colours of Windows Phone: the cyan is the original one.
        val names = androidx.compose.ui.res.stringArrayResource(R.array.ui_wp_accents).toMutableList().also { it[ICON_CYAN] = it[ICON_CYAN] + " · " + stringResource(R.string.tg_wp2_icon_cyan) }
        com.metrowin.metrogram.ui.ListPicker(
            stringResource(R.string.tg_wp2_icon), names, if (disguise.colour >= 0) disguise.colour else ICON_CYAN, "tg:look:icon", swatch = { com.metrowin.metrogram.ui.MetroAccents[it] },
        ) { i ->
            TgDisguises.apply(context, TgDisguise.entries.firstOrNull { it.colour == i } ?: TgDisguise.Plain)
            disguise = TgDisguises.current(TgDisguises.states(context))
        }
        PageNote(stringResource(R.string.tg_wp2_icon_note))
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

/** The drawings behind a chat, made here: small signs of the app scattered, tiles, or waves. */
@Composable
internal fun Pattern(kind: Int, color: Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier.clipToBounds()) {
        val cell = 72.dp.toPx()
        val across = (size.width / cell).toInt() + 2
        val down = (size.height / cell).toInt() + 2
        val signs = listOf(Mark.Smile, Mark.Camera, Mark.Phone, Mark.Send, Mark.Photo, Mark.Mic, Mark.Place, Mark.Bookmark)
        for (y in 0 until down) for (x in 0 until across) {
            val at = androidx.compose.ui.geometry.Offset(x * cell + if (y % 2 == 0) 0f else cell / 2, y * cell)
            when (kind) {
                0 -> drawMark(signs[(x * 3 + y * 5) % signs.size], at, 26.dp.toPx(), color)
                1 -> { val side = if ((x + y) % 3 == 0) cell * 0.6f else cell * 0.28f; drawRect(color, androidx.compose.ui.geometry.Offset(at.x - side / 2, at.y - side / 2), androidx.compose.ui.geometry.Size(side, side), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx())) }
                else -> drawArc(color, if (x % 2 == 0) 0f else 180f, 180f, false, androidx.compose.ui.geometry.Offset(x * cell / 2 * 2 - cell / 2, at.y), androidx.compose.ui.geometry.Size(cell, cell / 3), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            }
        }
    }
}

/** The page of one chat in its own colour, when it was given one. */
@Composable
internal fun ChatAccent(chat: Long, auto: Boolean = false, content: @Composable () -> Unit) {
    // [auto]: a colour of its own from the chat, so that groups that look alike are told apart.
    val own = TgLook.chatAccents[chat] ?: if (auto) Math.floorMod(chat.hashCode(), MetroAccents.size) else null
    if (own == null) content() else androidx.compose.runtime.CompositionLocalProvider(LocalAccent provides MetroAccents[own], content = content)
}

/** The colours a chat can have; the first tile is the one of the app. */
@Composable
internal fun ChatAccentChooser(chat: Long) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroText(stringResource(R.string.tg_acc_chat), size = 14.sp, weight = FontWeight.SemiBold)
        Toggle(stringResource(R.string.tg_acc_app), TgLook.chatAccents[chat] == null, "tg:chataccent:app", Modifier.fillMaxWidth()) { TgLook.chooseChatAccent(context, chat, null) }
        MetroAccents.chunked(7).forEachIndexed { row, colours ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                colours.forEachIndexed { i, c ->
                    val index = row * 7 + i
                    Box(Modifier.weight(1f).height(36.dp).background(c).metroPress(onClick = { TgLook.chooseChatAccent(context, chat, index) }).testTag("tg:chataccent:$index"), contentAlignment = Alignment.Center) {
                        if (TgLook.chatAccents[chat] == index) Box(Modifier.size(10.dp).background(Color.White))
                    }
                }
            }
        }
    }
}

/** The place of the cyan among the 21 accents: the colour of the icon the app comes with. */
private const val ICON_CYAN = 4
