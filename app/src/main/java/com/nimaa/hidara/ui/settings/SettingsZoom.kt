package com.nimaa.hidara.ui.settings

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.min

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

/** Only layer properties change per frame; the scrolling destination keeps its full-size layout. */
internal fun Modifier.settingsZoom(origin: Rect, progress: () -> Float): Modifier = graphicsLayer {
    val p = progress().coerceIn(0f, 1f)
    val rect = zoomBounds(origin, p)
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = rect.width
    scaleY = rect.height
    translationX = rect.left * size.width
    translationY = rect.top * size.height
    alpha = (p * 12f).coerceIn(0f, 1f)
    clip = p < 1f
    if (clip) shape = RoundedCornerShape((25f * (1f - p) / min(rect.width, rect.height).coerceAtLeast(.02f)).dp)
}

/** Prevent taps/scroll gestures on moving layers or on the exposed dashboard. */
internal fun Modifier.blockSettingsTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent().changes.forEach { it.consume() }
    }
}

/** Counteract the changing surface aspect ratio, so text and icons remain undistorted. */
internal fun Modifier.settingsZoomContent(origin: Rect, progress: () -> Float): Modifier = graphicsLayer {
    val p = progress().coerceIn(0f, 1f)
    val rect = zoomBounds(origin, p)
    val uniform = min(rect.width, rect.height)
    scaleX = uniform / rect.width
    scaleY = uniform / rect.height
    transformOrigin = TransformOrigin(.5f, .5f)
    alpha = ((p - .20f) / .58f).coerceIn(0f, 1f)
}
