package com.metrowin.metrogram.notify

import com.metrowin.metrogram.ui.chip
import com.metrowin.metrogram.ui.PageTitle
import androidx.compose.ui.semantics.heading
import androidx.core.net.toUri
import android.app.job.JobScheduler
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import com.metrowin.metrogram.R
import com.metrowin.metrogram.telegram.Telegram
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroType
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.drinkless.tdlib.TdApi
import com.metrowin.metrogram.ui.currentLocale

/** True where the screen is the real one (not in a test): the first time, it explains and asks for the permission to notify. */
val LocalAskNotifications = staticCompositionLocalOf { false }

private fun enabled(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled()

private fun appNotificationSettings(context: Context) {
    runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Once, at the first start of the account: what notifications are for here, and the question of Android (13 and later). Never again by itself; "not now" is a final answer. */
@Composable
fun NotifyAskDialog() {
    val context = LocalContext.current
    var show by remember { mutableStateOf(Build.VERSION.SDK_INT >= 33 && !NotifyPrefs.asked(context) && !enabled(context)) }
    var live by remember { mutableStateOf(false) }
    // Real time also needs the access of notifications: its page of Android opens after the first question is answered.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (live && !NotifyService.granted(context)) runCatching { context.startActivity(NotifyService.accessScreen(context)) } }
    if (show) {
        fun done() { NotifyPrefs.markAsked(context); show = false }
        DialogFrame(onCancel = ::done, title = stringResource(R.string.tg_n_title), modifier = Modifier.testTag("tg:n:ask")) {
            PageNote(stringResource(R.string.tg_n_ask_text))
            // With the app closed nothing arrives unless something keeps listening: said here, with the choice, because "Allow" alone left people without notifications.
            PageNote(stringResource(R.string.tg_n_ask_closed))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroButton(stringResource(R.string.tg_n_ask_live), Modifier.fillMaxWidth().testTag("tg:n:ask:live"), ButtonRole.Primary) {
                    done()
                    live = true
                    val n = NotifyPrefs.load(context).copy(mode = RecvMode.Realtime)
                    NotifyPrefs.save(context, n)
                    NotifyControl.apply(context, n)
                    Telegram.notifier?.refresh()
                    ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
                MetroButton(stringResource(R.string.tg_n_ask_yes), Modifier.fillMaxWidth().testTag("tg:n:ask:yes")) { done(); ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
                MetroButton(stringResource(R.string.tg_n_ask_no), Modifier.fillMaxWidth().testTag("tg:n:ask:no")) { done() }
            }
        }
    }
}

@Composable
internal fun <T> Choice(items: List<Pair<T, Int>>, selected: T?, tag: String, onPick: (T) -> Unit) {
    val accent = LocalAccent.current
    val ink = LocalMetroColors.current.foreground
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).metroPress(onClick = { onPick(value) }).semantics { this.selected = on }.chip(on, accent, ink).padding(vertical = 8.dp).testTag("$tag:${(value as? Enum<*>)?.name ?: value}"),
                contentAlignment = Alignment.Center,
            ) { MetroText(stringResource(label), size = 14.sp, weight = FontWeight.SemiBold, color = if (on) onAccent() else ink, textAlign = TextAlign.Center) }
        }
    }
}

@Composable
internal fun Toggle(label: String, on: Boolean, tag: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val ink = LocalMetroColors.current.foreground
    Box(
        modifier.heightIn(min = 48.dp).metroPress(onClick = onClick).semantics { this.selected = on }.chip(on, accent, ink).padding(vertical = 8.dp, horizontal = 8.dp).testTag(tag),
        contentAlignment = Alignment.Center,
    ) { MetroText(label, size = 14.sp, weight = FontWeight.SemiBold, color = if (on) onAccent() else ink, textAlign = TextAlign.Center) }
}

private fun modeName(m: RecvMode) = when (m) { RecvMode.OpenOnly -> R.string.tg_n_mode_open; RecvMode.Periodic -> R.string.tg_n_mode_periodic; RecvMode.Realtime -> R.string.tg_n_mode_realtime }

private fun kindName(k: NKind) = when (k) { NKind.Private -> R.string.tg_n_ch_private; NKind.Group -> R.string.tg_n_ch_group; NKind.Channel -> R.string.tg_n_ch_channel; NKind.Other -> R.string.tg_n_ch_other }

/** The notifications: how messages come when the app is closed, what a notification shows, sound and vibration for each kind of chat, silence for a time, and the state of the service. */
@Composable
fun NotifyPage(says: StateFlow<Map<NKind, TdApi.ScopeNotificationSettings>> = Telegram.notifier?.telegramSays ?: remember { MutableStateFlow(emptyMap()) }, onCalm: (() -> Unit)? = null, onMore: (() -> Unit)? = null) {
    val context = LocalContext.current
    var o by remember { mutableStateOf(NotifyPrefs.load(context)) }
    var tick by remember { mutableStateOf(0) }
    val fromTelegram by says.collectAsState()
    fun change(n: NotifyOptions) {
        o = n
        NotifyPrefs.save(context, n)
        NotifyControl.apply(context, n)
        Telegram.notifier?.refresh()
        tick++
    }
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    // Back from a page of Android (the access of notifications, the permission, the battery): the mode is applied and the state read again.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { NotifyControl.apply(context); tick++; onPauseOrDispose {} }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageTitle(stringResource(R.string.tg_n_title), Modifier.testTag("tg:n:title"))

        // tick makes the state below read again after a change.
        val on = tick >= 0 && enabled(context)
        if (!on) {
            PageNote(stringResource(R.string.tg_n_perm_off), Modifier.testTag("tg:n:permoff"))
            MetroButton(stringResource(R.string.tg_n_perm_btn), Modifier.fillMaxWidth().testTag("tg:n:perm")) {
                if (Build.VERSION.SDK_INT >= 33 && !NotifyPrefs.asked(context)) { NotifyPrefs.markAsked(context); allow.launch(android.Manifest.permission.POST_NOTIFICATIONS) } else appNotificationSettings(context)
            }
        }

        if (onCalm != null) MetroButton(stringResource(R.string.tg_l9_title), Modifier.fillMaxWidth().testTag("tg:n:calm"), onClick = onCalm)
        if (onMore != null) MetroButton(stringResource(R.string.tg_l14_title), Modifier.fillMaxWidth().testTag("tg:n:more"), onClick = onMore)
        PageNote(stringResource(R.string.tg_n_mode))
        Choice(listOf(RecvMode.OpenOnly to R.string.tg_n_mode_open, RecvMode.Periodic to R.string.tg_n_mode_periodic, RecvMode.Realtime to R.string.tg_n_mode_realtime), o.mode, "tg:n:mode") { change(o.copy(mode = it)) }
        PageNote(
            stringResource(when (o.mode) { RecvMode.OpenOnly -> R.string.tg_n_mode_open_note; RecvMode.Periodic -> R.string.tg_n_mode_periodic_note; RecvMode.Realtime -> R.string.tg_n_mode_realtime_note }),
            Modifier.testTag("tg:n:modenote"),
        )
        // With "only while open" the note above already says that nothing runs.
        if (o.mode != RecvMode.OpenOnly) PageNote(
            stringResource(
                when (o.mode) {
                    RecvMode.OpenOnly, RecvMode.Periodic -> if (context.getSystemService(JobScheduler::class.java).getPendingJob(NotifyControl.JOB_ID) != null) R.string.tg_n_status_job else R.string.tg_n_status_none
                    RecvMode.Realtime -> if (NotifyService.running) R.string.tg_n_status_svc_on else R.string.tg_n_status_svc_off
                },
            ),
            Modifier.testTag("tg:n:status"),
        )
        // With the battery rule on, the mode chosen is the highest one and this says which runs now.
        val calm = tick >= 0 && CalmPrefs.load(context).batteryAuto
        if (calm) PageNote(stringResource(R.string.tg_l9_bat_now, stringResource(modeName(BatteryAuto.effective(context, o)))), Modifier.testTag("tg:n:effective"))
        if (o.mode == RecvMode.Realtime) {
            Toggle(stringResource(R.string.tg_n_keep), o.keep, "tg:n:keep", Modifier.fillMaxWidth()) { change(o.copy(keep = !o.keep)) }
            PageNote(stringResource(R.string.tg_n_keep_note))
        }
        if (o.mode == RecvMode.Realtime && !(tick >= 0 && NotifyService.granted(context))) {
            PageNote(stringResource(R.string.tg_n_access_note))
            MetroButton(stringResource(R.string.tg_n_access_btn), Modifier.fillMaxWidth().testTag("tg:n:access"), ButtonRole.Primary) { runCatching { context.startActivity(NotifyService.accessScreen(context)) } }
        }
        if (o.mode != RecvMode.OpenOnly) {
            // Only at the touch of the person, and with the reason: the system asks again in its own words.
            val ignoring = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
            PageNote(stringResource(if (ignoring) R.string.tg_n_battery_done else R.string.tg_n_battery_note))
            if (!ignoring) MetroButton(stringResource(R.string.tg_n_battery_btn), Modifier.fillMaxWidth().testTag("tg:n:battery")) {
                runCatching { context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }

        PageNote(stringResource(R.string.tg_n_reveal), Modifier.padding(top = 4.dp))
        Choice(listOf(Reveal.Never to R.string.tg_n_reveal_never, Reveal.Unlocked to R.string.tg_n_reveal_unlocked, Reveal.Always to R.string.tg_n_reveal_always), o.reveal, "tg:n:reveal") { change(o.copy(reveal = it)) }
        PageNote(stringResource(R.string.tg_n_reveal_note))
        Toggle(stringResource(R.string.tg_n_names), o.names, "tg:n:names", Modifier.fillMaxWidth()) { change(o.copy(names = !o.names)) }

        PageNote(stringResource(R.string.tg_n_sound), Modifier.padding(top = 4.dp))
        KindToggles(o.sound, "tg:n:sound") { change(o.copy(sound = it)) }
        PageNote(stringResource(R.string.tg_n_vib))
        KindToggles(o.vibration, "tg:n:vib") { change(o.copy(vibration = it)) }
        // What Telegram itself says is applied by TDLib; here it is only shown, so that a silent chat is not a surprise.
        val telegram = NKind.entries.filter { fromTelegram[it]?.let { s -> s.muteFor > 0 || !s.showPreview || s.soundId == 0L } == true }
        val names = telegram.map { stringResource(kindName(it)) }
        if (names.isNotEmpty()) PageNote(stringResource(R.string.tg_n_says, names.joinToString(", ")), Modifier.testTag("tg:n:says"))

        PageNote(stringResource(R.string.tg_n_mute), Modifier.padding(top = 4.dp))
        val now = System.currentTimeMillis()
        Choice(
            listOf(1 to R.string.tg_n_mute_1h, 8 to R.string.tg_n_mute_8h, 24 to R.string.tg_n_mute_24h, 0 to R.string.tg_n_mute_off),
            if (o.muteUntil > now) -1 else 0, "tg:n:mute",
        ) { change(o.copy(muteUntil = if (it == 0) 0 else System.currentTimeMillis() + it * 3_600_000L)) }
        if (o.muteUntil > now) PageNote(stringResource(R.string.tg_n_muted_until, android.text.format.DateFormat.getTimeFormat(context).format(Date(o.muteUntil))), Modifier.testTag("tg:n:muted"))
    }
}

@Composable
private fun KindToggles(set: Set<NKind>, tag: String, onSet: (Set<NKind>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NKind.entries.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { k -> Toggle(stringResource(kindName(k)), k in set, "$tag:${k.name}", Modifier.weight(1f)) { onSet(if (k in set) set - k else set + k) } }
            }
        }
    }
}
