package com.metrowin.metrogram.call

import androidx.compose.ui.text.input.KeyboardCapitalization
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.telegram.TgSession
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import org.drinkless.tdlib.TdApi
import org.telegram.messenger.voip.FrameEffects
import org.telegram.messenger.voip.PlaybackTap

/** Calling codes of countries, the longest match wins. Only for the hour over there. */
private val REGIONS = mapOf(
    "1" to "US", "7" to "RU", "20" to "EG", "27" to "ZA", "30" to "GR", "31" to "NL", "32" to "BE", "33" to "FR", "34" to "ES", "36" to "HU", "39" to "IT",
    "40" to "RO", "41" to "CH", "43" to "AT", "44" to "GB", "45" to "DK", "46" to "SE", "47" to "NO", "48" to "PL", "49" to "DE", "51" to "PE", "52" to "MX",
    "54" to "AR", "55" to "BR", "56" to "CL", "57" to "CO", "58" to "VE", "60" to "MY", "61" to "AU", "62" to "ID", "63" to "PH", "64" to "NZ", "65" to "SG",
    "66" to "TH", "81" to "JP", "82" to "KR", "84" to "VN", "86" to "CN", "90" to "TR", "91" to "IN", "92" to "PK", "98" to "IR", "212" to "MA", "213" to "DZ",
    "216" to "TN", "234" to "NG", "351" to "PT", "353" to "IE", "355" to "AL", "358" to "FI", "359" to "BG", "380" to "UA", "381" to "RS", "385" to "HR",
    "386" to "SI", "420" to "CZ", "421" to "SK", "972" to "IL", "971" to "AE",
)

/** The one zone of the country of [phone]; null when the number is unknown or the country has several hours. */
fun zoneOfPhone(phone: String): ZoneId? {
    val digits = phone.filter(Char::isDigit)
    val region = (3 downTo 1).firstNotNullOfOrNull { REGIONS[digits.take(it)] } ?: return null
    val zones = android.icu.util.TimeZone.getAvailableIDs(region).orEmpty()
    val now = System.currentTimeMillis()
    // Countries with overseas lands: the zone of the capital speaks for them.
    val capital = mapOf("FR" to "Europe/Paris", "ES" to "Europe/Madrid", "PT" to "Europe/Lisbon", "NL" to "Europe/Amsterdam", "GB" to "Europe/London", "DK" to "Europe/Copenhagen")[region]
    if (capital != null) return ZoneId.of(capital)
    if (zones.map { android.icu.util.TimeZone.getTimeZone(it).getOffset(now) }.distinct().size != 1) return null
    return runCatching { ZoneId.of(zones.first()) }.getOrNull()
}

/** "03:12" when the other person's clock differs from this one, else null. */
fun hourThere(phone: String): String? {
    val zone = zoneOfPhone(phone) ?: return null
    val there = ZonedDateTime.now(zone)
    if (there.offset == ZonedDateTime.now().offset) return null
    return there.format(DateTimeFormatter.ofPattern("HH:mm"))
}

/** The calls of a month, out of the call messages: how many, how long, with whom most. */
data class CallMonth(val count: Int, val seconds: Long, val top: List<Long>)

fun monthOf(messages: List<TdApi.Message>, since: Long): CallMonth {
    val calls = messages.filter { it.date >= since && it.content is TdApi.MessageCall }
    val time = calls.groupBy { it.chatId }.mapValues { (_, l) -> l.sumOf { (it.content as TdApi.MessageCall).duration.toLong() } }
    return CallMonth(calls.size, time.values.sum(), time.entries.sortedByDescending { it.value }.take(3).map { it.key })
}

/** Where this phone is, asked once; null when Android has no idea. */
@SuppressLint("MissingPermission")
private fun whereAmI(context: Context, done: (Location?) -> Unit) {
    val lm = context.getSystemService(LocationManager::class.java)
    val providers = lm.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }
    val last = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
    val best = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).firstOrNull { it in providers }
    if (Build.VERSION.SDK_INT >= 30 && best != null && (last == null || System.currentTimeMillis() - last.time > 120_000)) {
        lm.getCurrentLocation(best, null, context.mainExecutor) { done(it ?: last) }
    } else done(last)
}

private fun sendPhoto(context: Context, s: TgSession, userId: Long, jpeg: ByteArray, rotation: Int) {
    var picture = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return
    if (rotation != 0) picture = android.graphics.Bitmap.createBitmap(picture, 0, 0, picture.width, picture.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
    val file = File(context.cacheDir, "call-photo-${System.currentTimeMillis()}.jpg")
    file.outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }
    Calls.run {
        CallExtras.send(s, userId, TdApi.InputMessagePhoto(TdApi.InputPhoto(TdApi.InputFileLocal(file.path), null, null, IntArray(0), picture.width, picture.height), null, false, null, false))
    }
}

/** The things to say, the volume, the place and what the camera can do, in the page of a running call. */
@Composable
fun CallToolsPanel(s: TgSession, call: CallUi, close: () -> Unit) {
    val context = LocalContext.current
    val data by s.store.local.data.collectAsState()
    val mine = data.calls[call.userId]
    var text by remember { mutableStateOf("") }
    var gain by remember { mutableIntStateOf(mine?.gain ?: 100) }
    var zoom by remember { mutableIntStateOf(FrameEffects.zoom) }
    var frozen by remember { mutableStateOf(FrameEffects.frozen) }
    var covered by remember { mutableStateOf(FrameEffects.covered()) }
    var told by remember { mutableStateOf<Int?>(null) }

    fun locate() = whereAmI(context) { at ->
        if (at == null) told = R.string.tg_call_no_place
        else Calls.run { CallExtras.send(s, call.userId, TdApi.InputMessageLocation(TdApi.Location(at.latitude, at.longitude, at.accuracy.toDouble()))); told = R.string.tg_call_place_sent }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r.values.any { it }) locate() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        val picture = uri?.let { context.contentResolver.openInputStream(it)?.use { input -> BitmapFactory.decodeStream(input, null, BitmapFactory.Options().apply { inSampleSize = 2 }) } }
        if (picture != null) { FrameEffects.cover(picture); covered = true }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Todos(s, call.userId)
        MetroTextField(text, { text = it.take(200) }, stringResource(R.string.tg_call_todo_hint), Modifier.testTag("call:todo:text"), capital = KeyboardCapitalization.Sentences)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroButton(stringResource(R.string.tg_call_todo_add), Modifier.weight(1f).testTag("call:todo:add")) { s.store.local.addTodo(call.userId, text); text = "" }
            MetroButton(stringResource(R.string.tg_call_promise), Modifier.weight(1f).testTag("call:promise")) {
                if (text.isNotBlank()) { CallExtras.promise(context, s, call.userId, text); text = ""; told = R.string.tg_call_reminded }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroButton(stringResource(R.string.tg_call_volume, gain), Modifier.weight(1f).testTag("call:volume")) {
                gain = if (gain >= 250) 100 else gain + 50
                PlaybackTap.gain = gain / 100f
                s.store.local.editCall(call.userId) { it.copy(gain = gain) }
            }
            MetroButton(stringResource(R.string.tg_call_place), Modifier.weight(1f).testTag("call:place")) {
                if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) locate()
                else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
        }
        if (call.camera && !call.screen) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroButton(stringResource(R.string.tg_call_zoom, zoom), Modifier.weight(1f).testTag("call:zoom")) { zoom = if (zoom >= 3) 1 else zoom + 1; FrameEffects.zoom = zoom }
                MetroButton(stringResource(R.string.tg_call_freeze), Modifier.weight(1f).testTag("call:freeze"), if (frozen) ButtonRole.Primary else ButtonRole.Normal) { frozen = !frozen; FrameEffects.frozen = frozen }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroButton(stringResource(R.string.tg_call_photo), Modifier.weight(1f).testTag("call:photo")) {
                    FrameEffects.photo = FrameEffects.Photo { jpeg, rotation -> sendPhoto(context.applicationContext, s, call.userId, jpeg, rotation) }
                    told = R.string.tg_call_photo_sent
                }
                MetroButton(stringResource(R.string.tg_call_cover), Modifier.weight(1f).testTag("call:cover"), if (covered) ButtonRole.Primary else ButtonRole.Normal) {
                    if (covered) { FrameEffects.cover(null); covered = false } else picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            }
        }
        told?.let { MetroText(stringResource(it), size = 14.sp, weight = FontWeight.Normal) }
        MetroButton(stringResource(R.string.tg_call_close), Modifier.fillMaxWidth().testTag("call:tools:close"), onClick = close)
    }
}

/** What the person wanted to say to [userId]: a touch ticks a line off. */
@Composable
fun Todos(s: TgSession, userId: Long) {
    val data by s.store.local.data.collectAsState()
    data.calls[userId]?.todos.orEmpty().forEach { line ->
        MetroButton("□ $line", Modifier.fillMaxWidth().testTag("call:todo")) { s.store.local.removeTodo(userId, line) }
    }
}

/** A word while the microphone is off and the person talks into it, and after a while how the talk is shared. */
@Composable
fun TalkNotice(call: CallUi) {
    var forgot by remember { mutableStateOf(false) }
    var share by remember { mutableIntStateOf(-1) }
    LaunchedEffect(call.micMuted, call.phase) {
        PlaybackTap.muted = call.micMuted
        while (call.phase == CallPhase.Active) {
            delay(500)
            forgot = call.micMuted && System.currentTimeMillis() - PlaybackTap.heard < 700
            val total = PlaybackTap.mine + PlaybackTap.theirs
            // 100 buffers are one second: a share of less than half a minute of voice says nothing.
            share = if (total >= 3_000) PlaybackTap.mine * 100 / total else -1
        }
    }
    if (forgot) MetroText(stringResource(R.string.tg_call_you_muted), size = 18.sp, textAlign = TextAlign.Center)
    if (share >= 0 && call.phase == CallPhase.Active) MetroText(stringResource(R.string.tg_call_share, share), size = 13.sp, weight = FontWeight.Normal, textAlign = TextAlign.Center)
}
