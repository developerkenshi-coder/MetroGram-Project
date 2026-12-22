package com.metrowin.metrogram.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent

/** A picture that goes from one place to another between two screens: the first says where it starts from, the second flies in from there. */
private val starts = HashMap<String, Rect>()

/** Where the flight of [key] starts. */
fun Modifier.takeOff(key: String): Modifier = onGloballyPositioned { starts[key] = it.boundsInWindow() }

/** Comes from where [takeOff] left [key], growing or shrinking on the way; with no start, or with less motion, it is just there. */
fun Modifier.land(key: String): Modifier = composed {
    val from = remember(key) { starts[key] }
    var to by remember(key) { mutableStateOf<Rect?>(null) }
    val done = remember(key) { Animatable(if (from == null) 1f else 0f) }
    val still = LocalReduceMotion.current
    LaunchedEffect(key) { if (still) done.snapTo(1f) else done.animateTo(1f, tween(320, easing = Motion.Decelerate)) }
    onGloballyPositioned { if (to == null) to = it.boundsInWindow() }.graphicsLayer {
        val a = from
        val b = to
        val left = 1f - done.value
        if (a != null && left > 0f) {
            if (b == null || b.width <= 0f || b.height <= 0f) alpha = 0f else {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = 1f + (a.width / b.width - 1f) * left
                scaleY = 1f + (a.height / b.height - 1f) * left
                translationX = (a.left - b.left) * left
                translationY = (a.top - b.top) * left
            }
        }
    }
}

/** The buttons of a menu come in one after the other, the higher first. */
fun Modifier.cascade(): Modifier = composed {
    val still = LocalReduceMotion.current
    var row by remember { mutableStateOf(-1) }
    val away = remember { Animatable(if (still) 0f else 1f) }
    LaunchedEffect(row >= 0) { if (row >= 0 && !still) away.animateTo(0f, tween(260, delayMillis = (row * 28).coerceAtMost(280), easing = Motion.Decelerate)) }
    onGloballyPositioned { if (row < 0) row = (it.positionInParent().y / 120f).toInt().coerceAtLeast(0) }.graphicsLayer {
        translationX = away.value * 48f
        alpha = 1f - away.value
    }
}
