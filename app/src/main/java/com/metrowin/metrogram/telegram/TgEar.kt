package com.metrowin.metrogram.telegram

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext

/** While a voice message plays in the open chat, the proximity sensor moves it to the earpiece and puts the screen out. */
@Composable
internal fun EarPlayback() {
    val context = LocalContext.current.applicationContext
    val play by TgPlayer.state.collectAsState()
    DisposableEffect(play.playing) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val proximity = sensors?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        if (!play.playing || proximity == null) return@DisposableEffect onDispose {}
        val screen = context.getSystemService(PowerManager::class.java)
            ?.takeIf { it.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK) }
            ?.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "metrogram:ear")
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val near = e.values[0] < minOf(e.sensor.maximumRange, 5f)
                TgPlayer.toEar(context, near)
                if (near && screen?.isHeld == false) screen.acquire(10 * 60_000L) else if (!near && screen?.isHeld == true) screen.release()
            }

            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        sensors.registerListener(listener, proximity, SensorManager.SENSOR_DELAY_NORMAL)
        onDispose {
            sensors.unregisterListener(listener)
            TgPlayer.toEar(context, false)
            if (screen?.isHeld == true) screen.release()
        }
    }
}
