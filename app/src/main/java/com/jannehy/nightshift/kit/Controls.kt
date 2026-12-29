package com.jannehy.nightshift.kit

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

val CardShape = RoundedCornerShape(16.dp)

/** A card on the page: 16 dp round, 16 dp of air. */
@Composable
fun Card(modifier: Modifier = Modifier, padding: Dp = 16.dp, spacing: Dp = 0.dp, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val touch = remember { MutableInteractionSource() }
    Column(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.pressFade(touch, 0.75f) else Modifier).clip(CardShape).background(LocalPalette.current.card)
            .then(if (onClick != null) Modifier.clickable(touch, null, role = Role.Button, onClick = onClick) else Modifier).padding(padding),
        verticalArrangement = Arrangement.spacedBy(spacing), content = content,
    )
}

/** iOS' wheel of eight spokes. [filled]: how many of them stand while it is being pulled. */
@Composable
fun Spinner(size: Dp = 20.dp, color: Color = LocalPalette.current.secondary, turning: Boolean = true, filled: () -> Float = { 1f }) {
    val turn = if (turning) rememberInfiniteTransition(label = "wheel").animateFloat(0f, 8f, infiniteRepeatable(tween(800, easing = LinearEasing), RepeatMode.Restart), label = "wheel") else null
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension / 2
        val lead = turn?.value?.toInt() ?: 7
        for (i in 0 until 8) {
            if (turn == null && i >= filled() * 8) continue
            val behind = ((lead - i) % 8 + 8) % 8
            val a = (i / 8f * 2 * PI - PI / 2).toFloat()
            val way = Offset(cos(a), sin(a))
            drawLine(color, center + way * (r * 0.48f), center + way * (r * 0.9f), r * 0.2f, StrokeCap.Round, alpha = if (turn == null) 1f else 1f - behind * 0.105f)
        }
    }
}

/** A button filled with the app's colour; [small] is the one that stands beside words. */
@Composable
fun ProminentButton(
    text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, busy: Boolean = false,
    fill: Color? = null, on: Color? = null, small: Boolean = false, onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val touch = remember { MutableInteractionSource() }
    val live = enabled && !busy
    val ink = if (enabled) on ?: palette.onAccent else palette.tertiary
    Row(
        modifier.pressFade(touch, 0.7f).clip(CircleShape).background(if (enabled) fill ?: palette.accent else palette.fill).heightIn(min = if (small) 34.dp else 46.dp)
            .clickable(touch, null, enabled = live, role = Role.Button, onClick = onClick).padding(horizontal = if (small) 12.dp else 18.dp, vertical = if (small) 5.dp else 8.dp),
        horizontalArrangement = Arrangement.spacedBy(if (small) 4.dp else 8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) Spinner(if (small) 17.dp else 20.dp, ink) else if (icon != null) Symbol(icon, if (small) 20.dp else 22.dp, ink)
        Text(text, style = if (small) Type.subheadline.medium() else Type.body.medium(), color = ink, maxLines = 2, align = TextAlign.Center)
    }
}

/** A small capsule in a veil of the app's colour, its words in the colour itself; without [text] a round one. */
@Composable
fun TintedButton(
    text: String?, icon: ImageVector? = null, modifier: Modifier = Modifier, label: String? = null, enabled: Boolean = true, busy: Boolean = false,
    height: Dp = 32.dp, color: Color? = null, onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val tint = if (enabled) color ?: palette.accent else palette.tertiary
    val touch = remember { MutableInteractionSource() }
    Row(
        modifier.pressFade(touch).height(height).clip(CircleShape).background(if (enabled) tint.copy(alpha = if (palette.dark) 0.24f else 0.15f) else palette.fill)
            .clickable(touch, null, enabled = enabled && !busy, role = Role.Button, onClick = onClick)
            .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
            .defaultMinSize(minWidth = height).padding(horizontal = if (text == null) (height.value * 0.27f).dp else 13.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) Spinner(16.dp, tint) else if (icon != null) Symbol(icon, if (height > 38.dp) 23.dp else 18.dp, tint)
        if (text != null) Text(text, style = Type.subheadline.medium(), color = tint, maxLines = 1)
    }
}

/** A word to touch in the app's colour, with nothing around it. */
@Composable
fun WordButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, trailing: ImageVector? = null, style: TextStyle = Type.body, color: Color? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val touch = remember { MutableInteractionSource() }
    val tint = if (enabled) color ?: palette.accent else palette.tertiary
    Row(
        modifier.pressFade(touch).clickable(touch, null, enabled = enabled, role = Role.Button, onClick = onClick).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { Symbol(it, 20.dp, tint) }
        Text(text, Modifier.weight(1f, false), style, tint, maxLines = 2)
        trailing?.let { Symbol(it, 17.dp, tint) }
    }
}

/** A symbol to touch, in a square large enough for a finger. */
@Composable
fun IconButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, size: Dp = 22.dp, color: Color? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val touch = remember { MutableInteractionSource() }
    Box(
        modifier.size(40.dp).pressFade(touch).clickable(touch, null, enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Symbol(icon, size, if (enabled) color ?: palette.accent else palette.tertiary) }
}

/** One of several, in a row of capsules. */
@Composable
fun Chip(text: String, chosen: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val ground by animateColorAsState(if (chosen) palette.accent else palette.card, tween(180), label = "chip")
    Box(
        Modifier.height(32.dp).clip(CircleShape).background(ground)
            .selectable(chosen, remember { MutableInteractionSource() }, null, role = Role.Tab, onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = if (chosen) Type.footnote.semibold() else Type.footnote, color = if (chosen) palette.onAccent else palette.secondary, maxLines = 1) }
}

/** iOS' row of choices with a sliding thumb. */
@Composable
fun Segmented(options: List<String>, chosen: Int, modifier: Modifier = Modifier, onChoose: (Int) -> Unit) {
    val palette = LocalPalette.current
    val haptics = LocalHapticFeedback.current
    BoxWithConstraints(modifier.fillMaxWidth().height(34.dp).clip(CircleShape).background(palette.fill)) {
        val cell = maxWidth / options.size
        val at by animateDpAsState(cell * chosen, iosSpring(0.32, 0.1), label = "thumb")
        Box(
            Modifier.offset { androidx.compose.ui.unit.IntOffset(at.roundToPx(), 0) }.width(cell).fillMaxHeight().padding(2.dp)
                .shadow(if (palette.dark) 0.dp else 2.dp, CircleShape).background(if (palette.dark) Color(0xFF6C6C71) else Color.White, CircleShape),
        )
        Row(Modifier.matchParentSize()) {
            options.forEachIndexed { i, text ->
                Box(
                    Modifier.weight(1f).fillMaxHeight().selectable(i == chosen, remember { MutableInteractionSource() }, null, role = Role.Tab) {
                        if (i != chosen) { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); onChoose(i) }
                    },
                    contentAlignment = Alignment.Center,
                ) { Text(text, Modifier.padding(horizontal = 6.dp), Type.face(14f, 18f, androidx.compose.ui.text.font.FontWeight.Medium), maxLines = 1) }
            }
        }
    }
}

/** iOS 26's switch, on in the app's colour. */
@Composable
fun Switch(on: Boolean, enabled: Boolean = true) {
    val palette = LocalPalette.current
    val at by animateFloatAsState(if (on) 1f else 0f, iosSpring(0.28, 0.05), label = "switch")
    val ground by animateColorAsState(if (on) palette.accent else if (palette.dark) Color(0xFF39393D) else Color(0xFFE1E1E6), tween(180), label = "switch ground")
    Box(Modifier.graphicsLayer { alpha = if (enabled) 1f else 0.45f }.size(63.dp, 28.dp).clip(CircleShape).background(ground), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(((2 + 20 * at) * density).roundToInt(), 0) }.size(39.dp, 24.dp).clip(CircleShape).background(Color.White))
    }
}

/** iOS 26's slider: a thin line and a white capsule. */
@Composable
fun Slider(value: Float, range: ClosedFloatingPointRange<Float>, step: Float, modifier: Modifier = Modifier, label: String = "", onChange: (Float) -> Unit) {
    val palette = LocalPalette.current
    val haptics = LocalHapticFeedback.current
    val latest by rememberUpdatedState(onChange)
    val now by rememberUpdatedState(value)
    val thumb = 38.dp
    BoxWithConstraints(
        modifier.fillMaxWidth().height(32.dp).semantics {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(value, range)
            setProgress { latest(it.coerceIn(range)); true }
        },
        contentAlignment = Alignment.CenterStart,
    ) {
        val part = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
        val way = maxWidth - thumb
        fun at(x: Float, width: Float, thumbWidth: Float) {
            val p = ((x - thumbWidth / 2) / (width - thumbWidth)).coerceIn(0f, 1f)
            val raw = range.start + p * (range.endInclusive - range.start)
            val next = (range.start + ((raw - range.start) / step).roundToInt() * step).coerceIn(range)
            if (next != now) { haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick); latest(next) }
        }
        Box(
            Modifier.matchParentSize()
                .pointerInput(range, step) { detectTapGestures { at(it.x, size.width.toFloat(), thumb.toPx()) } }
                .pointerInput(range, step) { detectDragGestures { change, _ -> change.consume(); at(change.position.x, size.width.toFloat(), thumb.toPx()) } },
        )
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(palette.fillStrong))
        Box(Modifier.width(way * part + thumb / 2).height(6.dp).clip(CircleShape).background(palette.accent))
        Box(Modifier.offset(x = way * part).size(thumb, 24.dp).shadow(3.dp, CircleShape).background(Color.White, CircleShape))
    }
}

/** iOS' − | +. */
@Composable
fun Stepper(less: () -> Unit, more: () -> Unit, canLess: Boolean, canMore: Boolean, lessLabel: String = "−", moreLabel: String = "+") {
    val palette = LocalPalette.current
    Row(Modifier.height(32.dp).clip(CircleShape).background(palette.fill), verticalAlignment = Alignment.CenterVertically) {
        @Composable
        fun half(icon: ImageVector, label: String, enabled: Boolean, run: () -> Unit) {
            val touch = remember { MutableInteractionSource() }
            Box(
                Modifier.width(46.dp).fillMaxHeight().pressFade(touch).clickable(touch, null, enabled = enabled, role = Role.Button, onClick = run).semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) { Symbol(icon, 20.dp, if (enabled) palette.label else palette.tertiary) }
        }
        half(Icons.minus, lessLabel, canLess, less)
        Box(Modifier.width(1.dp).height(18.dp).background(palette.separator))
        half(Icons.plus, moreLabel, canMore, more)
    }
}

/** A thin line of progress. */
@Composable
fun Bar(part: Float, modifier: Modifier = Modifier, height: Dp = 5.dp, color: Color? = null, ground: Color? = null) {
    val palette = LocalPalette.current
    val shown by animateFloatAsState(part.coerceIn(0f, 1f), tween(350), label = "bar")
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
        drawRoundRect(ground ?: palette.fill, cornerRadius = r)
        if (shown > 0f) drawRoundRect(color ?: palette.accent, size = size.copy(width = (size.width * shown).coerceAtLeast(size.height)), cornerRadius = r)
    }
}

/** What someone types, with a hint while it is empty. */
@Composable
fun TypeField(
    text: String, hint: String, onText: (String) -> Unit, modifier: Modifier = Modifier, style: TextStyle = Type.body,
    secret: Boolean = false, type: KeyboardType = KeyboardType.Text, action: ImeAction = ImeAction.Default, capitals: Boolean = false,
    lines: Int = 1, enabled: Boolean = true, onAction: (() -> Unit)? = null,
) {
    val keys = LocalSoftwareKeyboardController.current
    val palette = LocalPalette.current
    BasicTextField(
        text, onText, modifier.semantics { if (text.isEmpty()) contentDescription = hint }, enabled = enabled,
        textStyle = style.copy(color = if (enabled) palette.label else palette.secondary), cursorBrush = SolidColor(palette.accent),
        singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else 12,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            capitalization = if (capitals) KeyboardCapitalization.Sentences else KeyboardCapitalization.None, autoCorrectEnabled = capitals,
            keyboardType = if (secret) KeyboardType.Password else type, imeAction = action,
        ),
        keyboardActions = if (onAction == null) KeyboardActions.Default else KeyboardActions {
            // Only "next" keeps the keyboard: there is another field to come.
            if (action != ImeAction.Next) keys?.hide()
            onAction()
        },
        decorationBox = { inner ->
            Box {
                if (text.isEmpty()) Text(hint, style = style, color = palette.tertiary, maxLines = if (lines == 1) 1 else Int.MAX_VALUE)
                inner()
            }
        },
    )
}

/** A field in a card: its own rounded ground. */
@Composable
fun FieldBox(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(10.dp), content: @Composable () -> Unit) {
    Box(modifier.clip(shape).background(LocalPalette.current.fill).padding(horizontal = 12.dp, vertical = 11.dp), contentAlignment = Alignment.CenterStart) { content() }
}

/** iOS' search field, a capsule with a glass in front and a cross to clear it. */
@Composable
fun SearchField(text: String, hint: String, modifier: Modifier = Modifier, onSearch: () -> Unit = {}, onText: (String) -> Unit) {
    val palette = LocalPalette.current
    Row(
        modifier.fillMaxWidth().height(44.dp).clip(CircleShape).background(palette.card).padding(start = 13.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Symbol(Icons.search, 22.dp)
        TypeField(text, hint, onText, Modifier.weight(1f), action = ImeAction.Search, onAction = onSearch)
        if (text.isNotEmpty()) IconButton(Icons.xCircleFill, LocalKitWords.current.clear, size = 20.dp, color = palette.secondary) { onText("") }
        else Spacer(Modifier.width(9.dp))
    }
}

/** Nothing here (yet): a large grey symbol and why. */
@Composable
fun Empty(icon: ImageVector, text: String, modifier: Modifier = Modifier, title: String? = null, action: (@Composable () -> Unit)? = null) {
    val palette = LocalPalette.current
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Symbol(icon, 48.dp, palette.secondary)
        if (title != null) Text(title, style = Type.title3, align = TextAlign.Center)
        Text(text, Modifier.widthIn(max = 330.dp), Type.callout, palette.secondary, align = TextAlign.Center)
        action?.invoke()
    }
}
