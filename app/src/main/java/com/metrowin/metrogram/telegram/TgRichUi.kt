package com.metrowin.metrogram.telegram

import androidx.compose.runtime.DisposableEffect
import com.metrowin.metrogram.ui.chip
import com.metrowin.metrogram.ui.panel
import com.metrowin.metrogram.ui.rememberDeparture
import com.metrowin.metrogram.ui.MarkIcon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.onFocusChanged
import com.metrowin.metrogram.ui.controlShape
import com.metrowin.metrogram.ui.classic
import androidx.compose.foundation.layout.width
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.ImeAction
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The rich contents of the open account (see [TgContent]); null where there is none (a preview). */
/** What a screen reader offers on a message besides its words (answer, forward, delete), built by the conversation. */
internal val LocalTgA11y = compositionLocalOf<((TgBubble) -> List<androidx.compose.ui.semantics.CustomAccessibilityAction>)?> { null }

/** While choosing messages: a long press takes every message from the last one chosen to the one pressed (null when not choosing). */
internal val LocalTgRange = compositionLocalOf<((Long) -> Unit)?> { null }

internal val LocalTgContent = compositionLocalOf<TgContent?> { null }

/** What a touch on a button under a message of a bot does (set by the conversation). */
internal val LocalTgButtons = compositionLocalOf<((TgBubble, TgButton) -> Unit)?> { null }

/** The translations shown under messages, by message number (set by the conversation). */
internal val LocalTgTranslations = compositionLocalOf<Map<Long, String>> { emptyMap() }

/** What a poll asks of the conversation (the dialogs live there, not inside a bubble). */
internal enum class PollCmd { Who, Close }

internal val LocalTgPollCommand = compositionLocalOf<((TgBubble, PollCmd) -> Unit)?> { null }

/** The dialogs of the commands of a poll: the choice of the option whose voters to list, then the voters; or the question before closing it. */
@Composable
internal fun PollCommandDialogs(content: TgContent, cmd: Pair<TgBubble, PollCmd>?, onDone: () -> Unit) {
    var who by remember(cmd) { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val (b, c) = cmd ?: return
    val m = b.media as? TgMedia.Poll ?: return
    if (c == PollCmd.Who) {
        val i = who
        if (i == null) DialogFrame(onDone, title = stringResource(R.string.tg_r_poll_who)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                m.options.forEachIndexed { k, o -> MetroButton(o.text + " · " + o.votes, Modifier.fillMaxWidth().testTag("tg:poll:who:opt")) { who = k } }
            }
        } else VotersDialog(content, b.id, i, m.options.getOrNull(i)?.text.orEmpty(), onDone)
    } else DialogFrame(onDone, title = stringResource(R.string.tg_r_poll_close)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroText(stringResource(R.string.tg_r_poll_close_ask), size = 16.sp, weight = FontWeight.Normal)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_r_poll_close), Modifier.weight(1f).testTag("tg:poll:close:yes"), ButtonRole.Danger) { onDone(); scope.launch { content.stopPoll(b.id) } }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:poll:close:no"), onClick = onDone)
            }
        }
    }
}

/** A button that is on or off: the one on is filled with the accent. */
@Composable
internal fun Toggle(text: String, on: Boolean, tag: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val ink = LocalMetroColors.current.foreground
    val line = if (on) LocalAccent.current else if (classic) ink else ink.copy(alpha = if (com.metrowin.metrogram.ui.Look.contrast) 1f else 0.2f)
    Box(
        modifier.heightIn(min = 48.dp).semantics { selected = on }.metroPress(onClick = onClick).chip(on, LocalAccent.current, line).padding(horizontal = 10.dp, vertical = 8.dp).testTag(tag),
        contentAlignment = Alignment.Center,
    ) { MetroText(text, size = 14.sp, weight = FontWeight.SemiBold, color = if (on) onAccent() else ink, textAlign = TextAlign.Center, maxLines = 2) }
}

// ---- the panel: emoji, stickers, GIFs

/** A tab of the panel: a word, in the accent with a line under it while it is the open one. */
@Composable
private fun PanelTab(text: String, on: Boolean, tag: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accent = LocalAccent.current
    Column(modifier.heightIn(min = 48.dp).metroPress(onClick = onClick).semantics { selected = on }.testTag(tag), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        MetroText(text, size = 18.sp, weight = if (on) FontWeight.SemiBold else FontWeight.Light, color = if (on) accent else LocalMetroColors.current.subtle, maxLines = 1, textAlign = TextAlign.Center)
        Box(Modifier.padding(top = 4.dp).fillMaxWidth(0.6f).height(3.dp).background(if (on) accent else Color.Transparent))
    }
}

/** A round-cornered square of the strip under the tabs (the groups of emoji, the sets of stickers): the open one is filled with the accent. */
@Composable
private fun PanelChip(glyph: String?, on: Boolean, tag: String, content: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val accent = LocalAccent.current
    Box(Modifier.size(48.dp).background(if (on) accent.copy(alpha = 0.35f) else Color.Transparent).metroPress(onClick = onClick).semantics { selected = on }.testTag(tag), contentAlignment = Alignment.Center) {
        if (content != null) content() else MetroText(glyph.orEmpty(), size = 26.sp, weight = FontWeight.Normal, textAlign = TextAlign.Center)
    }
}

/** A picture of a file of Telegram that comes down by itself (it is small) and shows when it is whole; [fallback] stands in until then. */
@Composable
internal fun TgThumb(file: TgFile?, size: Dp, fallback: String, modifier: Modifier = Modifier, video: TgFile? = null) {
    val store = LocalTgStore.current
    var now by remember(file?.id) { mutableStateOf(file) }
    SeenDownload(file, 4)
    LaunchedEffect(file?.id) {
        var cur = file ?: return@LaunchedEffect
        var n = 0
        while (!cur.done && n < 40) {
            delay(500)
            cur = store?.fileNow(cur.id) ?: cur
            now = cur
            n++
        }
    }
    val thumbPath = now?.path?.takeIf { now?.done == true }
    var read by remember(thumbPath) { mutableStateOf(false) }
    val image by produceState(thumbPath?.let { TgBitmaps.cached("$it#256") }, thumbPath) { value = if (thumbPath == null) null else withContext(decoding) { TgBitmaps.file(thumbPath, 256) }; read = thumbPath != null }
    // A GIF with no thumbnail, or one of a kind that cannot be drawn: the GIF itself (a short video) comes down and gives its first picture.
    val wantVideo = video != null && image == null && (file == null || read)
    if (wantVideo) SeenDownload(video, 4)
    val videoPath by produceState<String?>(null, wantVideo, video?.id) {
        if (!wantVideo) return@produceState
        var cur: TgFile = video
        var n = 0
        while (!cur.done && n < 60) { delay(500); cur = store?.fileNow(cur.id) ?: cur; n++ }
        value = cur.path?.takeIf { cur.done }
    }
    val frame by produceState<ImageBitmap?>(null, videoPath) { value = videoPath?.let { p -> withContext(decoding) { videoFrame(p, 256) } } }
    val shown = image ?: frame
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (shown != null) Image(shown, null, Modifier.matchParentSize(), contentScale = ContentScale.Fit) else MetroText(fallback, size = (size.value * 0.5f).sp, weight = FontWeight.Normal, maxLines = 1)
    }
}

/**
 * The panel under the text box: emoji (groups, the last ones used, a search), stickers (the last ones, the favorites, the sets of the person, a search of sets and stickers) and GIFs (the
 * saved ones and a search). Everything a search finds comes from Telegram; the emoji go into the box, the others are sent at a touch. A long touch on a sticker or a GIF keeps it or drops it.
 */
@Composable
internal fun TgPanel(
    content: TgContent, onEmoji: (String) -> Unit, onSticker: (TgSticker) -> Unit, onGif: (TgGif) -> Unit, modifier: Modifier = Modifier, maxHeight: Dp = 380.dp, tools: (@Composable () -> Unit)? = null,
    /** True while the panel wants the room of the box and its buttons (grown, or typing in its search); [onBack] leaves the panel for the keyboard. */
    onBig: (Boolean) -> Unit = {}, onBack: () -> Unit = {},
) {
    var tab by remember { mutableIntStateOf(0) }
    var tall by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    val big = tall || typing
    val rows = if (big) (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.6f).dp else 240.dp
    val report by rememberUpdatedState(onBig)
    LaunchedEffect(big) { report(big) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { report(false) } }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    Column(modifier.fillMaxWidth().onFocusChanged { typing = it.hasFocus }.heightIn(max = maxHeight).panel(controlShape(radius = 20.dp)).padding(horizontal = 12.dp).padding(bottom = 8.dp).testTag("tg:panel"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The grip: up for more rows, down for the few of before. Grown, the box and its buttons are away: the arrow brings them back.
        Box(contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier.fillMaxWidth().height(if (big) 36.dp else 20.dp).pointerInput(Unit) { detectVerticalDragGestures { change, d -> change.consume(); if (d < -4f) tall = true; if (d > 4f) tall = false } }
                .metroPress(onClick = { tall = !tall }).testTag("tg:panel:grip"),
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.width(48.dp).height(4.dp).background(LocalMetroColors.current.subtle)) }
        if (big) {
            val back = stringResource(R.string.tg_l7_key_back)
            Box(Modifier.size(width = 64.dp, height = 36.dp).metroPress(onClick = { focus.clearFocus(); tall = false; onBack() }).semantics { contentDescription = back }.testTag("tg:panel:back"), contentAlignment = Alignment.CenterStart) {
                MarkIcon(com.metrowin.metrogram.ui.Mark.Reply, 24.dp)
            }
        }
        }
        // The tabs are the words of a pivot (the open one in the accent, with a line under it), not four boxes.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            PanelTab(stringResource(R.string.tg_r_emoji), tab == 0, "tg:panel:t0", Modifier.weight(1f)) { tab = 0 }
            PanelTab(stringResource(R.string.tg_r_stickers), tab == 1, "tg:panel:t1", Modifier.weight(1f)) { tab = 1 }
            PanelTab("GIF", tab == 2, "tg:panel:t2", Modifier.weight(1f)) { tab = 2 }
            // The styles, the phrases and the options of the send: one tab here, not a row of their own over the box.
            if (tools != null) PanelTab(stringResource(R.string.tg_c_tools), tab == 3, "tg:panel:t3", Modifier.weight(1f)) { tab = 3 }
        }
        androidx.compose.runtime.CompositionLocalProvider(LocalPanelRows provides rows) {
        when (tab) {
            0 -> EmojiTab(content, onEmoji)
            1 -> StickerTab(content, onSticker)
            2 -> GifTab(content, onGif)
            else -> tools?.invoke()
        }
        }
    }
}

private val EMOJI_NAMES = mapOf(
    "smile" to R.string.tg_wp2_em_smile, "hand" to R.string.tg_wp2_em_hand, "heart" to R.string.tg_wp2_em_heart, "nature" to R.string.tg_wp2_em_nature,
    "food" to R.string.tg_wp2_em_food, "travel" to R.string.tg_wp2_em_travel, "things" to R.string.tg_wp2_em_things, "flag" to R.string.tg_wp2_em_flag,
)

/** How tall the grids of the panel are. */
private val LocalPanelRows = androidx.compose.runtime.compositionLocalOf { 240.dp }

@Composable
private fun EmojiTab(content: TgContent, onEmoji: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    var group by remember { mutableIntStateOf(0) }
    val rich by content.rich.data.collectAsState()
    val hits by produceState(emptyList<String>(), q) {
        value = emptyList()
        if (q.isNotBlank()) { delay(250); value = content.searchEmoji(q) }
    }
    val shown = when {
        q.isNotBlank() -> hits
        group == 0 && rich.recentEmoji.isNotEmpty() -> rich.recentEmoji
        else -> TgEmojiSet.groups[(if (rich.recentEmoji.isEmpty()) group else group - 1).coerceIn(0, TgEmojiSet.groups.lastIndex)].second
    }
    MetroTextField(q, { q = it }, stringResource(R.string.tg_r_emoji_search), Modifier.testTag("tg:panel:q"), action = ImeAction.Search)
    val strip = rememberScrollState()
    if (q.isBlank()) Row(Modifier.fadeEnd(strip).horizontalScroll(strip), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val names = (if (rich.recentEmoji.isNotEmpty()) listOf(R.string.tg_wp2_em_recent) else emptyList()) + TgEmojiSet.groups.map { EMOJI_NAMES.getValue(it.first) }
        names.forEachIndexed { i, name ->
            MetroText(
                stringResource(name), Modifier.metroPress(onClick = { group = i }).semantics { selected = group == i }.padding(horizontal = 6.dp, vertical = 6.dp).testTag("tg:panel:g$i"),
                size = 24.sp, color = LocalMetroColors.current.let { if (group == i) it.foreground else it.subtle }, maxLines = 1,
            )
        }
    }
    if (q.isNotBlank() && hits.isEmpty()) PageNote(stringResource(R.string.tg_no_results), Modifier.testTag("tg:panel:none"))
    LazyVerticalGrid(GridCells.Adaptive(48.dp), Modifier.fillMaxWidth().heightIn(max = LocalPanelRows.current).wholeRows(48.dp).testTag("tg:panel:emoji")) {
        items(shown) { e ->
            Box(Modifier.size(48.dp).metroPress(onClick = { content.rich.usedEmoji(e); onEmoji(e) }).testTag("tg:emoji"), contentAlignment = Alignment.Center) {
                MetroText(e, size = 30.sp, weight = FontWeight.Normal, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun StickerTab(content: TgContent, onSticker: (TgSticker) -> Unit) {
    var q by remember { mutableStateOf("") }
    // -2: the last ones, -1: the favorites, from 0: one of the sets shown.
    var which by remember { mutableIntStateOf(-2) }
    var tick by remember { mutableIntStateOf(0) }
    var held by remember { mutableStateOf<TgSticker?>(null) }
    val scope = rememberCoroutineScope()
    val sets by produceState(emptyList<TgStickerSet>(), q, tick) {
        value = emptyList()
        if (q.isBlank()) value = content.installedSets() else { delay(350); value = content.searchSets(q) }
    }
    val favorites by produceState(emptyList<TgSticker>(), tick) { value = content.favoriteStickers() }
    val list by produceState(emptyList<TgSticker>(), q, which, sets, tick) {
        value = emptyList()
        value = when {
            q.isNotBlank() && which < 0 -> { delay(350); content.searchStickers(q) }
            which == -2 -> content.recentStickers()
            which == -1 -> favorites
            else -> sets.getOrNull(which)?.let { content.setStickers(it.id) }.orEmpty()
        }
    }
    MetroTextField(q, { q = it; which = -2 }, stringResource(R.string.tg_r_sticker_search), Modifier.testTag("tg:panel:q"), action = ImeAction.Search)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (q.isBlank()) {
            PanelChip("🕘", which == -2, "tg:panel:recent") { which = -2 }
            PanelChip("★", which == -1, "tg:panel:fav") { which = -1 }
        }
        // Each set shows its own first sticker, so that they can be told apart.
        sets.forEachIndexed { i, s -> PanelChip(null, which == i, "tg:panel:set", { s.cover?.let { c -> TgThumb(c.thumb ?: c.file, 36.dp, c.emoji.ifEmpty { s.title.take(2) }) } ?: MetroText(s.title.take(3), size = 14.sp, weight = FontWeight.SemiBold, maxLines = 1) }) { which = i } }
    }
    val set = sets.getOrNull(which)
    if (set != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        MetroText(set.title, Modifier.weight(1f), size = 18.sp, weight = FontWeight.SemiBold, maxLines = 1)
        MetroButton(stringResource(if (set.installed) R.string.tg_r_set_remove else R.string.tg_r_set_add), Modifier.testTag("tg:panel:install")) {
            scope.launch { if (content.install(set.id, !set.installed)) tick++ }
        }
    }
    if (list.isEmpty()) PageNote(stringResource(if (which == -1 && q.isBlank()) R.string.tg_r_no_favorites else R.string.tg_no_results), Modifier.testTag("tg:panel:none"))
    LazyVerticalGrid(GridCells.Adaptive(84.dp), Modifier.fillMaxWidth().heightIn(max = LocalPanelRows.current).testTag("tg:panel:stickers")) {
        items(list, key = { it.id }) { s ->
            val from = rememberDeparture()
            Box(from.mark.metroPress(onClick = { from.go("sent"); onSticker(s) }, onLongClick = { held = s }).padding(4.dp).testTag("tg:sticker:item"), contentAlignment = Alignment.Center) { TgThumb(s.thumb ?: s.file, 76.dp, s.emoji.ifEmpty { "🙂" }) }
        }
    }
    held?.let { s ->
        val fav = favorites.any { it.id == s.id }
        DialogFrame({ held = null }, title = s.emoji) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.animated) StickerPreview(s)
                MetroButton(stringResource(if (fav) R.string.tg_r_fav_off else R.string.tg_r_fav_on), Modifier.fillMaxWidth().testTag("tg:sticker:fav"), ButtonRole.Primary) {
                    held = null
                    scope.launch { if (content.favorite(s, !fav)) tick++ }
                }
                MetroButton(stringResource(android.R.string.cancel), Modifier.fillMaxWidth()) { held = null }
            }
        }
    }
}

/** A moving sticker of the panel, big (the grid shows still pictures: dozens of moving ones would cost too much). */
@Composable
private fun StickerPreview(s: TgSticker) {
    Box(Modifier.fillMaxWidth().testTag("tg:sticker:preview"), contentAlignment = Alignment.Center) {
        MovingSticker(s, 160.dp) { TgThumb(s.thumb ?: s.file, 160.dp, s.emoji.ifEmpty { "🙂" }) }
    }
}

@Composable
private fun GifTab(content: TgContent, onGif: (TgGif) -> Unit) {
    var q by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    var held by remember { mutableStateOf<TgGif?>(null) }
    val scope = rememberCoroutineScope()
    val saved by produceState(emptyList<TgGif>(), tick) { value = content.savedGifs() }
    val list by produceState(emptyList<TgGif>(), q, saved) {
        value = emptyList()
        value = if (q.isBlank()) saved else { delay(400); content.searchGifs(q) }
    }
    MetroTextField(q, { q = it }, stringResource(R.string.tg_r_gif_search), Modifier.testTag("tg:panel:q"), action = ImeAction.Search)
    MetroText(stringResource(if (q.isBlank()) R.string.tg_r_gif_saved else R.string.tg_r_gif_found), Modifier.testTag("tg:panel:gifnote"), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
    if (list.isEmpty()) PageNote(stringResource(R.string.tg_no_results), Modifier.testTag("tg:panel:none"))
    // Two columns of wide tiles, each with the shape of its GIF, so that they can be seen.
    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxWidth().heightIn(max = LocalPanelRows.current).testTag("tg:panel:gifs"), state = grid, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(list.distinctBy { it.fileId }, key = { it.fileId }) { g ->
            val from = rememberDeparture()
            Box(from.mark.fillMaxWidth().aspectRatio(if (g.w > 0 && g.h > 0) (g.w.toFloat() / g.h).coerceIn(0.6f, 2.2f) else 1.5f).background(Color.Black.copy(alpha = 0.18f)).metroPress(onClick = { from.go("sent"); onGif(g) }, onLongClick = { held = g }).testTag("tg:gif:item"), contentAlignment = Alignment.Center) {
                TgThumb(g.thumb, 180.dp, "GIF", Modifier.matchParentSize(), video = g.file)
                GifMoves(g, grid, Modifier.matchParentSize())
            }
        }
    }
    held?.let { g ->
        val isSaved = saved.any { it.fileId == g.fileId }
        DialogFrame({ held = null }, title = "GIF") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroButton(stringResource(if (isSaved) R.string.tg_r_gif_drop else R.string.tg_r_gif_keep), Modifier.fillMaxWidth().testTag("tg:gif:keep"), ButtonRole.Primary) {
                    held = null
                    scope.launch { if (if (isSaved) content.removeGif(g.fileId) else content.saveGif(g.fileId)) tick++ }
                }
                MetroButton(stringResource(android.R.string.cancel), Modifier.fillMaxWidth()) { held = null }
            }
        }
    }
}

// ---- bots

/** The buttons a bot put under a message. A callback asks the bot, a link asks the person first (like any link), a mini app asks too; a button of another kind is shown dim and does nothing. */
@Composable
internal fun BotButtons(b: TgBubble, markup: TgMarkup, ink: Color) {
    val press = LocalTgButtons.current
    Column(Modifier.padding(top = 6.dp).testTag("tg:botbuttons"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        markup.rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { btn ->
                    val live = btn.kind != TgBtnKind.Other
                    MetroText(
                        (if (btn.kind == TgBtnKind.Url || btn.kind == TgBtnKind.Login) "↗ " else if (btn.kind == TgBtnKind.WebApp) "▣ " else if (btn.kind == TgBtnKind.Game) "▶ " else "") + btn.text,
                        Modifier.weight(1f).border(1.dp, ink.copy(alpha = if (live) 0.8f else 0.35f), controlShape(radius = 14.dp)).metroPress(enabled = live && press != null, onClick = { press?.invoke(b, btn) }).padding(horizontal = 6.dp, vertical = 8.dp).testTag("tg:botbtn"),
                        size = 14.sp, weight = FontWeight.SemiBold, color = ink.copy(alpha = if (live) 1f else 0.5f), textAlign = TextAlign.Center, maxLines = 2,
                    )
                }
            }
        }
        // A dim button says why it does nothing.
        if (markup.rows.any { row -> row.any { it.kind == TgBtnKind.Other } }) MetroText(stringResource(R.string.tg_bot_unsupported), size = 12.sp, weight = FontWeight.Normal, color = ink.copy(alpha = 0.7f))
    }
}

/** The keyboard a bot asked for, in place of the one of the phone: a touch on a text button sends its words as a message; one of another kind (a phone number, a place) is dim. */
@Composable
internal fun BotKeyboard(markup: TgMarkup, onText: (String) -> Unit, onHide: () -> Unit, onAsk: (TgButton) -> Unit = {}, onWeb: (TgButton) -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).panel(controlShape(radius = 20.dp)).padding(6.dp).testTag("tg:botkeyboard"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (markup.rows.any { row -> row.any { it.kind == TgBtnKind.Other } }) PageNote(stringResource(R.string.tg_bot_unsupported))
        markup.rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { btn ->
                    val live = btn.kind == TgBtnKind.Text || btn.kind == TgBtnKind.Ask || btn.kind == TgBtnKind.WebApp
                    MetroText(
                        btn.text, Modifier.weight(1f).border(2.dp, LocalMetroColors.current.foreground.copy(alpha = if (live) 1f else 0.35f), controlShape(radius = 18.dp)).metroPress(enabled = live, onClick = { if (btn.kind == TgBtnKind.WebApp) onWeb(btn) else if (btn.kind == TgBtnKind.Ask) onAsk(btn) else { onText(btn.text); if (markup.oneTime) onHide() } }).padding(vertical = 10.dp).testTag("tg:botkey"),
                        size = 15.sp, weight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2,
                    )
                }
            }
        }
        MetroText(stringResource(R.string.tg_r_kb_hide), Modifier.metroPress(onClick = onHide).padding(vertical = 6.dp).testTag("tg:botkeyboard:hide"), size = 13.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
    }
}

/** The commands of the bot of this chat, from its menu: a touch puts the command in the box. */
@Composable
internal fun CommandsDialog(content: TgContent, store: TgStore, onPick: (String) -> Unit, onClose: () -> Unit) {
    val list by produceState<List<TgSuggest>?>(null) { value = store.botCommands() }
    DialogFrame(onClose, title = stringResource(R.string.tg_r_commands)) {
        if (list?.isEmpty() == true) PageNote(stringResource(R.string.tg_no_results), Modifier.testTag("tg:commands:none"))
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()).testTag("tg:commands")) {
            list.orEmpty().forEach { c ->
                MetroText(c.shown, Modifier.fillMaxWidth().metroPress(onClick = { onPick(c.insert) }).padding(vertical = 10.dp).testTag("tg:commands:item"), size = 16.sp, weight = FontWeight.Normal)
            }
        }
    }
}

/** What a bot found for `@bot words`: a line each (a kind and the title); a touch sends that result to the chat. The bot is shown by name, so nobody is led to think the person wrote it. */
@Composable
internal fun InlineResults(list: TgInlineList, onPick: (TgInlineHit) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(max = 220.dp).verticalScroll(rememberScrollState()).panel(controlShape(radius = 20.dp)).testTag("tg:inline")) {
        if (list.hits.isEmpty()) PageNote(stringResource(R.string.tg_no_results), Modifier.padding(12.dp).testTag("tg:inline:none"))
        list.hits.forEach { h ->
            Column(Modifier.fillMaxWidth().metroPress(onClick = { onPick(h) }).padding(horizontal = 12.dp, vertical = 8.dp).testTag("tg:inline:hit")) {
                MetroText(h.title.ifBlank { h.kind }, size = 16.sp, weight = FontWeight.SemiBold, maxLines = 1)
                MetroText(listOf(h.kind, h.text).filter { it.isNotBlank() }.joinToString(" · "), size = 12.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 2)
            }
        }
    }
}

/** The question before a mini app of a bot opens: who sees what, and that the page lives apart from the rest of the app. */
@Composable
internal fun WebAskDialog(bot: String, url: String, onOpen: () -> Unit, onClose: () -> Unit) {
    // The menu button of a bot comes as `menu://https://…`: Telegram wants it back as it is, the person and the check see the page.
    val page = url.removePrefix("menu://")
    val host = runCatching { java.net.URI(page).host }.getOrNull().orEmpty()
    DialogFrame(onClose, title = stringResource(R.string.tg_r_app_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val menu = url.isEmpty()
            MetroText(if (menu) stringResource(R.string.tg_r_app_menu_what, bot) else stringResource(R.string.tg_r_app_ask, bot, host), Modifier.testTag("tg:webask:text"), size = 16.sp, weight = FontWeight.Normal)
            PageNote(stringResource(R.string.tg_r_app_risks), Modifier.testTag("tg:webask:risks"))
            // The address Telegram answers with is checked again before the page opens.
            val ok = menu || TgWebGuard.allowed(page)
            if (!ok) MetroText(stringResource(R.string.tg_r_app_unsafe), Modifier.testTag("tg:webask:unsafe"), size = 14.sp, weight = FontWeight.SemiBold, color = com.metrowin.metrogram.ui.Danger)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (ok) MetroButton(stringResource(R.string.tg_r_app_open), Modifier.weight(1f).testTag("tg:webask:open"), ButtonRole.Primary, onClick = onOpen)
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:webask:no"), onClick = onClose)
            }
        }
    }
}

// ---- polls

/** The poll the person makes: the question, two to ten options, anonymous or not, several answers or one, or a quiz with the right answer marked and a few words that explain it. */
@Composable
internal fun PollDialog(channel: Boolean, onSend: (TgPollDraft) -> TgPollProblem?, onClose: () -> Unit, start: List<String> = listOf("", "")) {
    var question by remember { mutableStateOf("") }
    var options by remember { mutableStateOf(start) }
    var anonymous by remember { mutableStateOf(true) }
    var multiple by remember { mutableStateOf(false) }
    var quiz by remember { mutableStateOf(false) }
    var correct by remember { mutableIntStateOf(-1) }
    var explanation by remember { mutableStateOf("") }
    var timer by remember { mutableIntStateOf(0) }
    var revoting by remember { mutableStateOf(true) }
    var shuffle by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<TgPollProblem?>(null) }
    DialogFrame(onClose, title = stringResource(R.string.tg_r_poll_new)) {
        Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroTextField(question, { question = it.take(TgPolls.MAX_QUESTION) }, stringResource(R.string.tg_r_poll_question), Modifier.testTag("tg:poll:new:q"), capital = KeyboardCapitalization.Sentences)
            options.forEachIndexed { i, o ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (quiz) Toggle(if (correct == i) "✓" else "○", correct == i, "tg:poll:new:right$i", Modifier.label(R.string.tg_a11y_correct)) { correct = i }
                    MetroTextField(o, { v -> options = options.toMutableList().also { it[i] = v.take(TgPolls.MAX_OPTION) } }, stringResource(R.string.tg_r_poll_option, i + 1), Modifier.weight(1f).testTag("tg:poll:new:opt$i"), capital = KeyboardCapitalization.Sentences)
                    if (options.size > 2) Toggle("×", false, "tg:poll:new:del$i", Modifier.label(R.string.tg_a11y_remove)) { options = options.filterIndexed { j, _ -> j != i }; correct = if (correct == i) -1 else if (correct > i) correct - 1 else correct }
                }
            }
            if (options.size < TgPolls.MAX_OPTIONS) MetroButton(stringResource(R.string.tg_r_poll_more), Modifier.fillMaxWidth().testTag("tg:poll:new:more")) { options = options + "" }
            // A channel poll is always anonymous: the toggle is not offered there.
            if (!channel) Toggle(stringResource(if (anonymous) R.string.tg_r_poll_anon_on else R.string.tg_r_poll_anon_off), anonymous, "tg:poll:new:anon", Modifier.fillMaxWidth()) { anonymous = !anonymous }
            if (!quiz) Toggle(stringResource(if (multiple) R.string.tg_r_poll_multi_on else R.string.tg_r_poll_multi_off), multiple, "tg:poll:new:multi", Modifier.fillMaxWidth()) { multiple = !multiple }
            Toggle(stringResource(R.string.tg_r_poll_quiz), quiz, "tg:poll:new:quiz", Modifier.fillMaxWidth()) { quiz = !quiz; if (quiz) multiple = false }
            if (quiz) {
                PageNote(stringResource(R.string.tg_r_poll_quiz_note))
                MetroTextField(explanation, { explanation = it.take(TgPolls.MAX_EXPLANATION) }, stringResource(R.string.tg_r_poll_explain), Modifier.testTag("tg:poll:new:why"), capital = KeyboardCapitalization.Sentences)
            }
            if (!quiz) Toggle(stringResource(R.string.tg_l23_revoting), revoting, "tg:poll:new:revote", Modifier.fillMaxWidth()) { revoting = !revoting }
            Toggle(stringResource(R.string.tg_l23_shuffle), shuffle, "tg:poll:new:shuffle", Modifier.fillMaxWidth()) { shuffle = !shuffle }
            MetroText(stringResource(R.string.tg_l23_timer), modifier = Modifier.semantics { heading() }, size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 30, 60, 300, 600).forEach { t -> Toggle(if (t == 0) stringResource(R.string.tg_l23_timer_off) else if (t < 60) "${t}s" else "${t / 60}m", timer == t, "tg:poll:new:timer$t", Modifier.weight(1f)) { timer = t } }
            }
            problem?.let { MetroText(stringResource(when (it) { TgPollProblem.Question -> R.string.tg_r_poll_e_question; TgPollProblem.Options -> R.string.tg_r_poll_e_options; TgPollProblem.Correct -> R.string.tg_r_poll_e_correct }), Modifier.testTag("tg:poll:new:error"), size = 14.sp, weight = FontWeight.SemiBold, color = com.metrowin.metrogram.ui.Danger) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_send), Modifier.weight(1f).testTag("tg:poll:new:send"), ButtonRole.Primary) {
                    val p = onSend(TgPollDraft(question, options, anonymous || channel, multiple, quiz, correct, explanation, timer, revoting, shuffle))
                    if (p == null) onClose() else problem = p
                }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:poll:new:no"), onClick = onClose)
            }
        }
    }
}

/** A list of tasks to make: a title, tasks, and whether others may add to it or tick it. */
@Composable
internal fun ChecklistDialog(onSend: (TgChecklistDraft) -> Boolean, onClose: () -> Unit) {
    var title by remember { mutableStateOf("") }
    var tasks by remember { mutableStateOf(listOf("", "")) }
    var add by remember { mutableStateOf(false) }
    var mark by remember { mutableStateOf(true) }
    var bad by remember { mutableStateOf(false) }
    DialogFrame(onClose, title = stringResource(R.string.tg_l23_check_new)) {
        Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroTextField(title, { title = it.take(TgChecklists.MAX_TITLE) }, stringResource(R.string.tg_l23_check_title), Modifier.testTag("tg:check:new:title"), capital = KeyboardCapitalization.Sentences)
            tasks.forEachIndexed { i, o ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MetroTextField(o, { v -> tasks = tasks.toMutableList().also { it[i] = v.take(TgChecklists.MAX_TASK) } }, stringResource(R.string.tg_l23_check_task, i + 1), Modifier.weight(1f).testTag("tg:check:new:t$i"), capital = KeyboardCapitalization.Sentences)
                    if (tasks.size > 1) Toggle("×", false, "tg:check:new:del$i", Modifier.label(R.string.tg_a11y_remove)) { tasks = tasks.filterIndexed { j, _ -> j != i } }
                }
            }
            if (tasks.size < TgChecklists.MAX_TASKS) MetroButton(stringResource(R.string.tg_l23_check_more), Modifier.fillMaxWidth().testTag("tg:check:new:more")) { tasks = tasks + "" }
            Toggle(stringResource(R.string.tg_l23_check_add), add, "tg:check:new:add", Modifier.fillMaxWidth()) { add = !add }
            Toggle(stringResource(R.string.tg_l23_check_mark), mark, "tg:check:new:mark", Modifier.fillMaxWidth()) { mark = !mark }
            if (bad) MetroText(stringResource(R.string.tg_l23_check_bad), Modifier.testTag("tg:check:new:error"), size = 14.sp, weight = FontWeight.SemiBold, color = com.metrowin.metrogram.ui.Danger)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_send), Modifier.weight(1f).testTag("tg:check:new:send"), ButtonRole.Primary) { if (onSend(TgChecklistDraft(title, tasks, add, mark))) onClose() else bad = true }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:check:new:no"), onClick = onClose)
            }
        }
    }
}

/** The dice Telegram throws by itself: the person picks one, the server decides the number. */
internal val DICE = listOf("🎲", "🎯", "🏀", "⚽", "🎳", "🎰")

@Composable
internal fun DiceDialog(onThrow: (String) -> Unit, onClose: () -> Unit) {
    DialogFrame(onClose, title = stringResource(R.string.tg_l23_dice)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DICE.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { e -> MetroButton(e, Modifier.weight(1f).testTag("tg:dice:$e")) { onThrow(e); onClose() } }
                }
            }
            MetroButton(stringResource(android.R.string.cancel), Modifier.fillMaxWidth().testTag("tg:dice:no"), onClick = onClose)
        }
    }
}

/** Who chose an option of a poll that is not anonymous. */
@Composable
internal fun VotersDialog(content: TgContent, messageId: Long, option: Int, text: String, onClose: () -> Unit) {
    val names by produceState<List<String>?>(null, messageId, option) { value = content.voters(messageId, option) }
    DialogFrame(onClose, title = text) {
        val who = names
        if (who == null) PageNote(stringResource(R.string.tg_r_loading), Modifier.testTag("tg:voters:wait"))
        else if (who.isEmpty()) PageNote(stringResource(R.string.tg_r_poll_nobody), Modifier.testTag("tg:voters:none"))
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()).testTag("tg:voters")) {
            names.orEmpty().forEach { MetroText(it, Modifier.padding(vertical = 6.dp).testTag("tg:voters:name"), size = 17.sp, weight = FontWeight.Normal, maxLines = 1) }
        }
    }
}

// ---- live location

/** How long a live location is shared: the choices Telegram offers (15 minutes, one hour, eight hours). */
val LIVE_CHOICES = listOf(15 * 60, 60 * 60, 8 * 60 * 60)

@Composable
internal fun LiveDialog(place: String, onStart: (Int) -> Unit, onClose: () -> Unit) {
    var choice by remember { mutableIntStateOf(1) }
    DialogFrame(onClose, title = stringResource(R.string.tg_r_live_dialog)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroText(place, Modifier.testTag("tg:live:here"), size = 18.sp, weight = FontWeight.Normal)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(R.string.tg_r_live_15m, R.string.tg_r_live_1h, R.string.tg_r_live_8h).forEachIndexed { i, label -> Toggle(stringResource(label), choice == i, "tg:live:c$i", Modifier.weight(1f)) { choice = i } }
            }
            PageNote(stringResource(R.string.tg_r_live_ask), Modifier.testTag("tg:live:ask"))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_r_live_start), Modifier.weight(1f).testTag("tg:live:go"), ButtonRole.Primary) { onStart(LIVE_CHOICES[choice]) }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:live:no"), onClick = onClose)
            }
        }
    }
}

// ---- reading mode

/**
 * A long text on its own page: the letters, the width of the column and the way of moving (a scroll, or pages that turn with a touch on the side) are the person's and are kept. Nothing
 * of the text is copied anywhere: it is on the screen only.
 */
@Composable
internal fun TgReader(title: String, text: String, rich: TgRich, onClose: () -> Unit) {
    val d by rich.data.collectAsState()
    var page by remember(text, d.readSize, d.readWidth) { mutableIntStateOf(0) }
    val pages = remember(text, d.readSize, d.readWidth) { TgReading.pages(text, TgReading.perPage(d.readSize, d.readWidth)) }
    val size = TgReading.SIZES[d.readSize].sp
    val width = TgReading.WIDTHS[d.readWidth]
    BackHandler(onBack = onClose)
    // Where the reading of a long text was left, kept by the fingerprint of the text (the text itself is not).
    val places = LocalContext.current.getSharedPreferences("tg_read", android.content.Context.MODE_PRIVATE)
    val key = remember(text) { "${text.length}:${text.hashCode()}" }
    val scroll = rememberScrollState(remember(text) { places.getInt(key, 0) })
    DisposableEffect(text) { onDispose { if (TgReading.isLong(text)) places.edit().putInt(key, scroll.value).apply() } }
    val done = if (d.readPaged) (page + 1f) / pages.size.coerceAtLeast(1) else if (scroll.maxValue in 1 until Int.MAX_VALUE) scroll.value.toFloat() / scroll.maxValue else 0f
    Box(Modifier.fillMaxSize().background(LocalMetroColors.current.background).statusBarsPadding().navigationBarsPadding().testTag("tg:reader")) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Toggle("A−", false, "tg:reader:smaller") { rich.setReading(d.readSize - 1, d.readWidth, d.readPaged) }
                Toggle("A+", false, "tg:reader:bigger") { rich.setReading(d.readSize + 1, d.readWidth, d.readPaged) }
                Toggle(stringResource(listOf(R.string.tg_r_read_narrow, R.string.tg_r_read_mid, R.string.tg_r_read_wide)[d.readWidth]), false, "tg:reader:width") { rich.setReading(d.readSize, (d.readWidth + 1) % TgReading.WIDTHS.size, d.readPaged) }
                Toggle(stringResource(R.string.tg_r_read_pages), d.readPaged, "tg:reader:paged") { rich.setReading(d.readSize, d.readWidth, !d.readPaged) }
                Box(Modifier.weight(1f))
                Toggle(stringResource(R.string.tg_r_read_close), false, "tg:reader:close") { onClose() }
            }
            if (TgReading.isLong(text)) {
                Box(Modifier.fillMaxWidth(done.coerceIn(0f, 1f)).height(4.dp).background(LocalAccent.current).testTag("tg:reader:progress"))
                MetroText(stringResource(R.string.tg_ch_minutes, readingMinutes(text)), Modifier.padding(horizontal = 16.dp), size = 13.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
            }
            val column = Modifier.then(if (width == 0) Modifier.fillMaxWidth() else Modifier.widthIn(max = width.dp)).padding(horizontal = 16.dp)
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                if (d.readPaged) {
                    Row(Modifier.fillMaxSize()) {
                        // A touch on the left side goes back a page, on the right side forward.
                        Box(Modifier.weight(1f).fillMaxSize().metroPress(onClick = { page = (page - 1).coerceAtLeast(0) }).testTag("tg:reader:prev"))
                        Box(Modifier.weight(3f).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            Column(column.verticalScroll(rememberScrollState())) {
                                if (title.isNotBlank()) MetroText(title, size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
                                MetroText(pages.getOrElse(page) { "" }, Modifier.testTag("tg:reader:text"), size = size, weight = FontWeight.Normal, lineHeight = size * 1.45f)
                            }
                        }
                        Box(Modifier.weight(1f).fillMaxSize().metroPress(onClick = { page = (page + 1).coerceAtMost((pages.size - 1).coerceAtLeast(0)) }).testTag("tg:reader:next"))
                    }
                } else {
                    Column(column.verticalScroll(scroll)) {
                        if (title.isNotBlank()) MetroText(title, size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
                        MetroText(text, Modifier.testTag("tg:reader:text"), size = size, weight = FontWeight.Normal, lineHeight = size * 1.45f)
                    }
                }
            }
            if (d.readPaged) MetroText("‹  ${page + 1} / ${pages.size.coerceAtLeast(1)}  ›", Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("tg:reader:count"), size = 14.sp, weight = FontWeight.SemiBold, color = LocalMetroColors.current.subtle, textAlign = TextAlign.Center)
        }
    }
}

/** The translation shown under a message, with the language it is in and a way to hide it. */
@Composable
internal fun TranslatedLine(text: String, language: String, ink: Color, faint: Color) {
    Column(Modifier.padding(top = 4.dp).testTag("tg:translated")) {
        MetroText(stringResource(R.string.tg_r_tr_label, TgLanguages.name(language)), size = 11.sp, weight = FontWeight.SemiBold, color = faint, maxLines = 1)
        MetroText(text, size = 16.sp, weight = FontWeight.Normal, color = ink, modifier = Modifier.testTag("tg:translated:text"))
    }
}


/** Fades the right end of a strip that goes on beyond the screen. */
private fun Modifier.fadeEnd(state: androidx.compose.foundation.ScrollState): Modifier = graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    if (state.canScrollForward) drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - 32.dp.toPx(), endX = size.width), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
}

/** No row cut in half: the height is a whole number of rows of [row]. */
private fun Modifier.wholeRows(row: Dp): Modifier = layout { measurable, constraints ->
    val one = row.roundToPx()
    val most = if (constraints.hasBoundedHeight) (constraints.maxHeight / one).coerceAtLeast(1) * one else constraints.maxHeight
    val placeable = measurable.measure(constraints.copy(maxHeight = most, minHeight = constraints.minHeight.coerceAtMost(most)))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** The GIF itself over its still picture; a small one comes down by itself, like the stickers of the panel. */
@Composable
private fun GifMoves(g: TgGif, grid: androidx.compose.foundation.lazy.grid.LazyGridState, modifier: Modifier) {
    if (com.metrowin.metrogram.ui.LocalReduceMotion.current) return
    val store = LocalTgStore.current
    var now by remember(g.fileId) { mutableStateOf(g.file) }
    if (now.size in 1..GIF_BY_ITSELF) SeenDownload(now, 2)
    LaunchedEffect(g.fileId) {
        if (!now.done && now.size in 1..GIF_BY_ITSELF) {
            var n = 0
            while (!now.done && n++ < 40) { delay(500); now = store?.fileNow(now.id) ?: now }
        }
    }
    // Making a player costs the frame: only a tile still there once the grid stops gets one, and keeps it.
    var still by remember(g.fileId) { mutableStateOf(false) }
    LaunchedEffect(g.fileId) { androidx.compose.runtime.snapshotFlow { grid.isScrollInProgress }.collect { moving -> if (!moving && !still) { delay(150); if (!grid.isScrollInProgress) still = true } } }
    if (still) now.path?.takeIf { now.done }?.let { InlineVideo(it, modifier) }
}

private const val GIF_BY_ITSELF = 1_000_000L
