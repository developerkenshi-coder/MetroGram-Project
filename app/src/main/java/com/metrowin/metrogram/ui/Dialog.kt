package com.metrowin.metrogram.ui

import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.semantics.heading
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * A dimmed page with [content] in a panel that hangs from the top of the screen like the MessageBox of Windows Phone (the width of the screen,
 * up to 480 dp) and swivels in from its top edge; touching outside it calls [onCancel] (after the panel has gone the same way back).
 * The panel scrolls by itself when its content is long: never put a vertically scrolling list or column in [content] without a fixed height.
 * This is the one dialog of the app: no system `AlertDialog` for a question, a choice or a form.
 */
@Composable
fun DialogFrame(onCancel: () -> Unit, modifier: Modifier = Modifier, title: String? = null, content: @Composable () -> Unit) {
    BoxWithConstraints {
        // No height left (a dialog a page puts after its own filling column) is no place to draw it either.
        if (constraints.hasBoundedHeight && constraints.maxHeight > 0) DialogPanel(onCancel, modifier, title, content)
        // Asked for from inside a scrolling page, where there is no height to fill: it opens in a window of its own, over everything.
        else com.metrowin.metrogram.lock.Unlocked { Dialog({}, DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            val view = LocalView.current
            // The window dims what is behind by itself; the panel already does.
            SideEffect { (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0f) }
            DialogPanel(onCancel, modifier, title, content)
        } }
    }
}

@Composable
private fun DialogPanel(onCancel: () -> Unit, modifier: Modifier, title: String?, content: @Composable () -> Unit) {
    val colors = LocalMetroColors.current
    val currentCancel by rememberUpdatedState(onCancel)
    val scope = rememberCoroutineScope()
    val animated = !LocalReduceMotion.current
    // 1 while the panel is turned away, 0 when it faces the screen.
    val away = remember { Animatable(if (animated) 1f else 0f) }
    LaunchedEffect(Unit) { if (animated) away.animateTo(0f, tween(Motion.ms(Motion.DIALOG_IN_MS), easing = Motion.Decelerate)) }
    var leaving by remember { mutableStateOf(false) }
    fun cancel() {
        if (leaving) return
        if (!animated) { currentCancel(); return }
        leaving = true
        scope.launch {
            away.animateTo(1f, tween(Motion.ms(Motion.DIALOG_OUT_MS), easing = Motion.Accelerate))
            currentCancel()
        }
    }
    // Back closes the dialog (and not the page behind it); the keyboard goes with it; the focus moves into the panel, unless a field in it took it already.
    BackHandler { cancel() }
    val keyboard = LocalSoftwareKeyboardController.current
    DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
    val focus = remember { FocusRequester() }
    var focusInside by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        if (!focusInside) runCatching { focus.requestFocus() }
    }
    Box(
        modifier
            .fillMaxSize()
            .drawBehind { drawRect(colors.background.copy(alpha = 0.85f), alpha = 1f - away.value) }
            .pointerInput(Unit) { detectTapGestures { cancel() } }
            .imePadding()
            .statusBarsPadding()
            // The newer looks float the panel clear of the edges.
            .then(if (classic) Modifier else Modifier.padding(10.dp))
            .navigationBarsPadding(),
        // Every dialog of the app hangs from the bottom, near the thumb.
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    rotationX = SWIVEL_DEGREES * away.value
                    cameraDistance = Motion.CAMERA * density
                    alpha = 1f - away.value * away.value
                }
                .panel()
                .pointerInput(Unit) { detectTapGestures { } }
                // TalkBack announces the pane by its title and can dismiss it; Escape does the same on a keyboard.
                .semantics { if (title != null) paneTitle = title; dismiss { cancel(); true } }
                .onPreviewKeyEvent { if (it.key == Key.Escape && it.type == KeyEventType.KeyUp) { cancel(); true } else false }
                .focusRequester(focus)
                .onFocusChanged { focusInside = it.hasFocus }
                .focusable()
                // On a short screen or with big text the panel scrolls: its last button can always be reached.
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            var pulled by remember { mutableStateOf(0f) }
            Box(
                Modifier.fillMaxWidth().height(20.dp).pointerInput(Unit) {
                    detectVerticalDragGestures(onDragStart = { pulled = 0f }, onVerticalDrag = { change, d -> change.consume(); pulled += d; if (pulled > 40.dp.toPx()) cancel() })
                }.testTag("metro:grip"),
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.width(48.dp).height(4.dp).background(colors.subtle, controlShape(radius = 2.dp))) }
            // The MessageBox of Windows Phone has its title in small capitals above the text.
            if (title != null) MetroText(if (classic) title.uppercase(currentLocale()) else title, size = if (classic) MetroType.Note else MetroType.Subtitle, weight = FontWeight.SemiBold, modifier = (if (LocalStyle.current == ThemeStyle.Glass) Modifier.align(Alignment.CenterHorizontally) else Modifier).semantics { heading() })
            CompositionLocalProvider(LocalInDialog provides true) { content() }
        }
    }
}

private const val SWIVEL_DEGREES = 85f
