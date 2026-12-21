package com.metrowin.metrogram.telegram

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.onAccent

/** The words for what a message holds that this stage does not show: the photos, the voice messages and the rest come with the stage of the media. */
@Composable
internal fun kindLabel(k: TgKind): String = stringResource(kindRes(k))

internal fun kindRes(k: TgKind): Int =
    when (k) {
        TgKind.Text, TgKind.Other -> R.string.tg_k_other
        TgKind.Photo -> R.string.tg_k_photo
        TgKind.Video -> R.string.tg_k_video
        TgKind.Voice -> R.string.tg_k_voice
        TgKind.VideoNote -> R.string.tg_k_videonote
        TgKind.Audio -> R.string.tg_k_audio
        TgKind.Sticker -> R.string.tg_k_sticker
        TgKind.Document -> R.string.tg_k_document
        TgKind.Animation -> R.string.tg_k_animation
        TgKind.Location -> R.string.tg_k_location
        TgKind.Contact -> R.string.tg_k_contact
        TgKind.Poll -> R.string.tg_k_poll
        TgKind.Call -> R.string.tg_k_call
        TgKind.Service -> R.string.tg_k_service
    }

/** A small picture of what a reply answers: the tiny preview that comes with the message, and the smallest size once it is on the phone. Nothing is downloaded for it. */
@androidx.compose.runtime.Composable
internal fun ReplyThumb(m: TgMedia?, modifier: Modifier = Modifier) {
    val file = when (m) { is TgMedia.Photo -> m.sizes.firstOrNull { it.file.done }?.file; is TgMedia.Clip -> m.thumb?.file?.takeIf { it.done }; else -> null }
    if (m == null || (file == null && m.mini == null)) return
    TgPicture(file, m.mini, modifier.testTag("tg:replythumb"), 160)
}

/** "Photo · the caption": a message as a line of text. */
@Composable
internal fun lineOf(kind: TgKind, text: String): String {
    val one = text.replace('\n', ' ').trim()
    return if ((kind == TgKind.Text || kind == TgKind.Service) && one.isNotEmpty()) one else kindLabel(kind) + if (one.isEmpty()) "" else " · $one"
}

/** The microphone of the conversation: the real one, or a made-up one in a test. */
internal val LocalVoiceRecorder = androidx.compose.runtime.staticCompositionLocalOf<VoiceRecorder?> { null }

/** The words a screen reader says for a control drawn as a symbol (✕). */
@Composable
internal fun Modifier.label(id: Int): Modifier {
    val text = stringResource(id)
    return semantics { contentDescription = text }
}
