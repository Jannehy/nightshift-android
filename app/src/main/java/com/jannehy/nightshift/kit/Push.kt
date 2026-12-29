package com.jannehy.nightshift.kit

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

/** Pages that lie over a first one and slide in from the right, as iOS pushes them. */
@Stable
class Pushed<T : Any> {
    internal class Entry<T>(val page: T) { val way = Animatable(1f); var closing by mutableStateOf(false) }

    internal val entries = mutableStateListOf<Entry<T>>()

    val isEmpty: Boolean get() = entries.none { !it.closing }

    fun push(page: T) { entries.add(Entry(page)) }
    fun back() { entries.lastOrNull { !it.closing }?.closing = true }
}

@Composable
fun <T : Any> PushStack(
    pushed: Pushed<T>, first: @Composable () -> Unit,
    /** False in a tab that is not in front: the back gesture belongs to another page. */
    active: Boolean = true,
    page: @Composable (T, back: () -> Unit) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val entries = pushed.entries
    Box(Modifier.fillMaxSize()) {
        // A page wholly covered by the one over it is neither laid out nor drawn.
        @Composable
        fun Layer(depth: Int, content: @Composable () -> Unit) {
            val over = entries.getOrNull(depth)
            val own = entries.getOrNull(depth - 1)
            Box(
                Modifier.fillMaxSize().then(if (over != null) Modifier.hiddenWhen { over.way.value <= 0f } else Modifier)
                    .graphicsLayer {
                        val w = size.width
                        translationX = (own?.way?.value ?: 0f) * w - 0.3f * w * (1 - (over?.way?.value ?: 1f))
                    }
                    .drawWithContent {
                        drawContent()
                        val dim = 0.18f * (1 - (over?.way?.value ?: 1f))
                        if (dim > 0f) drawRect(Color.Black, alpha = dim)
                    },
            ) { content() }
        }
        Layer(0, first)
        entries.forEachIndexed { i, entry ->
            key(entry) {
                LaunchedEffect(entry.closing) {
                    if (entry.closing) { entry.way.animateTo(1f, iosSpring(0.36, 0.0, 0.002f)); entries.remove(entry) }
                    else entry.way.animateTo(0f, iosSpring(0.42, 0.0, 0.0005f))
                }
                PredictiveBackHandler(enabled = active && !entry.closing && i == entries.lastIndex) { progress ->
                    try {
                        progress.collect { entry.way.snapTo(it.progress * 0.35f) }
                        entry.closing = true
                    } catch (e: CancellationException) {
                        scope.launch { entry.way.animateTo(0f, iosSpring(0.35, 0.0, 0.0005f)) }
                        throw e
                    }
                }
                Layer(i + 1) {
                    Box(Modifier.fillMaxSize().pointerInput(entry) {
                        // From the screen's left edge a finger pulls the page away.
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (down.position.x > 28.dp.toPx() || entry.closing) return@awaitEachGesture
                            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over -> if (over > 0) change.consume() } ?: return@awaitEachGesture
                            val speed = VelocityTracker()
                            var gone = 0f
                            horizontalDrag(start.id) {
                                gone = (gone + it.positionChange().x).coerceAtLeast(0f)
                                speed.addPosition(it.uptimeMillis, it.position)
                                it.consume()
                                scope.launch { entry.way.snapTo(gone / size.width) }
                            }
                            if (gone > size.width * 0.35f || speed.calculateVelocity().x > 900f) entry.closing = true
                            else scope.launch { entry.way.animateTo(0f, iosSpring(0.35, 0.0, 0.0005f)) }
                        }
                    }) { page(entry.page) { entry.closing = true } }
                }
            }
        }
    }
}
