package com.jannehy.nightshift.kit

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The sheets that lie over the pages, one over the other. */
@Stable
class Sheets {
    internal class Entry(val whole: Boolean, val content: @Composable (close: () -> Unit) -> Unit) { var closing by mutableStateOf(false) }

    internal val open = mutableStateListOf<Entry>()

    /** [whole]: up to the screen's top edge and without a way to pull it down (a story). */
    fun show(whole: Boolean = false, content: @Composable (close: () -> Unit) -> Unit) { open.add(Entry(whole, content)) }

    fun closeAll() { open.forEach { it.closing = true } }
}

val LocalSheets = staticCompositionLocalOf<Sheets> { error("No sheets") }

/** Hands what a sheet's list has left of a downward pull to the sheet itself. */
internal val LocalSheetPull = staticCompositionLocalOf<NestedScrollConnection?> { null }

@Composable
internal fun SheetHost(sheets: Sheets) {
    sheets.open.forEach { entry -> key(entry) { SheetFrame(entry) { sheets.open.remove(entry) } } }
}

@Composable
private fun SheetFrame(entry: Sheets.Entry, gone: () -> Unit) {
    val palette = LocalPalette.current
    val raised = remember(palette, entry) { if (entry.whole) palette else palette.raised() }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    /** 1: under the screen's foot, 0: open; the finger's pull comes on top. */
    val way = remember { Animatable(1f) }
    var height by remember { mutableStateOf(1f) }
    val close = remember(entry) { { entry.closing = true } }
    LaunchedEffect(entry.closing) {
        if (entry.closing) { focus.clearFocus(); way.animateTo(1f, iosSpring(0.38, 0.0, 0.002f)); gone() }
        else way.animateTo(0f, iosSpring(0.46, 0.0, 0.0005f))
    }
    BackHandler(enabled = !entry.closing) { close() }
    fun drag(by: Float) = scope.launch { way.snapTo((way.value + by / height).coerceIn(0f, 1f)) }
    fun release(speed: Float) {
        if (way.value > 0.22f || speed > 1800f && way.value > 0.01f) close()
        else scope.launch { way.animateTo(0f, iosSpring(0.4, 0.0, 0.0005f)) }
    }
    val pull = remember(entry) {
        object : NestedScrollConnection {
            var pulled = false
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!pulled || available.y >= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                val back = maxOf(available.y, -way.value * height)
                drag(back)
                if (way.value * height + back < 1f) pulled = false
                return Offset(0f, back)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                pulled = true
                drag(available.y)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!pulled) return Velocity.Zero
                pulled = false
                release(available.y)
                return available
            }
        }
    }
    Box(Modifier.fillMaxSize().onSizeChanged { height = it.height.coerceAtLeast(1).toFloat() }) {
        Box(
            Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = 0.48f * (1 - way.value).coerceIn(0f, 1f)) }
                .then(if (entry.closing) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { close() } }),
        )
        val shape = RoundedCornerShape(topStart = 38.dp, topEnd = 38.dp)
        Box(
            Modifier.align(Alignment.BottomCenter).then(if (entry.whole) Modifier else Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(top = 8.dp).widthIn(max = SheetWidest))
                .fillMaxSize()
                .graphicsLayer { translationY = way.value * height }
                .then(if (entry.whole) Modifier else Modifier.clip(shape)).background(raised.page)
                // Taps on the sheet do not reach what lies under it.
                .pointerInput(Unit) { detectTapGestures { focus.clearFocus() } }
                .then(if (entry.whole) Modifier else Modifier.draggable(rememberDraggableState { drag(it) }, Orientation.Vertical, onDragStopped = { release(it) })),
        ) {
            CompositionLocalProvider(LocalPalette provides raised, LocalFootRoom provides 0.dp, LocalSheetPull provides if (entry.whole) null else pull) { entry.content(close) }
        }
    }
}

/** What a sheet shows: a bar with its title in the middle and a word at each end, and rows that pass under it. */
@Composable
fun SheetPage(
    title: String,
    left: BarButton? = null,
    right: BarButton? = null,
    state: LazyListState = rememberLazyListState(),
    side: Dp = PageSide,
    spacing: Dp = 14.dp,
    content: LazyListScope.() -> Unit,
) {
    val palette = LocalPalette.current
    val frost = remember { Frost() }
    val hint = with(LocalDensity.current) { 2.dp.toPx() }
    val under by remember(state) { derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > hint } }
    val edge by animateFloatAsState(if (under) 1f else 0f, tween(180), label = "sheet top")
    val pull = LocalSheetPull.current
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().then(if (pull != null) Modifier.nestedScroll(pull) else Modifier).frostSource(frost).topEdge(70.dp) { edge },
            state, PaddingValues(start = side, end = side, top = 76.dp, bottom = footRoom()),
            verticalArrangement = Arrangement.spacedBy(spacing), flingBehavior = rememberAppleFling(), overscrollEffect = rememberPull(), content = content,
        )
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp).height(BarHeight)) {
            if (left != null) BarGroup(listOf(left), frost, Modifier.align(Alignment.CenterStart))
            Text(title, Modifier.align(Alignment.Center).padding(horizontal = 88.dp).semantics { heading() }, Type.headline, maxLines = 1)
            if (right != null) BarGroup(listOf(right), frost, Modifier.align(Alignment.CenterEnd))
        }
    }
}

/** The word that ends a sheet. */
@Composable
fun doneButton(close: () -> Unit) = BarButton(null, LocalKitWords.current.done, run = close)
@Composable
fun closeButton(close: () -> Unit) = BarButton(Icons.close, LocalKitWords.current.close, run = close)

/** A touch that shows nothing by itself. */
@Composable
fun Modifier.tap(enabled: Boolean = true, onClick: () -> Unit): Modifier = clickable(remember { MutableInteractionSource() }, null, enabled = enabled, onClick = onClick)

fun Modifier.tap(touch: MutableInteractionSource, onClick: () -> Unit): Modifier = clickable(touch, null, onClick = onClick)
