package com.metrowin.metrogram.ui

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Easing and angles shared by every animation: how Windows Phone content settles into place. */
object Motion {
    val Decelerate = CubicBezierEasing(0.1f, 0.9f, 0.2f, 1f)
    val Accelerate = CubicBezierEasing(0.7f, 0f, 0.9f, 0.1f)
    val TurnstileIn = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val TurnstileOut = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    /** How long a page takes to swing in and out, and a dialog to swivel in and out. */
    const val PAGE_IN_MS = 280
    const val PAGE_OUT_MS = 150
    const val DIALOG_IN_MS = 250
    const val DIALOG_OUT_MS = 180

    /** Rotation of an element that is fully "turned away" in the turnstile, and of one edge on in the flip. */
    const val TURNSTILE_DEGREES = 80f
    const val FLIP_DEGREES = 90f

    /** Camera distance, in multiples of the screen density, so rotated elements keep a natural perspective. */
    const val CAMERA = 14f

    /** A duration at the speed the person chose ([Look.speed]). */
    fun ms(full: Int, speed: Int = Look.speed): Int = if (speed == Look.FAST) full * 3 / 5 else full
}

/** The turnstile: the element swings around its left edge like a turnstile arm. [away] is 0 when it faces the screen, 1 when it is turned away behind, -1 when turned away towards the camera. */
fun GraphicsLayerScope.turnstile(away: Float, reduced: Boolean = false, rtl: Boolean = false) {
    compositingStrategy = CompositingStrategy.ModulateAlpha
    if (reduced) {
        alpha = 1f - kotlin.math.abs(away)
        return
    }
    // A wide page (tablet, foldable) is looked at from further, so the perspective stays that of a phone.
    cameraDistance = Motion.CAMERA * density * maxOf(1f, size.width / (400f * density))
    transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0.5f)
    rotationY = (if (rtl) -1 else 1) * Motion.TURNSTILE_DEGREES * away
    alpha = 1f - kotlin.math.abs(away * away * away)
}

/** The flip: the element turns around its middle like a card, edge on when it is [away] (1). The same fade as the turnstile for reduced motion. */
fun GraphicsLayerScope.flip(away: Float, reduced: Boolean = false) {
    compositingStrategy = CompositingStrategy.ModulateAlpha
    if (reduced) {
        alpha = 1f - kotlin.math.abs(away)
        return
    }
    cameraDistance = Motion.CAMERA * density
    transformOrigin = TransformOrigin(0.5f, 0.5f)
    rotationY = Motion.FLIP_DEGREES * away
    alpha = 1f - kotlin.math.abs(away * away * away)
}

/** The way pages change, by [Look.transition]: the turnstile, the flip, or none (the page is just there). */
fun GraphicsLayerScope.swing(away: Float, style: Int, reduced: Boolean = false) = when (style) {
    Look.FLIP -> flip(away, reduced)
    Look.NO_MOTION -> alpha = 1f - kotlin.math.abs(away)
    else -> turnstile(away, reduced)
}

/**
 * The "feather" of Windows Phone: the items of a list come in one after the other, each swinging in around its left edge as the
 * turnstile does, a little later than the one above it. Plays once; with reduced motion the item is just there.
 */
@Composable
fun Modifier.featherRow(index: Int, key: Any? = null): Modifier {
    val reduced = LocalReduceMotion.current
    if (reduced) return this
    val leaving = LocalLeaving.current
    val progress = remember { Animatable(if (index >= FEATHER_ROWS) 1f else 0f) }
    val arrival = LocalArrival.current
    LaunchedEffect(Unit) {
        if (progress.value >= 1f) return@LaunchedEffect
        if (arrival != null) snapshotFlow { arrival.here }.first { it }
        delay(Motion.ms((index * 40).coerceAtMost(420)).toLong())
        progress.animateTo(1f, tween(Motion.ms(340), easing = Motion.Decelerate))
    }
    // The height of the row in the window, a plain holder: only read while drawing.
    val at = remember { floatArrayOf(0f) }
    val window = androidx.compose.ui.platform.LocalWindowInfo.current
    return onGloballyPositioned { if (leaving == null || leaving() == 0f) at[0] = it.positionInWindow().y / window.containerSize.height.coerceAtLeast(1) }.graphicsLayer {
        val out = leaving?.invoke() ?: 0f
        val own = if (out != 0f) featherOut(kotlin.math.abs(out), if (key != null && key == Leaving.last) 1f else at[0]) else 0f
        val coming = 1f - progress.value
        turnstile(if (own > coming) own * kotlin.math.sign(out) else coming)
    }
}

/** How far a row is turned away while its list leaves ([out] 0 to 1): the higher rows go first; the one touched (order 1) goes last. */
internal fun featherOut(out: Float, order: Float): Float = ((out - 0.5f * order.coerceIn(0f, 1f)) * 2f).coerceIn(0f, 1f)

/** How far the list that holds a row has turned away, and the row that was touched. */
val LocalLeaving = androidx.compose.runtime.staticCompositionLocalOf<(() -> Float)?> { null }

object Leaving { var last: Any? = null }

private const val FEATHER_ROWS = 10

/**
 * Windows Phone press feedback: the element sinks and tilts away from the finger, then springs back.
 * Tapping near the right edge pushes the right edge down, and so on. Also what TalkBack and a keyboard see: one button that says its text.
 */
@Composable
fun Modifier.metroPress(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    /** A second touch right after the first (only given when the person turned the gesture on): the single tap then waits for the double-tap time to pass. */
    onDoubleClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    maxTiltDegrees: Float = 9f,
    pressedScale: Float = 0.95f,
    /** Told when the finger goes down (true) and when it is up or the touch is lost (false): for a control that changes colour while pressed. */
    onPressedChange: ((Boolean) -> Unit)? = null,
): Modifier {
    val scope = rememberCoroutineScope()
    val currentPressed by rememberUpdatedState(onPressedChange)
    val tiltX = remember { Animatable(0f) }
    val tiltY = remember { Animatable(0f) }
    val scale = remember { Animatable(1f) }
    val currentClick by rememberUpdatedState(onClick)
    val currentLongClick by rememberUpdatedState(onLongClick)
    val currentDouble by rememberUpdatedState(onDoubleClick)
    val hasLongClick = onLongClick != null
    val hasDouble = onDoubleClick != null
    val tilt = if (LocalReduceMotion.current) 0f else maxTiltDegrees
    // A hardware keyboard: Tab and the arrows come here (focusable), Enter or Space press it, and a ring shows where the focus is.
    var focused by remember { mutableStateOf(false) }
    val ring = LocalMetroColors.current.foreground
    val ringWidth = with(LocalDensity.current) { 2.dp.toPx() }

    return this
        .semantics(mergeDescendants = true) {
            role = Role.Button
            if (enabled) {
                onClick(label = null) { currentClick(); true }
                if (hasLongClick) onLongClick(label = null) { currentLongClick?.invoke(); true }
            } else {
                disabled()
            }
        }
        .onKeyEvent { event ->
            if (enabled && event.type == KeyEventType.KeyUp && event.key in ACTIVATE_KEYS) { currentClick(); true } else false
        }
        .onFocusChanged { focused = it.isFocused }
        .focusable(enabled)
        .graphicsLayer {
            rotationX = tiltX.value
            rotationY = tiltY.value
            scaleX = scale.value
            scaleY = scale.value
            cameraDistance = Motion.CAMERA * density
        }
        .pointerInput(enabled, hasLongClick, hasDouble, tilt) {
            if (!enabled) return@pointerInput
            detectTapGestures(
                onPress = { point ->
                    val dx = (point.x / size.width * 2f - 1f).coerceIn(-1f, 1f)
                    val dy = (point.y / size.height * 2f - 1f).coerceIn(-1f, 1f)
                    scope.launch { tiltY.animateTo(dx * tilt, PressSpring) }
                    scope.launch { tiltX.animateTo(-dy * tilt, PressSpring) }
                    scope.launch { scale.animateTo(pressedScale, PressSpring) }
                    currentPressed?.invoke(true)
                    tryAwaitRelease()
                    currentPressed?.invoke(false)
                    scope.launch { tiltY.animateTo(0f, ReleaseSpring) }
                    scope.launch { tiltX.animateTo(0f, ReleaseSpring) }
                    scope.launch { scale.animateTo(1f, ReleaseSpring) }
                },
                onTap = { currentClick() },
                onDoubleTap = if (hasDouble) ({ currentDouble?.invoke() }) else null,
                onLongPress = if (hasLongClick) ({ currentLongClick?.invoke() }) else null,
            )
        }
        .drawWithContent {
            drawContent()
            if (focused) drawRect(ring, topLeft = Offset(ringWidth / 2, ringWidth / 2), size = Size(size.width - ringWidth, size.height - ringWidth), style = Stroke(ringWidth))
        }
}

private val ACTIVATE_KEYS = setOf(Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter)
private val PressSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
private val ReleaseSpring = spring<Float>(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)

/**
 * A list and the page that takes its place ([page] is null while the list shows), the way Windows Phone does it: the list turns away,
 * then the page turns in; Back turns the page away and then the list comes back. The list stays composed (its scroll and its state are kept)
 * but is out of reach while it is turned away. A page that handles Back itself in [detail] gets it first, and [onBack] is what Back does otherwise:
 * it has to make [page] null.
 */
/** A tablet lying down, or an unfolded one: the list and what is open in it stand side by side. */
@Composable
fun twoPane(): Boolean = androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp >= 720 && it.smallestScreenWidthDp >= 600 }

@Composable
fun <T : Any> PageSwitch(
    page: T?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    list: @Composable () -> Unit,
    /** What the second column says while nothing is open in it. */
    empty: @Composable () -> Unit = {},
    /** Back from [page] leads to another page, not to the list: the list must not show behind. */
    deeper: Boolean = false,
    detail: @Composable (T) -> Unit,
) {
    val screen = androidx.compose.ui.platform.LocalConfiguration.current
    if (twoPane()) {
        val folded = halfFolded()
        @Composable fun Side(m: Modifier) {
            Box(m) {
                if (page != null) { BackHandler(onBack = onBack); key(page) { TurnIn { detail(page) } } } else empty()
            }
        }
        if (folded) Column(modifier.fillMaxSize()) { Side(Modifier.weight(1f).fillMaxWidth()); Box(Modifier.weight(1f).fillMaxWidth()) { list() } }
        else Row(modifier.fillMaxSize()) { Box(Modifier.width((screen.screenWidthDp * 0.4f).coerceIn(300f, 420f).dp).fillMaxHeight()) { list() }; Side(Modifier.weight(1f).fillMaxHeight()) }
        return
    }
    // The system "remove animations" (reduced) and the choice "none" make the page just come; the choice flip turns it like a card instead of a turnstile.
    val reduced = LocalReduceMotion.current
    val style = Look.transition
    val still = style == Look.NO_MOTION
    val inMs = if (still) 1 else if (reduced) 120 else Motion.ms(Motion.PAGE_IN_MS)
    val outMs = if (still) 1 else if (reduced) 120 else Motion.ms(Motion.PAGE_OUT_MS)
    // 1 while the element is turned away, 0 when it faces the screen.
    val away = remember { Animatable(if (page == null) 1f else 0f) }
    val listAway = remember { Animatable(if (page == null) 0f else 1f) }
    var detailOn by remember { mutableStateOf(page != null) }
    var composed by remember { mutableStateOf(page != null) }
    // The page that is on the screen; it keeps what it showed while it turns away, and a new page takes its place when the old one is turned away.
    var shown by remember { mutableStateOf<Any?>(page) }
    // How far the finger that goes back has come, 0 to 1.
    val dragged = remember { Animatable(0f) }
    // The pages gone through, so that a return to one of them turns the other way.
    val trail = remember { ArrayList<Any>() }
    // Where this switch stands on the screen and the page at rest inside it, for what flies into the page ([land]).
    val arrival = remember { Arrival { detailOn } }
    LaunchedEffect(page) {
        if (page != shown) freezeStarts()
        val back = page != null && trail.contains(page)
        if (page == null) trail.clear() else if (back) while (trail.last() != page) trail.removeAt(trail.lastIndex) else trail.add(page)
        when {
            page == null -> {
                // Back before the page came in: it goes, and the list turns back.
                if (!detailOn) { composed = false; listAway.animateTo(0f, tween(inMs, easing = Motion.TurnstileIn)) }
                detailOn = false
            }
            !detailOn -> {
                shown = page
                // The page is built, still unseen, before anything moves: its first frame is the heavy one and must not fall inside the animation.
                composed = true
                settle()
                // The list leaves towards the camera and the page comes from behind; back is the same the other way.
                away.snapTo(1f)
                listAway.animateTo(-1f, tween(outMs, easing = Motion.TurnstileOut))
                detailOn = true
            }
            // From a page to another page (a chat to its info, back to the chat): the old one turns away, the new one turns in.
            page != shown -> {
                away.animateTo(if (back) 1f else -1f, tween(outMs, easing = Motion.TurnstileOut))
                shown = page
                away.snapTo(if (back) -1f else 1f)
                settle()
                away.animateTo(0f, tween(inMs, easing = Motion.TurnstileIn))
            }
        }
    }
    LaunchedEffect(detailOn) {
        if (detailOn) {
            composed = true
            away.animateTo(0f, tween(inMs, easing = Motion.TurnstileIn))
        } else {
            away.animateTo(1f, tween(outMs, easing = Motion.TurnstileOut))
            composed = false
            if (page == null) {
                snapshotFlow { away.value }.first { it >= 1f }
                listAway.animateTo(0f, tween(inMs, easing = Motion.TurnstileIn))
            }
        }
    }
    val leavingList = remember { { listAway.value } }
    Box(modifier.onGloballyPositioned { arrival.at = it.positionInWindow() }) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { swing(if (dragged.value > 0f && !deeper) 0f else listAway.value, style, reduced) }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (listAway.value != 0f) event.changes.forEach { it.consume() }
                        }
                    }
                }
                .then(if (page != null) Modifier.clearAndSetSemantics { } else Modifier),
        ) { androidx.compose.runtime.CompositionLocalProvider(LocalLeaving provides leavingList) { list() } }
        if (composed) {
            Box(
                Modifier.fillMaxSize()
                    // The page follows the finger of Back with the same turnstile.
                    .graphicsLayer { swing(if (dragged.value != 0f) dragged.value * DRAGGED else away.value, style, reduced) }
                    .onGloballyPositioned { arrival.page = it }
                    // A page not yet seen takes no touch.
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (!detailOn) event.changes.forEach { it.consume() }
                            }
                        }
                    },
            ) {
                if (page != null) PredictiveBackHandler { steps ->
                    try {
                        steps.collect { dragged.snapTo(it.progress) }
                        // It goes on from where the finger left it, over the list that is already there.
                        if (dragged.value > 0f) { away.snapTo(dragged.value * DRAGGED); if (!deeper) listAway.snapTo(0f) }
                        dragged.snapTo(0f)
                        onBack()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        // The finger went back where it was: the page springs into place.
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { dragged.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)) }
                        throw e
                    }
                }
                @Suppress("UNCHECKED_CAST")
                androidx.compose.runtime.CompositionLocalProvider(LocalArrival provides arrival) { (shown as T?)?.let { key(it) { detail(it) } } }
            }
        }
    }
}

private const val DRAGGED = 0.6f

/** A page of the wide layout turns in by itself: there is no list to take turns with. */
@Composable
private fun TurnIn(content: @Composable () -> Unit) {
    val reduced = LocalReduceMotion.current
    val style = Look.transition
    val away = remember { Animatable(if (reduced || style == Look.NO_MOTION) 0f else 1f) }
    LaunchedEffect(Unit) { away.animateTo(0f, tween(Motion.ms(Motion.PAGE_IN_MS), easing = Motion.TurnstileIn)) }
    Box(Modifier.graphicsLayer { if (away.value != 0f) swing(away.value, style, reduced) }) { content() }
}

/** Two frames: what was just composed has been measured and drawn. */
private suspend fun settle() = repeat(2) { withFrameNanos { } }

/**
 * The thin scroll bar of Windows Phone: 3.75 dp at the right edge, there while the list is scrolled and gone a moment after.
 * The length of the list is guessed from the rows on screen, so a list of rows of very different heights makes the bar jump a little.
 */
@Composable
fun Modifier.scrollIndicator(state: LazyListState): Modifier {
    val reduced = LocalReduceMotion.current
    val color = LocalMetroColors.current.foreground
    val scrolling = state.isScrollInProgress
    val alpha by animateFloatAsState(
        if (scrolling) 0.6f else 0f,
        if (reduced) snap() else if (scrolling) tween(80) else tween(500, delayMillis = 700),
        label = "scrollIndicator",
    )
    return drawWithContent {
        drawContent()
        if (alpha <= 0f) return@drawWithContent
        val info = state.layoutInfo
        val rows = info.visibleItemsInfo
        if (rows.isEmpty()) return@drawWithContent
        val average = rows.sumOf { it.size }.toFloat() / rows.size
        val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
        val content = average * info.totalItemsCount
        val scrolled = state.firstVisibleItemIndex * average + state.firstVisibleItemScrollOffset
        val (top, length) = scrollThumb(viewport, content, if (info.reverseLayout) content - viewport - scrolled else scrolled, 24.dp.toPx()) ?: return@drawWithContent
        val width = 3.75.dp.toPx()
        drawRect(color.copy(alpha = alpha), Offset(size.width - width, top), Size(width, length))
    }
}

/** The bar of [scrollIndicator]: where it starts and how long it is, in the height of the list. Null when everything fits. */
internal fun scrollThumb(viewport: Float, content: Float, scrolled: Float, minLength: Float): Pair<Float, Float>? {
    if (viewport <= 0f || content <= viewport) return null
    val length = (viewport * viewport / content).coerceIn(minLength.coerceAtMost(viewport), viewport)
    val top = (scrolled / (content - viewport)).coerceIn(0f, 1f) * (viewport - length)
    return top to length
}

/** Whether a foldable stands half open (between a phone and a flat tablet), as its hinge says. */
@Composable
private fun halfFolded(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    var angle by remember { mutableStateOf(180f) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        val sensors = context.getSystemService(android.hardware.SensorManager::class.java)
        val hinge = if (android.os.Build.VERSION.SDK_INT >= 30) sensors?.getDefaultSensor(android.hardware.Sensor.TYPE_HINGE_ANGLE) else null
        val listen = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(event: android.hardware.SensorEvent) { angle = event.values[0] }
            override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {}
        }
        if (hinge != null) sensors?.registerListener(listen, hinge, android.hardware.SensorManager.SENSOR_DELAY_NORMAL)
        onDispose { sensors?.unregisterListener(listen) }
    }
    return angle in 60f..140f
}
