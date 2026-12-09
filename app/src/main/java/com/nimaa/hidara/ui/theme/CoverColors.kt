package com.nimaa.hidara.ui.theme

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Colours taken from a song's cover: a deep tone for the background and an
 * accent bright enough to read on it. Like the desktop's palette step, the
 * picks are clamped so any cover gives a dark, legible screen.
 */
data class CoverColors(val deep: Color, val accent: Color, val glow: Color)

private val cache = HashMap<String, CoverColors>()

@Composable
fun rememberCoverColors(url: String?, fallback: HidaraColors = HidaraColors()): CoverColors {
    val context = LocalContext.current
    val base = CoverColors(fallback.bg1, fallback.accent, fallback.accent.copy(alpha = 0.35f))
    val colors by produceState(url?.let { cache[it] } ?: base, url) {
        if (url == null) {
            value = base
            return@produceState
        }
        cache[url]?.let { value = it; return@produceState }
        val bitmap = withContext(Dispatchers.IO) {
            val request = ImageRequest.Builder(context).data(url).size(96).allowHardware(false).build()
            (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
        } ?: return@produceState
        value = withContext(Dispatchers.Default) { fromBitmap(bitmap, base) }.also { cache[url] = it }
    }
    return colors
}

private fun fromBitmap(bitmap: Bitmap, base: CoverColors): CoverColors {
    val palette = Palette.from(bitmap).maximumColorCount(16).generate()
    val swatch = palette.vibrantSwatch ?: palette.lightVibrantSwatch ?: palette.dominantSwatch ?: return base
    val deepSource = palette.darkMutedSwatch ?: palette.darkVibrantSwatch ?: palette.dominantSwatch ?: swatch
    val accentHsl = FloatArray(3).also { ColorUtils.colorToHSL(swatch.rgb, it) }
    // Bright and saturated enough to read on the dark base, never neon
    accentHsl[1] = accentHsl[1].coerceIn(0.35f, 0.85f)
    accentHsl[2] = accentHsl[2].coerceIn(0.66f, 0.8f)
    val deepHsl = FloatArray(3).also { ColorUtils.colorToHSL(deepSource.rgb, it) }
    deepHsl[1] = deepHsl[1].coerceIn(0.15f, 0.55f)
    deepHsl[2] = deepHsl[2].coerceIn(0.1f, 0.2f)
    val accent = Color(ColorUtils.HSLToColor(accentHsl))
    return CoverColors(
        deep = Color(ColorUtils.HSLToColor(deepHsl)),
        accent = accent,
        glow = accent.copy(alpha = 0.35f),
    )
}

/** Text on an accent fill: the darkest base, unless the accent is dark itself. */
fun Color.onAccent(): Color = if (ColorUtils.calculateLuminance(toArgb()) > 0.4) Color(0xFF0D0C0B) else Color.White
