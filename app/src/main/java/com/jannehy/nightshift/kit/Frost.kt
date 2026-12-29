package com.jannehy.nightshift.kit

import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.requireView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlin.math.ceil

/**
 * One blurred copy of what lies under the glass, for every piece of it.
 *
 * The page is drawn once more a quarter as large, only where glass lies over
 * it, and blurred there once; the pieces draw that picture, enlarged, each in
 * its place. Blurred as far as the glass is, the smaller picture is not to be
 * told from the large one – and it costs a fraction of blurring the page
 * anew for every button in every frame.
 *
 * Only where the system blurs (Android 12); before, glass is nearly opaque.
 */
class Frost(internal val radius: Dp = 22.dp) {
    /** The blurred copy, [SMALLER] times smaller than the page; null until there is one. */
    internal var copy by mutableStateOf<GraphicsLayer?>(null)
    /** The page's place in the window, and how much larger than the copy it is. */
    internal var origin = Offset.Zero
    internal var kx = SMALLER; internal var ky = SMALLER
    internal val pieces = ArrayList<FrostedNode>()
    internal var source: FrostSourceNode? = null

    /** A piece has come, gone or moved: the copy has to cover other ground. */
    internal fun moved() { source?.changed() }

    companion object {
        const val SMALLER = 4f
        val works: Boolean get() = Build.VERSION.SDK_INT >= 31
    }
}

/** Marks what lies under the glass. */
fun Modifier.frostSource(frost: Frost): Modifier = if (Frost.works) this then FrostSourceElement(frost) else this

/**
 * A piece of glass's filling: the blurred page behind it and its tint. Shape, edge and shadow are the caller's.
 * With [bend], the shape it is cut to, it bends the page at its rim as the iPhone's glass does ([Lens]).
 */
fun Modifier.frosted(frost: Frost, tint: Color, ground: Color, bend: Shape? = null, panel: Boolean = false, within: (() -> Rect)? = null): Modifier =
    this then FrostedElement(frost, tint, ground, bend, panel, within)

/**
 * How the iPhone's glass bends what lies behind it at its rim: a point near
 * the rim shows what lies further inside, along the rim's normal, and the
 * farther in the nearer the rim it is. It goes by the corners' radius: a
 * quarter of it at the rim, nothing from 0.45 of it on, falling as the square
 * of the way left; a panel's bends a little more and falls flatter.
 *
 * Needs a shader of the app's own, so Android 13; before, the glass stays flat.
 */
internal object Lens {
    val works: Boolean get() = Build.VERSION.SDK_INT >= 33
    /** Of the corners' radius: how far in the rim looks, and how deep the bending reaches. */
    const val DEPTH = 0.45f
    fun amount(panel: Boolean) = if (panel) 0.275f else 0.25f
    /** How it falls off towards the inside. */
    fun power(panel: Boolean) = if (panel) 1.4f else 2f

    /** How much further inside a point [inside] px from the rim takes its light from, at corners of [radius] px; a bar's glass, or a [panel]'s. */
    fun shift(inside: Float, radius: Float, panel: Boolean = false): Float {
        val depth = DEPTH * radius
        if (radius <= 0f || inside < 0f || inside >= depth) return 0f
        return amount(panel) * radius * Math.pow((1 - inside / depth).toDouble(), power(panel).toDouble()).toFloat()
    }

    /** The same in the graphics chip's words; `content` is the piece's filling. */
    const val AGSL = """
        uniform shader content;
        uniform float2 origin;
        uniform float2 size;
        uniform float radius;
        uniform float depth;
        uniform float amount;
        uniform float power;
        half4 main(float2 xy) {
            float2 p = xy - origin - size * 0.5;
            float2 q = abs(p) - (size * 0.5 - radius);
            float inside = radius - length(max(q, 0.0)) - min(max(q.x, q.y), 0.0);
            if (inside >= depth || inside <= 0.0) { return content.eval(xy); }
            float2 inward;
            if (q.x > 0.0 && q.y > 0.0) { inward = -normalize(q) * sign(p); }
            else if (q.x > q.y) { inward = float2(-sign(p.x), 0.0); }
            else { inward = float2(0.0, -sign(p.y)); }
            return content.eval(xy + inward * amount * pow(1.0 - inside / depth, power));
        }
    """
}

/** The shader with a piece's measures, made anew only when they change. Its own class: Android 12 must not meet it. */
@androidx.annotation.RequiresApi(33)
private class LensEffect {
    private val shader = android.graphics.RuntimeShader(Lens.AGSL)
    private var frame = Rect.Zero
    private var radius = -1f
    private var panel = false
    private var effect: androidx.compose.ui.graphics.RenderEffect? = null

    fun of(frame: Rect, radius: Float, panel: Boolean): androidx.compose.ui.graphics.RenderEffect {
        effect?.let { if (frame == this.frame && radius == this.radius && panel == this.panel) return it }
        this.frame = frame; this.radius = radius; this.panel = panel
        shader.setFloatUniform("origin", frame.left, frame.top)
        shader.setFloatUniform("size", frame.width, frame.height)
        shader.setFloatUniform("radius", radius)
        shader.setFloatUniform("depth", Lens.DEPTH * radius)
        shader.setFloatUniform("amount", Lens.amount(panel) * radius)
        shader.setFloatUniform("power", Lens.power(panel))
        return android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect().also { effect = it }
    }
}

/** What a piece bends by, kept from frame to frame: the corners its shape has at the size it is. */
internal class Bending {
    private var lens: Any? = null
    private var measured = Size.Unspecified
    private var shaped: Shape? = null
    private var corner = 0f

    /**
     * The shader for a piece cut to [shape], or lying in a piece so cut that is [within] in its own px; none where
     * nothing bends. [kx], [ky]: how much smaller than the piece the picture is that the shader is given.
     */
    fun effect(scope: DrawScope, shape: Shape?, panel: Boolean, within: Rect? = null, kx: Float = 1f, ky: Float = 1f): androidx.compose.ui.graphics.RenderEffect? {
        if (shape == null || !Lens.works) return null
        val frame = within ?: Rect(Offset.Zero, scope.size)
        if (frame.minDimension < 2f) return null
        if (frame.size != measured || shape != shaped) {
            measured = frame.size; shaped = shape
            corner = (shape.createOutline(frame.size, scope.layoutDirection, scope) as? androidx.compose.ui.graphics.Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f
        }
        if (corner < 1f) return null
        val small = if (kx == 1f && ky == 1f) frame else Rect(frame.left / kx, frame.top / ky, frame.right / kx, frame.bottom / ky)
        return if (Build.VERSION.SDK_INT >= 33) (lens as? LensEffect ?: LensEffect().also { lens = it }).of(small, corner * 2 / (kx + ky), panel) else null
    }
}

private data class FrostSourceElement(val frost: Frost) : ModifierNodeElement<FrostSourceNode>() {
    override fun create() = FrostSourceNode(frost)
    override fun update(node: FrostSourceNode) { node.take(frost) }
}

internal class FrostSourceNode(private var frost: Frost) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    private var picture: GraphicsLayer? = null
    private var small: GraphicsLayer? = null
    private var held: GraphicsLayer? = null
    private var view: android.view.View? = null
    /** What the copy covers as it is: the page's size and the band of it under the pieces. */
    private var covered: Pair<IntSize, Rect>? = null
    // A page moved by a layer above it (one sliding in) is not told that it lies elsewhere now, and no piece is: so
    // before every frame they are asked.
    private val beforeFrame = android.view.ViewTreeObserver.OnPreDrawListener { look(); true }

    fun take(next: Frost) {
        if (next === frost) return
        if (frost.source === this) { frost.source = null; frost.copy = null }
        frost = next
        if (isAttached) { frost.source = this; covered = null; invalidateDraw() }
    }

    override fun onAttach() {
        val context = requireGraphicsContext()
        picture = context.createGraphicsLayer(); small = context.createGraphicsLayer(); held = context.createGraphicsLayer()
        frost.source = this
        view = requireView().also { it.viewTreeObserver.addOnPreDrawListener(beforeFrame) }
    }

    override fun onDetach() {
        view?.viewTreeObserver?.let { if (it.isAlive) it.removeOnPreDrawListener(beforeFrame) }
        view = null
        if (frost.source === this) { frost.source = null; frost.copy = null }
        val context = requireGraphicsContext()
        listOfNotNull(held, small, picture).forEach(context::releaseGraphicsLayer)
        picture = null; small = null; held = null; covered = null
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) { look() }

    /** A piece has come or gone. */
    fun changed() { if (isAttached) { look(); cover() } }

    private fun look() {
        if (!isAttached) return
        // Not laid out yet, or just leaving: then it keeps what it knew.
        val at = runCatching { requireLayoutCoordinates().takeIf { it.isAttached }?.positionInWindow() }.getOrNull() ?: return
        var moved = false
        if (at != frost.origin) { frost.origin = at; moved = true }
        frost.pieces.forEach { if (it.look()) moved = true }
        if (moved) { cover(); frost.pieces.forEach { it.invalidateDraw() } }
    }

    /** The small, blurred copy of [picture], where glass lies over it. Only written anew when that ground has changed. */
    private fun cover() {
        val picture = picture; val small = small; val held = held
        if (picture == null || small == null || held == null || !isAttached) return
        val size = runCatching { requireLayoutCoordinates().takeIf { it.isAttached }?.size }.getOrNull() ?: return
        val density = requireDensity()
        val radius = with(density) { frost.radius.toPx() }
        // As wide as the page, and from the highest piece to the lowest, as far beyond as the blur reaches.
        var top = Float.MAX_VALUE; var bottom = -Float.MAX_VALUE
        frost.pieces.forEach { piece ->
            if (piece.rect.isEmpty) return@forEach
            top = minOf(top, piece.rect.top - frost.origin.y - 2 * radius); bottom = maxOf(bottom, piece.rect.bottom - frost.origin.y + 2 * radius)
        }
        top = top.coerceAtLeast(0f); bottom = bottom.coerceAtMost(size.height.toFloat())
        if (bottom <= top || size.width < 1 || size.height < 1) { covered = null; if (frost.copy != null) frost.copy = null; return }
        val ground = Rect(0f, top, size.width.toFloat(), bottom)
        if (covered == size to ground && frost.copy === held) return
        covered = size to ground
        val w = ceil(size.width / Frost.SMALLER).toInt(); val h = ceil(size.height / Frost.SMALLER).toInt()
        val sx = w / size.width.toFloat(); val sy = h / size.height.toFloat()
        small.record(density, androidx.compose.ui.unit.LayoutDirection.Ltr, IntSize(w, h)) {
            clipRect(0f, ground.top * sy, w.toFloat(), ground.bottom * sy) {
                scale(sx, sy, pivot = Offset.Zero) { drawLayer(picture) }
            }
        }
        small.renderEffect = BlurEffect(radius * sx, radius * sy, TileMode.Clamp)
        // Kept as a picture of its own: blurred once, however many pieces draw it.
        held.record(density, androidx.compose.ui.unit.LayoutDirection.Ltr, IntSize(w, h)) { drawLayer(small) }
        held.compositingStrategy = CompositingStrategy.Offscreen
        frost.kx = 1 / sx; frost.ky = 1 / sy
        if (frost.copy !== held) frost.copy = held
    }

    override fun ContentDrawScope.draw() {
        val picture = picture
        if (picture == null) { drawContent(); return }
        picture.record { this@draw.drawContent() }
        drawLayer(picture)
        cover()
    }
}

private data class FrostedElement(val frost: Frost, val tint: Color, val ground: Color, val bend: Shape?, val panel: Boolean, val within: (() -> Rect)?) : ModifierNodeElement<FrostedNode>() {
    override fun create() = FrostedNode(frost, tint, ground, bend, panel, within)
    override fun update(node: FrostedNode) { node.take(frost, tint, ground, bend, panel, within) }
}

internal class FrostedNode(
    private var frost: Frost, private var tint: Color, private var ground: Color, private var bend: Shape?, private var panel: Boolean, private var within: (() -> Rect)?,
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    /** Where it lies in the window. */
    var rect = Rect.Zero
        private set
    /** The filling on a layer of its own, for the shader that bends it. */
    private var bent: GraphicsLayer? = null
    private val bending = Bending()

    fun take(nextFrost: Frost, nextTint: Color, nextGround: Color, nextBend: Shape?, nextPanel: Boolean, nextWithin: (() -> Rect)?) {
        if (nextFrost !== frost) {
            if (isAttached) { frost.pieces.remove(this); frost.moved(); nextFrost.pieces.add(this); nextFrost.moved() }
            frost = nextFrost
        }
        bend = nextBend; panel = nextPanel; within = nextWithin
        tint = nextTint; ground = nextGround
        if (isAttached) invalidateDraw()
    }

    override fun onAttach() { frost.pieces.add(this); frost.moved() }
    override fun onDetach() {
        frost.pieces.remove(this); rect = Rect.Zero; frost.moved()
        bent?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        bent = null
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) { if (look()) { frost.moved(); invalidateDraw() } }

    /** Where it lies now; whether that is elsewhere than before. */
    fun look(): Boolean {
        if (!isAttached) return false
        val now = runCatching { requireLayoutCoordinates().takeIf { it.isAttached }?.let { Rect(it.positionInWindow(), it.size.toSize()) } }.getOrNull() ?: return false
        if (now == rect) return false
        rect = now
        return true
    }

    override fun ContentDrawScope.draw() {
        // Where the page under it draws nothing of its own (a list over its page's colour), the glass stands on that colour.
        drawRect(ground)
        val copy = frost.copy
        if (copy != null && !copy.isReleased) {
            val at = rect.topLeft - frost.origin
            val kx = frost.kx; val ky = frost.ky
            val effect = bending.effect(this, bend, panel, within?.invoke(), kx, ky)
            if (effect != null) {
                // Bent where the copy is small, and that enlarged: the shader then has a sixteenth of the points to do.
                val layer = bent ?: requireGraphicsContext().createGraphicsLayer().also { bent = it }
                layer.record(IntSize(ceil(size.width / kx).toInt() + 1, ceil(size.height / ky).toInt() + 1)) {
                    translate(-at.x / kx, -at.y / ky) { drawLayer(copy) }
                }
                layer.renderEffect = effect
                clipRect { scale(kx, ky, pivot = Offset.Zero) { drawLayer(layer) } }
            } else {
                clipRect {
                    translate(-at.x, -at.y) { scale(kx, ky, pivot = Offset.Zero) { drawLayer(copy) } }
                }
            }
        }
        drawRect(tint)
        drawContent()
    }
}
