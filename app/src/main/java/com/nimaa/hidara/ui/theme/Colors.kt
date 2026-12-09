package com.nimaa.hidara.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * hidara's palette since 0.6: the dark of a music app that gets out of the
 * way. A true black page, grey surfaces that step up for grouped rows, sheets
 * and fills, white type with translucent greys under it, and Ember orange as
 * the one tint: links, the play buttons on a page, switches, the playing song.
 */
@Immutable
data class HidaraColors(
    /** The page. */
    val bg0: Color = Color(0xFF000000),
    /** Grouped rows, sheets, cards. */
    val bg1: Color = Color(0xFF1C1C1E),
    /** Fills: buttons, inputs, skeletons, rows inside a sheet. */
    val bg2: Color = Color(0xFF2C2C2E),
    /** Raised fills and the tracks of sliders. */
    val bg3: Color = Color(0xFF3A3A3C),
    /** Titles. */
    val fg0: Color = Color(0xFFFFFFFF),
    /** Secondary text: translucent, so it takes on the colour of whatever it sits on. */
    val fg1: Color = Color(0x99EBEBF5),
    /** Metadata: years, counts, durations. */
    val fg2: Color = Color(0xFF8E8E93),
    /** The tint: links, page play buttons, switches, the playing song. Replaced by the cover's colour in Now Playing. */
    val accent: Color = Color(0xFFFF7A45),
    val accent2: Color = Color(0xFFFFB547),
    /** Destructive actions. */
    val danger: Color = Color(0xFFFF453A),
    /** Hairline between rows. */
    val line: Color = Color(0xFF38383A),
    /** Tertiary text and placeholder glyphs. */
    val fg3: Color = Color(0x4DEBEBF5),
    /** The light appearance: white pages, black type. */
    val isLight: Boolean = false,
    val isPink: Boolean = false,
) {
    companion object {
        /** Kept for the old setting; the page is already true black. */
        val PureBlack = HidaraColors()

        /** hidara's own tint, Ember orange. */
        val EMBER = Color(0xFFFF7A45)

        /** The tints to choose from in Settings, hidara's own first. */
        val ACCENTS = listOf(
            EMBER, Color(0xFFFF4F7B), Color(0xFFB18CFF), Color(0xFF4DA3FF),
            Color(0xFF2FD4C4), Color(0xFF8FD94F), Color(0xFFFFC145),
        )

        /** The dark palette with a tint (null: Ember). */
        fun dark(accent: Color? = null): HidaraColors {
            val a = accent ?: EMBER
            return HidaraColors(accent = a, accent2 = shift(a, 0.08f))
        }

        /**
         * The light palette: white pages and grouped grey rows, black type, and the tint
         * deepened until it reads on white.
         */
        fun light(accent: Color? = null): HidaraColors {
            val a = readableOnWhite(accent ?: EMBER)
            return HidaraColors(
                bg0 = Color(0xFFF4F6FA),
                bg1 = Color(0xFFFCFDFF),
                bg2 = Color(0xFFE8ECF3),
                bg3 = Color(0xFFD4DBE6),
                fg0 = Color(0xFF000000),
                fg1 = Color(0xFF505766),
                fg2 = Color(0xFF6C6C70),
                accent = a,
                accent2 = shift(a, 0.08f),
                danger = Color(0xFFE5332A),
                line = Color(0xFFD8D8DC),
                fg3 = Color(0x4D3C3C43),
                isLight = true,
            )
        }

        fun pink(light: Boolean): HidaraColors = if (light) HidaraColors.light(Color(0xFFB51E65)).copy(
            bg0 = Color(0xFFFFF0F6), bg1 = Color(0xFFFFF8FB), bg2 = Color(0xFFF8DCE9), bg3 = Color(0xFFEBC0D4),
            fg0 = Color(0xFF39172A), fg1 = Color(0xFF70435B), fg2 = Color(0xFF82536A), line = Color(0xFFE5B7CD),
            accent2 = Color(0xFFDA528D), isPink = true,
        ) else dark(Color(0xFFFF82B8)).copy(
            bg0 = Color(0xFF180D16), bg1 = Color(0xFF2B1725), bg2 = Color(0xFF422437), bg3 = Color(0xFF60344D),
            fg0 = Color(0xFFFFEDF5), fg1 = Color(0xFFE3B9CE), fg2 = Color(0xFFC99BB3), line = Color(0xFF593247),
            accent2 = Color(0xFFF6B1D2), isPink = true,
        )

        private fun hsl(c: Color): FloatArray = FloatArray(3).also { androidx.core.graphics.ColorUtils.colorToHSL(c.toArgbInt(), it) }

        private fun Color.toArgbInt(): Int =
            android.graphics.Color.argb((alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())

        /** The same tint a little lighter, for the second accent. */
        private fun shift(c: Color, by: Float): Color {
            val h = hsl(c)
            h[2] = (h[2] + by).coerceIn(0f, 0.92f)
            return Color(androidx.core.graphics.ColorUtils.HSLToColor(h))
        }

        /** Darker until white text on it, and it on white, reads (contrast 3:1 or more). */
        private fun readableOnWhite(c: Color): Color {
            val h = hsl(c)
            var out = c
            while (androidx.core.graphics.ColorUtils.calculateContrast(android.graphics.Color.WHITE, out.toArgbInt()) < 3.0 && h[2] > 0.2f) {
                h[2] -= 0.03f
                out = Color(androidx.core.graphics.ColorUtils.HSLToColor(h))
            }
            return out
        }
    }
}

val LocalHidaraColors = staticCompositionLocalOf { HidaraColors() }
