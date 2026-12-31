package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.controlShape
import androidx.compose.ui.draw.clip
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.LocalReduceMotion
import com.metrowin.metrogram.ui.Mark
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Four across on a phone, more where there is room, so that a tile keeps the size of a tile. */
private fun columnsFor(width: Dp) = ((width + GAP) / (88.dp + GAP)).toInt().coerceIn(4, 8)
private val GAP = 8.dp
private const val FLIP_MS = 6000L

/** One block of the grid: a chat, or a folder that holds several. */
private class Block(val rows: List<TgChatRow>, val folder: String?) {
    val key: Any get() = folder ?: rows.first().id
}

/**
 * The pinned chats as the tiles of a start screen: three sizes, groups with a name, folders that open in place. A long touch starts
 * the arranging (size, place, group); [onList] is the round arrow that goes to the list of the chats.
 */
@Composable
internal fun ChatTiles(rows: List<TgChatRow>, s: TgSession, onOpen: (Long) -> Unit, onList: () -> Unit) {
    val data by s.store.local.data.collectAsState()
    val layout = data.more.tiles
    var moving by rememberSaveable { mutableStateOf(0L) }
    var opened by rememberSaveable { mutableStateOf("") }
    BackHandler(enabled = moving != 0L) { moving = 0L }
    fun change(f: (TgTileLayout) -> TgTileLayout) = s.store.local.more { it.copy(tiles = f(it.tiles)) }
    val byId = rows.associateBy { it.id }
    val sorted = layout.sorted(rows.map { it.id }).mapNotNull(byId::get)
    fun tap(row: TgChatRow) {
        if (moving == 0L) onOpen(row.id) else if (moving != row.id) change { it.moved(rows.map { r -> r.id }, moving, row.id) }
    }
    // One clock for all the tiles that shake while another is being arranged.
    val still = LocalReduceMotion.current
    val shake = if (moving != 0L && !still) rememberInfiniteTransition(label = "arrange").animateFloat(-1f, 1f, infiniteRepeatable(tween(260, easing = LinearEasing), RepeatMode.Reverse), label = "arrange") else null
    val context = LocalContext.current
    val wall by produceState<ImageBitmap?>(null, TgWp.wall.on, TgLook.pictureVersion) {
        value = if (TgWp.wall.on) withContext(Dispatchers.IO) { TgLook.picture(context)?.asImageBitmap() } else null
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("tg:tiles"), verticalArrangement = Arrangement.spacedBy(GAP)) {
        sorted.groupBy { layout.groups[it.id].orEmpty() }.let { groups ->
            val folders = groups.filterKeys { it.isNotEmpty() && it in layout.folders }
            val loose = groups[""].orEmpty().map { Block(listOf(it), null) } + folders.map { Block(it.value, it.key) }
            if (loose.isNotEmpty()) TileGrid(loose, layout, moving, shake, wall, s, ::tap, { moving = it }, onFolder = { opened = if (opened == it) "" else it }, onResize = { id -> change { it.resized(id) } })
            folders[opened]?.let { inside ->
                TileGroup(opened)
                TileGrid(inside.map { Block(listOf(it), null) }, layout, moving, shake, wall, s, ::tap, { moving = it }, onFolder = {}, onResize = { id -> change { it.resized(id) } })
            }
            groups.filterKeys { it.isNotEmpty() && it !in layout.folders }.forEach { (name, members) ->
                key(name) {
                    TileGroup(name)
                    TileGrid(members.map { Block(listOf(it), null) }, layout, moving, shake, wall, s, ::tap, { moving = it }, onFolder = {}, onResize = { id -> change { it.resized(id) } })
                }
            }
        }
        byId[moving]?.let { row ->
            val group = layout.groups[row.id].orEmpty()
            var name by remember(row.id, group) { mutableStateOf(group) }
            Column(Modifier.fillMaxWidth().testTag("tg:tiles:arrange"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                com.metrowin.metrogram.ui.ListPicker(
                    row.title, listOf(R.string.tg_wp2_small, R.string.tg_wp2_medium, R.string.tg_wp2_wide).map { stringResource(it) }, layout.size(row.id).ordinal, "tg:tiles:size",
                ) { i -> change { it.copy(sizes = it.sizes + (row.id to TgTileSize.entries[i])) } }
                MetroTextField(name, { name = it.take(40) }, stringResource(R.string.tg_wp2_group), Modifier.testTag("tg:tiles:group"))
                if (group.isNotEmpty()) Toggle(stringResource(R.string.tg_wp2_folder), group in layout.folders, "tg:tiles:folder", Modifier.fillMaxWidth()) { change { it.copy(folders = if (group in it.folders) it.folders - group else it.folders + group) } }
                MetroButton(stringResource(R.string.tg_wp2_done), Modifier.fillMaxWidth().testTag("tg:tiles:done")) { change { it.grouped(row.id, name.trim()) }; moving = 0L }
            }
        }
        val all = stringResource(R.string.tg_wp2_all_chats)
        Box(
            Modifier.align(Alignment.End).size(48.dp).border(2.25.dp, LocalMetroColors.current.foreground, CircleShape).metroPress(onClick = onList).semantics { contentDescription = all }.testTag("tg:tiles:list"),
            contentAlignment = Alignment.Center,
        ) { MarkIcon(Mark.Down, 22.dp) }
    }
}

@Composable
private fun TileGroup(name: String) {
    MetroText(name, Modifier.padding(top = 8.dp).semantics { heading() }.testTag("tg:tiles:name"), size = 20.sp, maxLines = 1)
}

@Composable
private fun TileGrid(
    blocks: List<Block>, layout: TgTileLayout, moving: Long, shake: State<Float>?, wall: ImageBitmap?, s: TgSession,
    onTap: (TgChatRow) -> Unit, onHold: (Long) -> Unit, onFolder: (String) -> Unit, onResize: (Long) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = columnsFor(maxWidth)
        val cell = (maxWidth - GAP * (columns - 1)) / columns
        val sizes = blocks.map { if (it.folder != null) TgTileSize.Medium else layout.size(it.rows.first().id) }
        val places = packTiles(sizes.map { it.w to it.h }, columns)
        val lines = places.indices.maxOfOrNull { places[it].second + sizes[it].h } ?: 0
        fun across(n: Int): Dp = cell * n + GAP * (n - 1).coerceAtLeast(0)
        Box(Modifier.fillMaxWidth().height(across(lines))) {
            blocks.forEachIndexed { i, block ->
                val size = sizes[i]
                val left = (cell + GAP) * places[i].first
                val top = (cell + GAP) * places[i].second
                val chosen = block.folder == null && block.rows.first().id == moving
                key(block.key) {
                    var at = Modifier.offset(left, top).size(across(size.w), across(size.h)).graphicsLayer {
                        if (moving != 0L && !chosen) { scaleX = 0.9f; scaleY = 0.9f; rotationZ = (shake?.value ?: 0f) * (if (i % 2 == 0) 1f else -1f) }
                    }
                    at = at.clip(controlShape(radius = 24.dp))
                    // With a picture behind the tiles each one is a window on its part of it.
                    at = if (wall == null) at.background(LocalAccent.current) else at.clipToBounds().drawBehind {
                        val width = this@BoxWithConstraints.constraints.maxWidth
                        val k = maxOf(width.toFloat() / wall.width, across(lines).toPx() / wall.height)
                        drawImage(wall, dstOffset = IntOffset(-left.toPx().roundToInt(), -top.toPx().roundToInt()), dstSize = IntSize((wall.width * k).roundToInt(), (wall.height * k).roundToInt()))
                    }
                    if (block.folder != null) FolderTile(block, at) { onFolder(block.folder) }
                    else {
                        val row = block.rows.first()
                        Box(at) {
                            Tile(row, size, wall != null, s, Modifier.fillMaxSize(), onClick = { onTap(row) }, onLong = { onHold(row.id) })
                            if (chosen) {
                                val said = stringResource(R.string.tg_wp2_resize)
                                Box(
                                    Modifier.align(Alignment.BottomEnd).size(48.dp).background(LocalMetroColors.current.background, CircleShape).border(2.dp, LocalMetroColors.current.foreground, CircleShape)
                                        .metroPress(onClick = { onResize(row.id) }).semantics { contentDescription = said }.testTag("tg:tile:resize"),
                                    contentAlignment = Alignment.Center,
                                ) { MarkIcon(Mark.ArrowOut, 20.dp) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A folder: the faces of what is inside, small, and its name. */
@Composable
private fun FolderTile(block: Block, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.metroPress(onClick = onClick).padding(8.dp).testTag("tg:tile:folder"), verticalArrangement = Arrangement.SpaceBetween) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            block.rows.take(6).chunked(3).forEach { line -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { line.forEach { TgAvatar(it.title, 30.dp, face = it.face) } } }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            MetroText(block.folder.orEmpty(), Modifier.weight(1f), size = 13.sp, weight = FontWeight.SemiBold, color = onAccent(), maxLines = 1)
            val unread = block.rows.sumOf { it.unread }
            if (unread > 0) MetroText("$unread", size = 28.sp, color = onAccent(), maxLines = 1)
        }
    }
}

/**
 * One chat. A medium tile turns now and then to the last words; a wide one goes through the face, the face large and the words; a
 * group shows the faces of its people.
 */
@Composable
private fun Tile(row: TgChatRow, size: TgTileSize, windowed: Boolean, s: TgSession, modifier: Modifier, onClick: () -> Unit, onLong: () -> Unit) {
    val still = LocalReduceMotion.current
    val sides = if (size == TgTileSize.Small) 1 else 2
    // The side comes from the clock of the phone, not from when the tile appeared: they all turn together, also after leaving and coming back.
    fun now() = if (still) 0 else ((System.currentTimeMillis() + FLIP_MS / 10) / FLIP_MS % sides).toInt()
    var side by remember(size, still) { mutableIntStateOf(now()) }
    val turn = remember { Animatable(0f) }
    LaunchedEffect(row.id, still, sides) {
        side = now()
        if (still || sides == 1) return@LaunchedEffect
        while (true) {
            delay(FLIP_MS - System.currentTimeMillis() % FLIP_MS)
            turn.animateTo(90f, tween(200))
            side = now()
            turn.snapTo(-90f)
            turn.animateTo(0f, tween(200))
        }
    }
    val members by produceState(emptyList<TgMember>(), row.id, size) {
        value = if (row.kind == TgChatKind.Group && size != TgTileSize.Small) s.info.members(row.id, "", 0).filter { it.face != null }.take(9) else emptyList()
    }
    val text = sides > 1 && side == sides - 1
    val mosaic = members.size >= 4
    // The face alone fills the whole tile, with the large copy of the photo when it is down.
    val face = row.face?.takeIf { !text && !mosaic }
    val small = face?.file?.let { followed(it) }
    val big = face?.big?.let { followed(it) }
    SeenDownload(small, 1)
    SeenDownload(big, 1)
    val photo = rememberFileImage(big?.path?.takeIf { big.done }, 640) ?: rememberFileImage(small?.path?.takeIf { small.done }, 640) ?: rememberMini(face?.mini)
    val dim = windowed || photo != null
    val words = if (dim) Modifier.background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.35f)) else Modifier
    val ink = if (dim) androidx.compose.ui.graphics.Color.White else onAccent()
    Box(modifier.graphicsLayer { rotationX = turn.value; cameraDistance = 12f * density }.metroPress(onClick = onClick, onLongClick = onLong).testTag("tg:tile")) {
        photo?.let { androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
        Box(Modifier.fillMaxSize().padding(8.dp)) {
        if (text) MetroText(lineOf(row.preview.kind, row.preview.text), Modifier.then(words), size = 13.sp, weight = FontWeight.Normal, color = ink, maxLines = 4)
        else if (mosaic) Column(Modifier.align(Alignment.TopStart)) {
            val each = if (size == TgTileSize.Wide) 24.dp else 34.dp
            members.take(if (size == TgTileSize.Wide) 8 else 6).chunked(if (size == TgTileSize.Wide) 8 else 3).forEach { line -> Row { line.forEach { TgAvatar(it.name, each, face = it.face) } } }
        } else if (photo == null) Box(Modifier.align(Alignment.Center)) {
            TgAvatar(row.title, if (size == TgTileSize.Small) 40.dp else 64.dp, face = row.face)
        }
        // As on the start screen: the name at the bottom left, the count large at the bottom right.
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().then(if (size == TgTileSize.Small) Modifier else words), verticalAlignment = Alignment.Bottom) {
            if (size != TgTileSize.Small) MetroText(row.title, Modifier.weight(1f), size = 13.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1) else Box(Modifier.weight(1f))
            if (row.unread > 0) MetroText("${row.unread}", Modifier.padding(start = 4.dp), size = if (size == TgTileSize.Small) 16.sp else 28.sp, color = ink, maxLines = 1)
        }
        }
    }
}
