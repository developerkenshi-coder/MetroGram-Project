package com.metrowin.metrogram.telegram

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import kotlin.math.sqrt

/**
 * A shake of the phone from the samples of the accelerometer: at least [jolts] strong samples ([threshold] times the gravity), each at least [gapMs] after the one before, within [windowMs].
 * One bump of the phone on a table is one sample or two close ones, so it does not count; after a shake the detector rests for [restMs]. No permission is needed to read the sensor.
 */
class ShakeDetector(private val threshold: Float = 2.7f, private val jolts: Int = 3, private val windowMs: Long = 1000, private val gapMs: Long = 120, private val restMs: Long = 1500) {
    private val times = ArrayDeque<Long>()
    private var restUntil = Long.MIN_VALUE

    /** One reading of the three axes (m/s squared) at [nowMs]; true when this reading completes a shake. */
    fun onSample(x: Float, y: Float, z: Float, nowMs: Long): Boolean {
        if (nowMs < restUntil) return false
        if (sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH < threshold) return false
        if (times.isNotEmpty() && nowMs - times.last() < gapMs) return false
        times.addLast(nowMs)
        while (times.isNotEmpty() && nowMs - times.first() > windowMs) times.removeFirst()
        if (times.size < jolts) return false
        times.clear()
        restUntil = nowMs + restMs
        return true
    }
}

/** Calls [onShake] on a shake of the phone while this is composed and [enabled] (the choice of the person: off by default). */
@Composable
fun TgShakeEffect(enabled: Boolean, onShake: () -> Unit) {
    val context = LocalContext.current
    val current by rememberUpdatedState(onShake)
    DisposableEffect(enabled) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val detector = ShakeDetector()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) { if (detector.onSample(e.values[0], e.values[1], e.values[2], e.timestamp / 1_000_000L)) current() }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (enabled && manager != null && sensor != null) manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { manager?.unregisterListener(listener) }
    }
}

/** What a key of a physical keyboard does. [Back], [Search], [New], [Send], [Settings] and [Help] go with Escape or Ctrl; [ScrollOlder] and [ScrollNewer] are Page Up and Page Down (or the volume keys, if chosen). */
enum class TgShortcut(val keys: String) {
    Back("Esc"), Search("Ctrl+F"), New("Ctrl+N"), Send("Ctrl+Enter"), Settings("Ctrl+,"), Help("F1, Ctrl+/"), ScrollOlder("Page Up"), ScrollNewer("Page Down"), EditLast("Ctrl+↑");

    companion object {
        /** The command for a key with its modifiers, or null for a key that means nothing here. */
        fun of(keyCode: Int, ctrl: Boolean, alt: Boolean, shift: Boolean): TgShortcut? {
            if (alt || shift) return null
            return if (ctrl) when (keyCode) {
                KeyEvent.KEYCODE_F -> Search
                KeyEvent.KEYCODE_N -> New
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> Send
                KeyEvent.KEYCODE_COMMA -> Settings
                KeyEvent.KEYCODE_SLASH -> Help
                KeyEvent.KEYCODE_DPAD_UP -> EditLast
                else -> null
            } else when (keyCode) {
                KeyEvent.KEYCODE_ESCAPE -> Back
                KeyEvent.KEYCODE_F1 -> Help
                KeyEvent.KEYCODE_PAGE_UP -> ScrollOlder
                KeyEvent.KEYCODE_PAGE_DOWN -> ScrollNewer
                else -> null
            }
        }
    }
}

/**
 * The hardware keys of the window ([TgShortcut]) and the volume keys as scroll keys. A page that can act on a command says so with [TgKeyHandler]; the page on top answers (the
 * last one that said so). A key nobody answers is left to the system, so the volume keys keep changing the volume wherever nothing scrolls. Both are the choice of the person.
 */
object TgKeys {
    private class Entry(val owner: Any, val shortcut: TgShortcut, val action: () -> Unit)

    private val entries = ArrayList<Entry>()
    private val taken = HashSet<Int>()

    fun register(owner: Any, shortcut: TgShortcut, action: () -> Unit) { synchronized(entries) { entries.add(Entry(owner, shortcut, action)) } }
    fun unregister(owner: Any, shortcut: TgShortcut) { synchronized(entries) { entries.removeAll { it.owner === owner && it.shortcut == shortcut } } }

    private fun top(shortcut: TgShortcut): (() -> Unit)? = synchronized(entries) { entries.lastOrNull { it.shortcut == shortcut }?.action }

    /** Looks at a key event of the window; true when it was used (then neither the page nor the system sees it). [back] is what Escape does when no page answers it. */
    fun dispatch(event: KeyEvent, back: () -> Unit): Boolean = dispatch(event.keyCode, event.action, event.repeatCount, event.isCtrlPressed, event.isAltPressed, event.isShiftPressed, back)

    internal fun dispatch(keyCode: Int, action: Int, repeat: Int, ctrl: Boolean, alt: Boolean, shift: Boolean, back: () -> Unit): Boolean {
        val shortcut = when {
            // The panic key counts presses of volume down: while it is on, the volume keys do not scroll (a scroll of five presses would wipe the phone).
            keyCode == KeyEvent.KEYCODE_VOLUME_UP && TgLook.volumeScroll && !TgSafe.panic -> TgShortcut.ScrollOlder
            keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && TgLook.volumeScroll && !TgSafe.panic -> TgShortcut.ScrollNewer
            TgLook.keyboard -> TgShortcut.of(keyCode, ctrl, alt, shift)
            else -> null
        } ?: return false
        val volume = keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        val handler = top(shortcut) ?: if (shortcut == TgShortcut.Back) back else return false
        if (action == KeyEvent.ACTION_UP) return taken.remove(keyCode)
        if (action != KeyEvent.ACTION_DOWN) return false
        taken.add(keyCode)
        // Held down, the scroll keys go on; the other commands run once.
        if (repeat == 0 || volume || shortcut == TgShortcut.ScrollOlder || shortcut == TgShortcut.ScrollNewer) handler()
        return true
    }
}

/** Says that this page answers [shortcut] with [action] while it is composed. */
@Composable
fun TgKeyHandler(shortcut: TgShortcut, action: () -> Unit) {
    val current by rememberUpdatedState(action)
    DisposableEffect(shortcut) {
        val owner = Any()
        TgKeys.register(owner, shortcut) { current() }
        onDispose { TgKeys.unregister(owner, shortcut) }
    }
}
