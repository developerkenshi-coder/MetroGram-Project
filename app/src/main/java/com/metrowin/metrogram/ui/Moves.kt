package com.metrowin.metrogram.ui

import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent

/** A picture that goes from one place to another between two screens: the first says where it starts from, the second flies in from there. */
private val starts = HashMap<String, LayoutCoordinates>()

/** Places taken while everything stood still, with the moment: they win over a live one, which may be turning away. */
private val frozen = HashMap<String, Pair<Rect, Long>>()

private const val FRESH_MS = 1_000L

/** Where the flight of [key] starts. */
fun Modifier.takeOff(key: String): Modifier = onGloballyPositioned { starts[key] = it }

/** Called before pages move: keeps where everything that can fly is now. */
fun freezeStarts() {
    val now = System.currentTimeMillis()
    frozen.entries.removeAll { now - it.value.second > FRESH_MS }
    starts.entries.removeAll { !it.value.isAttached }
    starts.forEach { (key, at) -> if (key !in frozen) frozen[key] = at.boundsInWindow() to now }
}

/** A flight that starts from a place touched just now ([at] as told by onGloballyPositioned). */
fun depart(key: String, at: LayoutCoordinates?) {
    if (at?.isAttached == true) frozen[key] = at.boundsInWindow() to System.currentTimeMillis()
}

private fun startOf(key: String): Rect? = frozen[key]?.takeIf { System.currentTimeMillis() - it.second <= FRESH_MS }?.first ?: starts[key]?.takeIf { it.isAttached }?.boundsInWindow()

/** The page that is coming: what flies into it aims at the place it has when the page stands still, not while it turns. */
class Arrival(private val coming: () -> Boolean) {
    var at = Offset.Zero
    var page: LayoutCoordinates? = null
    val here: Boolean get() = coming()
    fun rest(it: LayoutCoordinates): Rect = page?.takeIf { p -> p.isAttached }?.localBoundingBoxOf(it, clipBounds = false)?.translate(at) ?: it.boundsInWindow()
}

val LocalArrival = staticCompositionLocalOf<Arrival?> { null }

/** Comes from where [takeOff] or [depart] left [key], growing or shrinking on the way; with no start, or with less motion, it is just there. */
fun Modifier.land(key: String): Modifier = composed {
    val still = LocalReduceMotion.current
    val arrival = LocalArrival.current
    val from = remember(key) { if (still) null else startOf(key) }
    if (from == null) return@composed Modifier
    var to by remember(key) { mutableStateOf<Rect?>(null) }
    val done = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        if (arrival != null) snapshotFlow { arrival.here }.first { it }
        done.animateTo(1f, tween(320, easing = Motion.Decelerate))
    }
    onGloballyPositioned { if (to == null) to = arrival?.rest(it) ?: it.boundsInWindow() }.graphicsLayer {
        val b = to
        val left = 1f - done.value
        if (left > 0f) {
            if (b == null || b.width <= 0f || b.height <= 0f) alpha = 0f else {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = 1f + (from.width / b.width - 1f) * left
                scaleY = 1f + (from.height / b.height - 1f) * left
                translationX = (from.left - b.left) * left
                translationY = (from.top - b.top) * left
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

/** A place that something flies from when it is touched: [mark] goes on it, [go] says that it left. */
class Departure {
    private var at: LayoutCoordinates? = null
    val mark: Modifier = Modifier.onGloballyPositioned { at = it }
    fun go(key: String) = depart(key, at)
}

@Composable
fun rememberDeparture() = remember { Departure() }

/** Something left [key] a moment ago and is waiting for where to land. */
fun departed(key: String): Boolean = frozen[key]?.let { System.currentTimeMillis() - it.second <= FRESH_MS } == true

/** Comes up and in the first time it shows, after [delayMs]; with [bounce] it grows past its size and settles. */
fun Modifier.riseIn(delayMs: Int = 0, bounce: Boolean = false): Modifier = composed {
    val still = LocalReduceMotion.current
    val away = remember { Animatable(if (still) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (still) return@LaunchedEffect
        delay(delayMs.toLong())
        if (bounce) away.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow)) else away.animateTo(0f, tween(Motion.ms(220), easing = Motion.Decelerate))
    }
    graphicsLayer {
        val k = away.value
        if (k != 0f) {
            if (bounce) { scaleX = 1f - 0.6f * k; scaleY = scaleX } else translationY = k * 24.dp.toPx()
            alpha = (1f - k).coerceIn(0f, 1f)
        }
    }
}

/** A line that opens in height the first time it shows. */
fun Modifier.openIn(): Modifier = composed {
    val still = LocalReduceMotion.current
    val open = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { open.animateTo(1f, tween(Motion.ms(260), easing = Motion.Decelerate)) }
    clipToBounds().layout { measurable, constraints ->
        val p = measurable.measure(constraints)
        layout(p.width, (p.height * open.value).toInt()) { p.place(0, 0) }
    }
}

/** A number that changed comes in from below, as on a wheel. */
fun Modifier.rollOnChange(value: Any?): Modifier = composed {
    val still = LocalReduceMotion.current
    val away = remember { Animatable(0f) }
    var seen by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        if (value == seen) return@LaunchedEffect
        seen = value
        if (!still) { away.snapTo(1f); away.animateTo(0f, tween(Motion.ms(220), easing = Motion.Decelerate)) }
    }
    graphicsLayer { if (away.value > 0f) { translationY = away.value * size.height; alpha = 1f - away.value } }
}

/** What was rewritten fades from the old to the new. */
fun Modifier.fadeOnChange(value: Any?): Modifier = composed {
    val still = LocalReduceMotion.current
    val shown = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        if (value == seen) return@LaunchedEffect
        seen = value
        if (!still) { shown.snapTo(0.15f); shown.animateTo(1f, tween(Motion.ms(260))) }
    }
    graphicsLayer { if (shown.value < 1f) { alpha = shown.value; compositingStrategy = CompositingStrategy.ModulateAlpha } }
}

private const val CELLS = 12

/** The same scattered order every time: which square goes first. */
private fun scatter(x: Int, y: Int): Float = Math.floorMod(x * 73_856_093 xor y * 19_349_663, 997) / 997f

/** What is deleted goes away in little squares, [gone] from 0 to 1. */
fun Modifier.dissolve(gone: () -> Float): Modifier = graphicsLayer { if (gone() > 0f) compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val k = gone()
    if (k <= 0f) return@drawWithContent
    val side = size.width / CELLS / 2
    for (x in 0 until CELLS * 2) for (y in 0..(size.height / side).toInt()) if (scatter(x, y) < k) drawRect(Color.Black, Offset(x * side, y * side), Size(side + 1f, side + 1f), blendMode = BlendMode.Clear)
}

/** What was hidden comes out of a cloud of squares once [shown] turns true. */
fun Modifier.uncovering(shown: Boolean, color: Color): Modifier = composed {
    val still = LocalReduceMotion.current
    val done = remember { Animatable(1f) }
    var was by remember { mutableStateOf(shown) }
    LaunchedEffect(shown) {
        if (shown == was) return@LaunchedEffect
        was = shown
        if (shown && !still) { done.snapTo(0f); done.animateTo(1f, tween(Motion.ms(450))) }
    }
    drawWithContent {
        drawContent()
        val k = done.value
        if (k >= 1f) return@drawWithContent
        val side = 4.dp.toPx()
        for (x in 0..(size.width / side).toInt()) for (y in 0..(size.height / side).toInt()) if (scatter(x, y) > k) drawRect(color, Offset(x * side, y * side - k * side * 2), Size(side * (1f - k), side * (1f - k)))
    }
}

/** Closing what flew in from [key] sends it back there first: put the first on what flew, call the second instead of [close]. */
@Composable
fun homeward(key: String, close: () -> Unit): Pair<Modifier, () -> Unit> {
    val still = LocalReduceMotion.current
    val back = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val at = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val modifier = Modifier.onGloballyPositioned { at[0] = it }.graphicsLayer {
        val a = starts[key]?.takeIf { it.isAttached }?.boundsInWindow()
        val b = at[0]?.takeIf { it.isAttached }?.boundsInWindow()
        val k = back.value
        if (k > 0f && a != null && b != null && b.width > 0f && b.height > 0f) {
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = 1f + (a.width / b.width - 1f) * k
            scaleY = 1f + (a.height / b.height - 1f) * k
            translationX = (a.left - b.left) * k
            translationY = (a.top - b.top) * k
        }
    }
    return modifier to {
        if (still || starts[key]?.isAttached != true) close()
        else if (back.value == 0f) scope.launch { back.animateTo(1f, tween(Motion.ms(220), easing = Motion.Decelerate)); close() }.let { }
    }
}
