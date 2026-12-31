package com.metrowin.metrogram.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.hypot

/** A sign that is drawn from left to right each time [state] changes (not when it first shows). */
@Composable
fun Modifier.drawnOnChange(state: Any?): Modifier {
    val still = LocalReduceMotion.current
    val done = remember { Animatable(1f) }
    val first = remember { state }
    var changed by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (state != first) changed = true
        if (changed && !still) { done.snapTo(0f); done.animateTo(1f, tween(360)) }
    }
    return drawWithContent { if (done.value >= 1f) drawContent() else clipRect(right = size.width * done.value) { this@drawWithContent.drawContent() } }
}

/** A row that folds away around its top edge and then says so: the archive of Windows Phone mail. */
@Composable
fun Modifier.foldAway(now: Boolean, done: () -> Unit): Modifier {
    val still = LocalReduceMotion.current
    val away = remember { Animatable(0f) }
    val current by rememberUpdatedState(done)
    LaunchedEffect(now) {
        if (!now) { away.snapTo(0f); return@LaunchedEffect }
        if (!still) away.animateTo(1f, tween(Motion.ms(220), easing = Motion.Accelerate))
        current()
    }
    return graphicsLayer { if (away.value > 0f) { transformOrigin = TransformOrigin(0.5f, 0f); rotationX = -90f * away.value; alpha = 1f - away.value; cameraDistance = Motion.CAMERA * density } }
}

/** The page behind a menu steps back a little. */
@Composable
fun Modifier.steppedBack(back: Boolean): Modifier {
    val still = LocalReduceMotion.current
    val k = animateFloatAsState(if (back && !still) 1f else 0f, tween(Motion.ms(200), easing = Motion.Decelerate), label = "back")
    return graphicsLayer { if (k.value > 0f) { scaleX = 1f - 0.06f * k.value; scaleY = scaleX } }
}

/** The width of [content] rounded up to steps of [step] pixels (never over what there is): for bubbles of a few fixed widths. */
internal fun stepped(width: Int, step: Int, max: Int): Int = if (step <= 0) width else (((width + step - 1) / step) * step).coerceIn(width, maxOf(width, max))

/** Put before the background: the background is drawn at the stepped width, the words stay at their side of it. */
fun Modifier.stepWidth(steps: Int, atEnd: Boolean): Modifier = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    val max = if (constraints.hasBoundedWidth) constraints.maxWidth else p.width
    val w = stepped(p.width, max / steps, max)
    layout(w, p.height) { p.place(if (atEnd) w - p.width else 0, 0) }
}

/** The list that is pulled past its end is squeezed, as on Windows Phone (no glow, no stretch). */
object SquashOverscroll : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = Squash()
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 1
}

private class Squash : OverscrollEffect {
    /** How far past the end, in pixels: positive at the top, negative at the bottom. */
    private var pulled = 0f
    private val back = Animatable(0f)
    private var layer: SquashNode? = null

    private fun set(v: Float) { pulled = v; layer?.let { if (it.isAttached) it.invalidatePlacement() } }

    override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset): Offset {
        // A pull the other way first gives back what was squeezed.
        var used = 0f
        if (pulled != 0f && delta.y * pulled < 0f) {
            used = if (abs(delta.y) > abs(pulled)) -pulled else delta.y
            set(pulled + used)
        }
        val left = Offset(delta.x, delta.y - used)
        val consumed = performScroll(left)
        val over = left.y - consumed.y
        if (source == NestedScrollSource.UserInput && abs(over) > 0.5f) set(pulled + over)
        return Offset(consumed.x, consumed.y + used)
    }

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
        performFling(velocity)
        if (pulled != 0f) {
            back.snapTo(pulled)
            back.animateTo(0f, tween(220, easing = Motion.Decelerate)) { set(value) }
        }
    }

    override val isInProgress: Boolean get() = pulled != 0f

    override val node: DelegatableNode = SquashNode().also { layer = it }

    private inner class SquashNode : Modifier.Node(), LayoutModifierNode {
        override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
            val p = measurable.measure(constraints)
            return layout(p.width, p.height) {
                p.placeWithLayer(0, 0) {
                    val k = pulled
                    if (k != 0f && size.height > 0f) {
                        transformOrigin = TransformOrigin(0.5f, if (k > 0f) 0f else 1f)
                        scaleY = 1f - (abs(k) / size.height * 0.25f).coerceAtMost(0.08f)
                    }
                }
            }
        }
    }
}

/**
 * The ListPicker of Windows Phone: the chosen value in a box. With few choices it opens in place; with more it takes a page of its own
 * with a square of colour (or of outline) by each.
 */
@Composable
fun ListPicker(label: String, options: List<String>, chosen: Int, tag: String, modifier: Modifier = Modifier, swatch: ((Int) -> Color)? = null, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val colors = LocalMetroColors.current
    val accent = LocalAccent.current
    val long = options.size > SHORT_LIST
    val line: @Composable (Int) -> Unit = { i ->
        Row(Modifier.fillMaxWidth().semantics { selected = i == chosen }.metroPress(onClick = { open = false; onPick(i) }).padding(vertical = 10.dp).testTag("$tag:$i"), verticalAlignment = Alignment.CenterVertically) {
            if (long) Box(Modifier.padding(end = 14.dp).size(32.dp).then(if (swatch != null) Modifier.background(swatch(i), controlShape(radius = 12.dp)) else Modifier.border(2.dp, colors.foreground, controlShape(radius = 12.dp))))
            MetroText(options[i], size = if (long) 24.sp else 19.sp, weight = FontWeight.Light, color = if (i == chosen) accent else colors.foreground, maxLines = 1)
        }
    }
    Column(modifier.fillMaxWidth()) {
        MetroText(label, size = MetroType.Note, weight = FontWeight.Normal, color = colors.subtle)
        Column(Modifier.fillMaxWidth().then(if (LocalReduceMotion.current) Modifier else Modifier.animateContentSize()).border(2.dp, if (open) accent else colors.foreground.copy(alpha = 0.4f), controlShape()).padding(horizontal = 14.dp)) {
            if (open && !long) options.indices.forEach { line(it) }
            else Row(Modifier.fillMaxWidth().metroPress(onClick = { open = true }).padding(vertical = 12.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (swatch != null) Box(Modifier.size(20.dp).background(swatch(chosen), controlShape(radius = 8.dp)))
                MetroText(options.getOrNull(chosen).orEmpty(), size = 19.sp, maxLines = 1)
            }
        }
    }
    if (open && long) DialogFrame({ open = false }, title = label) { Column { options.indices.forEach { line(it) } } }
}

private const val SHORT_LIST = 5

/** A new accent spreads from the square that was touched. */
object AccentWave {
    var from by mutableStateOf<Offset?>(null)
        private set
    private var colour = Color.Transparent
    fun start(at: Offset, c: Color) { colour = c; from = at }

    @Composable
    fun Host() {
        val at = from ?: return
        val p = remember(at) { Animatable(0f) }
        LaunchedEffect(at) { p.animateTo(1f, tween(Motion.ms(520), easing = Motion.Decelerate)); from = null }
        Canvas(Modifier.fillMaxSize()) { drawCircle(colour, hypot(size.width, size.height) * p.value, at, alpha = 0.55f * (1f - p.value)) }
    }
}

/** The scroll bar of [scrollIndicator] for a page that is one scrolling column. */
@Composable
fun Modifier.scrollIndicator(state: androidx.compose.foundation.ScrollState): Modifier {
    val ink = LocalMetroColors.current.foreground
    val alpha = animateFloatAsState(if (state.isScrollInProgress) 0.6f else 0f, if (state.isScrollInProgress) tween(80) else tween(500, delayMillis = 700), label = "scrollbar")
    return drawWithContent {
        drawContent()
        if (alpha.value <= 0f) return@drawWithContent
        val viewport = state.viewportSize.toFloat()
        val (top, length) = scrollThumb(viewport, viewport + state.maxValue, state.value.toFloat(), 24.dp.toPx()) ?: return@drawWithContent
        drawRect(ink.copy(alpha = alpha.value), Offset(size.width - 3.75.dp.toPx(), top), androidx.compose.ui.geometry.Size(3.75.dp.toPx(), length))
    }
}

/**
 * The page Windows Phone showed before the system asked for a permission: why, in the words of the app, and a button that goes on to the
 * question. [ask] is the launch of the question; the returned function shows the page first. [dialog] must be in the composition.
 */
class Explained(private val show: () -> Unit) { operator fun invoke() = show() }

@Composable
fun rememberExplained(why: Int, ask: () -> Unit): Explained {
    var open by remember { mutableStateOf(false) }
    // A window of its own: whoever asks may be a button in a row, with no room for a page.
    if (open) com.metrowin.metrogram.lock.Unlocked { androidx.compose.ui.window.Dialog({ open = false }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DialogFrame({ open = false }, title = androidx.compose.ui.res.stringResource(com.metrowin.metrogram.R.string.tg_wp2_perm_title)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PageNote(androidx.compose.ui.res.stringResource(why))
                MetroButton(androidx.compose.ui.res.stringResource(com.metrowin.metrogram.R.string.tg_wp2_perm_go), Modifier.fillMaxWidth().testTag("metro:perm:go"), ButtonRole.Primary) { open = false; ask() }
            }
        }
    } }
    return remember { Explained { open = true } }
}
