package com.jannehy.nightshift.kit

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * What comes up over the pages, as on the iPhone: a menu, a drop of glass
 * that grows out of its button; a question in the middle of the darkened
 * screen; and a short word at the top.
 */

class MenuItem(
    val text: String, val icon: ImageVector? = null, val checked: Boolean = false, val danger: Boolean = false,
    val enabled: Boolean = true, val subtitle: String? = null, val run: () -> Unit,
)

/** An answer to a question; [strong] is the one iOS would set in the app's colour. */
class Answer(val text: String, val danger: Boolean = false, val strong: Boolean = false, val run: () -> Unit = {})

/** Where a menu grows from. */
@Stable
class Anchor {
    internal var rect = Rect.Zero
    /** The button has become the menu. */
    internal var gone by mutableStateOf(false)
}

@Composable
fun rememberAnchor() = remember { Anchor() }

fun Modifier.anchor(anchor: Anchor) = onGloballyPositioned { anchor.rect = it.boundsInWindow() }

internal class Opened(
    val anchor: Anchor?, val from: Rect, val title: String?, val message: String?,
    val sections: List<List<MenuItem>>, val answers: List<Answer>,
) { val question get() = anchor == null }

@Stable
class Overlay {
    internal val frost = Frost()
    internal var open by mutableStateOf<Opened?>(null)
    internal var word by mutableStateOf<Word?>(null)

    fun menu(anchor: Anchor, vararg sections: List<MenuItem>, title: String? = null) {
        open = Opened(anchor, anchor.rect, title, null, sections.filter { it.isNotEmpty() }, emptyList())
    }

    fun ask(title: String, message: String? = null, vararg answers: Answer) {
        open = Opened(null, Rect.Zero, title, message, emptyList(), answers.toList())
    }

    fun say(text: String, icon: ImageVector? = null) { word = Word(text, icon) }
}

internal class Word(val text: String, val icon: ImageVector?)

val LocalOverlay = staticCompositionLocalOf<Overlay> { error("No overlay") }

/** Everything the app shows, with its sheets, and over it menus, questions and words. */
@Composable
fun KitHost(content: @Composable () -> Unit) {
    val overlay = remember { Overlay() }
    val sheets = remember { Sheets() }
    CompositionLocalProvider(LocalOverlay provides overlay, LocalSheets provides sheets) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().frostSource(overlay.frost)) {
                content()
                SheetHost(sheets)
            }
            MenuHost(overlay)
            WordHost(overlay)
        }
    }
}

private val PanelWidth = 250.dp
private val PanelCorner = 30.dp
private val Panel = RoundedCornerShape(PanelCorner)
private val GroupPad = 10.67.dp

@Composable
private fun BoxScope.MenuHost(overlay: Overlay) {
    val open = overlay.open
    var shown by remember { mutableStateOf<Opened?>(null) }
    /** The glass's way from the button to the panel. */
    val progress = remember { Animatable(0f) }
    /** Its words. */
    val words = remember { Animatable(0f) }
    LaunchedEffect(open) {
        if (open != null) {
            shown?.anchor?.gone = false
            shown = open
            words.snapTo(0f)
            progress.snapTo(0f)
            open.anchor?.gone = true
            launch { words.animateTo(1f, if (open.question) tween(150) else tween(170, 60)) }
            progress.animateTo(1f, iosSpring(if (open.question) 0.30 else 0.33, if (open.question) 0.12 else 0.22, 0.0005f))
        } else shown?.let { last ->
            launch { words.animateTo(0f, tween(if (last.question) 160 else 70)) }
            progress.animateTo(0f, iosSpring(0.24, 0.0, 0.004f))
            last.anchor?.gone = false
            shown = null
        }
    }
    val current = shown ?: return
    val close = { overlay.open = null }
    BackHandler(enabled = open != null) { close() }
    // Where this layer stands in the window: the buttons report their place in the window's measure.
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }
            .drawBehind { if (current.question) drawRect(Color.Black.copy(alpha = 0.5f * progress.value.coerceIn(0f, 1f))) }
            // On its way out it no longer keeps the finger from the page.
            .then(if (open != null) Modifier.pointerInput(current) { detectTapGestures { close() } } else Modifier),
    ) {
        if (current.question) Question(current, overlay.frost, { close(); it.run() }, Modifier.align(Alignment.Center).graphicsLayer {
            alpha = words.value
            val k = 1.12f - 0.12f * progress.value
            scaleX = k
            scaleY = k
        })
        else Panels(current, overlay.frost, { origin }, { progress.value }, { words.value }) { close(); it.run() }
    }
}

@Composable
private fun Panels(current: Opened, frost: Frost, origin: () -> Offset, progress: () -> Float, words: () -> Float, pick: (MenuItem) -> Unit) {
    val density = LocalDensity.current
    val topInset = WindowInsets.statusBars.getTop(density)
    val bottomInset = WindowInsets.navigationBars.getBottom(density)
    // Where the panel stands and what it grows out of: set by the layout, read by the layers while it moves.
    val place = remember(current) { Place() }
    Layout(
        content = {
            // The glass alone, as large as it is at this moment; the words lie over it, cut to it.
            Box(Modifier.layoutId("glass").graphicsLayer { alpha = part(progress(), 0f, 0.12f) }.glass(frost, Panel, Glass.Menu))
            Rows(
                current, pick,
                Modifier.layoutId("panel").graphicsLayer {
                    val now = place.now(progress())
                    val full = place.panel
                    val k = 0.5f + 0.5f * progress().coerceIn(0f, 1.1f)
                    val soft = (1 - words()) * 10.dp.toPx()
                    alpha = words()
                    transformOrigin = TransformOrigin(place.side, if (place.down) 0f else 1f)
                    scaleX = k
                    scaleY = k
                    translationX = if (place.side > 0.5f) now.right - full.right else now.left - full.left
                    translationY = if (place.down) now.top - full.top else now.bottom - full.bottom
                    renderEffect = if (soft > 0.5f && alpha > 0f && Build.VERSION.SDK_INT >= 31) BlurEffect(soft, soft, TileMode.Decal) else null
                    clip = true
                    val w = now.width / k
                    val h = now.height / k
                    val left = if (place.side > 0.5f) size.width - w else 0f
                    val top = if (place.down) 0f else size.height - h
                    shape = Cutout(Rect(left, top, left + w, top + h), PanelCorner.toPx())
                },
            )
        },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val margin = 16.dp.roundToPx()
        val minTop = topInset + 8.dp.roundToPx()
        val maxBottom = height - bottomInset - 16.dp.roundToPx()
        val panel = measurables.first { it.layoutId == "panel" }
            .measure(Constraints(maxWidth = width - 2 * margin, maxHeight = (maxBottom - minTop).coerceAtLeast(120.dp.roundToPx())))
        val glass = measurables.first { it.layoutId == "glass" }
        fun Placeable.PlacementScope.drop() {
            val now = place.now(progress())
            glass.measure(Constraints.fixed(now.width.roundToInt().coerceAtLeast(1), now.height.roundToInt().coerceAtLeast(1)))
                .place(now.left.roundToInt(), now.top.roundToInt())
        }
        layout(width, height) {
            val from = current.from.translate(-origin().x, -origin().y)
            val right = from.center.x > width / 2f
            val x = (if (right) from.right - panel.width else from.left).roundToInt().coerceIn(margin, (width - margin - panel.width).coerceAtLeast(margin))
            val over = 2.dp.roundToPx()
            val down = from.top - over + panel.height <= maxBottom || from.center.y < height / 3f
            val y = if (down) (from.top - over).roundToInt().coerceIn(minTop, (maxBottom - panel.height).coerceAtLeast(minTop))
            else (from.bottom.roundToInt() - panel.height).coerceAtLeast(minTop)
            place.panel = Rect(Offset(x.toFloat(), y.toFloat()), Size(panel.width.toFloat(), panel.height.toFloat()))
            place.from = from
            place.down = down
            place.side = if (right) 1f else 0f
            drop()
            panel.place(x, y)
        }
    }
}

private class Place {
    var panel by mutableStateOf(Rect.Zero)
    var from = Rect.Zero
    var down = true
    /** 0: it hangs on its left edge, 1: on its right. */
    var side = 1f

    fun now(p: Float): Rect = Rect(mix(from.left, panel.left, p), mix(from.top, panel.top, p), mix(from.right, panel.right, p), mix(from.bottom, panel.bottom, p)).let {
        if (it.width < 1f || it.height < 1f) Rect(it.topLeft, Size(maxOf(it.width, 1f), maxOf(it.height, 1f))) else it
    }
}

/** A rounded window anywhere in a layer, to cut its content to. */
private class Cutout(private val rect: Rect, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        if (rect.isEmpty) Outline.Rectangle(Rect(Offset.Zero, Size.Zero))
        else Outline.Rounded(RoundRect(rect, CornerRadius(radius.coerceIn(0f, minOf(rect.width, rect.height) / 2))))
}

@Composable
private fun Rows(menu: Opened, pick: (MenuItem) -> Unit, modifier: Modifier) {
    val palette = LocalPalette.current
    val line = if (palette.dark) Color.White.copy(alpha = 0.085f) else Color.Black.copy(alpha = 0.1f)
    val marks = menu.sections.any { group -> group.any { it.icon != null || it.checked } }
    // A tap between the rows does not close the menu.
    Column(modifier.width(PanelWidth).pointerInput(Unit) { detectTapGestures { } }.verticalScroll(remember(menu) { ScrollState(0) })) {
        if (menu.title != null) Text(
            menu.title, Modifier.padding(start = 25.dp, end = 25.dp, top = 16.dp), Type.footnote, palette.secondary, maxLines = 2,
        )
        menu.sections.forEachIndexed { index, section ->
            Column(
                // The line between two groups: one pixel, 25 dp in from both sides, and no height of its own.
                Modifier.drawBehind { if (index > 0) drawRect(line, Offset(25.dp.toPx(), 0f), Size(size.width - 50.dp.toPx(), 1f)) }
                    .padding(vertical = GroupPad),
            ) { section.forEach { item -> ItemRow(item, marks) { pick(item) } } }
        }
    }
}

@Composable
private fun ItemRow(item: MenuItem, marks: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val colour = if (!item.enabled) palette.tertiary else if (item.danger) palette.red else palette.label
    Box(Modifier.fillMaxWidth().clickable(source, null, enabled = item.enabled, role = Role.Button, onClick = onClick)) {
        if (pressed) Box(Modifier.matchParentSize().padding(horizontal = 9.dp).background((if (palette.dark) Color.White else Color.Black).copy(alpha = if (palette.dark) 0.12f else 0.07f), RoundedCornerShape(21.dp)))
        Row(Modifier.fillMaxWidth().padding(end = 25.dp), verticalAlignment = Alignment.CenterVertically) {
            // The symbol's middle 40 dp in, the words from 64.5.
            if (marks) Box(Modifier.padding(start = 15.5.dp).width(49.dp), contentAlignment = Alignment.Center) {
                (if (item.checked) Icons.check else item.icon)?.let { Symbol(it, 22.dp, colour) }
            } else Spacer(Modifier.width(25.dp))
            Column(Modifier.padding(vertical = 11.dp)) {
                Text(item.text, style = Type.face(17f, 20f), color = colour, maxLines = if (item.subtitle == null) 2 else 1)
                if (item.subtitle != null) Text(item.subtitle, Modifier.padding(top = 2.dp), Type.face(13f, 16f), palette.secondary, maxLines = 1)
            }
        }
    }
}

/** A question in the middle of the screen, as iOS asks: 320 dp of glass, the answers in capsules. */
@Composable
private fun Question(open: Opened, frost: Frost, pick: (Answer) -> Unit, modifier: Modifier) {
    val palette = LocalPalette.current
    Column(
        modifier.padding(horizontal = 24.dp).widthIn(max = 320.dp).fillMaxWidth().glass(frost, RoundedCornerShape(34.dp), Glass.Held)
            .pointerInput(Unit) { detectTapGestures { } }.verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        open.title?.let { Text(it, Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp), Type.headline) }
        open.message?.let { Text(it, Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp), Type.subheadline, palette.label.copy(alpha = 0.75f)) }
        Spacer(Modifier.height(18.dp))
        // Two short answers stand beside each other, as on the iPhone.
        val short = open.answers.size == 2 && open.answers.all { it.text.length <= 13 }
        @Composable
        fun answer(answer: Answer, modifier: Modifier) {
            val touch = remember { MutableInteractionSource() }
            Box(
                modifier.height(48.dp).pressFade(touch).clip(CircleShape)
                    .background(if (answer.strong) palette.accent else palette.label.copy(alpha = 0.12f))
                    .clickable(touch, null, role = Role.Button) { pick(answer) },
                contentAlignment = Alignment.Center,
            ) {
                Text(answer.text, Modifier.padding(horizontal = 14.dp), Type.headline, if (answer.strong) palette.onAccent else if (answer.danger) palette.red else palette.label, maxLines = 1, align = TextAlign.Center)
            }
        }
        if (short) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { open.answers.forEach { answer(it, Modifier.weight(1f)) } }
        else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { open.answers.forEach { answer(it, Modifier.fillMaxWidth()) } }
    }
}

/** A short word at the top of the screen, a capsule of glass that comes down and goes by itself. */
@Composable
private fun BoxScope.WordHost(overlay: Overlay) {
    val word = overlay.word
    var shown by remember { mutableStateOf<Word?>(null) }
    val way = remember { Animatable(0f) }
    LaunchedEffect(word) {
        if (word == null) return@LaunchedEffect
        shown = word
        way.animateTo(1f, iosSpring(0.45, 0.2))
        delay(2200L + word.text.length * 25L)
        way.animateTo(0f, iosSpring(0.35, 0.0, 0.005f))
        shown = null
        if (overlay.word === word) overlay.word = null
    }
    val now = shown ?: return
    val palette = LocalPalette.current
    Row(
        Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp, start = 24.dp, end = 24.dp)
            .graphicsLayer {
                translationY = -(1 - way.value) * 90.dp.toPx()
                alpha = part(way.value, 0f, 0.4f)
            }
            .glass(overlay.frost, RoundedCornerShape(24.dp), Glass.Menu).semantics { liveRegion = LiveRegionMode.Polite }
            .pointerInput(now) { detectTapGestures { overlay.word = null; shown = null } }
            .padding(horizontal = 18.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        now.icon?.let { Symbol(it, 20.dp, palette.accent) }
        Text(now.text, Modifier.weight(1f, fill = false), Type.subheadline.medium(), maxLines = 3)
    }
}
