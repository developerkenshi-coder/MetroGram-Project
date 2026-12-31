package com.metrowin.metrogram.telegram

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.view.OrientationEventListener
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.Mark
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.metroPress
import java.io.File

/** The camera that faces [front] or the back, or null: then the camera app of the phone is used instead. */
internal fun cameraFacing(context: Context, front: Boolean): String? = runCatching {
    val manager = context.getSystemService(CameraManager::class.java) ?: return null
    val want = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
    manager.cameraIdList.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == want }
}.getOrNull()

/** One open camera: the live picture goes to a texture, a shot goes to [to] as a JPEG. */
private class Shooter(private val context: Context, private val id: String, private val to: File, private val done: (Boolean) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val manager = context.getSystemService(CameraManager::class.java)!!
    private val facts = manager.getCameraCharacteristics(id)
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var preview: Surface? = null
    /** How the phone is held, in quarter turns of degrees. */
    var turn = 0

    private fun best(sizes: Array<Size>, most: Int) = sizes.filter { it.width * 3 == it.height * 4 && it.width <= most }.maxByOrNull { it.width } ?: sizes.first()

    @SuppressLint("MissingPermission")
    fun open(texture: SurfaceTexture) = runCatching {
        val map = facts.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!
        val seen = best(map.getOutputSizes(SurfaceTexture::class.java), 1600)
        val shot = best(map.getOutputSizes(ImageFormat.JPEG), 4096)
        texture.setDefaultBufferSize(seen.width, seen.height)
        val surface = Surface(texture).also { preview = it }
        val pictures = ImageReader.newInstance(shot.width, shot.height, ImageFormat.JPEG, 1).also { reader = it }
        pictures.setOnImageAvailableListener({ r ->
            val ok = runCatching { r.acquireNextImage().use { i -> val b = i.planes[0].buffer; to.outputStream().channel.use { it.write(b) } } }.isSuccess
            done(ok)
        }, main)
        manager.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                device = camera
                val made = object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        session = s
                        runCatching { s.setRepeatingRequest(camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(surface) }.build(), null, main) }
                    }
                    override fun onConfigureFailed(s: CameraCaptureSession) { done(false) }
                }
                runCatching {
                    if (Build.VERSION.SDK_INT >= 28) camera.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(surface), OutputConfiguration(pictures.surface)), context.mainExecutor, made))
                    else @Suppress("DEPRECATION") camera.createCaptureSession(listOf(surface, pictures.surface), made, main)
                }.onFailure { done(false) }
            }
            override fun onDisconnected(camera: CameraDevice) { camera.close() }
            override fun onError(camera: CameraDevice, error: Int) { camera.close(); done(false) }
        }, main)
    }.onFailure { done(false) }

    /** With the flash the lamp is lit first and held: many phones ignore a flash asked for with the single shot only, and the exposure needs the light to settle. */
    fun shoot(flash: Boolean) {
        if (!flash) { still(false); return }
        val camera = device ?: return
        val s = session ?: return
        val surface = preview ?: return
        runCatching {
            s.setRepeatingRequest(camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(surface); torch() }.build(), null, main)
            main.postDelayed({ still(true) }, 700)
        }.onFailure { done(false) }
    }

    private fun CaptureRequest.Builder.torch() {
        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
        set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
    }

    private fun still(flash: Boolean) {
        val camera = device ?: return
        val s = session ?: return
        val out = reader ?: return
        runCatching {
            val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(out.surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                if (flash) torch()
                val sensor = facts.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
                val front = facts.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
                set(CaptureRequest.JPEG_ORIENTATION, (sensor + if (front) 360 - turn else turn) % 360)
            }
            s.capture(request.build(), null, main)
        }.onFailure { done(false) }
    }

    fun close() {
        main.removeCallbacksAndMessages(null)
        runCatching { session?.close() }
        runCatching { device?.close() }
        runCatching { reader?.close() }
        runCatching { preview?.release() }
    }
}

/** The camera as on Windows Phone: the picture, and three round keys. [onShot] gets the file [to] written, or null. */
@Composable
internal fun CameraScreen(to: File, onShot: (File?) -> Unit) {
    val context = LocalContext.current
    var front by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf(false) }
    var shooter by remember { mutableStateOf<Shooter?>(null) }
    var busy by remember { mutableStateOf(false) }
    com.metrowin.metrogram.lock.Unlocked { Dialog({ onShot(null) }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler { onShot(null) }
        val turned = remember {
            var last = 0
            object : OrientationEventListener(context) {
                override fun onOrientationChanged(degrees: Int) { if (degrees >= 0) { last = (degrees + 45) / 90 * 90 % 360; shooter?.turn = last } }
            }
        }
        DisposableEffect(Unit) { turned.enable(); onDispose { turned.disable() } }
        Column(Modifier.fillMaxSize().background(Color.Black).testTag("tg:camera"), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            key(front) {
                val id = remember { cameraFacing(context, front) }
                DisposableEffect(Unit) { onDispose { shooter?.close(); shooter = null } }
                if (id != null) AndroidView(
                    factory = { c ->
                        TextureView(c).apply {
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) {
                                    shooter = Shooter(context, id, to) { ok -> onShot(to.takeIf { ok }) }.also { it.open(t) }
                                }
                                override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) {}
                                override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean { shooter?.close(); shooter = null; return true }
                                override fun onSurfaceTextureUpdated(t: SurfaceTexture) {}
                            }
                        }
                    },
                    Modifier.fillMaxWidth().aspectRatio(3f / 4f),
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 32.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Key(Mark.Flip, stringResource(R.string.tg_flip), 52, false, "tg:camera:flip") { if (!busy && cameraFacing(context, !front) != null) front = !front }
                Key(Mark.Camera, stringResource(R.string.tg_shoot), 76, false, "tg:camera:shoot") { shooter?.let { if (!busy) { busy = true; it.shoot(flash) } } }
                // The front camera, and some phones, have no flash: then the key is not there.
                val lamp = remember(front) { cameraFacing(context, front)?.let { runCatching { context.getSystemService(CameraManager::class.java)!!.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) }.getOrNull() } == true }
                if (lamp) Key(Mark.Flash, stringResource(R.string.tg_flash), 52, flash, "tg:camera:flash") { flash = !flash } else Box(Modifier.size(52.dp))
            }
        }
    } }
}

@Composable
private fun Key(mark: Mark, label: String, size: Int, on: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).background(if (on) LocalAccent.current else Color.Transparent, CircleShape).border(3.dp, Color.White, CircleShape).metroPress(onClick = onClick)
            .semantics { contentDescription = label }.testTag(tag),
        contentAlignment = Alignment.Center,
    ) { MarkIcon(mark, (size / 2.4f).dp, color = Color.White) }
}
