package com.metrowin.metrogram.telegram

import android.annotation.SuppressLint
import android.content.Context
import android.util.Rational
import androidx.activity.compose.BackHandler
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.Danger
import com.metrowin.metrogram.ui.Mark
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.metroPress
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/** The side Telegram takes for a round video, and a picture rate at which a whole minute, sound included, stays under its 12 MB. */
private const val ROUND_SIDE = 640
private const val ROUND_BITRATE = 1_400_000

/** [from] cut to the square in its middle and brought to [ROUND_SIDE], into [to]; false when the phone cannot. [software] leaves the decoder of the chip aside, when that one failed. */
@SuppressLint("UnsafeOptInUsageError")
private suspend fun squared(context: Context, from: File, to: File, software: Boolean): Boolean = suspendCancellableCoroutine { done ->
    val cut = Presentation.createForWidthAndHeight(ROUND_SIDE, ROUND_SIDE, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
    val decoders = DefaultDecoderFactory.Builder(context).setEnableDecoderFallback(true)
        .apply { if (software) setMediaCodecSelector(MediaCodecSelector.PREFER_SOFTWARE) }.build()
    val work = Transformer.Builder(context)
        .setAssetLoaderFactory(DefaultAssetLoaderFactory(context, decoders, Clock.DEFAULT, null))
        .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
        .setEncoderFactory(DefaultEncoderFactory.Builder(context).setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(ROUND_BITRATE).build()).build())
        .addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, result: ExportResult) { done.resume(true) }
            override fun onError(composition: Composition, result: ExportResult, e: ExportException) { done.resume(false) }
        }).build()
    done.invokeOnCancellation { ContextCompat.getMainExecutor(context).execute { work.cancel() } }
    runCatching { work.start(EditedMediaItem.Builder(MediaItem.fromUri(android.net.Uri.fromFile(from))).setEffects(Effects(emptyList(), listOf(cut))).build(), to.path) }.onFailure { done.resume(false) }
}

/**
 * A round video recorded here: the live picture in a circle, one button to start and one to send, the camera turned before starting, a minute at most.
 * [onShot] gets the square video (or null when the person leaves); [raw] is where the camera writes, and it goes.
 * The permissions of the camera and of the microphone are asked before this opens.
 */
@SuppressLint("MissingPermission")
@Composable
internal fun RoundScreen(raw: File, onShot: (File?) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var front by remember { mutableStateOf(true) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var seconds by remember { mutableIntStateOf(0) }
    var working by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var left by remember { mutableStateOf(false) }
    val view = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val capture = remember {
        val best = QualitySelector.fromOrderedList(listOf(Quality.FHD, Quality.HD, Quality.SD), FallbackStrategy.higherQualityOrLowerThan(Quality.FHD))
        VideoCapture.withOutput(Recorder.Builder().setQualitySelector(best).build())
    }
    DisposableEffect(front, owner) {
        var provider: ProcessCameraProvider? = null
        var gone = false
        val waiting = ProcessCameraProvider.getInstance(context)
        waiting.addListener({
            if (!gone) runCatching {
                val p = waiting.get().also { provider = it }
                val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                val side = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                val square = ViewPort.Builder(Rational(1, 1), view.display?.rotation ?: android.view.Surface.ROTATION_0).build()
                p.unbindAll()
                p.bindToLifecycle(owner, if (p.hasCamera(side)) side else CameraSelector.DEFAULT_BACK_CAMERA, UseCaseGroup.Builder().setViewPort(square).addUseCase(preview).addUseCase(capture).build())
            }.onFailure { failed = true }
        }, ContextCompat.getMainExecutor(context))
        onDispose { gone = true; provider?.unbindAll() }
    }
    fun leave() { left = true; recording?.stop(); recording = null; onShot(null) }
    fun start() {
        seconds = 0
        failed = false
        val release = TgPlayer.hush(context)
        val options = FileOutputOptions.Builder(raw).setDurationLimitMillis(TgOut.ROUND_MAX * 1000L).build()
        recording = runCatching {
            capture.output.prepareRecording(context, options).withAudioEnabled().start(ContextCompat.getMainExecutor(context)) { e ->
                if (e is VideoRecordEvent.Status) seconds = (e.recordingStats.recordedDurationNanos / 1_000_000_000).toInt()
                if (e is VideoRecordEvent.Finalize) release()
                if (e is VideoRecordEvent.Finalize && !left) {
                    recording = null
                    // The end of the minute is an "error" too: the video is whole and goes.
                    if (e.hasError() && e.error != VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED) failed = true
                    else {
                        working = true
                        scope.launch {
                            val to = File(raw.parentFile, "round-square.mp4")
                            if (squared(context, raw, to, false) || squared(context, raw, to, true)) { raw.delete(); onShot(to) } else { to.delete(); working = false; failed = true }
                        }
                    }
                }
            }
        }.getOrNull()
        if (recording == null) { failed = true; release() }
    }
    // Behind another app, or the lock, the recording ends and nothing is sent.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { if (!working) leave() }
    DisposableEffect(Unit) { onDispose { if (recording != null) { left = true; recording?.stop() } } }
    com.metrowin.metrogram.lock.Unlocked { Dialog(::leave, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler { leave() }
        Column(Modifier.fillMaxSize().background(Color.Black).testTag("tg:round"), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().padding(16.dp).aspectRatio(1f).clip(CircleShape).border(4.dp, if (recording != null) Danger else Color.White, CircleShape)) {
                AndroidView({ view }, Modifier.fillMaxSize().clip(CircleShape))
            }
            MetroText(
                if (failed) stringResource(R.string.tg_m_round_failed) else if (working) stringResource(R.string.tg_x_loading) else "0:%02d".format(seconds).let { if (seconds >= 60) "1:00" else it },
                Modifier.padding(start = 24.dp, top = 12.dp, end = 24.dp).testTag("tg:round:time"), size = 20.sp, color = if (failed) Danger else Color.White,
            )
            Row(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RoundKey(Mark.Close, stringResource(android.R.string.cancel), 56, Color.Transparent, "tg:round:no") { leave() }
                RoundKey(if (recording != null) Mark.Send else Mark.Video, stringResource(if (recording != null) R.string.tg_send else R.string.tg_m_att_round), 80, if (recording != null) Danger else Color.Transparent, "tg:round:rec") {
                    if (!working) recording?.stop() ?: start()
                }
                RoundKey(Mark.Flip, stringResource(R.string.tg_flip), 56, Color.Transparent, "tg:round:flip") { if (recording == null && !working) front = !front }
            }
        }
    } }
}

@Composable
private fun RoundKey(mark: Mark, label: String, size: Int, fill: Color, tag: String, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).background(fill, CircleShape).border(3.dp, Color.White, CircleShape).metroPress(onClick = onClick).semantics { contentDescription = label }.testTag(tag),
        contentAlignment = Alignment.Center,
    ) { MarkIcon(mark, (size / 2.4f).dp, color = Color.White) }
}
