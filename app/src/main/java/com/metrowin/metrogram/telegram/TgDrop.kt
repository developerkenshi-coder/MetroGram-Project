package com.metrowin.metrogram.telegram

import android.app.Activity
import android.content.ContextWrapper
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.platform.LocalContext

/** What a drag from another window (split screen, a window on a desktop) carries: the files by their addresses and the words. */
class TgDropped(val uris: List<Uri>, val text: String)

/**
 * Takes files or words dropped on the conversation (multi-window, a tablet or a desktop). The files are read through the permission the drag gives for as long as the window lives; the
 * app copies them at once when they are sent, like the files of the picker. Nothing is kept here.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.acceptDrops(enabled: Boolean, onDrop: (TgDropped) -> Unit): Modifier {
    val activity = generateSequence(LocalContext.current) { (it as? ContextWrapper)?.baseContext }.firstOrNull { it is Activity } as? Activity
    val latest = rememberUpdatedState(onDrop)
    val target = remember(activity) {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val drag = event.toAndroidDragEvent()
                val clip = drag.clipData ?: return false
                val uris = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }.filter { it.scheme == "content" }
                val text = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).text?.toString() }.joinToString("\n").trim()
                if (uris.isEmpty() && text.isEmpty()) return false
                if (uris.isNotEmpty()) activity?.requestDragAndDropPermissions(drag)
                latest.value(TgDropped(uris.take(TgShare.MAX_FILES), if (uris.isEmpty()) text.take(TgShare.MAX_TEXT) else ""))
                return true
            }
        }
    }
    return if (enabled) dragAndDropTarget(shouldStartDragAndDrop = { true }, target = target) else this
}
