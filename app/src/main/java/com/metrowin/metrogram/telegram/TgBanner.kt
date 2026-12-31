package com.metrowin.metrogram.telegram

import kotlin.math.abs
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import com.metrowin.metrogram.ui.controlShape
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.R
import org.drinkless.tdlib.TdApi
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalReduceMotion
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * The toast of Windows Phone inside the app: while a chat is open, a message of another one shows its name and first words at the top for
 * a few seconds; a touch goes there. Muted and archived chats say nothing; a secret chat or the privacy screen says only who.
 */
@Composable
internal fun MessageBanner(store: TgStore, open: () -> Long?, onOpen: (Long) -> Unit) {
    var shown by remember { mutableStateOf<Pair<TgChatRow, String>?>(null) }
    val at by rememberUpdatedState(open)
    var inTopicOf by remember { mutableStateOf(0L) }
    LaunchedEffect(store) {
        store.arrivals.collectLatest { m ->
            val here = at() ?: return@collectLatest
            if (m.chatId == here && store.inTopic(m)) return@collectLatest
            val topic = (m.topicId as? TdApi.MessageTopicForum)?.forumTopicId ?: 0
            // A moment for the list to take the message in.
            delay(150)
            val row = store.main.value.firstOrNull { it.id == m.chatId }?.takeIf { !it.muted && store.local.plus(it.id).let { p -> !p.hidden && !p.locked } } ?: return@collectLatest
            val named = (if (topic == 0) null else (store.callTd(TdApi.GetForumTopic(m.chatId, topic)) as? TdApi.ForumTopic)?.info?.name)?.let { row.copy(title = "${row.title} › $it") } ?: row
            inTopicOf = topic.toLong()
            shown = named to if (TgSafe.privacy || row.kind == TgChatKind.Secret) "" else row.preview.text
        }
    }
    var answering by remember { mutableStateOf<Pair<TgChatRow, String>?>(null) }
    var words by remember { mutableStateOf("") }
    var muting by remember { mutableStateOf<Pair<TgChatRow, String>?>(null) }
    // A timer of its own: a later arrival that shows nothing (a muted chat) used to cancel it, and the banner stayed for ever.
    LaunchedEffect(shown) { if (shown != null) { delay(4000); shown = null } }
    fun gone() { shown = null; answering = null; muting = null }
    // While an answer is written the banner stays on that chat, whatever arrives.
    val (row, text) = muting ?: answering ?: shown ?: return
    val still = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val away = remember(row.id) { Animatable(if (still) 0f else 1f) }
    LaunchedEffect(row.id) { away.animateTo(0f, tween(220)) }
    var dragged by remember(row.id) { mutableStateOf(Offset.Zero) }
    Column(
        Modifier.fillMaxWidth().graphicsLayer { translationY = -away.value * size.height + dragged.y; translationX = dragged.x }
            // A swipe to either side or upwards sends it away.
            .pointerInput(row.id) {
                detectDragGestures(
                    onDragEnd = { if (abs(dragged.x) > 80.dp.toPx() || dragged.y < -32.dp.toPx()) gone(); dragged = Offset.Zero },
                    onDragCancel = { dragged = Offset.Zero },
                ) { change, d -> change.consume(); dragged = Offset(dragged.x + d.x, minOf(dragged.y + d.y, 0f)) }
            }.background(LocalAccent.current, controlShape(radius = 20.dp))
            .metroPress(onClick = { gone(); if (inTopicOf == 0L) onOpen(row.id) else com.metrowin.metrogram.notify.TgOpen.go(row.id, inTopicOf) }, onLongClick = { muting = row to text }).statusBarsPadding().padding(horizontal = 24.dp, vertical = 10.dp).testTag("tg:banner"),
    ) {
        MetroText(row.title, size = 16.sp, weight = FontWeight.SemiBold, color = onAccent(), maxLines = 1)
        if (text.isNotEmpty()) MetroText(text, size = 14.sp, weight = FontWeight.Normal, color = onAccent(), maxLines = 1)
        if (muting != null) {
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(3600, 8 * 3600, TgMute.FOREVER).forEach { sec ->
                    MetroButton(stringResource(muteLabel(sec)), Modifier.weight(1f).testTag("tg:banner:mute:$sec")) { store.mute(row.id, sec); gone() }
                }
            }
            return@Column
        }
        // A quick answer without leaving the chat that is open. A secret chat answers only from inside.
        if (row.kind == TgChatKind.Secret) return@Column
        if (answering == null) MetroText(stringResource(R.string.tg_g_quickreply), Modifier.metroPress(onClick = { words = ""; answering = row to text }).padding(vertical = 8.dp).testTag("tg:banner:reply"), size = 14.sp, weight = FontWeight.SemiBold, color = onAccent())
        else {
            MetroTextField(words, { words = it.take(TgStore.MAX_TEXT) }, stringResource(R.string.tg_g_quickreply), Modifier.padding(top = 6.dp).testTag("tg:banner:field"), capital = KeyboardCapitalization.Sentences)
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_send), Modifier.testTag("tg:banner:send")) {
                    val say = words
                    if (say.isNotBlank()) scope.launch { if (store.sendShared(row.id, say, emptyList())) { answering = null; shown = null } }
                }
                MetroButton(stringResource(android.R.string.cancel), Modifier.testTag("tg:banner:cancel")) { answering = null; shown = null }
            }
        }
    }
}
