package com.jannehy.nightshift.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.Accents
import com.jannehy.nightshift.kit.KitTheme
import com.jannehy.nightshift.kit.KitWords
import com.jannehy.nightshift.kit.LocalKitWords

fun colorFromHex(hex: String): Color = runCatching {
    Color(android.graphics.Color.parseColor("#" + hex.removePrefix("#")))
}.getOrElse { Color(0xFFFFB03A) }

/**
 * iOS' colours with the chosen accent. The brand orange ships in two tones,
 * exactly like the web UI: a colour bright enough for a dark background is too
 * pale on a light one. White stands on it, as in the iPhone app.
 */
@Composable
fun NightshiftTheme(accentHex: String, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val accent = remember(accentHex, dark) {
        colorFromHex(if (!dark && accentHex.equals(Accents.DEFAULT_HEX, true)) Accents.DEFAULT_LIGHT_HEX else accentHex)
    }
    // Only a tone as light as paper takes dark words.
    KitTheme(accent, if (accent.luminance() > 0.62f) Color.Black else Color.White) {
        CompositionLocalProvider(
            LocalKitWords provides KitWords(
                stringResource(R.string.back), stringResource(R.string.close), stringResource(R.string.done), stringResource(R.string.clear)),
            content = content,
        )
    }
}
