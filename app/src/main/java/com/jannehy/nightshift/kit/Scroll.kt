package com.jannehy.nightshift.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/*
 * How a page moves under the finger, as on iOS: it runs on by losing the
 * same share of its speed in every moment, goes on past its ends against a
 * growing resistance and springs back, and pulled far enough at its top it
 * asks for fresh contents.
 */

/** iOS' share of speed lost per second on a page (0.998 kept per millisecond). */
private const val RATE = 2.002f
/** dp/s²: a little steady friction, or the last few dp would take seconds. */
private const val DRAG = 20f

private class AppleFling(private val density: Float) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        val v = abs(initialVelocity)
        if (v < 1f) return initialVelocity
        val drag = DRAG * density / RATE
        val end = ln(1 + v / drag) / RATE
        fun at(t: Float) = (v + drag) / RATE * (1 - exp(-RATE * t)) - drag * t
        fun speed(t: Float) = max(0f, (v + drag) * exp(-RATE * t) - drag)
        val way = sign(initialVelocity)
        var gone = 0f
        var start = 0L
        while (true) {
            val now = withFrameNanos { it }
            if (start == 0L) { start = now; continue }
            val t = ((now - start) / 1e9f).coerceAtMost(end)
            val step = at(t) - gone
            gone += step
            val moved = scrollBy(way * step)
            // The end of the page: what speed is left goes into the edge.
            if (abs(abs(moved) - step) > 0.5f) return way * speed(t)
            if (t >= end) return 0f
        }
    }
}

@Composable
fun rememberAppleFling(): FlingBehavior {
    val density = LocalDensity.current.density
    return remember(density) { AppleFling(density) }
}

/** A page's give at its ends, and what pulling it down at its top begins. */
@Stable
class Pull(private val scope: CoroutineScope, private val density: Float) : OverscrollEffect {
    /** How far the finger has pulled past the end, before the resistance. */
    private var raw by mutableFloatStateOf(0f)
    private var height = 1f
    /** Room for the wheel while fresh contents are on their way. */
    private val room = Animatable(0f)
    private var armed = false
    private var held = false
    var refreshing by mutableStateOf(false)
        private set
    internal var refresh: (suspend () -> Unit)? = null
    internal var click: () -> Unit = {}
    private var job: Job? = null

    /** px the page stands lower than at rest. */
    val offset: Float get() = room.value + give(raw)
    /** How far the wheel has come: 1 where letting go is no longer needed. */
    val progress: Float get() = if (refresh == null) 0f else (give(raw) / (TRIGGER * density)).coerceIn(0f, 1f)

    /** iOS' resistance: half of the way at first, less and less towards the page's own height. */
    private fun give(x: Float): Float = sign(x) * (1 - 1 / (abs(x) * 0.55f / height + 1)) * height

    override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset): Offset {
        var left = delta.y
        var used = 0f
        if (raw != 0f && sign(left) != sign(raw)) {
            // Back first to where the page's end is.
            val back = if (abs(left) > abs(raw)) -raw else left
            raw += back; left -= back; used += back
            if (abs(raw) < 0.5f) raw = 0f
        }
        if (left != 0f) {
            val moved = performScroll(Offset(delta.x, left)).y
            used += moved
            val over = left - moved
            if (source == NestedScrollSource.UserInput && abs(over) > 0.5f) {
                held = true
                raw += over
                used += over
                if (raw > 0f && !armed && !refreshing && refresh != null && progress >= 1f) { armed = true; begin() }
            }
        }
        return Offset(delta.x, used)
    }

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
        held = false
        if (raw != 0f) { settle(velocity.y); return }
        val left = velocity - performFling(velocity)
        if (abs(left.y) > 50f) settle(left.y)
    }

    private suspend fun settle(speed: Float) {
        armed = false
        animate(raw, 0f, speed * 0.6f, iosSpring(0.55, 0.0, 0.5f)) { value, _ -> raw = value }
        raw = 0f
    }

    private fun begin() {
        val run = refresh ?: return
        click()
        refreshing = true
        job?.cancel()
        job = scope.launch {
            launch { room.animateTo(ROOM * density, iosSpring(0.4)) }
            // The wheel turns at least long enough to be seen.
            val from = withFrameNanos { it }
            try { run() } finally {
                var now = from
                while (now - from < 600_000_000L || held) now = withFrameNanos { it }
                refreshing = false
                room.animateTo(0f, iosSpring(0.45))
            }
        }
    }

    override val isInProgress: Boolean get() = raw != 0f

    override val node: DelegatableNode = object : Modifier.Node(), LayoutModifierNode {
        override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
            val placeable = measurable.measure(constraints)
            height = placeable.height.coerceAtLeast(1).toFloat()
            return layout(placeable.width, placeable.height) { placeable.placeWithLayer(0, 0) { translationY = offset } }
        }
    }

    private companion object {
        const val TRIGGER = 74f
        const val ROOM = 52f
    }
}

@Composable
fun rememberPull(refresh: (suspend () -> Unit)? = null): Pull {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val haptics = LocalHapticFeedback.current
    val latest by rememberUpdatedState(refresh)
    return remember(scope, density) { Pull(scope, density) }.also {
        it.refresh = if (refresh == null) null else { { latest?.invoke() } }
        it.click = { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
    }
}

/** What a row of chips moves by: iOS' run-on, without the give. */
internal val WheelSize = 26.dp
