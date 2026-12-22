package com.metrowin.metrogram.telegram

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.Mark
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SHOWN = 8
private const val ACROSS = 4

private val photoAccess: Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    Build.VERSION.SDK_INT == 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun allowed(context: Context) = photoAccess.any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

private fun latest(context: Context): List<Uri> = runCatching {
    val all = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    context.contentResolver.query(all, arrayOf(MediaStore.Images.Media._ID), null, null, "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { c ->
        buildList { while (size < SHOWN && c.moveToNext()) add(ContentUris.withAppendedId(all, c.getLong(0))) }
    }.orEmpty()
}.getOrDefault(emptyList())

/**
 * The latest photos of the phone, to send without going to the gallery. The phone is asked for them only after a touch on the button;
 * without that yes, the gallery tile works as before with no permission. A finger that slides over the pictures picks them all.
 */
@Composable
internal fun RecentPhotos(onSend: (List<Uri>) -> Unit) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(allowed(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted = allowed(context) }
    if (!granted) {
        MetroButton(stringResource(R.string.tg_recent), Modifier.fillMaxWidth().padding(bottom = 8.dp).testTag("tg:recent:allow"), mark = Mark.Photo) { ask.launch(photoAccess) }
        return
    }
    val photos by produceState(emptyList<Uri>()) { value = withContext(Dispatchers.IO) { latest(context) } }
    var picked by remember { mutableStateOf(listOf<Uri>()) }
    if (photos.isEmpty()) return
    val now by rememberUpdatedState(picked)
    Column(Modifier.padding(bottom = 8.dp).testTag("tg:recent:grid"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            Modifier.pointerInput(photos) {
                // Sideways first, so that the sheet can still be pulled down; the first picture touched says whether the slide picks or unpicks.
                var add = true
                fun at(x: Float, y: Float): Uri? {
                    val side = size.width / ACROSS.toFloat()
                    return photos.getOrNull((y / side).toInt() * ACROSS + (x / side).toInt().coerceIn(0, ACROSS - 1))
                }
                fun take(u: Uri) { picked = if (add) (now + u).distinct() else now - u }
                detectDragGestures(onDragStart = { o -> at(o.x, o.y)?.let { add = it !in now; take(it) } }) { change, _ -> change.consume(); at(change.position.x, change.position.y)?.let(::take) }
            },
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            photos.chunked(ACROSS).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    row.forEach { uri ->
                        val on = uri in picked
                        val small by produceState<android.graphics.Bitmap?>(null, uri) {
                            value = withContext(Dispatchers.IO) { runCatching { if (Build.VERSION.SDK_INT >= 29) context.contentResolver.loadThumbnail(uri, Size(240, 240), null) else context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 }) } }.getOrNull() }
                        }
                        Box(
                            Modifier.weight(1f).aspectRatio(1f).background(LocalAccent.current.copy(alpha = 0.2f)).semantics { selected = on }.metroPress(onClick = { picked = if (on) picked - uri else picked + uri }).testTag("tg:recent:photo"),
                        ) {
                            small?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                            if (on) Box(Modifier.fillMaxSize().border(3.dp, LocalAccent.current), contentAlignment = Alignment.TopEnd) {
                                Box(Modifier.size(24.dp).background(LocalAccent.current), contentAlignment = Alignment.Center) { MetroText("${picked.indexOf(uri) + 1}", size = 13.sp, weight = FontWeight.SemiBold, color = onAccent()) }
                            }
                        }
                    }
                    repeat(ACROSS - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
        if (picked.isNotEmpty()) MetroButton(stringResource(R.string.tg_recent_send, picked.size), Modifier.fillMaxWidth().testTag("tg:recent:send"), ButtonRole.Primary) { onSend(picked) }
    }
}
