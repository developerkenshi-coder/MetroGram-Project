package com.metrowin.metrogram.call

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.metrowin.metrogram.ui.Mark
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroToast
import java.util.Calendar
import kotlinx.coroutines.launch

/** The bar under the title of a chat that has a video chat running or scheduled: a touch joins (or opens) it. */
@Composable
fun GroupCallBar(chatId: Long) {
    val controller = GroupCalls.controller ?: return
    val chats by controller.chats.collectAsState()
    val video = chats[chatId] ?: return
    val calls by controller.calls.collectAsState()
    LaunchedEffect(video.groupCallId) { controller.load(video.groupCallId) }
    val call = calls[video.groupCallId]
    if (call != null && !call.isActive && call.scheduledStartDate == 0) return
    val context = LocalContext.current
    val on by controller.state.collectAsState()
    val inside = on?.let { it.call.id == video.groupCallId && it.phase != GroupPhase.Ended } == true
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp).testTag("gc:bar"), verticalAlignment = Alignment.CenterVertically) {
        MarkIcon(Mark.Video, 20.dp, Modifier.padding(end = 8.dp), LocalAccent.current)
        Column(Modifier.weight(1f)) {
            MetroText(call?.title?.ifBlank { null } ?: stringResource(R.string.tg_gc_live), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
            if (call != null) MetroText(
                if (call.scheduledStartDate != 0) stringResource(R.string.tg_gc_scheduled_for, dateTime(call.scheduledStartDate)) else stringResource(R.string.tg_gc_people, call.participantCount),
                size = 13.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1,
            )
        }
        MetroButton(stringResource(if (inside || call?.scheduledStartDate?.let { it != 0 } == true) R.string.tg_gc_open else R.string.tg_gc_join), Modifier.testTag("gc:bar:join"), ButtonRole.Primary) {
            GroupCallActivity.join(context, chatId, video.groupCallId)
        }
    }
}

/** On the information page of a group or channel: start or schedule a video chat, for who may; open the one that is there. */
@Composable
fun GroupCallEntry(chatId: Long) {
    val controller = GroupCalls.controller ?: return
    if (!Calls.available) return
    val chats by controller.chats.collectAsState()
    val context = LocalContext.current
    val manage by produceState(false, chatId) { value = GroupCalls.canManage(chatId) }
    var scheduling by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val video = chats[chatId]
    fun create(at: Int) {
        scheduling = false
        scope.launch {
            val id = controller.create(chatId, title.trim(), at)
            if (id == 0) MetroToast.show(context, R.string.tg_gc_refused) else GroupCallActivity.join(context, chatId, id)
        }
    }
    if (video != null) MetroButton(stringResource(R.string.tg_gc_chat), Modifier.fillMaxWidth().testTag("gc:entry:open"), mark = Mark.Video) { GroupCallActivity.join(context, chatId, video.groupCallId) }
    else if (manage) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroButton(stringResource(R.string.tg_gc_start), Modifier.fillMaxWidth().testTag("gc:entry:start"), mark = Mark.Video) { create(0) }
        MetroButton(stringResource(R.string.tg_gc_schedule), Modifier.fillMaxWidth().testTag("gc:entry:schedule"), mark = Mark.Calendar) { scheduling = true }
    }
    if (scheduling) DialogFrame({ scheduling = false }, title = stringResource(R.string.tg_gc_schedule)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroTextField(title, { title = it.take(64) }, stringResource(R.string.tg_gc_name), Modifier.fillMaxWidth().testTag("gc:entry:name"))
            MetroButton(stringResource(R.string.tg_gc_in_hour), Modifier.fillMaxWidth().testTag("gc:entry:hour")) { create((System.currentTimeMillis() / 1000).toInt() + 3600) }
            MetroButton(stringResource(R.string.tg_gc_pick_time), Modifier.fillMaxWidth().testTag("gc:entry:pick")) { pickTime(context, ::create) }
        }
    }
}

/** The date, then the time, with the pickers of Android; a time already past is not taken. */
private fun pickTime(context: Context, chosen: (Int) -> Unit) {
    val at = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1) }
    DatePickerDialog(context, { _, y, m, d ->
        TimePickerDialog(context, { _, h, min ->
            at.set(y, m, d, h, min, 0)
            if (at.timeInMillis > System.currentTimeMillis()) chosen((at.timeInMillis / 1000).toInt())
        }, at[Calendar.HOUR_OF_DAY], at[Calendar.MINUTE], true).show()
    }, at[Calendar.YEAR], at[Calendar.MONTH], at[Calendar.DAY_OF_MONTH]).apply { datePicker.minDate = System.currentTimeMillis() - 1000 }.show()
}
