package com.jannehy.nightshift.kit

import android.content.Context
import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/*
 * Colours and type of the iPhone app. The colours are iOS' own names for
 * grounds, labels and fills; the letters are Inter, which is free to ship,
 * set so that a line is as long as it is on the iPhone.
 */

/** iOS' system colours. [raised]: inside a sheet, where every ground is one step lighter. */
@Immutable
class Palette(val dark: Boolean, val accent: Color, val onAccent: Color, val raised: Boolean = false) {
    val page = if (!dark) Color(0xFFF2F2F7) else if (raised) Color(0xFF1C1C1E) else Color.Black
    val card = if (!dark) Color.White else if (raised) Color(0xFF2C2C2E) else Color(0xFF1C1C1E)
    val label = if (dark) Color.White else Color.Black
    val secondary = if (dark) Color(0x99EBEBF5) else Color(0x993C3C43)
    val tertiary = if (dark) Color(0x4DEBEBF5) else Color(0x4D3C3C43)
    val separator = if (dark) Color(0x80545458) else Color(0x4A3C3C43)
    /** Behind something small to fill in or to choose from. */
    val fill = if (dark) Color(0x3D767680) else Color(0x1F767680)
    val fillStrong = if (dark) Color(0x5C787880) else Color(0x29787880)
    val red = if (dark) Color(0xFFFF453A) else Color(0xFFFF3B30)
    val green = if (dark) Color(0xFF30D158) else Color(0xFF34C759)
    val orange = if (dark) Color(0xFFFF9F0A) else Color(0xFFFF9500)

    fun raised() = Palette(dark, accent, onAccent, true)
}

val LocalPalette = staticCompositionLocalOf { Palette(true, Color.White, Color.Black) }

@Composable
fun KitTheme(accent: Color, onAccent: Color, dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val palette = remember(dark, accent, onAccent) { Palette(dark, accent, onAccent) }
    CompositionLocalProvider(
        LocalPalette provides palette,
        LocalTextSelectionColors provides TextSelectionColors(accent, accent.copy(alpha = 0.35f)),
        content = content,
    )
}

/** iOS' text styles at the standard size. */
object Type {
    private val Rounded = FontFamily(Cut("fonts/rounded.ttf", FontWeight.Black, null))

    /** The letter spacing at which Inter's lines are as long as iOS' own: size, em. */
    private val spacing = floatArrayOf(
        10f, .017f, 11f, .005f, 12f, 0f, 13f, -.007f, 15f, -.014f, 17f, -.019f, 20f, -.016f, 22f, -.012f, 28f, -.002f, 34f, .002f,
    )

    val largeTitle = face(34f, 41f, FontWeight.Bold)
    val title = face(28f, 34f, FontWeight.Bold)
    val title2 = face(22f, 28f, FontWeight.Bold)
    val title3 = face(20f, 25f, FontWeight.SemiBold)
    val headline = face(17f, 22f, FontWeight.SemiBold)
    val body = face(17f, 22f)
    val callout = face(16f, 21f)
    val subheadline = face(15f, 20f)
    val footnote = face(13f, 18f)
    val caption = face(12f, 16f)
    val caption2 = face(11f, 13f)
    val tab = face(10f, 12f, FontWeight.Medium)
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp)

    private fun spacingAt(size: Float): Float {
        if (size <= spacing[0]) return spacing[1]
        for (i in 2 until spacing.size step 2) if (size <= spacing[i]) {
            val t = (size - spacing[i - 2]) / (spacing[i] - spacing[i - 2])
            return spacing[i - 1] + (spacing[i + 1] - spacing[i - 1]) * t
        }
        return spacing.last()
    }

    fun face(size: Float, line: Float = size * 1.25f, weight: FontWeight = FontWeight.Normal) = TextStyle(
        fontFamily = Inter.at(size), fontWeight = weight, fontSize = size.sp, letterSpacing = spacingAt(size).em,
        lineHeight = line.sp, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        textMotion = TextMotion.Animated,
    )

    /** The rounded, heavy face of the large numbers. */
    fun rounded(size: Float, line: Float = size * 1.2f) = TextStyle(
        fontFamily = Rounded, fontWeight = FontWeight.Black, fontSize = size.sp, letterSpacing = (-0.015f).em, lineHeight = line.sp,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None), textMotion = TextMotion.Animated,
    )
}

fun TextStyle.medium() = copy(fontWeight = FontWeight.Medium)
fun TextStyle.semibold() = copy(fontWeight = FontWeight.SemiBold)
/** Digits of one width: numbers under each other, or that change in place. */
fun TextStyle.digits() = copy(fontFeatureSettings = "tnum")

/** Inter, drawn for the size it is shown at (its `opsz` axis). */
private object Inter {
    private val sizes = floatArrayOf(14f, 17f, 22f, 32f)
    private val families = arrayOfNulls<FontFamily>(sizes.size)

    fun at(size: Float): FontFamily {
        val i = sizes.indices.minBy { kotlin.math.abs(sizes[it] - size) }
        return families[i] ?: FontFamily(
            listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold)
                .map { Cut("fonts/inter.ttf", it, "'opsz' ${sizes[i]}, 'wght' ${it.weight}") },
        ).also { families[i] = it }
    }
}

/**
 * One cut of a variable font. Compose's own loader for such fonts leaves the
 * axes out on some versions of Android; this asks the system directly.
 */
private class Cut(val file: String, override val weight: FontWeight, val axes: String?) :
    AndroidFont(FontLoadingStrategy.Blocking, CutLoader, FontVariation.Settings()) {
    override val style: FontStyle = FontStyle.Normal
}

private object CutLoader : AndroidFont.TypefaceLoader {
    override fun loadBlocking(context: Context, font: AndroidFont): Typeface? = (font as? Cut)?.let { cut ->
        runCatching {
            Typeface.Builder(context.applicationContext.assets, cut.file)
                .apply { cut.axes?.let { setFontVariationSettings(it) } }
                .setWeight(cut.weight.weight).setItalic(false).build()
        }.getOrNull() ?: Typeface.DEFAULT
    }

    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface? = loadBlocking(context, font)
}

@Composable
fun Text(
    text: String, modifier: Modifier = Modifier, style: TextStyle = Type.body, color: Color = LocalPalette.current.label,
    maxLines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Unspecified, softWrap: Boolean = true,
) = BasicText(
    text, modifier, style.copy(color = color, textAlign = align), maxLines = maxLines, softWrap = softWrap,
    overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
)

@Composable
fun Text(
    text: AnnotatedString, modifier: Modifier = Modifier, style: TextStyle = Type.body, color: Color = LocalPalette.current.label,
    maxLines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Unspecified,
) = BasicText(
    text, modifier, style.copy(color = color, textAlign = align), maxLines = maxLines,
    overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
)

/** A symbol in a square of [size]. */
@Composable
fun Symbol(icon: ImageVector, size: Dp, tint: Color = LocalPalette.current.label, modifier: Modifier = Modifier, label: String? = null) {
    Image(rememberVectorPainter(icon), label, modifier.size(size), colorFilter = ColorFilter.tint(tint))
}

/** Dark or light signs in the phone's own bars; what was there before returns when this leaves. */
@Composable
fun SystemBars(dark: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(dark) {
        var context = view.context
        while (context is android.content.ContextWrapper && context !is android.app.Activity) context = context.baseContext
        val bars = (context as? android.app.Activity)?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        val before = bars?.isAppearanceLightStatusBars
        bars?.isAppearanceLightStatusBars = !dark
        bars?.isAppearanceLightNavigationBars = !dark
        onDispose { if (before != null) { bars.isAppearanceLightStatusBars = before; bars.isAppearanceLightNavigationBars = before } }
    }
}

/** The app's letters for a picture that is painted rather than laid out. */
fun paintFace(context: Context, weight: Int): Typeface = runCatching {
    Typeface.Builder(context.assets, "fonts/inter.ttf").setFontVariationSettings("'opsz' 32, 'wght' $weight").setWeight(weight).build()
}.getOrNull() ?: if (weight >= 600) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
