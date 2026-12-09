package com.metrowin.metrogram.telegram

import android.app.Activity
import android.app.PictureInPictureParams
import android.util.Rational
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The picture-in-picture of the video: whether the window is the small one now, whether a video plays (so that the home button turns it into one), and its shape. */
object TgPip {
    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    @Volatile var playing = false

    @Volatile var ratio: Rational = Rational(16, 9)

    fun setActive(on: Boolean) { _active.value = on }

    /** The shape of a video of [w] by [h] pixels, kept inside what Android allows (about 2.39 wide to 0.42 tall). */
    fun shape(w: Int, h: Int): Rational {
        if (w <= 0 || h <= 0) return Rational(16, 9)
        val r = w.toDouble() / h
        return when { r > 2.39 -> Rational(239, 100); r < 0.42 -> Rational(42, 100); else -> Rational(w, h) }
    }

    /** Shrinks [a] into the small window; false when the phone does not allow it. */
    fun enter(a: Activity): Boolean = runCatching { a.enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(ratio).build()) }.getOrDefault(false)
}
