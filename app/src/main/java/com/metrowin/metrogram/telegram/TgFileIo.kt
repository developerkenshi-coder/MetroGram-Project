package com.metrowin.metrogram.telegram

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A file written to a place the person chose, or read from one: through the file chooser of the system, so the app needs no permission and sees nothing else. */
class TgIo(val save: (name: String, bytes: ByteArray) -> Unit, val pick: () -> Unit)

object TgFileIo {
    /** The largest file the app reads back (a backup is a few kilobytes). */
    const val MAX_READ = 20L * 1024 * 1024

    suspend fun write(context: Context, uri: Uri, bytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }; true }.getOrDefault(false) &&
            // Read back: a backup cut short is found now, not on the day it is needed. A place that cannot be read (or a file too big) is taken at its word.
            (read(context, uri)?.contentEquals(bytes) != false)
    }

    /** At most [MAX_READ] bytes (readNBytes needs API 33); null when the file is bigger. */
    private fun bounded(s: java.io.InputStream): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = s.read(buf)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > MAX_READ) return null
            out.write(buf, 0, n)
        }
    }

    suspend fun read(context: Context, uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.openInputStream(uri)!!.use { s -> bounded(s) } }.getOrNull()
    }
}

/** The file chooser of the system: [TgIo.save] asks where to write, [TgIo.pick] which file to read; [onSaved] says whether the write worked, [onPicked] gets the bytes (null: nothing chosen or not readable). */
@Composable
internal fun rememberTgIo(mime: String, onSaved: (Boolean) -> Unit, onPicked: (ByteArray?) -> Unit): TgIo {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<ByteArray?>(null) }
    val saved by rememberUpdatedState(onSaved)
    val picked by rememberUpdatedState(onPicked)
    val writer = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri ->
        val bytes = pending
        pending = null
        if (uri == null || bytes == null) saved(false) else scope.launch { saved(TgFileIo.write(context, uri, bytes)) }
    }
    val reader = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri == null) picked(null) else scope.launch { picked(TgFileIo.read(context, uri)) } }
    return remember { TgIo({ name, bytes -> pending = bytes; writer.launch(name) }, { reader.launch(arrayOf("*/*")) }) }
}
