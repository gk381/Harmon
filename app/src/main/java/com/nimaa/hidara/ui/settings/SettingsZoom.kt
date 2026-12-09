package com.nimaa.hidara.ui.settings

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

// Same critically damped spring as PlayerSheetState (mini player -> Now Playing).
internal val SettingsZoomSpring = spring<Float>(dampingRatio = 1f, stiffness = Spring.StiffnessLow)

/** Convert measured, scroll-aware tile bounds into fractions of the settings viewport. */
internal fun settingsOrigin(tile: Rect?, root: Rect?): Rect {
    val fallback = Rect(.25f, .36f, .75f, .56f)
    if (tile == null || root == null || root.width <= 0f || root.height <= 0f) return fallback
    val left = ((tile.left - root.left) / root.width).coerceIn(0f, 1f)
    val top = ((tile.top - root.top) / root.height).coerceIn(0f, 1f)
    val right = ((tile.right - root.left) / root.width).coerceIn(0f, 1f)
    val bottom = ((tile.bottom - root.top) / root.height).coerceIn(0f, 1f)
    if (right - left < .02f || bottom - top < .02f) return fallback
    return Rect(left, top, right, bottom)
}

internal fun zoomBounds(origin: Rect, progress: Float): Rect {
    val p = progress.coerceIn(0f, 1f)
    return Rect(origin.left * (1f - p), origin.top * (1f - p), origin.right + (1f - origin.right) * p, origin.bottom + (1f - origin.bottom) * p)
}

/** Reveal a full-size destination through a moving rounded viewport, without scaling text. */
internal fun Modifier.settingsZoom(origin: Rect, progress: () -> Float): Modifier = graphicsLayer {
    val p = progress().coerceIn(0f, 1f)
    val rect = zoomBounds(origin, p)
    clip = p < 1f
    if (clip) shape = object : androidx.compose.ui.graphics.Shape {
        override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density): androidx.compose.ui.graphics.Outline {
        val radius = with(density) { 18.dp.toPx() } * (1f - p)
        return androidx.compose.ui.graphics.Outline.Rounded(androidx.compose.ui.geometry.RoundRect(
            rect.left * size.width, rect.top * size.height,
            rect.right * size.width, rect.bottom * size.height,
            androidx.compose.ui.geometry.CornerRadius(radius)
        ))
        }
    }
}

internal fun settingsFade(progress: Float, start: Float, end: Float): Float {
    val t = ((progress - start) / (end - start)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Prevent taps/scroll gestures on moving layers or on the exposed dashboard. */
internal fun Modifier.blockSettingsTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent().changes.forEach { it.consume() }
    }
}

/** Full-size page slides into place while its surface expands from the tapped row. */
internal fun Modifier.settingsZoomContent(origin: Rect, progress: () -> Float): Modifier = graphicsLayer {
    val p = progress().coerceIn(0f, 1f)
    translationY = origin.top * size.height * (1f - p)
    alpha = settingsFade(p, .12f, .52f)
}
