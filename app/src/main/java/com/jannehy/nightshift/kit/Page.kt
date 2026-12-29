package com.jannehy.nightshift.kit

import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** The few words the kit says itself, in the app's language. */
class KitWords(val back: String, val close: String, val done: String, val clear: String)

val LocalKitWords = staticCompositionLocalOf { KitWords("Back", "Close", "Done", "Clear") }

/** A page's side margins, a card's distance from the next, the bar's height. */
val PageSide = 16.dp
val BarHeight = 44.dp

/** On a tablet or a phone held sideways lines and bars do not run on across the whole screen. */
private val PageWidest = 680.dp
private val TabBarWidest = 480.dp
internal val SheetWidest = 640.dp

/** What a page leaves free at each side: [side], more on a wide screen. */
@Composable
internal fun wideSide(side: Dp, widest: Dp = PageWidest): Dp = with(LocalDensity.current) { maxOf(side, (LocalWindowInfo.current.containerSize.width.toDp() - widest) / 2) }

/** Where a page's bar begins. */
@Composable
fun barTop(): Dp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 12.dp

/** What the tabs' bar, or whatever else floats at the foot, covers of a page. */
val LocalFootRoom = compositionLocalOf { 0.dp }

/** A button in a page's bar: a symbol, or a word in the app's colour. */
class BarButton(val icon: ImageVector?, val label: String, val anchor: Anchor? = null, val enabled: Boolean = true, val word: Boolean = false, val run: () -> Unit)

/** One button is a circle of 44 dp, a word a capsule; several share a capsule. */
@Composable
fun BarGroup(buttons: List<BarButton>, frost: Frost?, modifier: Modifier = Modifier) {
    if (buttons.isEmpty()) return
    val palette = LocalPalette.current
    val touch = remember { MutableInteractionSource() }
    Row(
        modifier.graphicsLayer { alpha = if (buttons.any { it.anchor?.gone == true }) 0f else 1f }.pressGlass(touch).height(BarHeight).glass(frost, CircleShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        buttons.forEachIndexed { i, button ->
            val words = button.word || button.icon == null
            Box(
                Modifier.then(if (button.anchor != null) Modifier.anchor(button.anchor) else Modifier).height(BarHeight)
                    .then(if (words) Modifier else Modifier.width(if (buttons.size == 1) BarHeight else 52.dp))
                    .clickable(touch, null, enabled = button.enabled, role = Role.Button, onClick = button.run)
                    .semantics { if (!words) contentDescription = button.label }
                    .padding(horizontal = if (words) 17.dp else 0.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (words) Text(button.label, style = Type.headline, color = if (button.enabled) palette.accent else palette.tertiary, maxLines = 1)
                else Symbol(
                    button.icon!!, 25.dp, if (!button.enabled) palette.tertiary else palette.label,
                    // The ends' symbols stand a little off their cell's middle, towards the inside.
                    if (buttons.size == 1) Modifier else Modifier.offset(x = if (i == 0) 2.dp else if (i == buttons.lastIndex) (-2).dp else 0.dp),
                )
            }
        }
    }
}

/**
 * A page: a large title that scrolls away with the content, a small one that
 * takes its place in the bar, the bar's glass buttons, a wheel to pull down.
 */
@Composable
fun Page(
    title: String,
    modifier: Modifier = Modifier,
    buttons: List<List<BarButton>> = emptyList(),
    onBack: (() -> Unit)? = null,
    state: LazyListState = rememberLazyListState(),
    refresh: (suspend () -> Unit)? = null,
    side: Dp = PageSide,
    spacing: Dp = 14.dp,
    content: LazyListScope.() -> Unit,
) {
    val palette = LocalPalette.current
    val frost = remember { Frost() }
    val density = LocalDensity.current
    val top = barTop()
    val margin = wideSide(side)
    val large = with(density) { 40.dp.toPx() }
    val hint = with(density) { 2.dp.toPx() }
    val under by remember(state) { derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > hint } }
    val gone by remember(state) { derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > large } }
    val edge by animateFloatAsState(if (under) 1f else 0f, tween(180), label = "page top")
    val small by animateFloatAsState(if (gone) 1f else 0f, tween(180), label = "small title")
    val pull = rememberPull(refresh)
    // A finger that moves the page puts the keyboard away, as on the iPhone.
    val focus = LocalFocusManager.current
    LaunchedEffect(state) { state.interactionSource.interactions.collect { if (it is DragInteraction.Start) focus.clearFocus() } }
    Box(modifier.fillMaxSize().background(palette.page)) {
        LazyColumn(
            Modifier.fillMaxSize().frostSource(frost).topEdge(top + BarHeight + 10.dp) { edge },
            state, PaddingValues(start = margin, end = margin, top = if (onBack != null) top + BarHeight + 2.dp else top, bottom = footRoom()),
            verticalArrangement = Arrangement.spacedBy(spacing), flingBehavior = rememberAppleFling(), overscrollEffect = pull,
        ) {
            item(key = "page.title", contentType = "title") {
                // The title stands beside the bar's buttons, as on the iPhone; on a page to go back from, under them.
                Text(
                    title, Modifier.fillMaxWidth().padding(end = if (onBack == null) (buttons.flatten().size * 56).dp else 0.dp, top = 10.dp, bottom = (16.dp - spacing).coerceAtLeast(0.dp)).semantics { heading() },
                    Type.largeTitle, maxLines = 1,
                )
            }
            content()
        }
        Wheel(pull, top)
        Box(Modifier.fillMaxWidth().padding(horizontal = wideSide(PageSide)).padding(top = top).height(BarHeight)) {
            if (onBack != null) BarGroup(listOf(BarButton(Icons.chevronLeft, LocalKitWords.current.back, run = onBack)), frost, Modifier.align(Alignment.CenterStart))
            Text(
                title, Modifier.align(Alignment.Center).padding(horizontal = 60.dp).graphicsLayer { alpha = small },
                Type.headline, maxLines = 1,
            )
            Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(12.dp)) { buttons.forEach { BarGroup(it, frost) } }
        }
    }
}

/** How far a page's content ends above the screen's foot: over the tabs, the system's bar, or the keyboard. */
@Composable
fun footRoom(): Dp {
    val keys = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val system = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return maxOf(keys, LocalFootRoom.current, system) + 20.dp
}

/** The wheel over a page that is being pulled down, or fetched anew. */
@Composable
fun BoxScope.Wheel(pull: Pull, top: Dp) {
    val seen by remember(pull) { derivedStateOf { pull.refreshing || pull.offset > 1f && pull.progress > 0f } }
    if (!seen) return
    Box(
        Modifier.align(Alignment.TopCenter).padding(top = top).offset { IntOffset(0, (pull.offset / 2 - WheelSize.toPx() / 2 - 4.dp.toPx()).roundToInt()) }
            .graphicsLayer { val on = if (pull.refreshing) 1f else pull.progress; alpha = on; scaleX = 0.6f + 0.4f * on; scaleY = scaleX },
    ) { Spinner(WheelSize, turning = pull.refreshing, filled = { pull.progress }) }
}

/**
 * The app's tabs. A page once seen stays as it is – where it was scrolled
 * to, what it has fetched – and only stops being laid out and drawn while
 * another one is in front.
 */
@Composable
fun Tabs(
    tabs: List<BarTab>, chosen: String, onChoose: (String) -> Unit, modifier: Modifier = Modifier,
    /** Floats over the bar: whose numbers these are, what is being downloaded. */
    above: (@Composable (Frost) -> Unit)? = null, aboveHeight: Dp = 0.dp,
    page: @Composable (String) -> Unit,
) {
    val seen = remember { mutableStateListOf<String>() }
    if (chosen !in seen) seen.add(chosen)
    val frost = remember { Frost() }
    val system = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // Over the thin line of gestures as on the iPhone; three buttons need their own room.
    val foot = if (system > 32.dp) system + 6.dp else TabBarFoot
    Box(modifier.fillMaxSize().background(LocalPalette.current.page)) {
        Box(Modifier.fillMaxSize().frostSource(frost)) {
            CompositionLocalProvider(LocalFootRoom provides foot + TabBarHeight + aboveHeight) {
                tabs.forEach { tab ->
                    if (tab.key in seen) androidx.compose.runtime.key(tab.key) {
                        Box(Modifier.fillMaxSize().shownIf(tab.key == chosen)) { page(tab.key) }
                    }
                }
            }
        }
        if (above != null) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = foot + TabBarHeight + 8.dp).padding(horizontal = 20.8.dp).widthIn(max = TabBarWidest)) { above(frost) }
        TabBar(tabs, chosen, frost, Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.8.dp).padding(bottom = foot).widthIn(max = TabBarWidest), onChoose)
    }
}

/** Kept, but neither laid out nor drawn nor touched while another page is in front. */
private fun Modifier.shownIf(shown: Boolean) = hiddenWhen { !shown }

internal fun Modifier.hiddenWhen(hidden: () -> Boolean) = layout { measurable, constraints ->
    if (!hidden()) {
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    } else layout(constraints.maxWidth, constraints.maxHeight) {}
}

/** Lets a row that scrolls sideways run on to the screen's edges, past the page's margins. */
fun Modifier.bleed(side: Dp = PageSide) = layout { measurable, constraints ->
    val more = side.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.minWidth + 2 * more, maxWidth = constraints.maxWidth + 2 * more))
    layout(placeable.width - 2 * more, placeable.height) { placeable.place(-more, 0) }
}
