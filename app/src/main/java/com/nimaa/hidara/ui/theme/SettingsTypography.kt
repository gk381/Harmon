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
    val type = remember(base) {
        base.copy(
            displayLarge = base.displayLarge.copy(fontSize = 36.sp, lineHeight = 43.sp),
            headlineSmall = base.headlineSmall.copy(fontSize = 23.sp, lineHeight = 29.sp),
            titleLarge = base.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp),
            titleMedium = base.titleMedium.copy(fontSize = 19.sp, lineHeight = 25.sp),
            titleSmall = base.titleSmall.copy(fontSize = 18.sp, lineHeight = 24.sp),
            bodyLarge = base.bodyLarge.copy(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium),
            bodyMedium = base.bodyMedium.copy(fontSize = 17.sp, lineHeight = 24.sp),
            bodySmall = base.bodySmall.copy(fontSize = 16.sp, lineHeight = 23.sp),
            labelLarge = base.labelLarge.copy(fontSize = 17.sp, lineHeight = 23.sp),
            labelMedium = base.labelMedium.copy(fontSize = 15.sp, lineHeight = 21.sp),
            labelSmall = base.labelSmall.copy(fontSize = 15.sp, lineHeight = 21.sp),
        )
    }
    CompositionLocalProvider(LocalReadableSettings provides true) {
        MaterialTheme(typography = type, content = content)
    }
}
