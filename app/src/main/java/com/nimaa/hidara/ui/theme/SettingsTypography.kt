package com.nimaa.hidara.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** A readable type scale only for settings, including its menus and sub-pages. */
internal val LocalReadableSettings = staticCompositionLocalOf { false }

@Composable
internal fun ReadableSettings(content: @Composable () -> Unit) {
    val base = MaterialTheme.typography
    val width = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val factor = (width / 390f).coerceIn(.92f, 1.10f)
    val type = remember(base, factor) {
        base.copy(
            displayLarge = base.displayLarge.copy(fontSize = (36 * factor).sp, lineHeight = (43 * factor).sp),
            headlineSmall = base.headlineSmall.copy(fontSize = (23 * factor).sp, lineHeight = (29 * factor).sp),
            titleLarge = base.titleLarge.copy(fontSize = (22 * factor).sp, lineHeight = (28 * factor).sp),
            titleMedium = base.titleMedium.copy(fontSize = (16 * factor).sp, lineHeight = (25 * factor).sp),
            titleSmall = base.titleSmall.copy(fontSize = (16 * factor).sp, lineHeight = (24 * factor).sp),
            bodyLarge = base.bodyLarge.copy(fontSize = (16 * factor).sp, lineHeight = (26 * factor).sp, fontWeight = FontWeight.Medium),
            bodyMedium = base.bodyMedium.copy(fontSize = (15 * factor).sp, lineHeight = (24 * factor).sp),
            bodySmall = base.bodySmall.copy(fontSize = (14 * factor).sp, lineHeight = (20 * factor).sp),
            labelLarge = base.labelLarge.copy(fontSize = (15 * factor).sp, lineHeight = (23 * factor).sp),
            labelMedium = base.labelMedium.copy(fontSize = (15 * factor).sp, lineHeight = (21 * factor).sp),
            labelSmall = base.labelSmall.copy(fontSize = (15 * factor).sp, lineHeight = (21 * factor).sp),
        )
    }
    CompositionLocalProvider(LocalReadableSettings provides true) {
        MaterialTheme(typography = type, content = content)
    }
}
