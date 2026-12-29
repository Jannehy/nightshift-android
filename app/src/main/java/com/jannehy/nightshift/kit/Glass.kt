package com.jannehy.nightshift.kit

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.pow

/** What a piece of glass is: a bar or a button, a menu, or a question over the darkened page. */
enum class Glass { Bar, Menu, Held }

/** A bar's bright edge on a dark page, from its top to its foot; and its dark one on a light page, from side to side. */
private val darkRim = arrayOf(
    0f to white(0.3f), 0.1f to white(0.2f), 0.3f to white(0.09f), 0.5f to white(0.055f),
    0.7f to white(0.085f), 0.9f to white(0.18f), 1f to white(0.26f),
)
private val lightRim = arrayOf(0f to black(0.3f), 0.07f to black(0.1f), 0.93f to black(0.1f), 1f to black(0.3f))

private fun white(alpha: Float) = Color.White.copy(alpha = alpha)
private fun black(alpha: Float) = Color.Black.copy(alpha = alpha)

/**
 * The iPhone's glass: the page behind it blurred and tinted, bent at the
 * rim, with a fine bright edge and a soft shadow. The figures were measured
 * on photos of iOS 26. Where the system can't blur (before Android 12) or
 * there is no page to blur, a nearly opaque fill.
 */
@Composable
fun Modifier.glass(frost: Frost?, shape: Shape, kind: Glass = Glass.Bar): Modifier {
    val palette = LocalPalette.current
    val dark = palette.dark
    val bar = kind == Glass.Bar
    val tint = when {
        dark -> when (kind) {
            Glass.Bar -> Color(0xFF5E5E5E).copy(alpha = 0.34f)
            Glass.Menu -> Color(0xFF545454).copy(alpha = 0.37f)
            Glass.Held -> Color(0xFF2D2D2D).copy(alpha = 0.685f)
        }
        else -> when (kind) {
            Glass.Bar -> Color(0xFFF7F7F7).copy(alpha = 0.46f)
            Glass.Menu -> white(0.56f)
            Glass.Held -> Color(0xFFE0E0E0).copy(alpha = 0.648f)
        }
    }
    val base = dropShadow(
        shape,
        Shadow(
            radius = if (bar) 20.dp else 32.dp, color = Color.Black, offset = DpOffset(0.dp, if (bar) 2.dp else 3.dp),
            alpha = if (bar) (if (dark) 0.12f else 0.04f) else (if (dark) 0.3f else 0.11f),
        ),
    ).clip(shape)
    val filled = if (frost != null && Frost.works) base.frosted(frost, tint, palette.page, shape, !bar)
    else base.background(if (dark) (if (bar) Color(0xFF1F1F1F) else Color(0xFF2C2C2E)).copy(alpha = 0.97f) else Color(0xFFF9F9F9).copy(alpha = 0.97f))
    if (bar) return if (dark) filled.border(0.8.dp, Brush.verticalGradient(*darkRim), shape)
    else filled.border(1.dp, Brush.verticalGradient(0f to white(0.5f), 0.03f to Color.Transparent, 0.97f to Color.Transparent, 1f to white(0.4f)), shape)
        .border(Dp.Hairline, Brush.horizontalGradient(*lightRim), shape)
    val glow = Brush.verticalGradient(
        0f to white(if (dark) 0.13f else 0.5f), 0.03f to Color.Transparent, 0.97f to Color.Transparent, 1f to white(if (dark) 0.1f else 0.4f),
    )
    val rim = if (dark) Brush.verticalGradient(listOf(white(0.21f), white(0.04f), white(0.18f))) else SolidColor(black(0.3f))
    return filled.border(1.dp, glow, shape).border(Dp.Hairline, rim, shape)
}

/** An iOS spring, by its duration and bounce. */
fun <T> iosSpring(duration: Double, bounce: Double = 0.0, threshold: T? = null): SpringSpec<T> =
    spring((1 - bounce).toFloat(), (2 * PI / duration).pow(2).toFloat(), threshold)

/** Touched, iOS' glass swells a little and lights up; let go it springs back. */
@Composable
fun Modifier.pressGlass(touch: MutableInteractionSource, by: Float = 1.07f): Modifier {
    val pressed by touch.collectIsPressedAsState()
    val on by animateFloatAsState(if (pressed) 1f else 0f, if (pressed) iosSpring(0.22) else iosSpring(0.42, 0.35), label = "press")
    val dark = LocalPalette.current.dark
    return graphicsLayer { val k = 1f + (by - 1f) * on; scaleX = k; scaleY = k }
        .drawWithContent {
            drawContent()
            if (on > 0.01f) drawRoundRect(if (dark) Color.White else Color.Black, alpha = (if (dark) 0.16f else 0.07f) * on.coerceIn(0f, 1f), cornerRadius = CornerRadius(size.height / 2))
        }
}

/** Touched, a filled button or a row of its own fades a little, as in SwiftUI. */
@Composable
fun Modifier.pressFade(touch: MutableInteractionSource, to: Float = 0.55f): Modifier {
    val pressed by touch.collectIsPressedAsState()
    val on by animateFloatAsState(if (pressed) 1f else 0f, if (pressed) iosSpring(0.12) else iosSpring(0.3), label = "fade")
    return graphicsLayer { alpha = 1f - (1f - to) * on.coerceIn(0f, 1f) }
}

internal fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
/** 0 → 1 while `t` runs from `from` to `to`. */
internal fun part(t: Float, from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)
