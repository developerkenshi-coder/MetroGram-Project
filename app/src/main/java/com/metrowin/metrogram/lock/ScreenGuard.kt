package com.metrowin.metrogram.lock

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * When the window is `FLAG_SECURE` (no screenshots, no picture in the recent apps): by choice (off by default: screenshots are allowed), always while the lock is closed, always while a secret chat is
 * on the screen, and, with a lock set, while the app is out of sight (the recent apps would show the last page before the lock has closed).
 */
object ScreenGuard {
    private var forcedCount = 0
    private val forcedState = MutableStateFlow(false)

    /** True while a page that must never be captured (a secret chat) is on the screen. */
    val forced: StateFlow<Boolean> = forcedState.asStateFlow()

    /** Counts up when the choice changes, so that the activity looks again. */
    private val _changed = MutableStateFlow(0)
    val changed: StateFlow<Int> = _changed.asStateFlow()

    fun changed() { _changed.value++ }

    @Synchronized
    private fun force(delta: Int) {
        forcedCount += delta
        forcedState.value = forcedCount > 0
    }

    /** Put in a page that must never be captured: the window is secure as long as it stays on the screen, whatever the choice. */
    @Composable
    fun Force() {
        DisposableEffect(Unit) { force(1); onDispose { force(-1) } }
    }

    fun shouldSecure(context: Context, locked: Boolean, forced: Boolean, foreground: Boolean): Boolean =
        SecurityPrefs.secure(context) || forced || locked || (!foreground && AppLock.enabled(context))
}
