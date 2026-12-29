package com.jannehy.nightshift.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.paddingFromBaseline
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class BarTab(val key: String, val title: String, val icon: ImageVector)

/** The bar's height, and how far its foot is from the screen's. */
val TabBarHeight = 62.dp
val TabBarFoot = 21.dp

/** How much larger the tabs' capsule is while it goes from one tab to the next. */
private const val LENS = 0.11f
private val Capsule = RoundedCornerShape(percent = 50)

private data class Box4(val x: Float, val y: Float, val w: Float, val h: Float)

/** Lays a piece out at a box that moves, without composing anew. */
private fun Modifier.at(box: () -> Box4): Modifier = layout { measurable, constraints ->
    val b = box()
    val placeable = measurable.measure(Constraints.fixed(b.w.roundToInt().coerceAtLeast(1), b.h.roundToInt().coerceAtLeast(1)))
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(b.x.roundToInt(), b.y.roundToInt()) }
}

/**
 * iOS' tab bar: 62 dp of glass that floats over the page, the chosen tab in
 * a darker capsule that lifts off, clear, on its way to the next one.
 */
@Composable
fun TabBar(tabs: List<BarTab>, chosen: String?, frost: Frost?, modifier: Modifier = Modifier, onChoose: (String) -> Unit) {
    if (tabs.isEmpty()) return
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    // As iOS' tab bar: its names do not grow with the phone's text size, there is no room for it.
    val style = Type.tab.copy(fontSize = Type.tab.fontSize / density.fontScale)
    val palette = LocalPalette.current

    BoxWithConstraints(modifier.fillMaxWidth().height(TabBarHeight).glass(frost, Capsule)) {
        val px = { d: Dp -> with(density) { d.toPx() } }
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        // iOS: a tab is as wide as its name and 42.3 dp (36 where there are five), at least its share of the bar and
        // 20.8 dp more; the first and the last stand 4.3 inside the bar's ends, neighbours' middles the mean of
        // their widths apart, times what fits. Where a capsule would reach the next name so, [tabPlaces] makes room.
        val names = remember(tabs, measurer, density) {
            tabs.map { measurer.measure(it.title, style, maxLines = 1).size.width.toFloat() }
        }
        val end = px(4.3.dp)
        val least = minOf((width + px(20.8.dp)) / tabs.size, px(112.dp))
        val round = px(if (tabs.size > 4) 36.dp else 42.3.dp)
        val widths = names.map { maxOf(least, it + round).coerceAtMost(width - 2 * end) }
        val steps = widths.zipWithNext { a, b -> (a + b) / 2 }
        val whole = steps.sum().takeIf { it > 0f } ?: 1f
        val places = tabPlaces(names, widths, steps.runningFold(0f) { at, step -> at + step / whole }, width, end, density.density)
        val middles = places.middles
        val type = style.copy(fontSize = style.fontSize * places.type)

        val edge = px(4.dp)
        val index = tabs.indexOfFirst { it.key == chosen }
        // On a page that belongs to no tab the capsule stays where it was, unseen.
        val shownAt = remember { intArrayOf(0) }
        if (index >= 0) shownAt[0] = index
        val stand = shownAt[0].coerceAtMost(tabs.lastIndex)
        val middle = middles[stand]
        val wide = places.halves[stand]
        val slide = remember { Animatable(middle) }
        val half = remember { Animatable(wide) }
        val lift = remember { Animatable(0f) }
        // Laid out anew (the screen turned): it stands there. Only another tab sets it going.
        val last = remember { arrayOf(chosen, width) }
        LaunchedEffect(chosen, middle, wide) {
            val turned = last[0] == chosen || last[1] != width
            last[0] = chosen
            last[1] = width
            if (turned || abs(slide.value - middle) < 1f) {
                slide.snapTo(middle)
                half.snapTo(wide)
                lift.snapTo(0f)
                return@LaunchedEffect
            }
            val way = spring<Float>(dampingRatio = 0.78f, stiffness = 300f)
            launch { half.animateTo(wide, way) }
            launch {
                lift.animateTo(1f, tween(90, easing = LinearOutSlowInEasing))
                delay(70)
                lift.animateTo(0f, tween(250, easing = FastOutSlowInEasing))
            }
            slide.animateTo(middle, way)
        }
        val pill = {
            val h = half.value
            val at = slide.value.coerceIn(end + h, maxOf(end + h, width - end - h))
            Box4(at - h, edge, 2 * h, height - 2 * edge)
        }
        val pillTint = if (palette.dark) Color(0xFF191919).copy(alpha = 0.53f) else Color(0xFFD9D9DC).copy(alpha = 0.55f)
        if (index >= 0) Box(
            Modifier.graphicsLayer {
                val k = 1f + LENS * lift.value
                scaleX = k
                scaleY = k
            }
                .at(pill)
                .clip(Capsule)
                .drawWithContent {
                    drawContent()
                    val l = lift.value
                    if (l > 0f) {
                        // In the air: clear glass, a breath of light in it and a rim that is brightest above and below.
                        drawRect(Color.White.copy(alpha = 0.07f * l))
                        val line = 1.2.dp.toPx()
                        drawRoundRect(
                            Brush.verticalGradient(
                                listOf(Color.White.copy(alpha = 0.6f * l), Color.White.copy(alpha = 0.14f * l), Color.White.copy(alpha = 0.4f * l)),
                            ),
                            Offset(line / 2, line / 2), Size(size.width - line, size.height - line),
                            CornerRadius(size.height / 2), style = Stroke(line),
                        )
                    }
                }
                // Its dark filling goes while it is in the air.
                .graphicsLayer { alpha = 1f - 0.85f * lift.value }
                .then(
                    if (frost != null && Frost.works) Modifier.frosted(frost, pillTint, palette.page, Capsule) {
                        // Bent at the bar's rim, as the bar around it is.
                        val own = pill()
                        val x = -own.x.roundToInt().toFloat()
                        val y = -own.y.roundToInt().toFloat()
                        Rect(x, y, x + width, y + height)
                    } else Modifier.background(Color.Black.copy(alpha = if (palette.dark) 0.35f else 0.08f)),
                ),
        )

        tabs.forEachIndexed { i, tab ->
            val open = middles[i]
            // What of the bar is this tab's to touch: to halfway to its neighbours, to the bar's ends.
            val from = if (i == 0) 0f else (middles[i - 1] + open) / 2
            val to = if (i == tabs.lastIndex) width else (open + middles[i + 1]) / 2
            val slot = 2 * minOf(open - from, to - open)
            Box(
                Modifier.at { Box4(open - slot / 2, 0f, slot, height) }
                    .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { onChoose(tab.key) }
                    .semantics { selected = tab.key == chosen },
            ) {
                // Google's symbols leave more air around them than Apple's: a larger box for the same height.
                val icon = 27.dp
                // The capsule within this tab's box, as it is drawn.
                val window = {
                    if (index < 0) Rect.Zero
                    else pill().let { b ->
                        val k = 1f + LENS * lift.value
                        val cx = b.x + b.w / 2 - (open - slot / 2)
                        val cy = b.y + b.h / 2
                        Rect(cx - b.w * k / 2, cy - b.h * k / 2, cx + b.w * k / 2, cy + b.h * k / 2)
                    }
                }
                val face: @Composable (Color, Modifier) -> Unit = { colour, modifier ->
                    Box(modifier.fillMaxSize()) {
                        // The symbol's middle 24.4 dp below the bar's top, the name's baseline 49.
                        Symbol(
                            tab.icon, icon, colour,
                            Modifier.align(Alignment.TopCenter).graphicsLayer { translationY = px(24.45.dp) - px(icon) / 2 },
                        )
                        BasicText(
                            tab.title, style = type.copy(color = colour), maxLines = 1, softWrap = false,
                            modifier = Modifier.align(Alignment.TopCenter).wrapContentWidth(unbounded = true)
                                .paddingFromBaseline(top = 49.dp),
                        )
                    }
                }
                // White beside the capsule, tinted under it: the colour is the capsule's doing, not the choice's.
                face(palette.label, Modifier.drawWithContent {
                    val w = window()
                    if (w.isEmpty) drawContent()
                    else clipPath(Path().apply { addRoundRect(RoundRect(w, CornerRadius(w.height / 2))) }, ClipOp.Difference) {
                        this@drawWithContent.drawContent()
                    }
                })
                // A little larger while it is in the air, as through a lens.
                face(palette.accent, Modifier.clearAndSetSemantics { }.drawWithContent {
                    val w = window()
                    if (w.isEmpty) return@drawWithContent
                    val k = 1f + 0.06f * lift.value
                    withTransform({
                        clipPath(Path().apply { addRoundRect(RoundRect(w, CornerRadius(w.height / 2))) })
                        scale(k, k, w.center)
                    }) { this@drawWithContent.drawContent() }
                })
            }
        }
    }
}
