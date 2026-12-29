package com.jannehy.nightshift.kit

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/**
 * The top of a page: what scrolls up under the clock and the title is
 * blurred, dimmed with a shade of the page's colour and cut off with a hair
 * line – iOS 26's bar over a page that carries a title. Measured on the
 * iPhone: 71 % of #101010 over a dark page. [shown] fades it: a page has none
 * while it stands at its top.
 *
 * The blur is the band drawn once more, blurred, and laid over the sharp
 * page: the page's own drawing is only recorded, not drawn twice in full.
 * Without the system's blur (before Android 12) the colour is nearly solid.
 */
@Composable
fun Modifier.topEdge(height: Dp, shown: () -> Float = { 1f }): Modifier {
    val palette = LocalPalette.current
    // On a sheet, which is no longer black, the shade is the sheet's own.
    val colour = if (palette.page == Color.Black) Color(0xFF101010) else if (palette.dark) palette.page else Color(0xFFF7F7F9)
    val line = if (palette.dark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.09f)
    return this then TopEdgeElement(palette.page, colour, line, with(LocalDensity.current) { height.roundToPx().toFloat() }, shown)
}

private data class TopEdgeElement(val page: Color, val colour: Color, val line: Color, val height: Float, val shown: () -> Float) : ModifierNodeElement<TopEdgeNode>() {
    override fun create() = TopEdgeNode(page, colour, line, height, shown)
    override fun update(node: TopEdgeNode) { node.page = page; node.colour = colour; node.line = line; node.height = height; node.shown = shown }
}

private class TopEdgeNode(var page: Color, var colour: Color, var line: Color, var height: Float, var shown: () -> Float) : Modifier.Node(), DrawModifierNode {
    private var picture: GraphicsLayer? = null
    private var band: GraphicsLayer? = null

    override fun onAttach() {
        if (Build.VERSION.SDK_INT < 31) return
        val context = requireGraphicsContext()
        picture = context.createGraphicsLayer(); band = context.createGraphicsLayer()
    }

    override fun onDetach() {
        val context = requireGraphicsContext()
        listOfNotNull(band, picture).forEach(context::releaseGraphicsLayer)
        picture = null; band = null
    }

    override fun ContentDrawScope.draw() {
        val on = shown().coerceIn(0f, 1f)
        val h = minOf(height, size.height)
        val picture = picture; val band = band
        if (on <= 0f || h < 1f || size.width < 1f) { drawContent(); return }
        if (picture != null && band != null) {
            picture.record { this@draw.drawContent() }
            drawLayer(picture)
            val radius = 9.dp.toPx()
            // Copy, not over: where the page itself is empty, nothing sharp may show through.
            band.record(size = IntSize(ceil(size.width).toInt(), h.toInt())) { drawRect(page); drawLayer(picture) }
            band.clip = true
            band.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
            band.alpha = on
            drawLayer(band)
        } else {
            drawContent()
        }
        drawRect(colour, size = Size(size.width, h), alpha = (if (picture != null) 0.71f else 0.94f) * on)
        drawRect(line, Offset(0f, h - 1f), Size(size.width, 1f), alpha = on)
    }
}
