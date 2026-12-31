package com.metrowin.metrogram.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import java.util.Locale

/** The outline of a Windows Phone button and text box: 3 px of a screen 480 wide. */
private val BUTTON_BORDER = 2.25.dp

/** What a button is for: [Normal] is the plain one, [Primary] the answer a dialog wants (in the accent), [Danger] a thing that cannot be undone (red). */
enum class ButtonRole { Normal, Primary, Danger }

/** True inside a [DialogFrame]: the buttons there are lower case, like the MessageBox of Windows Phone. */
internal val LocalInDialog = staticCompositionLocalOf { false }

/** True on the long pages of commands: there a button is a row of a list, not an outlined box. */
val LocalButtonRows = staticCompositionLocalOf { false }

/** Windows Phone buttons are plain outlined rectangles that fill with the accent while touched. A [role] other than [ButtonRole.Normal] fills it with the accent or the red of a danger. */
@Composable
fun MetroButton(text: String, modifier: Modifier = Modifier, role: ButtonRole = ButtonRole.Normal, onLongClick: (() -> Unit)? = null, mark: Mark? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = LocalMetroColors.current
    var pressed by remember { mutableStateOf(false) }
    val pressable = modifier.metroPress(enabled = enabled, onClick = onClick, onLongClick = onLongClick, onPressedChange = { pressed = it })
    val fill = when (role) {
        ButtonRole.Normal -> null
        ButtonRole.Primary -> LocalAccent.current
        ButtonRole.Danger -> Danger
    }
    if (LocalButtonRows.current && !LocalInDialog.current) {
        val ink = if (pressed) onAccent() else if (!enabled) colors.subtle else when (role) { ButtonRole.Danger -> Danger; ButtonRole.Primary -> LocalAccent.current; else -> colors.foreground }
        Row(pressable.background(if (pressed) LocalAccent.current else Color.Transparent).heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            // A row without a sign keeps its words in line with the others.
            Box(Modifier.size(20.dp)) { if (mark != null) MarkIcon(mark, 20.dp, Modifier, ink) }
            MetroText(text, size = 18.sp, weight = FontWeight.Normal, color = ink)
        }
        return
    }
    val old = classic
    val shape = controlShape(pressed)
    val moved = if (LocalInDialog.current) pressable.cascade() else pressable
    val moving = if (old) moved else moved.clip(shape)
    val surface = if (!enabled) moving.border(BUTTON_BORDER, colors.subtle.copy(alpha = 0.5f), shape)
    else if (fill != null) moving.border(BUTTON_BORDER, fill, shape).background(fill)
    // Outside Windows Phone a plain button is a filled surface; the outline is left for high contrast.
    else if (!old) moving.background(if (pressed) LocalAccent.current else colors.surface).border(BUTTON_BORDER, if (Look.contrast) colors.foreground else colors.foreground.copy(alpha = 0.14f), shape)
    else moving.border(BUTTON_BORDER, colors.foreground).background(if (pressed) LocalAccent.current else Color.Transparent)
    val ink = when {
        !enabled -> colors.subtle
        role == ButtonRole.Danger -> Color.White
        role == ButtonRole.Primary || pressed -> onAccent()
        else -> colors.foreground
    }
    val label = if (LocalInDialog.current && old) text.lowercase(currentLocale()) else text
    Box(surface.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 11.dp), contentAlignment = Alignment.Center) {
        if (mark != null) MarkIcon(mark, 22.dp, Modifier.align(Alignment.CenterStart), ink)
        MetroText(label, Modifier.padding(horizontal = if (mark != null) 30.dp else 0.dp), size = 17.sp, weight = FontWeight.SemiBold, color = ink, textAlign = TextAlign.Center)
    }
}

/** A line of small subdued text under something. */
@Composable
fun PageNote(text: String, modifier: Modifier = Modifier) {
    MetroText(text, size = MetroType.Note, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, lineHeight = 19.sp, modifier = modifier)
}

/**
 * A text field that is removed (a page changes, a dialog closes) while it has the focus leaves the keyboard of Android on the screen
 * with nothing to type in: this puts the keyboard away when the field goes.
 */
@Composable
private fun Modifier.hideKeyboardWhenGone(): Modifier {
    val keyboard = LocalSoftwareKeyboardController.current
    // Whether the field ever had the focus: the focus can leave a moment before the field does (a page changes), and the keyboard stays.
    var hadFocus by remember { mutableStateOf(false) }
    val hadFocusNow by rememberUpdatedState(hadFocus)
    DisposableEffect(Unit) { onDispose { if (hadFocusNow) keyboard?.hide() } }
    return this.onFocusChanged { if (it.isFocused) hadFocus = true }
}

/**
 * The TextBox of Windows Phone, quiet in both themes: a filled box at rest (a grey that does not glare on black), and while it is typed in
 * the page itself with a border of 3 px in the accent.
 */
@Composable
fun MetroTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearch: (() -> Unit)? = null,
    /** Shows dots instead of the letters, and tells the keyboard not to learn or suggest the text. */
    password: Boolean = false,
    /** The keyboard to show: digits for a number, the letters otherwise. */
    keyboardType: KeyboardType = KeyboardType.Text,
    /** False for a text of several lines: the field grows and the keyboard has a new line key instead of search. */
    singleLine: Boolean = true,
    /** The key at the bottom right: a search field says so; a field that sends its form says "go", any other "done". */
    action: ImeAction = if (onSearch != null) ImeAction.Go else ImeAction.Done,
    capital: KeyboardCapitalization = KeyboardCapitalization.None,
    /** A name, an address, a code: the keyboard neither corrects nor capitalizes it. */
    plain: Boolean = false,
) {
    val colors = LocalMetroColors.current
    var focused by remember { mutableStateOf(false) }
    val ink = colors.foreground
    val accent = LocalAccent.current
    val shape = controlShape(focused, 26.dp)
    val surface = Modifier.fillMaxWidth().heightIn(min = 52.dp).then(if (classic) Modifier else Modifier.clip(shape))
        .background(if (!classic) colors.surface else if (focused) Color.Transparent else if (colors.dark) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.12f))
        .border(BUTTON_BORDER, if (focused) accent else if (classic) Color.Transparent else colors.foreground.copy(alpha = if (Look.contrast) 1f else 0.14f), shape)
    // Windows Phone keeps the name of a field over it: once something is typed the placeholder is gone, so it moves up. Not for search.
    Column(modifier) {
    if (classic && value.isNotEmpty() && onSearch == null && action != ImeAction.Search) MetroText(placeholder, size = MetroType.Note, weight = FontWeight.Normal, color = colors.subtle, modifier = Modifier.padding(bottom = 2.dp))
    Row(surface.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) MetroText(placeholder, size = 19.sp, color = ink.copy(alpha = 0.72f))
            // The selection of Windows Phone is the accent itself.
            CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(accent, accent.copy(alpha = 0.5f))) {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = singleLine,
                    textStyle = TextStyle(color = ink, fontSize = 19.sp, fontFamily = MetroFont, fontWeight = LocalStyle.current.weight(FontWeight.Light)),
                    cursorBrush = SolidColor(if (classic) accent else ink),
                    keyboardOptions = KeyboardOptions(
                        imeAction = if (singleLine) action else ImeAction.Default,
                        capitalization = capital,
                        keyboardType = if (password) (if (keyboardType == KeyboardType.Number) KeyboardType.NumberPassword else KeyboardType.Password) else keyboardType,
                        autoCorrectEnabled = !password && !plain,
                    ),
                    visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                    // With nothing to run, the keyboard keeps what it does by itself (Done puts it away).
                    keyboardActions = onSearch?.let { run -> KeyboardActions(onSearch = { run() }, onGo = { run() }, onDone = { run() }) } ?: KeyboardActions.Default,
                    modifier = Modifier.fillMaxWidth().hideKeyboardWhenGone().onFocusChanged { focused = it.isFocused },
                )
            }
        }
        if (focused && value.isNotEmpty()) {
            val description = stringResource(R.string.search_clear)
            // A cross drawn, not typed: it does not depend on the font.
            Canvas(
                Modifier.padding(start = 8.dp).size(48.dp).semantics { contentDescription = description }
                    .pointerInput(Unit) { detectTapGestures { onValueChange("") } }.padding(16.dp),
            ) {
                val stroke = 2.dp.toPx()
                drawLine(ink, Offset(0f, 0f), Offset(size.width, size.height), stroke)
                drawLine(ink, Offset(size.width, 0f), Offset(0f, size.height), stroke)
            }
        }
    }
    }
}

/**
 * The same box for a text whose selection matters (the box of a message, where a button styles what is selected): the text and the selection travel together in [value].
 * [readOnly] lets the text be selected and not changed (the part of a message to quote).
 */
@Composable
fun MetroTextBox(value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit, placeholder: String, modifier: Modifier = Modifier, readOnly: Boolean = false) {
    val colors = LocalMetroColors.current
    var focused by remember { mutableStateOf(false) }
    val ink = colors.foreground
    val accent = LocalAccent.current
    val shape = controlShape(focused, 26.dp)
    val surface = modifier.fillMaxWidth().heightIn(min = 52.dp).then(if (classic) Modifier else Modifier.clip(shape))
        .background(if (!classic) colors.surface else if (focused) Color.Transparent else if (colors.dark) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.12f))
        .border(BUTTON_BORDER, if (focused) accent else if (classic) Color.Transparent else colors.foreground.copy(alpha = if (Look.contrast) 1f else 0.14f), shape)
    Box(surface.padding(horizontal = 14.dp, vertical = 6.dp), contentAlignment = Alignment.CenterStart) {
        if (value.text.isEmpty()) MetroText(placeholder, size = 19.sp, color = ink.copy(alpha = 0.72f))
        CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(accent, accent.copy(alpha = 0.5f))) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                readOnly = readOnly,
                textStyle = TextStyle(color = ink, fontSize = 19.sp, fontFamily = MetroFont, fontWeight = LocalStyle.current.weight(FontWeight.Light)),
                cursorBrush = SolidColor(if (classic) accent else ink),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default, capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().hideKeyboardWhenGone().onFocusChanged { focused = it.isFocused },
            )
        }
    }
}

/** The CheckBox of Windows Phone: a square with a large tick, and its words. */
@Composable
fun CheckLine(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val ink = if (on) LocalAccent.current else LocalMetroColors.current.foreground
    Row(modifier.fillMaxWidth().semantics { selected = on }.metroPress(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        if (classic) MarkIcon(if (on) Mark.BoxOn else Mark.Box, 22.dp, Modifier.padding(end = 8.dp), ink)
        else {
            // A round tick as on iOS, or a leaf.
            val shape = if (LocalStyle.current == ThemeStyle.Glass) androidx.compose.foundation.shape.CircleShape else leaf(10.dp)
            val accent = LocalAccent.current
            Box(Modifier.padding(end = 10.dp).size(24.dp).clip(shape).background(if (on) accent else Color.Transparent).border(2.dp, if (on) accent else LocalMetroColors.current.subtle, shape), contentAlignment = Alignment.Center) {
                if (on) MarkIcon(Mark.Check, 16.dp, color = onAccent())
            }
        }
        MetroText(text, size = MetroType.Body, weight = FontWeight.SemiBold, color = ink)
    }
}
